package com.jondude.esp32projectmaker.runtime.devices

/**
 * PCA9685 16-channel 12-bit PWM driver (0x40), register-faithful subset: MODE1 (0x00, reset value 0x11 =
 * SLEEP + ALLCALL), MODE2 (0x01), the 16 × 4 LEDn_ON/OFF registers from 0x06, ALL_LED_* (0xFA–0xFD) which fan
 * out to every channel, and PRESCALE (0xFE, reset value 0x1E ≈ 197 Hz on the 25 MHz internal oscillator).
 * SUBADR/ALLCALL addresses are ignored. Like the real chip, a write transaction is `[register, data…]` and the
 * register pointer only advances after each byte when MODE1's auto-increment bit (0x20) is set — without it every
 * data byte lands in the same register (last wins), and a multi-byte read keeps returning the same register.
 * The simulation does not require SLEEP to be set before a PRESCALE write (the real chip ignores it otherwise).
 */
class Pca9685Device {
    private val regs = IntArray(256)
    private var pointer = 0

    init {
        regs[MODE1] = 0x11
        regs[PRESCALE] = 0x1E
    }

    private val autoInc get() = regs[MODE1] and 0x20 != 0

    @Synchronized fun write(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        pointer = bytes[0].toInt() and 0xFF
        for (k in 1 until bytes.size) {
            store(pointer, bytes[k].toInt() and 0xFF)
            if (autoInc) pointer = (pointer + 1) and 0xFF
        }
    }

    private fun store(reg: Int, v: Int) {
        when (reg) {
            MODE1 -> regs[reg] = v and 0x7F // RESTART (bit 7) self-clears
            in ALL_LED_ON_L..ALL_LED_OFF_H -> {
                regs[reg] = v
                for (ch in 0 until 16) regs[LED0 + ch * 4 + (reg - ALL_LED_ON_L)] = v
            }
            else -> regs[reg] = v
        }
    }

    @Synchronized fun read(n: Int): ByteArray {
        val out = ByteArray(n)
        for (j in 0 until n) {
            out[j] = regs[pointer].toByte()
            if (autoInc) pointer = (pointer + 1) and 0xFF
        }
        return out
    }

    fun prescale(): Int = regs[PRESCALE]

    /** PWM period from PRESCALE: `(prescale + 1) * 4096 / 25 MHz`, in µs. */
    @Synchronized fun periodUs(): Double = (regs[PRESCALE] + 1) * 4096 / 25.0

    data class Channel(val on: Int, val off: Int, val fullOn: Boolean, val fullOff: Boolean)

    @Synchronized fun channel(ch: Int): Channel {
        require(ch in 0..15) { "PCA9685 channel $ch out of range 0..15" }
        val b = LED0 + ch * 4
        return Channel(
            on = regs[b] or ((regs[b + 1] and 0x0F) shl 8),
            off = regs[b + 2] or ((regs[b + 3] and 0x0F) shl 8),
            fullOn = regs[b + 1] and 0x10 != 0,
            fullOff = regs[b + 3] and 0x10 != 0
        )
    }

    /**
     * High time of channel [ch]'s pulse in µs, or null when the channel emits no pulse (full-OFF, or ON == OFF == 0
     * as after reset). Full-OFF wins over full-ON (datasheet), as the real chip does.
     */
    @Synchronized fun pulseUs(ch: Int): Double? {
        val c = channel(ch)
        val period = periodUs()
        return when {
            c.fullOff -> null
            c.fullOn -> period
            c.on == 0 && c.off == 0 -> null
            else -> ((c.off - c.on) and 0xFFF) * period / 4096.0
        }
    }

    companion object {
        const val MODE1 = 0x00
        const val MODE2 = 0x01
        const val LED0 = 0x06
        const val ALL_LED_ON_L = 0xFA
        const val ALL_LED_OFF_H = 0xFD
        const val PRESCALE = 0xFE
    }
}
