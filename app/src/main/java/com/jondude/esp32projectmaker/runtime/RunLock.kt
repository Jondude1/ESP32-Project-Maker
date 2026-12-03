package com.jondude.esp32projectmaker.runtime

enum class RunEngine { MICROPYTHON, ARDUINO }

/**
 * Run-state editing rule (adopted from Wokwi): while the code is RUNNING the bench is locked — no adding, removing
 * or moving parts, no board moves or board changes, no wire edits. Part controls, the World panel and the console
 * stay live. Stop the code to edit.
 */
object RunLock {
    const val MESSAGE = "Running — bench locked. Stop the code to edit."

    fun canEdit(state: RunState): Boolean = state != RunState.RUNNING

    /** Combines MicroPython and Arduino runner states into one state for [canEdit] and UI status. */
    fun combinedState(mpState: RunState, arduinoState: RunState, activeEngine: RunEngine): RunState = when {
        mpState == RunState.RUNNING || arduinoState == RunState.RUNNING -> RunState.RUNNING
        activeEngine == RunEngine.ARDUINO -> arduinoState
        else -> mpState
    }
}
