package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.FletcherProject
import com.jondude.esp32projectmaker.data.MosaicoProject
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.firstBootProjects
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.domain.Severity
import com.jondude.esp32projectmaker.domain.Validator
import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.GpioMode
import com.jondude.esp32projectmaker.runtime.NoDeviceException
import com.jondude.esp32projectmaker.ui.BenchGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MosaicoTest {
    private val project = MosaicoProject.create()

    @Test fun `mosaico validates with no errors and no warnings`() {
        val bad = Validator.validate(project).filter { it.severity == Severity.ERROR || it.severity == Severity.WARNING }
        assertTrue(bad.joinToString("\n") { "${it.severity} ${it.rule}: ${it.message}" }, bad.isEmpty())
    }

    @Test fun `mosaico references only real pins and parts`() {
        val resolved = resolvePins(project, boardById(project.boardId))
        for (w in project.wires) {
            assertTrue("unknown pin ${w.from}", resolved.containsKey(w.from))
            assertTrue("unknown pin ${w.to}", resolved.containsKey(w.to))
        }
        for (p in project.parts) assertNotNull(p.partId, partById(p.partId))
    }

    @Test fun `mosaico parts and board do not overlap`() {
        val board = boardById(project.boardId)
        val (bw, bh) = BenchGeometry.boardSize(board)
        data class R(val name: String, val x: Float, val y: Float, val w: Float, val h: Float)
        val rects = project.parts.map {
            val (w, h) = BenchGeometry.partSize(partById(it.partId)!!)
            R(it.instanceId, it.x, it.y, w, h)
        } + R("board", project.boardX, project.boardY, bw, bh)
        for (i in rects.indices) for (j in i + 1 until rects.size) {
            val a = rects[i]; val b = rects[j]
            val overlap = a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h
            assertTrue("${a.name} overlaps ${b.name}", !overlap)
        }
    }

    @Test fun `mosaico is the first-boot project and the old demo stays loadable`() {
        val m = MosaicoProject.create()
        assertTrue(m.id.isNotBlank() && m.name.isNotBlank())
        assertEquals("esp32s3-devkitc-1", m.boardId)
        assertTrue(m.microPythonCode.contains("import neopixel") && m.microPythonCode.contains("st7735"))
        val first = firstBootProjects()
        assertEquals(listOf(MosaicoProject.ID, DemoProject.create().id, FletcherProject.ID), first.map { it.id })
    }

    @Test fun `neopixel write on GPIO48 reaches the strip colours`() {
        val bus = HardwareBus(project)
        assertTrue(bus.neoPixelColors.value.isEmpty())
        bus.neoPixelWrite(48, byteArrayOf(0xFF.toByte(), 0, 0, 0, 0x80.toByte(), 0x40))
        assertEquals(listOf(0xFF0000, 0x008040), bus.neoPixelColors.value["strip"])
        try { bus.neoPixelWrite(5, byteArrayOf(1, 2, 3)); fail("GPIO5 has no strip") } catch (e: NoDeviceException) { }
    }

    /** What the st7735 shim does: toggle CS/DC on the real GPIOs, then spi.write(). */
    private fun HardwareBus.tftCmd(c: Int, data: ByteArray? = null) {
        writeGpio(10, false); writeGpio(9, false); spiWrite(byteArrayOf(c.toByte()))
        if (data != null) { writeGpio(9, true); spiWrite(data) }
        writeGpio(10, true)
    }

    @Test fun `st7735 sequence from CS and DC pins sets framebuffer pixels`() {
        val bus = HardwareBus(project)
        for (g in listOf(9, 10)) bus.setGpioMode(g, GpioMode.OUT)
        bus.tftCmd(0x2A, byteArrayOf(0, 2, 0, 3))   // columns 2..3
        bus.tftCmd(0x2B, byteArrayOf(0, 5, 0, 6))   // rows 5..6
        // RAMWR: 5 pixels into a 2x2 window -> 5th wraps to the window's top-left. big-endian RGB565.
        bus.writeGpio(10, false); bus.writeGpio(9, false); bus.spiWrite(byteArrayOf(0x2C)); bus.writeGpio(9, true)
        val red = byteArrayOf(0xF8.toByte(), 0x00); val green = byteArrayOf(0x07, 0xE0.toByte())
        val blue = byteArrayOf(0x00, 0x1F); val white = byteArrayOf(0xFF.toByte(), 0xFF.toByte())
        bus.spiWrite(red + green + blue + white)      // one write: pixel pairs
        bus.spiWrite(green)                            // wraps to (2,5)
        bus.writeGpio(10, true)
        val px = bus.tftPixels("screen")!!
        fun at(x: Int, y: Int) = px[y * 160 + x]
        assertEquals(0xFF00FF00.toInt(), at(2, 5))  // overwritten by 5th pixel
        assertEquals(0xFF00FF00.toInt(), at(3, 5))
        assertEquals(0xFF0000FF.toInt(), at(2, 6))
        assertEquals(0xFFFFFFFF.toInt(), at(3, 6))
        assertEquals(0xFF000000.toInt(), at(0, 0))
        assertEquals(bus.tftFrames.value["screen"]!!.toList(), px.toList())
        // Data written while CS is high goes nowhere.
        bus.spiWrite(byteArrayOf(1, 2, 3, 4))
        assertEquals(px.toList(), bus.tftPixels("screen")!!.toList())
    }

    @Test fun `simulated touch is consumed once and ignored without a touch display`() {
        val bus = HardwareBus(project)
        assertEquals(0, bus.touchRead().size)
        bus.touch(300, -4)
        assertEquals(listOf(159, 0), bus.touchRead().toList())
        assertEquals(0, bus.touchRead().size)
        val none = HardwareBus(DemoProject.create())
        none.touch(10, 10)
        assertEquals(0, none.touchRead().size)
    }

    @Test fun `camera is probe-able over SCCB and capture size follows the light level`() {
        val bus = HardwareBus(project)
        assertTrue(bus.i2cScan().contains(0x30))
        bus.i2cWrite(0x30, byteArrayOf(0x0A))
        assertEquals(listOf(0x26, 0x42), bus.i2cRead(0x30, 2).map { it.toInt() and 0xFF })
        fun capture(light: Int): Int {
            bus.updateEnvironment { it.copy(lightPct = light) }
            bus.setGpioMode(17, GpioMode.OUT); bus.writeGpio(17, false)
            bus.spiWrite(byteArrayOf(0x84.toByte(), 0x01)); bus.spiWrite(byteArrayOf(0x84.toByte(), 0x02))
            val lo = bus.spiWriteRead(byteArrayOf(0x42, 0))[1].toInt() and 0xFF
            val mid = bus.spiWriteRead(byteArrayOf(0x43, 0))[1].toInt() and 0xFF
            bus.writeGpio(17, true)
            return lo or (mid shl 8)
        }
        assertTrue(capture(80) > capture(10))
        assertEquals(2000 + 10 * 400, bus.cameraFifoLength("cam"))
    }
}
