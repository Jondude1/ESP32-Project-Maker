package com.jondude.esp32projectmaker.runtime.devices

import com.jondude.esp32projectmaker.runtime.EnvironmentState

/**
 * VL53L5CX 8×8 ToF (0x29) — DOCUMENTED SIMPLIFICATION, not the real ST firmware-upload protocol. Register-lite:
 * 0x00 = id byte 0xF0 (read-only), 0x01 = status, always 0x01 (data ready), 0x10..0x8F = 64 zones × uint16
 * little-endian millimetres, row-major 8×8. Zones derive from the shared World distance: the four centre zones read
 * the distance, zones further out read up to +35 % more, with a small deterministic per-zone ripple (no randomness).
 * Zones are clamped to 4000 mm. Writes only move the register pointer. The pointer auto-increments on reads.
 */
class Vl53l5cxDevice(private val env: () -> EnvironmentState) {
    private var pointer = 0

    @Synchronized fun write(bytes: ByteArray) {
        if (bytes.isNotEmpty()) pointer = bytes[0].toInt() and 0xFF
    }

    @Synchronized fun read(n: Int): ByteArray {
        val zones = zonesMm()
        val out = ByteArray(n)
        for (j in 0 until n) {
            val reg = (pointer + j) and 0xFF
            out[j] = when {
                reg == REG_ID -> 0xF0
                reg == REG_STATUS -> 0x01
                reg in ZONE_BASE until ZONE_BASE + 128 -> {
                    val v = zones[(reg - ZONE_BASE) / 2]
                    if ((reg - ZONE_BASE) % 2 == 0) v and 0xFF else (v shr 8) and 0xFF
                }
                else -> 0
            }.toByte()
        }
        pointer = (pointer + n) and 0xFF
        return out
    }

    /** The 64 zone distances in mm for the current environment. */
    fun zonesMm(): IntArray {
        val base = env().distanceCm * 10.0
        return IntArray(64) { i ->
            val r = i / 8; val c = i % 8
            val ring = maxOf(Math.abs(r - 3.5), Math.abs(c - 3.5)) - 0.5 // 0 at the centre four, 3 at the corners
            val ripple = (((i * 37) % 11) - 5) / 5.0 * 0.01 * ring / 3.0
            val mm = base * (1.0 + 0.35 * ring / 3.0 + ripple)
            Math.round(mm).toInt().coerceIn(0, MAX_MM)
        }
    }

    companion object {
        const val REG_ID = 0x00
        const val REG_STATUS = 0x01
        const val ZONE_BASE = 0x10
        const val MAX_MM = 4000
    }
}
