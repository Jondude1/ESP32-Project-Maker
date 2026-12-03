package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.agent.AgentTools
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.live.DEFAULT_LIVE_RELAY_URL
import com.jondude.esp32projectmaker.live.LiveSessionClient
import com.jondude.esp32projectmaker.live.LiveSessionStatus
import com.jondude.esp32projectmaker.live.LiveTransport
import com.jondude.esp32projectmaker.live.LiveTransportListener
import com.jondude.esp32projectmaker.live.OkHttpLiveTransport
import com.jondude.esp32projectmaker.live.describeRelayEndpoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory
import kotlin.system.exitProcess

/**
 * Manual pipe-proof harness for the Live Helios session (NOT a JUnit @Test).
 *
 * Connects the REAL app-side [LiveSessionClient] + [OkHttpLiveTransport] + [AgentTools] over a
 * [FakeBenchController] seeded with [DemoProject] to the LIVE relay on Athena, staying up until
 * interrupted (SIGINT/SIGTERM) or the timeout elapses (default 120 s), printing every request
 * it serves.
 *
 * Reads credentials strictly from environment variables or a token file (never hardcoded, never printed):
 * - LIVE_RELAY_TOKEN (or LIVE_RELAY_TOKEN_FILE / --token-file <path>)
 * - LIVE_RELAY_URL (optional, default ws://100.67.98.121:8651/session)
 * - LIVE_HARNESS_TIMEOUT_SECONDS (optional, default 120; also accepts --timeout <sec>)
 *
 * Mirrors [BenchCoreLiveHarness] / [AgentLiveHarness]: when HTTPS_PROXY / https_proxy is set in
 * this sandbox VM (unless --direct is passed), tunnels through the tailnet HTTP CONNECT proxy :3130.
 */
object LiveSessionHarness {

    private val json = Json { ignoreUnknownKeys = true }

    private class ConnectTunnelSocketFactory(
        private val proxyHost: String,
        private val proxyPort: Int,
        private val basicAuthHeader: String?
    ) : SocketFactory() {

        private fun tunnel(targetHost: String, targetPort: Int): Socket {
            val s = Socket()
            s.connect(InetSocketAddress(proxyHost, proxyPort), 15_000)
            s.soTimeout = 15_000
            val req = buildString {
                append("CONNECT $targetHost:$targetPort HTTP/1.1\r\n")
                append("Host: $targetHost:$targetPort\r\n")
                if (basicAuthHeader != null) append("Proxy-Authorization: $basicAuthHeader\r\n")
                append("\r\n")
            }
            s.getOutputStream().write(req.toByteArray(StandardCharsets.ISO_8859_1))
            s.getOutputStream().flush()
            val inp = s.getInputStream()
            val buf = ByteArrayOutputStream()
            var state = 0
            while (state < 4) {
                val b = inp.read()
                if (b < 0) {
                    s.close()
                    throw IOException("Proxy closed during CONNECT")
                }
                buf.write(b)
                state = when {
                    b == '\r'.code && (state == 0 || state == 2) -> state + 1
                    b == '\n'.code && (state == 1 || state == 3) -> state + 1
                    b == '\r'.code -> 1
                    else -> 0
                }
            }
            val header = buf.toString(StandardCharsets.ISO_8859_1)
            val statusLine = header.substringBefore("\r\n")
            if (!statusLine.contains(" 200 ")) {
                s.close()
                throw IOException("Proxy CONNECT failed: $statusLine")
            }
            s.soTimeout = 0
            return s
        }

        override fun createSocket(): Socket = object : Socket() {
            private var delegate: Socket? = null
            override fun connect(endpoint: java.net.SocketAddress, timeout: Int) {
                val isa = endpoint as InetSocketAddress
                val host = isa.hostString ?: isa.address.hostAddress
                delegate = tunnel(host, isa.port)
            }
            override fun getInputStream() = delegate!!.getInputStream()
            override fun getOutputStream() = delegate!!.getOutputStream()
            override fun close() { delegate?.close(); super.close() }
            override fun isConnected() = delegate?.isConnected ?: false
            override fun isClosed() = delegate?.isClosed ?: super.isClosed()
            override fun setSoTimeout(timeout: Int) { delegate?.soTimeout = timeout }
            override fun getSoTimeout() = delegate?.soTimeout ?: 0
            override fun setTcpNoDelay(on: Boolean) { delegate?.tcpNoDelay = on }
        }

        override fun createSocket(host: String, port: Int): Socket = tunnel(host, port)
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = tunnel(host, port)
        override fun createSocket(host: InetAddress, port: Int): Socket = tunnel(host.hostAddress ?: host.hostName, port)
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            tunnel(address.hostAddress ?: address.hostName, port)
    }

