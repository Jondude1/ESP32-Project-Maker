package com.jondude.esp32projectmaker.runtime.devices

/**
 * SYNTHETIC ArduCAM-style OV2640 SPI camera. There is no sensor and no JPEG: the model exists so the module is
 * wired, powered and probe-able, and so a "capture" produces a frame whose size and brightness follow the bench's
 * light level.
 *
 * SPI protocol (ArduCAM): first byte = register | 0x80 for a write (value follows), plain register for a read.
 * Registers: 0x00 test (read/write), 0x04 FIFO control (write 0x01 = clear, 0x02 = start capture),
 * 0x40 version (0x73), 0x41 status (bit 0x08 = capture done), 0x42/0x43/0x44 FIFO length low/mid/high,
 * 0x3C FIFO burst read. Captured length = 2000 + lightPct × 400 bytes; FIFO bytes are a flat grey whose level is
 * lightPct × 255 / 100 (brightness scales with light).
 * I2C (SCCB at 0x30): reading register 0x0A / 0x0B returns the OV2640 product id 0x26 / 0x42.
 */
class CameraDevice(private val lightPct: () -> Int) {
    private var test = 0
    private var fifoLen = 0
    private var captured = false
    private var level = 0
    private var readPos = 0
    private var pendingRead = -1
    private var sccbReg = 0

    private fun reg(r: Int): Int = when (r) {
        0x00 -> test
        0x40 -> 0x73
        0x41 -> if (captured) 0x08 else 0
        0x42 -> fifoLen and 0xFF
        0x43 -> (fifoLen shr 8) and 0xFF
        0x44 -> (fifoLen shr 16) and 0x7F
        0x3C -> if (readPos < fifoLen) { readPos++; level } else 0
        else -> 0
    }

    private fun writeReg(r: Int, v: Int) {
        when (r) {
            0x00 -> test = v and 0xFF
            0x04 -> when {
                v and 0x01 != 0 -> { captured = false; fifoLen = 0; readPos = 0 }
                v and 0x02 != 0 -> {
                    val l = lightPct().coerceIn(0, 100)
                    fifoLen = 2000 + l * 400; level = l * 255 / 100; readPos = 0; captured = true
                }
            }
        }
    }

    fun spiWrite(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val a = bytes[0].toInt() and 0xFF
        if (a and 0x80 != 0) { if (bytes.size > 1) writeReg(a and 0x7F, bytes[1].toInt() and 0xFF) }
        else pendingRead = a
    }

    fun spiRead(n: Int): ByteArray = ByteArray(n) { (if (pendingRead >= 0) reg(pendingRead) else 0xFF).toByte() }

    fun spiTransfer(out: ByteArray): ByteArray {
        val res = ByteArray(out.size)
        if (out.isEmpty()) return res
        val a = out[0].toInt() and 0xFF
        if (a and 0x80 != 0) { if (out.size > 1) writeReg(a and 0x7F, out[1].toInt() and 0xFF) }
        else for (k in 1 until out.size) res[k] = reg(a).toByte()
        return res
    }

    fun i2cWrite(bytes: ByteArray) { if (bytes.isNotEmpty()) sccbReg = bytes[0].toInt() and 0xFF }
    fun i2cRead(n: Int): ByteArray = ByteArray(n) { k ->
        when (sccbReg + k) { 0x0A -> 0x26; 0x0B -> 0x42; else -> 0 }.toByte()
    }

    fun fifoLength(): Int = fifoLen
}
