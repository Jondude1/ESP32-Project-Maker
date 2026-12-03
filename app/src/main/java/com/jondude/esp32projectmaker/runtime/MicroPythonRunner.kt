package com.jondude.esp32projectmaker.runtime

import kotlinx.coroutines.flow.StateFlow

enum class RunState { IDLE, RUNNING, FINISHED, ERROR }

/**
 * What the UI talks to. The UI never knows which engine is underneath; [engineLabel] is the plain-words,
 * honest description of what actually runs the code.
 */
interface MicroPythonRunner {
    val engineLabel: String
    val state: StateFlow<RunState>
    /** Last ~500 console lines. */
    val console: StateFlow<List<String>>

    /** Runs [code] against the bus currently attached via [BenchBridge.bus]. Never blocks the caller. */
    fun start(code: String)

    /** Cooperative Stop: interrupts the interpreter (even a busy loop) and wakes sleeps. */
    fun stop()
    fun clearConsole()
}

internal const val CONSOLE_CAP = 500