    private fun buildLiveClient(url: String, direct: Boolean): Pair<OkHttpClient, String> {
        val envPx = System.getenv("HTTPS_PROXY") ?: System.getenv("https_proxy")
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .proxy(Proxy.NO_PROXY)

        val isLoopback = try {
            val host = URI(url).host.orEmpty()
            host == "127.0.0.1" || host == "localhost" || host == "::1"
        } catch (_: Exception) {
            false
        }

        if (!direct && !isLoopback && !envPx.isNullOrBlank()) {
            val uri = URI(envPx)
            val userInfo = uri.rawUserInfo
            val auth = if (!userInfo.isNullOrBlank()) {
                val parts = userInfo.split(":", limit = 2)
                val user = URLDecoder.decode(parts[0], "UTF-8")
                val pass = if (parts.size > 1) URLDecoder.decode(parts[1], "UTF-8") else ""
                "Basic " + Base64.getEncoder().encodeToString("$user:$pass".toByteArray(StandardCharsets.UTF_8))
            } else null
            builder.socketFactory(ConnectTunnelSocketFactory(uri.host, 3130, auth))
            return builder.build() to "tailnet CONNECT proxy ${uri.host}:3130"
        }
        return builder.build() to "direct (no proxy)"
    }

    /** Thin wrapper around [OkHttpLiveTransport] that logs every incoming request & outgoing result (never logs URL/token). */
    private class LoggingTransport(private val delegate: LiveTransport) : LiveTransport {
        override fun connect(url: String, listener: LiveTransportListener) {
            delegate.connect(url, object : LiveTransportListener {
                override fun onOpen() = listener.onOpen()
                override fun onClosed(code: Int, reason: String) = listener.onClosed(code, reason)
                override fun onError(error: Throwable, httpCode: Int?) = listener.onError(error, httpCode)
                override fun onMessage(text: String) {
                    val summary = runCatching {
                        val obj = json.parseToJsonElement(text).jsonObject
                        val type = (obj["type"] as? JsonPrimitive)?.contentOrNull ?: "?"
                        val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: ""
                        val tool = (obj["tool"] as? JsonPrimitive)?.contentOrNull ?: ""
                        val from = (obj["from"] as? JsonPrimitive)?.contentOrNull ?: ""
                        "type=$type id=$id tool=$tool from=$from args=${obj["args"] ?: "{}"}"
                    }.getOrElse { text.take(200) }
                    println("[REQ] $summary")
                    System.out.flush()
                    listener.onMessage(text)
                }
            })
        }

        override fun send(text: String): Boolean {
            val summary = runCatching {
                val obj = json.parseToJsonElement(text).jsonObject
                val type = (obj["type"] as? JsonPrimitive)?.contentOrNull ?: "?"
                val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: ""
                val ok = (obj["ok"] as? JsonPrimitive)?.contentOrNull ?: ""
                val ann = (obj["announcement"] as? JsonPrimitive)?.contentOrNull
                    ?: (obj["error"] as? JsonPrimitive)?.contentOrNull
                    ?: (obj["project"] as? JsonPrimitive)?.contentOrNull
                    ?: ""
                "type=$type id=$id ok=$ok detail=$ann"
            }.getOrElse { text.take(200) }
            println("[RES] $summary")
            System.out.flush()
            return delegate.send(text)
        }

