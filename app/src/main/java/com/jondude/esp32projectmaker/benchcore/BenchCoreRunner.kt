package com.jondude.esp32projectmaker.benchcore

import com.jondude.esp32projectmaker.runtime.BenchBridge
import com.jondude.esp32projectmaker.runtime.CONSOLE_CAP
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.RunState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/**
 * Runner for Arduino C++ sketches via BenchCore on Athena. Mirrors [com.jondude.esp32projectmaker.runtime.MicroPythonRunner]'s
 * shape (`state` / `console` StateFlows, `start`, `stop`, `clearConsole`) plus `sendSerial`.
 */
class BenchCoreRunner(
    private val transportFactory: () -> BenchTransport = { OkHttpBenchTransport() },
    private val _console: MutableStateFlow<List<String>> = MutableStateFlow(emptyList())
) {
    val engineLabel: String = "Arduino C++ compiled & executed on BenchCore (home stack)"

    private val _state = MutableStateFlow(RunState.IDLE)
    val state: StateFlow<RunState> = _state.asStateFlow()

    val console: StateFlow<List<String>> = _console.asStateFlow()

    private val runLock = Any()
    private val sessionSeq = AtomicLong(0)
    @Volatile private var activeClient: BenchCoreClient? = null
    @Volatile private var activeBus: HardwareBus? = null

    private fun append(line: String) {
        _console.update { (it + line).takeLast(CONSOLE_CAP) }
    }

    /**
     * Compiles and runs [sketch] with [libraries] against the bus currently attached via [BenchBridge.bus].
     * Never blocks the caller.
     */
    fun start(address: String, sketch: String, libraries: List<String>) {
        val bus = BenchBridge.bus
        if (bus == null) {
            append("No bench attached - cannot run.")
            _state.value = RunState.ERROR
            return
        }
        val sessionId: Long
        val client: BenchCoreClient
        synchronized(runLock) {
            // Detach any prior session cleanly so late socket callbacks cannot touch this run.
            activeClient?.detachAndClose()
            sessionId = sessionSeq.incrementAndGet()
            bus.stopRequested = false
            bus.consoleSink.value = ::append
            activeBus = bus
            _state.value = RunState.RUNNING
            client = BenchCoreClient(
                transport = transportFactory(),
                onConsole = { line ->
                    if (sessionSeq.get() == sessionId) append(line)
                },
                onState = { newState ->
                    if (sessionSeq.get() == sessionId) {
                        if (newState != RunState.RUNNING) {
                            bus.stopRequested = false
                        }
                        _state.value = newState
                    }
                }
            )
            activeClient = client
        }
        client.start(address, sketch, libraries)
    }

    fun sendSerial(text: String): Boolean = activeClient?.sendSerial(text) ?: false

    fun stop() {
        val client: BenchCoreClient?
        synchronized(runLock) {
            client = activeClient
            if (_state.value != RunState.RUNNING && client == null) return
            activeBus?.stopRequested = true
            // Immediately release the run lock / UI state and ask BenchCore to kill the process group.
            sessionSeq.incrementAndGet()
            activeClient = null
            _state.value = RunState.FINISHED
        }
        client?.detachAndClose()
        append("Stopped.")
    }

    fun clearConsole() {
        _console.value = emptyList()
    }
}
