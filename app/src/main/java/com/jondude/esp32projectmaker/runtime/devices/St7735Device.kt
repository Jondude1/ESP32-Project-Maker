package com.jondude.esp32projectmaker.runtime.devices

/**
 * ST7735 TFT controller model (160×128, RGB565) as seen over SPI.
 *
 * The bus routes each SPI write here with the level of the display's DC pin: DC low = command byte,
 * DC high = data bytes. Implemented subset (what normal drivers use): SWRESET (0x01), SLPOUT (0x11),
 * DISPON (0x29) and other init commands are accepted and ignored; CASET (0x2A), RASET (0x2B) set the
 * address window; RAMWR (0x2C) writes big-endian RGB565 pixels sequentially into the window, wrapping
 * to the next row at the window's right edge and back to the window's top after its last row;
 * MADCTL (0x36) is accepted and stored but only rotation 0 is modelled (the panel is always 160 wide ×
 * 128 tall, no mirroring/rotation/BGR swap). Pixel reads (RAMRD) are not supported.
 */
class St7735Device {
    companion object {
        const val WIDTH = 160
        const val HEIGHT = 128
        const val SWRESET = 0x01
        const val CASET = 0x2A
        const val RASET = 0x2B
        const val RAMWR = 0x2C
        const val MADCTL = 0x36
    }

    private val fb = IntArray(WIDTH * HEIGHT) { 0xFF000000.toInt() }
    private var cmd = -1
    private var xs = 0; private var xe = WIDTH - 1
    private var ys = 0; private var ye = HEIGHT - 1
    private var cx = 0; private var cy = 0
    private var pendingHigh = -1
    private val args = ArrayList<Int>()
    var madctl = 0
        private set

    /** ARGB pixels, row-major, [WIDTH]×[HEIGHT]. */
    fun pixels(): IntArray = fb.copyOf()

    fun write(isData: Boolean, bytes: ByteArray) {
        for (raw in bytes) {
            val b = raw.toInt() and 0xFF
            if (!isData) { startCommand(b); continue }
            when (cmd) {
                CASET -> { args.add(b); if (args.size == 4) { xs = ((args[0] shl 8) or args[1]).coerceIn(0, WIDTH - 1); xe = ((args[2] shl 8) or args[3]).coerceIn(xs, WIDTH - 1); args.clear() } }
                RASET -> { args.add(b); if (args.size == 4) { ys = ((args[0] shl 8) or args[1]).coerceIn(0, HEIGHT - 1); ye = ((args[2] shl 8) or args[3]).coerceIn(ys, HEIGHT - 1); args.clear() } }
                MADCTL -> madctl = b
                RAMWR -> pixelByte(b)
                else -> Unit
            }
        }
    }

    private fun startCommand(c: Int) {
        cmd = c
        args.clear()
        if (c == RAMWR) { cx = xs; cy = ys; pendingHigh = -1 }
    }

    private fun pixelByte(b: Int) {
        if (pendingHigh < 0) { pendingHigh = b; return }
        val v = (pendingHigh shl 8) or b
        pendingHigh = -1
        val r = ((v shr 11) and 0x1F) * 255 / 31
        val g = ((v shr 5) and 0x3F) * 255 / 63
        val bl = (v and 0x1F) * 255 / 31
        fb[cy * WIDTH + cx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        if (++cx > xe) { cx = xs; if (++cy > ye) cy = ys }
    }
}
