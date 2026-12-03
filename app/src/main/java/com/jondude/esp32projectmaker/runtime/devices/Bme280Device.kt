package com.jondude.esp32projectmaker.runtime.devices

import com.jondude.esp32projectmaker.runtime.EnvironmentState

/**
 * BME280 register model (0x76). Chip id 0xD0 → 0x60; reset reg 0xE0 accepted; ctrl_hum (0xF2),
 * ctrl_meas (0xF4), config (0xF5) writable/readable; calibration in 0x88–0x9F, 0xA1, 0xE1–0xE7 is a
 * fixed set (Bosch datasheet example values); data regs 0xF7–0xFE are generated from the live
 * [EnvironmentState] by *inverting Bosch's own integer compensation formulas* (bisection on the raw
 * ADC value) so that the real driver's compensation lands on the environment numbers.
 * Pressure is a fixed 1013.25 hPa (the world has no pressure slider). Accuracy: temperature within
 * ~0.01 °C, humidity within ~1 %RH, pressure within ~1 hPa. Measurement mode/oversampling are
 * ignored — data is always fresh. Burst writes use datasheet (register,value) pairs.
 */
class Bme280Device(private val env: () -> EnvironmentState) {
    private val regs = IntArray(256)
    private var pointer = 0

    init {
        regs[0xD0] = 0x60
        regs[0xF2] = 0x00; regs[0xF4] = 0x00; regs[0xF5] = 0x00
        fun w16(a: Int, v: Int) { regs[a] = v and 0xFF; regs[a + 1] = (v shr 8) and 0xFF }
        w16(0x88, T1); w16(0x8A, T2); w16(0x8C, T3)
        w16(0x8E, P1); w16(0x90, P2); w16(0x92, P3); w16(0x94, P4); w16(0x96, P5)
        w16(0x98, P6); w16(0x9A, P7); w16(0x9C, P8); w16(0x9E, P9)
        regs[0xA1] = H1
        w16(0xE1, H2); regs[0xE3] = H3
        regs[0xE4] = (H4 shr 4) and 0xFF
        regs[0xE5] = (H4 and 0x0F) or ((H5 and 0x0F) shl 4)
        regs[0xE6] = (H5 shr 4) and 0xFF
        regs[0xE7] = H6 and 0xFF
    }

    @Synchronized fun write(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        pointer = bytes[0].toInt() and 0xFF
        // (register, value) pairs
        var k = 0
        while (k + 1 < bytes.size) {
            val reg = bytes[k].toInt() and 0xFF
            val v = bytes[k + 1].toInt() and 0xFF
            when (reg) {
                0xE0 -> if (v == 0xB6) { regs[0xF2] = 0; regs[0xF4] = 0; regs[0xF5] = 0 }
                0xF2, 0xF4, 0xF5 -> regs[reg] = v
                else -> Unit // read-only
            }
            k += 2
        }
    }

    @Synchronized fun read(n: Int): ByteArray {
        refreshData()
        val out = ByteArray(n)
        for (j in 0 until n) out[j] = regs[(pointer + j) and 0xFF].toByte()
        pointer = (pointer + n) and 0xFF
        return out
    }

    private fun refreshData() {
        val e = env()
        val rawT = invert(MAX20, e.temperatureC) { compT(it) / 100.0 }
        val tFine = tFine(rawT)
        val rawP = invert(MAX20, 101325.0) { compP(it, tFine) / 256.0 }
        val rawH = invert(0xFFFF, e.humidityPct) { compH(it, tFine) / 1024.0 }
        regs[0xF7] = (rawP shr 12) and 0xFF; regs[0xF8] = (rawP shr 4) and 0xFF; regs[0xF9] = (rawP and 0xF) shl 4
        regs[0xFA] = (rawT shr 12) and 0xFF; regs[0xFB] = (rawT shr 4) and 0xFF; regs[0xFC] = (rawT and 0xF) shl 4
        regs[0xFD] = (rawH shr 8) and 0xFF; regs[0xFE] = rawH and 0xFF
    }

    /** Bisection assuming `f` is monotonic in the raw value (temperature/humidity increase, pressure decreases). */
    private fun invert(max: Int, target: Double, f: (Int) -> Double): Int {
        var lo = 0; var hi = max
        val increasing = f(hi) >= f(lo)
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            val above = f(mid) >= target
            if (above == increasing) hi = mid else lo = mid
        }
        return if (kotlin.math.abs(f(lo) - target) <= kotlin.math.abs(f(hi) - target)) lo else hi
    }

    companion object {
        private const val MAX20 = 0xFFFFF
        const val T1 = 27504; const val T2 = 26435; const val T3 = -1000
        const val P1 = 36477; const val P2 = -10685; const val P3 = 3024; const val P4 = 2855; const val P5 = 140
        const val P6 = -7; const val P7 = 15500; const val P8 = -14600; const val P9 = 6000
        const val H1 = 75; const val H2 = 362; const val H3 = 0; const val H4 = 316; const val H5 = 50; const val H6 = 30

        // Bosch datasheet (section 4.2.3) integer compensation, exposed for tests.
        fun tFine(adcT: Int): Int {
            val v1 = (((adcT shr 3) - (T1 shl 1)) * T2) shr 11
            val v2 = (((((adcT shr 4) - T1) * ((adcT shr 4) - T1)) shr 12) * T3) shr 14
            return v1 + v2
        }
        /** Temperature in 0.01 °C. */
        fun compT(adcT: Int): Int = (tFine(adcT) * 5 + 128) shr 8

        /** Pressure in Q24.8 Pa. */
        fun compP(adcP: Int, tFine: Int): Long {
            var v1 = tFine.toLong() - 128000
            var v2 = v1 * v1 * P6
            v2 += (v1 * P5) shl 17
            v2 += P4.toLong() shl 35
            v1 = ((v1 * v1 * P3) shr 8) + ((v1 * P2) shl 12)
            v1 = (((1L shl 47) + v1) * P1) shr 33
            if (v1 == 0L) return 0
            var p = 1048576L - adcP
            p = (((p shl 31) - v2) * 3125) / v1
            v1 = (P9 * (p shr 13) * (p shr 13)) shr 25
            v2 = (P8 * p) shr 19
            return ((p + v1 + v2) shr 8) + (P7.toLong() shl 4)
        }

        /** Humidity in Q22.10 %RH. */
        fun compH(adcH: Int, tFine: Int): Long {
            var v = tFine - 76800
            v = (((((adcH shl 14) - (H4 shl 20) - (H5 * v)) + 16384) shr 15) *
                (((((((v * H6) shr 10) * (((v * H3) shr 11) + 32768)) shr 10) + 2097152) * H2 + 8192) shr 14))
            v -= (((((v shr 15) * (v shr 15)) shr 7) * H1) shr 4)
            v = if (v < 0) 0 else v
            v = if (v > 419430400) 419430400 else v
            return (v shr 12).toLong()
        }
    }
}
