package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.benchcore.BenchCoreApi
import com.jondude.esp32projectmaker.benchcore.BenchCoreClient
import com.jondude.esp32projectmaker.benchcore.BenchCoreStatus
import com.jondude.esp32projectmaker.benchcore.DEFAULT_BENCHCORE_URL
import com.jondude.esp32projectmaker.benchcore.OkHttpBenchTransport
import com.jondude.esp32projectmaker.data.ArduinoDemos
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.MosaicoProject
import com.jondude.esp32projectmaker.runtime.BenchBridge
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.RunState
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory

/**
 * Manual live-check harness (NOT a JUnit @Test — zero skipped tests in CI).
 * Connects the REAL Kotlin [BenchCoreApi] + [OkHttpBenchTransport] + [BenchCoreClient] +
 * [BenchBridge] + [HardwareBus] to live BenchCore on Athena.
 *
 * From this sandbox VM, Athena (100.67.98.121:8650) is only reachable via the tailnet HTTP CONNECT
 * proxy (:3130); on Jon's Galaxy Tab the app connects directly over Tailscale with no proxy.
 * This harness wraps OkHttp's SocketFactory with an HTTP CONNECT tunnel when HTTPS_PROXY is set.
 */
object BenchCoreLiveHarness {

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
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .proxy(java.net.Proxy.NO_PROXY) // bypass default HTTP proxy; CONNECT tunnel handles :3130 directly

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

    private fun waitFor(timeoutMs: Long, cond: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (cond()) return true
            Thread.sleep(25)
        }
        return cond()
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val url = args.firstOrNull() ?: DEFAULT_BENCHCORE_URL
        val (httpClient, route) = buildLiveClient()
        println("=== BenchCore JVM Live Check ===")
        println("Target: $url")
        println("Route:  $route")

        // 1. /health
        val health = BenchCoreApi.checkHealth(url, httpClient)
        println("[1/4] GET /health -> status=${health.status}, health=${health.health}, detail=${health.detail}")
        check(health.status == BenchCoreStatus.REACHABLE) { "BenchCore unreachable: ${health.detail}" }

        // 2. /libraries
        val libs = BenchCoreApi.fetchLibraries(url, httpClient)
        println("[2/4] GET /libraries -> ${libs?.size} entries: ${libs?.map { it.name }}")
        check(libs != null && libs.size == 8) { "Expected 8 libraries, got ${libs?.size}" }

        // 3. DEMO sketch against real HardwareBus(DemoProject)
        println("\n[3/4] Running ArduinoDemos.DEMO via real OkHttpBenchTransport + BenchCoreClient + HardwareBus(DemoProject)...")
        runDemoLive(url, httpClient)

        // 4. MOSAICO sketch against real HardwareBus(MosaicoProject)
        println("\n[4/4] Running ArduinoDemos.MOSAICO via real OkHttpBenchTransport + BenchCoreClient + HardwareBus(MosaicoProject)...")
        runMosaicoLive(url, httpClient)

