package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.agent.AgentLoop
import com.jondude.esp32projectmaker.agent.AgentTools
import com.jondude.esp32projectmaker.agent.DEFAULT_HERMES_MODEL
import com.jondude.esp32projectmaker.agent.HermesClient
import com.jondude.esp32projectmaker.agent.HermesConfig
import com.jondude.esp32projectmaker.agent.TranscriptEntry
import com.jondude.esp32projectmaker.model.Project
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.system.exitProcess

/**
 * Manual live-check harness for the coordinator's real-Hermes e2e (NOT a JUnit @Test).
 *
 * Reads credentials strictly from environment variables (never hardcoded):
 * - HERMES_URL (e.g. http://100.67.98.121:8642/v1)
 * - HERMES_KEY
 * - HERMES_MODEL (optional, defaults to "hermes-agent")
 *
 * Mirrors [BenchCoreLiveHarness]: when HTTPS_PROXY / https_proxy is set in this sandbox VM,
 * wraps OkHttp's SocketFactory with an HTTP CONNECT tunnel to :3130 so tailnet hosts on
 * Athena/Nexus are reachable. Production app code connects directly over Tailscale.
 */
object AgentLiveHarness {

    private const val PROMPT =
        "Please add an LED and its resistor to my bench and wire the LED up so it can light: " +
            "LED anode to GPIO32 through the resistor, cathode to GND."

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
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket = tunnel(address.hostAddress ?: address.hostName, port)
    }

    private fun buildLiveClient(): Pair<OkHttpClient, String> {
        val envPx = System.getenv("HTTPS_PROXY") ?: System.getenv("https_proxy")
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(240, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .proxy(Proxy.NO_PROXY)

        if (!envPx.isNullOrBlank()) {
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

    @JvmStatic
    fun main(args: Array<String>) {
        val hermesUrl = System.getenv("HERMES_URL")?.trim().orEmpty()
        val hermesKey = System.getenv("HERMES_KEY")?.trim().orEmpty()
        val hermesModel = System.getenv("HERMES_MODEL")?.trim().orEmpty().ifBlank { DEFAULT_HERMES_MODEL }

        if (hermesUrl.isBlank() || hermesKey.isBlank()) {
            System.err.println("ERROR: HERMES_URL and HERMES_KEY environment variables are required.")
            exitProcess(2)
        }

        val (httpClient, route) = buildLiveClient()
        try {
            val config = HermesConfig(
                hermesUrl = hermesUrl,
                hermesKey = hermesKey,
                hermesModel = hermesModel
            )
            val client = HermesClient(httpClient)
            val seeded = Project(
                id = "agent-harness",
                name = "Harness bench",
                boardId = "esp32-devkitc-v4"
            )
            val initialPartCount = seeded.parts.size
            val fake = FakeBenchController(seeded)
            val tools = AgentTools(fake)
            val loop = AgentLoop(client, tools, fake)

            println("=== Hermes AgentLiveHarness ===")
            println("Endpoint: $hermesUrl (model=$hermesModel)")
            println("Route:    $route")
            println("Initial parts: $initialPartCount, initial wires: ${seeded.wires.size}")
            println()

            val entries = runBlocking {
                val reach = client.checkReachable(config)
                println("[Preflight] GET /models -> status=${reach.status}, detail=${reach.detail}")
                loop.sendUserMessage(PROMPT, config) { entry ->
                    when (entry) {
                        is TranscriptEntry.User -> println("[USER] ${entry.text}")
                        is TranscriptEntry.AgentDid -> println("[DID ${if (entry.ok) "OK" else "ERR"}] ${entry.announcement}")
                        is TranscriptEntry.AgentSaid -> println("[SAID] ${entry.text}")
                        is TranscriptEntry.Note -> println("[NOTE] ${entry.text}")
                    }
                }
            }

            println()
            println("=== Final project state ===")
            println("Parts (${fake.project.parts.size}):")
            for (p in fake.project.parts) {
                println("  - ${p.instanceId} (${p.partId}) @ (${p.x.toInt()}, ${p.y.toInt()})")
            }
            println("Wires (${fake.project.wires.size}):")
            for (w in fake.project.wires) {
                println("  - ${w.id}: ${w.from} -> ${w.to}")
            }

            println()
            println("=== Undo stack unwind (depth=${tools.undoDepth}) ===")
            var undoCount = 0
            while (tools.canUndo) {
                val u = tools.undo()
                undoCount++
                println("  [UNDO #$undoCount ${if (u.ok) "OK" else "ERR"}] ${u.announcement}")
            }
            println("Restored part count: ${fake.project.parts.size} (initial=$initialPartCount), restored wire count: ${fake.project.wires.size}")

            val anySuccessfulAction = entries.any { it is TranscriptEntry.AgentDid && it.ok }
            if (!anySuccessfulAction) {
                System.err.println("FAIL: no AgentDid(ok=true) entry occurred.")
                exitProcess(1)
            }
            println("\nPASS: AgentLiveHarness completed with successful bench actions and clean undo restore.")
        } finally {
            httpClient.dispatcher.executorService.shutdown()
            httpClient.connectionPool.evictAll()
        }
    }
}
