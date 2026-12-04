package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.domain.Severity
import com.jondude.esp32projectmaker.domain.Validator
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.NoDeviceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Phase6PartsTest {
    private var n = 0
    private fun wire(a: PinRef, b: PinRef) = Wire("w${n++}", a, b, "#FDD835")
    private fun board(pin: String) = PinRef(BOARD_INSTANCE, pin)
    private fun gpio(g: Int) = board("GPIO$g")
    private val v3v3 = board("3V3@L0")
    private val gnd = board("GND@L19")
    private val v5 = board("5V@L20")
    private fun pp(inst: String, pin: String) = PinRef(inst, pin)
    private fun project(parts: Map<String, String>, wires: List<Wire>) = Project(
        id = "t", name = "t", boardId = "esp32s3-devkitc-1",
        parts = parts.map { (i, p) -> PlacedPart(i, p, 0f, 0f) }, wires = wires
    )
    private fun rules(p: Project) = Validator.validate(p).map { it.rule }.toSet()

    private fun i2cPowered(inst: String, sda: Int = 8, scl: Int = 9) = listOf(
        wire(v3v3, pp(inst, "VCC")), wire(gnd, pp(inst, "GND")),
        wire(gpio(sda), pp(inst, "SDA")), wire(gpio(scl), pp(inst, "SCL"))
    )

    @Test fun `the eight phase 6 parts are in the catalogue with unique pins`() {
        for (id in listOf("pca9685", "servo-mg996r", "servo-mg90s", "vl53l5cx", "apds9960", "ld2410c", "inmp441", "psu-5v5a")) {
            val d = partById(id)
            assertNotNull("missing part $id", d)
            assertEquals("duplicate pin ids on $id", d!!.pins.size, d.pins.map { it.id }.toSet().size)
        }
        assertEquals(0x40, partById("pca9685")!!.i2cAddress)
        assertEquals(22, partById("pca9685")!!.pins.size)
        assertEquals(0x29, partById("vl53l5cx")!!.i2cAddress)
        assertEquals(0x39, partById("apds9960")!!.i2cAddress)
        assertEquals(4, partById("psu-5v5a")!!.pins.size)
    }

    @Test fun `pca9685 follows the Adafruit init sequence and drives an MG996R to 90 degrees`() {
        val p = project(
            mapOf("pca1" to "pca9685", "srv1" to "servo-mg996r"),
            i2cPowered("pca1") + listOf(
                wire(pp("srv1", "SIG"), pp("pca1", "CH0")),
                wire(pp("srv1", "VCC"), pp("pca1", "VPWR")),
                wire(pp("srv1", "GND"), gnd)
            )
        )
        val bus = HardwareBus(p)
        assertEquals(listOf(0x40), bus.i2cScan())
        assertEquals(0x11, bus.i2cWriteRead(0x40, byteArrayOf(0x00), 1)[0].toInt())
        assertEquals(0x1E, bus.i2cWriteRead(0x40, byteArrayOf(0xFE.toByte()), 1)[0].toInt())
        bus.i2cWrite(0x40, byteArrayOf(0x00, 0x20))                       // MODE1: awake + auto-increment
        bus.i2cWrite(0x40, byteArrayOf(0xFE.toByte(), 121))               // prescale for 50 Hz
        bus.i2cWrite(0x40, byteArrayOf(0x06, 0, 0, 0x33, 0x01))           // ch0: on = 0, off = 307
        assertEquals(1500.0, bus.pcaChannelPulseUs("pca1", 0)!!, 30.0)
        assertEquals(90.0, bus.servoAngleDeg("srv1")!!, 4.0)
        assertEquals(90.0, bus.servoAngles.value["srv1"]!!, 4.0)
        assertNull(bus.pcaChannelPulseUs("pca1", 1))
    }

    @Test fun `pca9685 without auto-increment lands every byte in the same register`() {
        val bus = HardwareBus(project(mapOf("pca1" to "pca9685"), i2cPowered("pca1")))
        bus.i2cWrite(0x40, byteArrayOf(0x00, 0x00))                       // auto-increment off
        bus.i2cWrite(0x40, byteArrayOf(0x06, 1, 2, 3, 4))                  // all four bytes -> ON_L, last wins
        assertEquals(4, bus.i2cWriteRead(0x40, byteArrayOf(0x06), 1)[0].toInt())
        assertEquals(0, bus.i2cWriteRead(0x40, byteArrayOf(0x07), 1)[0].toInt())
        bus.i2cWrite(0x40, byteArrayOf(0x00, 0x20))                       // auto-increment on
        bus.i2cWrite(0x40, byteArrayOf(0x06, 1, 2, 3, 4))
        assertEquals(listOf(1, 2, 3, 4), bus.i2cWriteRead(0x40, byteArrayOf(0x06), 4).map { it.toInt() })
        // ALL_LED fans out; full-OFF beats full-ON
        bus.i2cWrite(0x40, byteArrayOf(0xFA.toByte(), 0x00, 0x10, 0x00, 0x00))
        assertEquals(bus.pcaChannelPulseUs("pca1", 7)!!, bus.pcaChannelPulseUs("pca1", 0)!!, 0.001)
        assertTrue(bus.pcaChannelPulseUs("pca1", 7)!! > 5000.0)
        bus.i2cWrite(0x40, byteArrayOf(0xFA.toByte(), 0, 0, 0, 0x10))
        assertNull(bus.pcaChannelPulseUs("pca1", 3))
    }

    @Test fun `a servo on an undriven pca channel has no angle until driven and loses it on full-off`() {
        val p = project(
            mapOf("pca1" to "pca9685", "srv1" to "servo-mg996r"),
            i2cPowered("pca1") + listOf(
                wire(pp("srv1", "SIG"), pp("pca1", "CH0")),
                wire(pp("srv1", "VCC"), pp("pca1", "VPWR")),
                wire(pp("srv1", "GND"), gnd)
            )
        )
        val bus = HardwareBus(p)
        assertNull(bus.servoAngleDeg("srv1"))
        assertNull(bus.servoPulseUs("srv1"))
        assertTrue("srv1" !in bus.servoAngles.value)
        bus.i2cWrite(0x40, byteArrayOf(0x00, 0x20))
        bus.i2cWrite(0x40, byteArrayOf(0xFE.toByte(), 121))
        bus.i2cWrite(0x40, byteArrayOf(0x06, 0, 0, 0x33, 0x01))           // ch0: off = 307
        assertEquals(90.0, bus.servoAngleDeg("srv1")!!, 4.0)
        assertEquals(90.0, bus.servoAngles.value["srv1"]!!, 4.0)
        bus.i2cWrite(0x40, byteArrayOf(0x06, 0, 0, 0, 0x10))              // ch0: full-off
        assertNull(bus.servoAngleDeg("srv1"))
        assertTrue("srv1" !in bus.servoAngles.value)
    }

    @Test fun `a pca channel with on equal off equal zero emits no pulse and an unplaced pca is null`() {
        val bus = HardwareBus(project(mapOf("pca1" to "pca9685"), i2cPowered("pca1")))
        assertNull(bus.pcaChannelPulseUs("pca1", 0))
        bus.i2cWrite(0x40, byteArrayOf(0x00, 0x20))
        bus.i2cWrite(0x40, byteArrayOf(0x06, 0, 0, 0, 0))
        assertNull(bus.pcaChannelPulseUs("pca1", 0))
        bus.i2cWrite(0x40, byteArrayOf(0x06, 0, 0x10, 0, 0))              // full-on
        assertTrue(bus.pcaChannelPulseUs("pca1", 0)!! > 5000.0)
        assertNull(bus.pcaChannelPulseUs("nope", 0))
    }

    @Test fun `gpio servo follows pwm duty and an explicit servo pulse until the next pwm write`() {
        val p = project(mapOf("srv1" to "servo-mg90s"), listOf(wire(pp("srv1", "SIG"), gpio(13))))
        val bus = HardwareBus(p)
        assertNull(bus.servoAngleDeg("srv1"))
        bus.setPwm(13, 50, 77)
        assertEquals(90.0, bus.servoAngleDeg("srv1")!!, 5.0)
        bus.setServoPulse(13, 500)
        assertEquals(0.0, bus.servoAngleDeg("srv1")!!, 0.001)
        assertEquals(0.0, bus.servoAngles.value["srv1"]!!, 0.001)
        bus.setPwm(13, 50, 77)
        assertEquals(90.0, bus.servoAngleDeg("srv1")!!, 5.0)
        bus.setServoPulse(13, 2500)
        assertEquals(180.0, bus.servoAngleDeg("srv1")!!, 0.001)
        bus.writeGpio(13, false)
        assertNull(bus.servoAngleDeg("srv1"))
    }

    @Test fun `vl53l5cx zones track the world distance`() {
        val bus = HardwareBus(project(mapOf("tof1" to "vl53l5cx"), i2cPowered("tof1")))
        assertEquals(listOf(0x29), bus.i2cScan())
        assertEquals(0xF0, bus.i2cWriteRead(0x29, byteArrayOf(0x00), 1)[0].toInt() and 0xFF)
        bus.updateEnvironment { it.copy(distanceCm = 120.0) }
        val raw = bus.i2cWriteRead(0x29, byteArrayOf(0x10), 128)
        val zones = List(64) { (raw[2 * it].toInt() and 0xFF) or ((raw[2 * it + 1].toInt() and 0xFF) shl 8) }
        for (i in listOf(27, 28, 35, 36)) assertEquals(1200.0, zones[i].toDouble(), 15.0)
        assertTrue("edges read further than the centre", zones[0] > zones[27])
        assertTrue(zones.all { it in 1200..1700 })
        bus.setControl("tof1", "distance", 400.0)
        val far = bus.i2cWriteRead(0x29, byteArrayOf(0x10), 128)
        assertTrue(List(64) { (far[2 * it].toInt() and 0xFF) or ((far[2 * it + 1].toInt() and 0xFF) shl 8) }.all { it <= 4000 })
        bus.setControl("tof1", "distance", 120.0)
        assertEquals("zones are deterministic", raw.toList(), bus.i2cWriteRead(0x29, byteArrayOf(0x10), 128).toList())
    }

    @Test fun `apds9960 reports gestures and proximity`() {
        val bus = HardwareBus(project(mapOf("g1" to "apds9960"), i2cPowered("g1")))
        assertEquals(0xAB, bus.i2cWriteRead(0x39, byteArrayOf(0x92.toByte()), 1)[0].toInt() and 0xFF)
        assertEquals(0, bus.i2cWriteRead(0x39, byteArrayOf(0xAF.toByte()), 1)[0].toInt())
        bus.setControl("g1", "gesture", 5.0) // 5 = near
        assertEquals("near", bus.environment.value.gesture)
        assertEquals(5, bus.i2cWriteRead(0x39, byteArrayOf(0xAF.toByte()), 1)[0].toInt())
        assertEquals(1, bus.i2cWriteRead(0x39, byteArrayOf(0xAE.toByte()), 1)[0].toInt())
        assertTrue((bus.i2cWriteRead(0x39, byteArrayOf(0x9C.toByte()), 1)[0].toInt() and 0xFF) > 200)
        bus.setControl("g1", "gesture", 6.0)
        assertEquals(6.0, bus.getControl("g1", "gesture"), 0.0)
        assertEquals("far", bus.environment.value.gesture)
        bus.setControl("g1", "gesture", 0.0)
        assertEquals(0, bus.i2cWriteRead(0x39, byteArrayOf(0xAE.toByte()), 1)[0].toInt())
    }

    @Test fun `ld2410c presence and distance reach the bus and the OUT pin`() {
        val p = project(
            mapOf("ld1" to "ld2410c"),
            listOf(wire(pp("ld1", "TX"), gpio(18)), wire(pp("ld1", "RX"), gpio(17)))
        )
        val bus = HardwareBus(p)
        assertEquals(false, bus.ld2410Read(17, 18).first)
        assertEquals(0.0, bus.netVoltage(pp("ld1", "OUT"))!!, 0.0)
        bus.setControl("ld1", "presence", 1.0)
        bus.setControl("ld1", "distance", 220.0)
        assertEquals(true to 220.0, bus.ld2410Read(17, 18))
        assertEquals(3.3, bus.netVoltage(pp("ld1", "OUT"))!!, 0.001)
        assertEquals(true, bus.netLevel(pp("ld1", "OUT")))
        try { bus.ld2410Read(18, 17); fail("swapped TX/RX should not find the sensor") } catch (_: NoDeviceException) {}
        try { bus.ld2410Read(4, 5); fail() } catch (_: NoDeviceException) {}
    }

    @Test fun `inmp441 level follows the sound control`() {
        val bus = HardwareBus(project(mapOf("mic1" to "inmp441"), listOf(wire(pp("mic1", "SD"), gpio(16)))))
        assertEquals(20, bus.micLevel(16))
        bus.setControl("mic1", "sound", 70.0)
        assertEquals(70, bus.micLevel(16))
        assertEquals(70.0, bus.getControl("mic1", "sound"), 0.0)
        try { bus.micLevel(4); fail() } catch (_: NoDeviceException) {}
    }

    // ------------------------------------------------------------------ validation
    @Test fun `mg996r on a board power pin is a servo-power-board error, sg90 on 5V is not`() {
        for (src in listOf(v5, v3v3)) {
            val p = project(mapOf("srv1" to "servo-mg996r"), listOf(wire(pp("srv1", "VCC"), src), wire(pp("srv1", "GND"), gnd)))
            val f = Validator.validate(p).filter { it.rule == "servo-power-board" }
            assertEquals(1, f.size)
            assertEquals(Severity.ERROR, f[0].severity)
            assertTrue(f[0].fix!!.isNotBlank())
        }
        val mg90 = project(mapOf("srv1" to "servo-mg90s"), listOf(wire(pp("srv1", "VCC"), v5), wire(pp("srv1", "GND"), gnd)))
        assertTrue("servo-power-board" in rules(mg90))
        val sg = project(mapOf("srv1" to "servo-sg90"), listOf(wire(pp("srv1", "VCC"), v5), wire(pp("srv1", "GND"), gnd)))
        assertTrue("servo-power-board" !in rules(sg))
        // the strict servos get one finding on 3V3, not an additional motor-on-3v3 warning
        val mg3 = project(mapOf("srv1" to "servo-mg996r"), listOf(wire(pp("srv1", "VCC"), v3v3)))
        assertTrue("motor-on-3v3" !in rules(mg3))
    }

    @Test fun `servo on a PCA9685 V+ out with an unfed V+ is a servo-power-unfed error`() {
        val parts = mapOf("pca1" to "pca9685", "srv1" to "servo-mg996r")
        val base = i2cPowered("pca1") + listOf(wire(pp("srv1", "SIG"), pp("pca1", "CH0")), wire(pp("srv1", "VCC"), pp("pca1", "VPWR")), wire(pp("srv1", "GND"), gnd))
        val unwired = project(parts, base)
        assertTrue("servo-power-unfed" in rules(unwired))
        assertEquals(Severity.ERROR, Validator.validate(unwired).first { it.rule == "servo-power-unfed" }.severity)
        // V+ only on the board's 3V3 pin: still no real supply
        val boardOnly = project(parts, base + wire(pp("pca1", "VPLUS"), v3v3))
        assertTrue("servo-power-unfed" in rules(boardOnly))
        // V+ looped to its own V+ out is not a supply either
        val selfFed = project(parts, base + wire(pp("pca1", "VPLUS"), pp("pca1", "VPWR")))
        assertTrue("servo-power-unfed" in rules(selfFed))
    }

    @Test fun `psu fed PCA9685 servo rail has no servo power findings`() {
        val p = project(
            mapOf("pca1" to "pca9685", "srv1" to "servo-mg996r", "psu1" to "psu-5v5a"),
            i2cPowered("pca1") + listOf(
                wire(pp("psu1", "POS"), pp("pca1", "VPLUS")),
                wire(pp("psu1", "NEG"), gnd),
                wire(pp("srv1", "SIG"), pp("pca1", "CH0")),
                wire(pp("srv1", "VCC"), pp("pca1", "VPWR")),
                wire(pp("srv1", "GND"), pp("psu1", "NEG2"))
            )
        )
        val bad = Validator.validate(p).filter { it.rule.startsWith("servo-power") }
        assertTrue("unexpected: $bad", bad.isEmpty())
        val errors = Validator.validate(p).filter { it.severity == Severity.ERROR }
        assertTrue("unexpected errors: $errors", errors.isEmpty())
    }

    @Test fun `two PCA9685 on one bus conflict at the default address`() {
        val p = project(
            mapOf("pca1" to "pca9685", "pca2" to "pca9685"),
            i2cPowered("pca1") + i2cPowered("pca2")
        )
        val f = Validator.validate(p).filter { it.rule == "i2c-conflict" }
        assertEquals(1, f.size)
        assertEquals(Severity.ERROR, f[0].severity)
    }
}
