package com.jondude.esp32projectmaker.runtime.devices

/**
 * SSD1306 128×64 OLED model, driven by the I2C byte stream the real MicroPython
 * `ssd1306.py` driver emits.
 *
 * Control byte: 0x00 → rest of the transaction is commands; 0x80 → one command byte
 * then another control byte; 0x40 → rest is GDDRAM data; 0xC0 → one data byte then another
 * control byte. Commands with arguments (0x20, 0x21, 0x22, 0x81, 0xA8, 0xD3, 0xD5, 0xD9,
 * 0xDA, 0xDB, 0x8D, 0xA3) keep their state across transactions, because the driver sends the
 * argument as its own 0x80 transaction. Charge pump, clocking, contrast etc. are accepted and
 * ignored. Addressing modes: horizontal, vertical and page. The 1024-byte GDDRAM is held as the
 * chip holds it (page*128 + column, bit = y mod 8); the display's segment-remap / COM-scan flips
 * (0xA0/0xA1, 0xC0/0xC8) are not applied — GDDRAM is shown as-is, which is the orientation the
 * driver's own init (0xA1 + 0xC8) produces on a real panel. Display-off keeps the buffer.
 */
class Ssd1306Device {
    private val gddram = ByteArray(WIDTH * PAGES)
    private var mode = 0 // 0 horizontal, 1 vertical, 2 page
    private var colStart = 0
    private var colEnd = WIDTH - 1
    private var pageStart = 0
    private var pageEnd = PAGES - 1
    private var col = 0
    private var page = 0
    private var pendingCmd = -1
    private var pendingArgs = IntArray(2)
    private var argsHave = 0
    private var argsNeed = 0

    @Volatile var displayOn: Boolean = false
        private set

    @Synchronized fun write(bytes: ByteArray) {
        var i = 0
        while (i < bytes.size) {
            val ctrl = bytes[i++].toInt() and 0xFF
            val data = ctrl and 0x40 != 0
            val single = ctrl and 0x80 != 0
            if (single) {
                if (i < bytes.size) { feed(bytes[i++].toInt() and 0xFF, data) }
            } else {
                while (i < bytes.size) feed(bytes[i++].toInt() and 0xFF, data)
            }
        }
    }

    private fun feed(b: Int, data: Boolean) {
        if (data) writeData(b) else command(b)
    }

    private fun command(b: Int) {
        if (pendingCmd >= 0) {
            pendingArgs[argsHave++] = b
            if (argsHave == argsNeed) { finishCmd(pendingCmd); pendingCmd = -1 }
            return
        }
        when (b) {
            0xAE -> displayOn = false
            0xAF -> displayOn = true
            in 0xB0..0xB7 -> page = b - 0xB0
            in 0x00..0x0F -> col = (col and 0xF0) or b
            in 0x10..0x1F -> col = (col and 0x0F) or ((b - 0x10) shl 4)
            0x20, 0x21, 0x22, 0x81, 0xA8, 0xD3, 0xD5, 0xD9, 0xDA, 0xDB, 0x8D -> begin(b, if (b == 0x21 || b == 0x22) 2 else 1)
            0xA3 -> begin(b, 2)
            else -> Unit // 0x40 start line, A0/A1, A4–A7, C0/C8, E3 NOP … accepted and ignored
        }
    }

    private fun begin(cmd: Int, need: Int) { pendingCmd = cmd; argsNeed = need; argsHave = 0 }

    private fun finishCmd(cmd: Int) {
        when (cmd) {
            0x20 -> mode = pendingArgs[0] and 3
            0x21 -> { colStart = pendingArgs[0] and 0x7F; colEnd = pendingArgs[1] and 0x7F; col = colStart }
            0x22 -> { pageStart = pendingArgs[0] and 7; pageEnd = pendingArgs[1] and 7; page = pageStart }
            else -> Unit
        }
    }

    private fun writeData(b: Int) {
        gddram[page * WIDTH + col] = b.toByte()
        when (mode) {
            2 -> col = (col + 1) % WIDTH // page mode: wraps within the page
            1 -> { // vertical: page first
                if (page == pageEnd) { page = pageStart; col = if (col == colEnd) colStart else col + 1 } else page++
            }
            else -> { // horizontal: column first
                if (col == colEnd) { col = colStart; page = if (page == pageEnd) pageStart else page + 1 } else col++
            }
        }
    }

    /** 128×64 row-major, true = lit. Honest to display-off: the buffer is returned either way. */
    @Synchronized fun pixels(): BooleanArray {
        val out = BooleanArray(WIDTH * HEIGHT)
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH) {
            out[y * WIDTH + x] = (gddram[(y / 8) * WIDTH + x].toInt() shr (y % 8)) and 1 != 0
        }
        return out
    }

    companion object {
        const val WIDTH = 128
        const val HEIGHT = 64
        const val PAGES = 8
    }
}
