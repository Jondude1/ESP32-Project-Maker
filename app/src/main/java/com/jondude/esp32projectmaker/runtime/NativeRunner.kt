package com.jondude.esp32projectmaker.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Runs the user's code on REAL MicroPython v1.24.1, compiled to `libmicropython_bench.so`
 * (app/src/main/cpp, built with the NDK). The interpreter executes on a dedicated background thread
 * (8 MB stack); `nativeRun` blocks that thread, never the caller.
 *
 * @param shims module name -> Python source (machine, utime, dht, ssd1306); installed into
 *   `sys.modules` by a bootstrap that runs before the user code in the same interpreter.
 */
class NativeRunner(
    private val shims: () -> Map<String, String>,
    private val _console: MutableStateFlow<List<String>> = MutableStateFlow(emptyList())
) : MicroPythonRunner {

    override val engineLabel =
        "Real MicroPython 1.24.1 (native, running on this device) with a simulated machine module"

    private val _state = MutableStateFlow(RunState.IDLE)
    override val state: StateFlow<RunState> = _state.asStateFlow()
    override val console: StateFlow<List<String>> = _console.asStateFlow()

    @Volatile private var activeBus: HardwareBus? = null
    private val runLock = Any()

    private external fun nativeRun(bootstrap: String, code: String): String?
    private external fun nativeStop()

    private fun append(line: String) {
        _console.update { (it + line).takeLast(CONSOLE_CAP) }
    }

    override fun start(code: String) {
        val bus = BenchBridge.bus
        if (bus == null) { append("No bench attached - cannot run."); _state.value = RunState.ERROR; return }
        synchronized(runLock) {
            if (_state.value == RunState.RUNNING) return
            _state.value = RunState.RUNNING
        }
        bus.stopRequested = false
        bus.consoleSink.value = ::append
        activeBus = bus
        val t = Thread(null, {
            val result = try {
                synchronized(NativeRunner::class.java) { nativeRun(bootstrap(), code) }
            } catch (e: Throwable) {
                append("Runtime error: ${e.message ?: e}")
                "native failure"
            }
            bus.stopRequested = false
            _state.value = if (result == null || result == "Stopped") RunState.FINISHED else RunState.ERROR
        }, "micropython", 8L * 1024 * 1024)
        t.isDaemon = true
        t.start()
    }

    override fun stop() {
        if (_state.value != RunState.RUNNING) return
        activeBus?.stopRequested = true  // wakes sleeps / bridge calls (StopRequestedException)
        nativeStop()                     // interrupts pure-Python loops too
    }

    override fun clearConsole() { _console.value = emptyList() }

    /** Python that installs the shim modules, then hands over to the user's code. */
    private fun bootstrap(): String {
        val sb = StringBuilder("import sys\nimport _bench\ndef _install(name, src):\n    exec(src, _bench.newModule(name))\n")
        val all = shims()
        // utime first (machine imports it), then the rest; `time` is an alias of `utime`.
        val order = listOf("utime") + all.keys.filter { it != "utime" }
        for (name in order) sb.append("_install(").append(pyString(name)).append(", ").append(pyString(all.getValue(name))).append(")\n")
        sb.append("sys.modules['time'] = sys.modules['utime']\ndel _install\n")
        return sb.toString()
    }

    companion object {
        /** Python string literal (ASCII-only escapes). */
        fun pyString(s: String): String {
            val sb = StringBuilder("\"")
            for (c in s) when {
                c == '\\' -> sb.append("\\\\")
                c == '"' -> sb.append("\\\"")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c.code < 32 || c.code > 126 -> sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> sb.append(c)
            }
            return sb.append('"').toString()
        }
    }
}

/** Used if the native library cannot load: says so, never pretends to run code. */
class UnavailableRunner(
    private val reason: String,
    private val _console: MutableStateFlow<List<String>> = MutableStateFlow(emptyList())
) : MicroPythonRunner {
    override val engineLabel = "MicroPython runtime unavailable: $reason"
    private val _state = MutableStateFlow(RunState.IDLE)
    override val state: StateFlow<RunState> = _state.asStateFlow()
    override val console: StateFlow<List<String>> = _console.asStateFlow()
    override fun start(code: String) {
        _console.update { (it + "MicroPython runtime unavailable: $reason").takeLast(CONSOLE_CAP) }
        _state.value = RunState.ERROR
    }
    override fun stop() {}
    override fun clearConsole() { _console.value = emptyList() }
}