        override fun close(code: Int, reason: String) = delegate.close(code, reason)
    }

    private fun readTokenFromFile(path: String): String {
        val lines = File(path).readLines(StandardCharsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        for (line in lines) {
            if (line.startsWith("LIVE_RELAY_TOKEN=")) {
                return line.substringAfter('=').trim().trim('"', '\'')
            }
        }
        return lines.firstOrNull().orEmpty()
    }

    @JvmStatic
    fun main(args: Array<String>) {
        var relayUrl = System.getenv("LIVE_RELAY_URL")?.trim().orEmpty().ifBlank { DEFAULT_LIVE_RELAY_URL }
        var tokenFile = System.getenv("LIVE_RELAY_TOKEN_FILE")?.trim().orEmpty()
        var timeoutSeconds = System.getenv("LIVE_HARNESS_TIMEOUT_SECONDS")?.trim()?.toLongOrNull() ?: 120L
        var direct = false

        var i = 0
        while (i < args.size) {
            when (args[i]) {
                "--url" -> { relayUrl = args.getOrNull(++i).orEmpty().ifBlank { relayUrl } }
                "--token-file" -> { tokenFile = args.getOrNull(++i).orEmpty() }
                "--timeout" -> { timeoutSeconds = args.getOrNull(++i)?.toLongOrNull() ?: timeoutSeconds }
                "--direct" -> { direct = true }
            }
            i++
        }

        val token = if (tokenFile.isNotBlank()) {
            readTokenFromFile(tokenFile)
        } else {
            System.getenv("LIVE_RELAY_TOKEN")?.trim().orEmpty()
        }

        if (token.isBlank()) {
            System.err.println("ERROR: LIVE_RELAY_TOKEN (or --token-file / LIVE_RELAY_TOKEN_FILE) is required.")
            exitProcess(2)
        }

        val (httpClient, route) = buildLiveClient(relayUrl, direct)
        val demo = DemoProject.create()
        val fakeBench = FakeBenchController(demo)
        val tools = AgentTools(fakeBench)
        val stopLatch = CountDownLatch(1)
        val terminalError = AtomicReference<String?>(null)

        val client = LiveSessionClient(
            tools = tools,
            controller = fakeBench,
            transportFactory = { LoggingTransport(OkHttpLiveTransport(httpClient)) },
            onState = { st ->
                println("[STATE] ${st.status}${st.detail?.let { " — $it" }.orEmpty()}")
                System.out.flush()
                if (st.status == LiveSessionStatus.ERROR) {
                    terminalError.set(st.detail ?: "unknown error")
                    stopLatch.countDown()
                }
            },
            onAnnouncement = { announcement, ok ->
                println("[TRANSCRIPT ${if (ok) "OK" else "ERR"}] $announcement")
                System.out.flush()
            }
        )

        Runtime.getRuntime().addShutdownHook(Thread {
            println("\n[HARNESS] Shutting down live session…")
            client.stop()
            stopLatch.countDown()
        })

        println("=== LiveSessionHarness ===")
        println("Relay:   ${describeRelayEndpoint(relayUrl)}")
        println("Route:   $route")
        println("Project: ${demo.name} (${demo.boardId}, ${demo.parts.size} parts, ${demo.wires.size} wires)")
        println("Timeout: ${timeoutSeconds}s (Ctrl-C to stop early)")
        println()
        System.out.flush()

        try {
            client.start(relayUrl, token)
            val stoppedEarly = stopLatch.await(timeoutSeconds, TimeUnit.SECONDS)
            if (!stoppedEarly) {
                println("\n[HARNESS] Timeout (${timeoutSeconds}s) reached — closing session.")
            }
            val err = terminalError.get()
            if (err != null) {
                System.err.println("FAIL: live session entered ERROR state: $err")
                exitProcess(1)
            }
        } finally {
            client.stop()
            httpClient.dispatcher.executorService.shutdown()
            httpClient.connectionPool.evictAll()
        }
    }
}
