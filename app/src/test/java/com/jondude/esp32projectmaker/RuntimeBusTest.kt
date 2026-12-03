package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import com.jondude.esp32projectmaker.runtime.BenchBridge
import com.jondude.esp32projectmaker.runtime.GpioMode
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.NoDeviceException
import com.jondude.esp32projectmaker.runtime.StopRequestedException
import com.jondude.esp32projectmaker.runtime.devices.Bme280Device
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RuntimeBusTest {

    private var wc = 0
    private fun w(a: PinRef, b: PinRef) = Wire("w${wc++}", a, b, "#FDD835")
    private fun g(n: Int) = PinRef(BOARD_INSTANCE, "GPIO$n")
    private fun pp(i: String, p: String) = PinRef(i, p)
    private val v3 = PinRef(BOARD_INSTANCE, "3V3@R0")
    private val gnd = PinRef(BOARD_INSTANCE, "GND@R1")
    private fun proj(parts: List<PlacedPart>, wires: List<Wire>) =
        Project(id = "t", name = "t", boardId = "esp32-devkitc-v4", parts = parts, wires = wires)
    private fun part(i: String, id: String) = PlacedPart(i, id, 0f, 0f)
    private fun demoBus() = HardwareBus(DemoProject.create())

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try { block() } catch (e: Throwable) { if (e is T) return; throw e }
        fail("expected ${T::class.simpleName}")
    }

    @Test fun `demo LED follows GPIO32`() {
        val bus = demoBus()
        assertEquals(false, bus.ledLit.value["led1"])
        bus.setGpioMode(32, GpioMode.OUT)
        bus.writeGpio(32, true)
        assertEquals(true, bus.ledLit.value["led1"])
        bus.writeGpio(32, false)
        assertEquals(false, bus.ledLit.value["led1"])
    }

    @Test fun `pin read through a wire net`() {
        val bus = HardwareBus(proj(emptyList(), listOf(w(g(25), g(26)))))
        bus.setGpioMode(25, GpioMode.OUT); bus.setGpioMode(26, GpioMode.IN)
        bus.writeGpio(25, true)
        assertTrue(bus.readGpio(26))
        bus.writeGpio(25, false)
        assertFalse(bus.readGpio(26))
    }

    @Test fun `floating pullup reads true, input-only write throws`() {
        val bus = demoBus()
        bus.setGpioMode(4, GpioMode.IN_PULLUP)
        assertTrue(bus.readGpio(4))
        bus.setGpioMode(5, GpioMode.IN_PULLDOWN)
        assertFalse(bus.readGpio(5))
        assertThrows<IllegalArgumentException> { bus.writeGpio(34, true) }
        assertThrows<IllegalArgumentException> { bus.setGpioMode(35, GpioMode.OUT) }
    }

    @Test fun `button press joins nets`() {
        val p = proj(
            listOf(part("btn", "pushbutton")),
            listOf(w(g(25), pp("btn", "A")), w(pp("btn", "B"), g(27)))
        )
        val bus = HardwareBus(p)
        bus.setGpioMode(25, GpioMode.OUT); bus.writeGpio(25, true)
        bus.setGpioMode(27, GpioMode.IN_PULLDOWN)
        assertFalse(bus.readGpio(27))
        bus.setButtonPressed("btn", true)
        assertTrue(bus.readGpio(27))
        bus.setButtonPressed("btn", false)
        assertFalse(bus.readGpio(27))
    }

    @Test fun `adc follows light and pot`() {
        val p = proj(
            listOf(part("ldr1", "ldr"), part("pot1", "pot-10k")),
            listOf(w(g(32), pp("ldr1", "A")), w(g(33), pp("pot1", "WIPER")))
        )
        val bus = HardwareBus(p)
        bus.updateEnvironment { it.copy(lightPct = 0, potPct = 0) }
        assertEquals(0, bus.readAdc(32)); assertEquals(0, bus.readAdc(33))
        bus.updateEnvironment { it.copy(lightPct = 100, potPct = 25) }
        assertEquals(4095, bus.readAdc(32))
        assertEquals(1023, bus.readAdc(33))
        // plain driven nets: HIGH -> 4095, LOW -> 0
        val q = HardwareBus(proj(emptyList(), listOf(w(g(25), g(36)))))
        q.setGpioMode(25, GpioMode.OUT); q.writeGpio(25, true)
        assertEquals(4095, q.readAdc(36))
    }

    @Test fun `pir follows motion live`() {
        val bus = HardwareBus(proj(listOf(part("pir1", "pir-hcsr501")), listOf(w(g(27), pp("pir1", "OUT")))))
        bus.setGpioMode(27, GpioMode.IN)
        assertFalse(bus.readGpio(27))
        bus.updateEnvironment { it.copy(motion = true) }
        assertTrue(bus.readGpio(27))
        bus.environment.value = bus.environment.value.copy(motion = false) // direct flow writes are live too
        assertFalse(bus.readGpio(27))
    }

    @Test fun `hc-sr04 echo pulse is distance times 58us`() {
        val p = proj(
            listOf(part("hc", "hc-sr04")),
            listOf(w(g(25), pp("hc", "TRIG")), w(g(26), pp("hc", "ECHO")))
        )
        val bus = HardwareBus(p)
        bus.updateEnvironment { it.copy(distanceCm = 100.0) } // 5.8 ms
        bus.setGpioMode(25, GpioMode.OUT); bus.setGpioMode(26, GpioMode.IN)
        bus.writeGpio(25, true); bus.writeGpio(25, false)
        assertTrue(bus.readGpio(26))
        Thread.sleep(40)
        assertFalse(bus.readGpio(26))
        assertEquals(100.0, bus.measureDistanceCm(25, 26), 0.0)
    }

    @Test fun `dht read on demo bench`() {
        val bus = demoBus()
        bus.updateEnvironment { it.copy(temperatureC = 31.5, humidityPct = 60.0) }
        val (t, h) = bus.readDht(33)
        assertEquals(31.5, t, 0.0); assertEquals(60.0, h, 0.0)
        assertThrows<NoDeviceException> { bus.readDht(14) }
    }


    private fun oledCmds(bus: HardwareBus, vararg cmds: Int) {
        for (c in cmds) BenchBridge.i2cWrite(0x3C, byteArrayOf(0x80.toByte(), c.toByte()))
    }

    @Test fun `ssd1306 horizontal fill and display off keeps buffer`() {
        val bus = demoBus()
        BenchBridge.bus = bus
        try {
            // init-ish sequence the real driver sends, one 0x80 transaction per byte
            oledCmds(bus, 0xAE, 0x20, 0x00, 0xA8, 63, 0x8D, 0x14, 0xAF)
            assertEquals(true, bus.oledDisplayOn("oled1"))
            oledCmds(bus, 0x21, 0, 127, 0x22, 0, 7)
            val data = ByteArray(1024)
            data[0] = 0x01            // x=0,y=0
            data[127] = 0x80.toByte() // x=127,y=7
            data[128 * 7 + 5] = 0x80.toByte() // x=5, y=63
            BenchBridge.i2cWrite(0x3C, byteArrayOf(0x40) + data)
            val px = bus.oledPixels("oled1")!!
            assertTrue(px[0]); assertTrue(px[7 * 128 + 127]); assertTrue(px[63 * 128 + 5])
            assertFalse(px[1]); assertEquals(3, px.count { it })
            assertEquals(3, bus.oledFrames.value["oled1"]!!.count { it })
            oledCmds(bus, 0xAE)
            assertEquals(false, bus.oledDisplayOn("oled1"))
            assertEquals(3, bus.oledPixels("oled1")!!.count { it })
        } finally { BenchBridge.bus = null }
    }

    @Test fun `ssd1306 page mode addressing`() {
        val bus = demoBus()
        BenchBridge.bus = bus
        try {
            oledCmds(bus, 0x20, 0x02, 0xB3, 0x04, 0x12) // page 3, column 0x24 = 36
            BenchBridge.i2cWrite(0x3C, byteArrayOf(0x40, 0x03))
            val px = bus.oledPixels("oled1")!!
            assertTrue(px[24 * 128 + 36]); assertTrue(px[25 * 128 + 36]); assertEquals(2, px.count { it })
        } finally { BenchBridge.bus = null }
    }

    @Test fun `i2c scan and nack`() {
        val bus = demoBus()
        assertEquals(listOf(0x3C), bus.i2cScan())
        assertThrows<NoDeviceException> { bus.i2cWrite(0x50, byteArrayOf(0)) }
        val base = DemoProject.create()
        val withBme = base.copy(
            parts = base.parts + part("bme1", "bme280"),
            wires = base.wires + listOf(
                w(PinRef(BOARD_INSTANCE, "3V3@R0"), pp("bme1", "VCC")), w(PinRef(BOARD_INSTANCE, "GND@R1"), pp("bme1", "GND"))
            )
        )
        assertEquals(listOf(0x3C, 0x76), HardwareBus(withBme).i2cScan())
        val unpowered = base.copy(parts = base.parts + part("bme1", "bme280"))
        assertEquals(listOf(0x3C), HardwareBus(unpowered).i2cScan())
    }

    @Test fun `bme280 registers track environment`() {
        val base = DemoProject.create()
        val p = base.copy(
            parts = base.parts + part("bme1", "bme280"),
            wires = base.wires + listOf(w(v3, pp("bme1", "VCC")), w(gnd, pp("bme1", "GND")))
        )
        val bus = HardwareBus(p)
        assertArrayEquals(byteArrayOf(0x60), bus.i2cWriteRead(0x76, byteArrayOf(0xD0.toByte()), 1))
        fun temp(): Double {
            val r = bus.i2cWriteRead(0x76, byteArrayOf(0xFA.toByte()), 3)
            val raw = ((r[0].toInt() and 0xFF) shl 12) or ((r[1].toInt() and 0xFF) shl 4) or ((r[2].toInt() and 0xFF) shr 4)
            return Bme280Device.compT(raw) / 100.0
        }
        bus.updateEnvironment { it.copy(temperatureC = 22.5) }
        assertEquals(22.5, temp(), 0.05)
        bus.updateEnvironment { it.copy(temperatureC = 35.0) }
        assertEquals(35.0, temp(), 0.05)
    }

    @Test fun `rc522 version register`() {
        val p = proj(listOf(part("rc", "rfid-rc522")), emptyList())
        val bus = HardwareBus(p)
        bus.spiWrite(byteArrayOf(((0x37 shl 1) or 0x80).toByte()))
        assertArrayEquals(byteArrayOf(0x92.toByte()), bus.spiRead(1))
        assertArrayEquals(byteArrayOf(0xFF.toByte()), demoBus().spiRead(1))
    }

    @Test fun `pwm round trip`() {
        val bus = demoBus()
        assertEquals(-1, bus.pwmDuty(32))
        bus.setPwm(32, 1000, 512)
        assertEquals(512, bus.pwmDuty(32)); assertEquals(1000, bus.pwmFreq(32))
        assertEquals(true, bus.ledLit.value["led1"])
        bus.stopPwm(32)
        assertEquals(-1, bus.pwmDuty(32))
    }

    @Test fun `sleep is cooperative to stop`() {
        val bus = demoBus()
        val t = Thread { Thread.sleep(50); bus.stopRequested = true }
        t.start()
        val start = System.nanoTime()
        assertThrows<StopRequestedException> { bus.sleepMs(10_000) }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 1000)
    }

    @Test fun `old format project json still loads`() {
        val old = """{"id":"x","name":"old","boardId":"esp32-devkitc-v4","parts":[],"wires":[]}"""
        val p = Json { ignoreUnknownKeys = true }.decodeFromString(Project.serializer(), old)
        assertEquals("", p.microPythonCode)
        assertEquals("", p.arduinoCode)
        assertEquals(emptyList<String>(), p.arduinoLibraries)
    }
}
