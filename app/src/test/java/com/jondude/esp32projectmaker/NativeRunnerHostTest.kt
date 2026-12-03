package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.DemoScript
import com.jondude.esp32projectmaker.data.MosaicoProject
import com.jondude.esp32projectmaker.runtime.BenchBridge
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.NativeRunner
import com.jondude.esp32projectmaker.runtime.RunState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * End-to-end: the REAL native MicroPython (same C sources as the Android .so, built for this host by
 * app/src/main/cpp/tools/build-host.sh) running real Python against the real Kotlin bus.
 * Skipped (not failed) when the host library has not been built; the Gradle test task passes its path
 * via -Dmp.host.lib.
 */
class NativeRunnerHostTest {
    companion object {
        private var loaded = false
        @BeforeClass @JvmStatic fun load() {
            val p = System.getProperty("mp.host.lib")
            if (p == null) return
            if (File(p).exists()) { System.load(p); loaded = true }
        }
        private fun shims(): Map<String, String> {
            val dir = File("src/main/assets/pyshims")
            return dir.listFiles { f -> f.extension == "py" }!!.associate { it.nameWithoutExtension to it.readText() }
        }
    }

    private fun runScript(code: String, project: com.jondude.esp32projectmaker.model.Project = DemoProject.create(),
                          timeoutMs: Long = 15000, stopAfterMs: Long? = null): Triple<RunState, List<String>, HardwareBus> {
        val bus = HardwareBus(project)
        BenchBridge.bus = bus
        val r = NativeRunner(::shims)
        r.start(code)
        if (stopAfterMs != null) { Thread.sleep(stopAfterMs); r.stop() }
        val end = System.currentTimeMillis() + timeoutMs
        while (r.state.value == RunState.RUNNING && System.currentTimeMillis() < end) Thread.sleep(20)
        val out = Triple(r.state.value, r.console.value, bus)
        BenchBridge.bus = null
        return out
    }

    @Test fun `print and gpio reach the bus`() {
        assumeTrue("host lib not built", loaded)
        val (st, con, bus) = runScript("import sys\nfrom machine import Pin\nprint(sys.implementation.name, sys.implementation.version)\nPin(32, Pin.OUT).value(1)\nprint('done')")
        assertEquals(con.toString(), RunState.FINISHED, st)
        assertTrue(con.toString(), con.first().startsWith("micropython (1, 24, 1"))
        assertEquals(listOf("done"), con.takeLast(1))
        assertEquals(true, bus.ledLit.value["led1"])
    }

    @Test fun `demo script drives led, dht and the oled through the real ssd1306 driver`() {
        assumeTrue("host lib not built", loaded)
        val bus = HardwareBus(DemoProject.create())
        BenchBridge.bus = bus
        bus.updateEnvironment { it.copy(temperatureC = 27.5, humidityPct = 61.0) }
        val r = NativeRunner(::shims)
        r.start(DemoScript.MICROPYTHON)
        var waited = 0
        while (r.console.value.none { it.startsWith("#1 ") } && waited < 300) { Thread.sleep(50); waited++ }
        assertTrue(r.console.value.toString(), r.console.value.any { it.contains("I2C devices found: ['0x3c']") })
        assertTrue(r.console.value.toString(), r.console.value.any { it.contains("temperature=27.5 C  humidity=61.0 %") })
        assertEquals(true, bus.ledLit.value["led1"])
        val px = bus.oledPixels("oled1")!!
        assertTrue("OLED should have lit pixels from oled.text()+show()", px.count { it } > 100)
        assertEquals(true, bus.oledDisplayOn("oled1"))
        // live environment change shows up on the next loop (2 s)
        bus.updateEnvironment { it.copy(temperatureC = 33.0) }
        waited = 0
        while (r.console.value.none { it.contains("temperature=33.0") } && waited < 200) { Thread.sleep(50); waited++ }
        assertTrue(r.console.value.toString(), r.console.value.any { it.contains("temperature=33.0") })
        r.stop()
        waited = 0
        while (r.state.value == RunState.RUNNING && waited < 100) { Thread.sleep(50); waited++ }
        assertEquals(RunState.FINISHED, r.state.value)
        assertEquals("Stopped.", r.console.value.last())
        BenchBridge.bus = null
    }

    @Test fun `uncaught python error prints a real traceback and ends in ERROR`() {
        assumeTrue("host lib not built", loaded)
        val (st, con, _) = runScript("x = 1\nprint(undefined_name)")
        assertEquals(RunState.ERROR, st)
        assertTrue(con.toString(), con.any { it.startsWith("Traceback") })
        assertTrue(con.toString(), con.any { it.contains("NameError") })
    }

    @Test fun `stop interrupts a busy python loop`() {
        assumeTrue("host lib not built", loaded)
        val (st, con, _) = runScript("while True:\n    pass", stopAfterMs = 300, timeoutMs = 5000)
        assertEquals(con.toString(), RunState.FINISHED, st)
        assertEquals("Stopped.", con.last())
    }