        println("\nALL LIVE CHECKS PASSED.")
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
    }

    private fun runDemoLive(url: String, httpClient: OkHttpClient) {
        val bus = HardwareBus(DemoProject.create())
        bus.updateEnvironment { it.copy(temperatureC = 26.5, humidityPct = 41.0) }
        val console = Collections.synchronizedList(mutableListOf<String>())
        val state = AtomicReference(RunState.IDLE)
        val ledTransitions = Collections.synchronizedList(mutableListOf<Boolean>())
        bus.consoleSink.value = { line ->
            console.add(line)
            println("  [DEMO Serial] $line")
        }
        BenchBridge.bus = bus
        val client = BenchCoreClient(
            transport = OkHttpBenchTransport(httpClient),
            onConsole = { line ->
                console.add(line)
                println("  [DEMO Client] $line")
            },
            onState = { st -> state.set(st) }
        )
        try {
            var lastLed: Boolean? = null
            client.start(url, ArduinoDemos.DEMO, ArduinoDemos.DEMO_LIBRARIES)
            val ok = waitFor(30_000) {
                val cur = bus.ledLit.value["led1"]
                if (cur != null && cur != lastLed) {
                    ledTransitions.add(cur)
                    lastLed = cur
                    println("  [DEMO Bus] led1 lit=$cur")
                }
                if (state.get() == RunState.ERROR) return@waitFor true
                val hasSerial = synchronized(console) { console.any { it.contains("temperature=26.5 C  humidity=41.0 %") } }
                val hasBlink = synchronized(ledTransitions) { ledTransitions.contains(true) && ledTransitions.contains(false) }
                val hasOled = (bus.oledPixels("oled1")?.count { it } ?: 0) > 50
                hasSerial && hasBlink && hasOled
            }
            val oledLit = bus.oledPixels("oled1")?.count { it } ?: 0
            println("  DEMO observed: ok=$ok state=${state.get()} ledTransitions=$ledTransitions oledLitPixels=$oledLit")
            client.stop()
            waitFor(5_000) { state.get() != RunState.RUNNING }
            println("  DEMO final state=${state.get()}")
            check(ok) { "DEMO live check failed; console=$console" }
            check(state.get() == RunState.FINISHED) { "DEMO did not finish cleanly: ${state.get()}" }
        } finally {
            client.detachAndClose()
            BenchBridge.bus = null
        }
    }

    private fun runMosaicoLive(url: String, httpClient: OkHttpClient) {
        val bus = HardwareBus(MosaicoProject.create())
        bus.updateEnvironment { it.copy(motion = false, lightPct = 20) }
        val console = Collections.synchronizedList(mutableListOf<String>())
        val state = AtomicReference(RunState.IDLE)
        bus.consoleSink.value = { line ->
            console.add(line)
            println("  [MOSAICO Serial] $line")
        }
        BenchBridge.bus = bus
        val client = BenchCoreClient(
            transport = OkHttpBenchTransport(httpClient),
            onConsole = { line ->
                console.add(line)
                println("  [MOSAICO Client] $line")
            },
            onState = { st -> state.set(st) }
        )
        try {
            client.start(url, ArduinoDemos.MOSAICO, ArduinoDemos.MOSAICO_LIBRARIES)
            val sawCalm = waitFor(30_000) {
                if (state.get() == RunState.ERROR) return@waitFor true
                val hasWarmStrip = bus.neoPixelColors.value["strip"] == List(8) { 0xFF7814 }
                val hasTft = (bus.tftPixels("screen")?.count { it != 0xFF000000.toInt() } ?: 0) > 300
                val hasSerial = synchronized(console) { console.any { it.contains("MOSAICO light=20% motion=no leds=warm") } }
                hasWarmStrip && hasTft && hasSerial
            }
            val calmTftPixels = bus.tftPixels("screen")?.count { it != 0xFF000000.toInt() } ?: 0
            println("  MOSAICO calm phase: ok=$sawCalm strip=${bus.neoPixelColors.value["strip"]?.firstOrNull()?.let { "0x%06X".format(it) }} tftNonBlack=$calmTftPixels")

            // Now trigger PIR motion live on the bus and watch NeoPixels + Serial react!
            bus.updateEnvironment { it.copy(motion = true) }
            val sawAlert = waitFor(10_000) {
                if (state.get() == RunState.ERROR) return@waitFor true
                val hasRedStrip = bus.neoPixelColors.value["strip"] == List(8) { 0xFF0000 }
                val hasAlertSerial = synchronized(console) { console.any { it.contains("motion=YES leds=ALERT") } }
                hasRedStrip && hasAlertSerial
            }
            val alertTftPixels = bus.tftPixels("screen")?.count { it != 0xFF000000.toInt() } ?: 0
            println("  MOSAICO alert phase: ok=$sawAlert strip=${bus.neoPixelColors.value["strip"]?.firstOrNull()?.let { "0x%06X".format(it) }} tftNonBlack=$alertTftPixels")

            client.stop()
            waitFor(5_000) { state.get() != RunState.RUNNING }
            println("  MOSAICO final state=${state.get()}")
            check(sawCalm && sawAlert) { "MOSAICO live check failed; console=$console" }
            check(state.get() == RunState.FINISHED) { "MOSAICO did not finish cleanly: ${state.get()}" }
        } finally {
            client.detachAndClose()
            BenchBridge.bus = null
        }
    }
}
