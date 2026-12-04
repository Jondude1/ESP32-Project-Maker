package com.jondude.esp32projectmaker.benchcore

import com.jondude.esp32projectmaker.runtime.BenchBridge
import com.jondude.esp32projectmaker.runtime.GpioMode
import com.jondude.esp32projectmaker.runtime.RunState
import com.jondude.esp32projectmaker.runtime.StopRequestedException

/**
 * Speaks `benchcore/PROTOCOL.md` (v0.1.0) over a [BenchTransport], routing hardware events and
 * synchronous reads to the CURRENT [com.jondude.esp32projectmaker.runtime.HardwareBus] via
 * [BenchBridge] (the exact same bridge used by the MicroPython runtime).
 */
class BenchCoreClient(
    private val transport: BenchTransport,
    private val onConsole: (String) -> Unit,
    private val onState: (RunState) -> Unit
) {
    private val lock = Any()
    private val serialBuffer = StringBuilder()

    @Volatile private var pendingSketch: String = ""
    @Volatile private var pendingLibraries: List<String> = emptyList()
    @Volatile private var connected: Boolean = false
    @Volatile private var started: Boolean = false
    @Volatile private var stopRequested: Boolean = false
    @Volatile private var sawProcessError: Boolean = false
    @Volatile private var terminal: Boolean = false

    fun start(url: String, sketch: String, libraries: List<String>) {
        synchronized(lock) {
            pendingSketch = sketch
            pendingLibraries = libraries.map { it.trim() }.filter { it.isNotEmpty() }
            connected = false
            started = false
            stopRequested = false
            sawProcessError = false
            terminal = false
            serialBuffer.setLength(0)
        }
        val normalized = normalizeBenchCoreWsUrl(url)
        onState(RunState.RUNNING)
        onConsole("BenchCore: connecting to $normalized…")
        transport.connect(normalized, listener)
    }

    /** Sends `serialIn` to the running sketch. Returns true if queued on the transport. */
    fun sendSerial(text: String): Boolean {
        if (terminal || !connected) return false
        return sendMessage(SerialInMessage(data = text))
    }

    /** Requests a clean stop on the server (`{"type":"stop"}`) and ends this session. */
    fun stop() {
        val shouldFinishNow: Boolean
        synchronized(lock) {
            if (terminal) return
            stopRequested = true
            shouldFinishNow = !connected
        }
        if (shouldFinishNow) {
            finish(RunState.FINISHED, closeTransport = true, finalLine = "Stopped.")
            return
        }
        val sent = sendMessage(StopMessage)
        if (!sent) {
            finish(RunState.FINISHED, closeTransport = true, finalLine = "Stopped.")
        }
    }

    /** Immediately detaches and closes the transport (used when switching engines or tearing down). */
    fun detachAndClose() {
        synchronized(lock) {
            if (terminal) return
            stopRequested = true
            terminal = true
        }
        runCatching { sendMessage(StopMessage) }
        runCatching { transport.close(1000, "detached") }
    }

    private fun sendMessage(message: BenchMessage): Boolean =
        runCatching { transport.send(BenchCodec.encode(message)) }.getOrDefault(false)

    private val listener = object : BenchTransportListener {
        override fun onOpen() {
            val runMsg = synchronized(lock) {
                if (terminal) return
                connected = true
                if (stopRequested) null else RunMessage(sketch = pendingSketch, libraries = pendingLibraries)
            }
            if (runMsg == null) {
                finish(RunState.FINISHED, closeTransport = true, finalLine = "Stopped.")
                return
            }
            onConsole("BenchCore: compiling sketch…")
            if (!sendMessage(runMsg)) {
                finish(
                    RunState.ERROR,
                    closeTransport = true,
                    finalLine = "BenchCore connection error: failed to send run request."
                )
            }
        }

        override fun onMessage(text: String) {
            if (terminal) return
            val decoded = BenchCodec.decode(text)
            val msg = decoded.getOrElse { err ->
                onConsole("BenchCore: ignored malformed message (${err.message ?: err.javaClass.simpleName})")
                return
            }
            handleMessage(msg)
        }

        override fun onClosed(code: Int, reason: String) {
            val wasTerminal: Boolean
            val wasStopped: Boolean
            synchronized(lock) {
                wasTerminal = terminal
                wasStopped = stopRequested
                connected = false
            }
            if (wasTerminal) return
            if (wasStopped) {
                finish(RunState.FINISHED, closeTransport = false, finalLine = "Stopped.")
            } else {
                val detail = reason.ifBlank { "code $code" }
                finish(
                    RunState.ERROR,
                    closeTransport = false,
                    finalLine = "BenchCore connection closed unexpectedly ($detail)."
                )
            }
        }

        override fun onError(error: Throwable) {
            val wasTerminal: Boolean
            val wasStopped: Boolean
            synchronized(lock) {
                wasTerminal = terminal
                wasStopped = stopRequested
                connected = false
            }
            if (wasTerminal) return
            if (wasStopped) {
                finish(RunState.FINISHED, closeTransport = false, finalLine = "Stopped.")
            } else {
                val msg = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
                finish(
                    RunState.ERROR,
                    closeTransport = true,
                    finalLine = "BenchCore connection error: $msg"
                )
            }
        }
    }

    private fun handleMessage(msg: BenchMessage) {
        when (msg) {
            is StartedMessage -> {
                started = true
                onConsole("BenchCore: sketch running (limit ${msg.maxRunSeconds}s).")
            }

            is CompileErrorMessage -> {
                val heading = when (msg.stage) {
                    "compile" -> "Compiler said:"
                    "libraries" -> "BenchCore could not build this sketch:"
                    else -> "BenchCore could not build this sketch:"
                }
                emitMultiline(heading, msg.message)
                finish(RunState.ERROR, closeTransport = true, finalLine = null)
            }

            is ProtocolErrorMessage -> {
                onConsole("BenchCore protocol error: ${msg.message}")
                if (!started) {
                    finish(RunState.ERROR, closeTransport = true, finalLine = null)
                }
            }

            is ProcessErrorMessage -> {
                sawProcessError = true
                val suffix = msg.code?.let { " (code $it)" } ?: ""
                onConsole("Sketch process error$suffix: ${msg.message}")
                if (!msg.stderr.isNullOrBlank()) {
                    for (line in msg.stderr.replace("\r\n", "\n").split('\n')) {
                        if (line.isNotEmpty()) onConsole(line)
                    }
                }
            }

            is StoppedMessage -> {
                val finalState = when {
                    msg.reason == "crashed" || sawProcessError -> RunState.ERROR
                    else -> RunState.FINISHED
                }
                val summary = when (msg.reason) {
                    "stop" -> "Stopped."
                    "exit" -> "Sketch exited (code ${msg.code ?: 0})."
                    "timeout" -> "BenchCore stopped the sketch (time limit reached)."
                    "crashed" -> "Sketch crashed (code ${msg.code ?: -1})."
                    else -> "Stopped (${msg.reason})."
                }
                finish(finalState, closeTransport = true, finalLine = summary)
            }

            is PinModeEvent -> handleHardwareEvent("pinMode") {
                val modeIdx = when (msg.mode) {
                    "in" -> GpioMode.IN.ordinal
                    "out" -> GpioMode.OUT.ordinal
                    "in_pullup" -> GpioMode.IN_PULLUP.ordinal
                    "in_pulldown" -> GpioMode.IN_PULLDOWN.ordinal
                    else -> throw IllegalArgumentException("unknown pinMode '${msg.mode}'")
                }
                BenchBridge.pinMode(msg.gpio, modeIdx)
            }

            is DigitalWriteEvent -> handleHardwareEvent("digitalWrite") {
                BenchBridge.pinWrite(msg.gpio, msg.value)
            }

            is AnalogWriteEvent -> handleHardwareEvent("analogWrite") {
                val duty10 = (msg.duty.coerceIn(0, 255) * 1023) / 255
                BenchBridge.pwmSet(msg.gpio, 1000, duty10)
            }

            is SerialEvent -> handleSerial(msg.data)

            is I2cWriteEvent -> handleHardwareEvent("i2cWrite") {
                val bytes = ByteArray(msg.data.size) { msg.data[it].toByte() }
                BenchBridge.i2cWrite(msg.addr, bytes)
            }

            is SpiWriteEvent -> handleHardwareEvent("spiWrite") {
                val bytes = ByteArray(msg.data.size) { msg.data[it].toByte() }
                BenchBridge.spiWrite(bytes)
            }

            is NeoPixelEvent -> handleHardwareEvent("neoPixel") {
                val rgb = ByteArray(msg.colors.size * 3)
                for (i in msg.colors.indices) {
                    val c = msg.colors[i]
                    rgb[i * 3] = (c.getOrElse(0) { 0 } and 0xFF).toByte()
                    rgb[i * 3 + 1] = (c.getOrElse(1) { 0 } and 0xFF).toByte()
                    rgb[i * 3 + 2] = (c.getOrElse(2) { 0 } and 0xFF).toByte()
                }
                BenchBridge.neoPixelWrite(msg.gpio, rgb)
            }

            is ServoPulseEvent -> handleHardwareEvent("servoPulse") {
                BenchBridge.servoPulse(msg.gpio, msg.pulseUs)
            }

            is DigitalReadRequest -> replyToRequest(msg.id) {
                ValueResponse.ofInt(msg.id, BenchBridge.pinRead(msg.gpio))
            }

            is AnalogReadRequest -> replyToRequest(msg.id) {
                ValueResponse.ofInt(msg.id, BenchBridge.adcRead(msg.gpio))
            }

            is I2cReadRequest -> replyToRequest(msg.id) {
                val bytes = BenchBridge.i2cRead(msg.addr, msg.n)
                ValueResponse.ofBytes(msg.id, bytes)
            }

            is DhtReadRequest -> replyToRequest(msg.id) {
                val pair = BenchBridge.dhtRead(msg.gpio)
                ValueResponse.ofDht(msg.id, pair[0], pair[1])
            }

            is PresenceReadRequest -> replyToRequest(msg.id) {
                val r = BenchBridge.ld2410Read(msg.tx, msg.rx)
                ValueResponse.ofPresence(msg.id, r[0] > 0.5, r[1])
            }

            is MicReadRequest -> replyToRequest(msg.id) {
                ValueResponse.ofInt(msg.id, BenchBridge.micLevel(msg.gpio))
            }

            // Client-only messages should not arrive from server; ignore safely.
            is RunMessage, is StopMessage, is ValueResponse, is ErrorResponse, is SerialInMessage -> Unit
        }
    }

    private fun handleHardwareEvent(op: String, block: () -> Unit) {
        if (stopRequested || terminal) return
        try {
            block()
        } catch (_: StopRequestedException) {
            // Stop in progress; ignore late hardware events cleanly.
        } catch (e: Throwable) {
            onConsole("Bench warning ($op): ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun replyToRequest(id: Int, compute: () -> ValueResponse) {
        if (stopRequested || terminal) return
        val reply: BenchMessage = try {
            compute()
        } catch (_: StopRequestedException) {
            return
        } catch (e: Throwable) {
            ErrorResponse(id = id, message = e.message ?: e.javaClass.simpleName)
        }
        sendMessage(reply)
    }

    private fun handleSerial(chunk: String) {
        if (chunk.isEmpty()) return
        val lines = mutableListOf<String>()
        synchronized(lock) {
            val normalized = chunk.replace("\r\n", "\n").replace('\r', '\n')
            serialBuffer.append(normalized)
            while (true) {
                val nl = serialBuffer.indexOf("\n")
                if (nl < 0) break
                lines.add(serialBuffer.substring(0, nl))
                serialBuffer.delete(0, nl + 1)
            }
        }
        for (line in lines) emitSerialLine(line)
    }

    private fun flushSerialBuffer() {
        val tail = synchronized(lock) {
            if (serialBuffer.isEmpty()) null
            else serialBuffer.toString().also { serialBuffer.setLength(0) }
        }
        if (tail != null) emitSerialLine(tail)
    }

    private fun emitSerialLine(line: String) {
        if (BenchBridge.bus?.consoleSink?.value != null) {
            BenchBridge.printLine(line)
        } else {
            onConsole(line)
        }
    }

    private fun emitMultiline(heading: String, body: String) {
        onConsole(heading)
        val normalized = body.replace("\r\n", "\n")
        for (line in normalized.split('\n')) {
            onConsole(line)
        }
    }

    private fun finish(state: RunState, closeTransport: Boolean, finalLine: String?) {
        val shouldTransition = synchronized(lock) {
            if (terminal) false
            else {
                terminal = true
                connected = false
                true
            }
        }
        if (!shouldTransition) return
        flushSerialBuffer()
        if (finalLine != null) onConsole(finalLine)
        if (closeTransport) runCatching { transport.close(1000, "finished") }
        onState(state)
    }
}