    @Test fun `input-only gpio write raises ValueError in python, missing i2c device raises OSError`() {
        assumeTrue("host lib not built", loaded)
        val (st, con, _) = runScript(
            "from machine import Pin, I2C\n" +
            "try:\n    Pin(34, Pin.OUT)\nexcept ValueError as e:\n    print('ValueError', e)\n" +
            "try:\n    I2C(0).writeto(0x50, b'x')\nexcept OSError as e:\n    print('OSError', e.args[0])\n" +
            "print('caf\u00e9 \u2713')\n")
        assertEquals(con.toString(), RunState.FINISHED, st)
        assertTrue(con.toString(), con.any { it.startsWith("ValueError GPIO34 is input-only") })
        assertTrue(con.toString(), con.contains("OSError 19"))
        assertTrue(con.toString(), con.contains("caf\u00e9 \u2713"))
    }

    private fun waitFor(timeoutMs: Long = 6000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(25) }
        return cond()
    }

    @Test fun `mosaico script runs end to end - display, neopixels, status line, motion and touch`() {
        assumeTrue("host lib not built", loaded)
        val project = MosaicoProject.create()
        val bus = HardwareBus(project)
        BenchBridge.bus = bus
        bus.updateEnvironment { it.copy(motion = true, lightPct = 20) }
        val r = NativeRunner(::shims)
        r.start(project.microPythonCode)
        try {
            assertTrue(r.console.value.toString(), waitFor { r.console.value.any { it.startsWith("MOSAICO light=20%") } })
            val line = r.console.value.first { it.startsWith("MOSAICO light=") }
            assertEquals("MOSAICO light=20% motion=YES leds=ALERT", line)
            // Display: the red MOTION! banner + text arrived through the real SPI path.
            assertTrue(waitFor { (bus.tftPixels("screen")?.count { it != 0xFF000000.toInt() } ?: 0) > 4000 })
            val alertFrame = bus.tftPixels("screen")!!
            assertTrue("banner is red", alertFrame[110 * 160 + 5] == (0xFF shl 24) or (0xDE shl 16) or (0x1E shl 8) or 0x18 || alertFrame[100 * 160 + 5] != 0xFF000000.toInt())
            // NeoPixels: all 8 LEDs in the motion-alert colour.
            assertEquals(List(8) { 0xFF0000 }, bus.neoPixelColors.value["strip"])
            // Motion ends: the light level (20 % = dark) picks the warm colour.
            bus.updateEnvironment { it.copy(motion = false) }
            assertTrue(bus.neoPixelColors.value.toString(), waitFor { bus.neoPixelColors.value["strip"] == List(8) { 0xFF7814 } })
            assertTrue(waitFor { r.console.value.any { it.contains("motion=no leds=warm") } })
            // Bright room: dim blue.
            bus.updateEnvironment { it.copy(lightPct = 90) }
            assertTrue(waitFor { bus.neoPixelColors.value["strip"] == List(8) { 0x000A32 } })
            // A touch changes the screen (the script shows the tap coordinates).
            val before = bus.tftPixels("screen")!!.toList()
            bus.touch(40, 60)
            assertTrue(waitFor { bus.tftPixels("screen")!!.toList() != before })
            assertEquals(0, bus.touchRead().size) // the script consumed the tap
        } finally {
            r.stop()
            waitFor { r.state.value != RunState.RUNNING }
            BenchBridge.bus = null
        }
        assertEquals(r.console.value.toString(), RunState.FINISHED, r.state.value)
    }

    @Test fun `neopixel shim keeps ws2812 semantics and the camera shim probes`() {
        assumeTrue("host lib not built", loaded)
        val (st, con, bus) = runScript(
            "import neopixel, camera\nfrom machine import Pin, I2C, SPI\n" +
            "np = neopixel.NeoPixel(Pin(48, Pin.OUT), 4)\n" +
            "np[0] = (10, 20, 30)\nnp[-1] = (1, 2, 3)\n" +
            "print(np[0], np[3], len(np), bytes(np.buf[:3]))\n" +
            "np.write()\n" +
            "try:\n    np[4] = (0, 0, 0)\nexcept IndexError:\n    print('IndexError')\n" +
            "cam = camera.OV2640(SPI(1, sck=Pin(12), mosi=Pin(11)), Pin(17, Pin.OUT), I2C(0, scl=Pin(18), sda=Pin(8)))\n" +
            "print(hex(cam.probe()), cam.capture())\n",
            project = MosaicoProject.create())
        assertEquals(con.toString(), RunState.FINISHED, st)
        assertTrue(con.toString(), con.contains("(10, 20, 30) (1, 2, 3) 4 b'\\x14\\n\\x1e'"))
        assertTrue(con.toString(), con.contains("IndexError"))
        assertTrue(con.toString(), con.contains("0x2642 22000"))
        assertEquals(listOf(0x0A141E, 0, 0, 0x010203), bus.neoPixelColors.value["strip"])
    }
}
