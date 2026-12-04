package com.jondude.esp32projectmaker.runtime.devices

import com.jondude.esp32projectmaker.runtime.EnvironmentState

/**
 * APDS-9960 (0x39), register-lite: 0x92 ID = 0xAB, 0x9C proximity (near 240, far 30, presence 180, else 25),
 * 0xAE gesture status (0x01 while a gesture is set, else 0x00), 0xAF gesture code (none 0, up 1, down 2, left 3,
 * right 4, near 5, far 6) from the World gesture. Writes only move the register pointer — the configuration
 * registers (ENABLE, PPULSE, gains…) are NOT modelled and are accepted and ignored.
 */
class Apds9960Device(private val env: () -> EnvironmentState) {
    private var pointer = 0

    @Synchronized fun write(bytes: ByteArray) {
        if (bytes.isNotEmpty()) pointer = bytes[0].toInt() and 0xFF
    }

    @Synchronized fun read(n: Int): ByteArray {
        val e = env()
        val out = ByteArray(n)
        for (j in 0 until n) {
            out[j] = when ((pointer + j) and 0xFF) {
                REG_ID -> 0xAB
                REG_PROX -> proximity(e)
                REG_GSTATUS -> if (e.gesture != "none") 0x01 else 0x00
                REG_GESTURE -> gestureCode(e.gesture)
                else -> 0
            }.toByte()
        }
        pointer = (pointer + n) and 0xFF
        return out
    }

    private fun proximity(e: EnvironmentState) = when {
        e.gesture == "near" -> 240
        e.gesture == "far" -> 30
        e.presence -> 180
        else -> 25
    }

    companion object {
        const val REG_ID = 0x92
        const val REG_PROX = 0x9C
        const val REG_GSTATUS = 0xAE
        const val REG_GESTURE = 0xAF
        val GESTURES = listOf("none", "up", "down", "left", "right", "near", "far")
        fun gestureCode(g: String) = GESTURES.indexOf(g).coerceAtLeast(0)
    }
}
