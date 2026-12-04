package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.domain.Severity
import com.jondude.esp32projectmaker.domain.Validator
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PinRole
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {

    private var wireCounter = 0
    private fun w(a: PinRef, b: PinRef): Wire = Wire("w${wireCounter++}", a, b, "#FDD835")
    private fun gpio(n: Int) = PinRef(BOARD_INSTANCE, "GPIO$n")
    private fun boardPin(role: PinRole): PinRef {
        val board = boardById("esp32-devkitc-v4")
        // POWER_OUT now matches both the 3V3 and the 5V rail (the board's
        // 5V pin supplies the USB rail in the sim's model, Phase 6 C2).
        // These tests exercise the 3.3 V rail, so select it by label.
        val pin = if (role == PinRole.POWER_OUT) board.pins.first { it.label == "3V3" }
                  else board.pins.first { it.role == role }
        return PinRef(BOARD_INSTANCE, pin.id)
    }
    private fun pp(instance: String, pin: String) = PinRef(instance, pin)
    private fun part(instance: String, partId: String) = PlacedPart(instance, partId, 400f, 100f)
    private fun project(parts: List<PlacedPart>, wires: List<Wire>) =
        Project(id = "t", name = "t", boardId = "esp32-devkitc-v4", parts = parts, wires = wires)

    private fun rules(p: Project) = Validator.validate(p).map { it.rule }.toSet()

    @Test
    fun `demo project validates clean`() {
        val findings = Validator.validate(DemoProject.create())
        val bad = findings.filter { it.severity == Severity.ERROR || it.severity == Severity.WARNING }
        assertTrue("demo should have no errors/warnings, got: $bad", bad.isEmpty())
    }

    @Test
    fun `hc-sr04 echo at 5V into a GPIO is an over-voltage error`() {
        val p = project(
            parts = listOf(part("mb1", "mb102"), part("sonar1", "hc-sr04")),
            wires = listOf(
                w(pp("mb1", "5V"), pp("sonar1", "VCC")),
                w(pp("mb1", "GND"), pp("sonar1", "GND")),
                w(gpio(5), pp("sonar1", "TRIG")),
                w(gpio(4), pp("sonar1", "ECHO"))
            )
        )
        assertTrue("expected over-voltage, got ${rules(p)}", "over-voltage" in rules(p))
        val f = Validator.validate(p).first { it.rule == "over-voltage" }
        assertTrue(f.severity == Severity.ERROR)
    }

    @Test
    fun `servo signal on an input-only pin is an error`() {
        val p = project(
            parts = listOf(part("mb1", "mb102"), part("srv1", "servo-sg90")),
            wires = listOf(
                w(pp("mb1", "5V"), pp("srv1", "VCC")),
                w(pp("mb1", "GND"), pp("srv1", "GND")),
                w(gpio(34), pp("srv1", "SIG"))
            )
        )
        assertTrue("expected input-only, got ${rules(p)}", "input-only" in rules(p))
    }

    @Test
    fun `wiring a strapping pin warns`() {
        val p = project(
            parts = listOf(part("r1", "resistor-220"), part("l1", "led-red")),
            wires = listOf(
                w(gpio(2), pp("r1", "A")),
                w(pp("r1", "B"), pp("l1", "A")),
                w(pp("l1", "K"), boardPin(PinRole.GROUND))
            )
        )
        assertTrue("expected strapping-pin, got ${rules(p)}", "strapping-pin" in rules(p))
    }

    @Test
    fun `unpowered part warns`() {
        val p = project(
            parts = listOf(part("d1", "dht22")),
            wires = listOf(w(gpio(33), pp("d1", "DATA")))
        )
        val r = rules(p)
        assertTrue("expected unpowered, got $r", "unpowered" in r)
        assertTrue("expected no-ground, got $r", "no-ground" in r)
    }

    @Test
    fun `two I2C parts with the same address on one bus conflict`() {
        val p = project(
            parts = listOf(part("b1", "bme280"), part("b2", "bme280")),
            wires = listOf(
                w(boardPin(PinRole.POWER_OUT), pp("b1", "VCC")),
                w(boardPin(PinRole.GROUND), pp("b1", "GND")),
                w(boardPin(PinRole.POWER_OUT), pp("b2", "VCC")),
                w(boardPin(PinRole.GROUND), pp("b2", "GND")),
                w(gpio(21), pp("b1", "SDA")),
                w(gpio(21), pp("b2", "SDA")),
                w(gpio(22), pp("b1", "SCL")),
                w(gpio(22), pp("b2", "SCL"))
            )
        )
        assertTrue("expected i2c-conflict, got ${rules(p)}", "i2c-conflict" in rules(p))
    }

    @Test
    fun `servo on the 3V3 rail warns`() {
        val p = project(
            parts = listOf(part("srv1", "servo-sg90")),
            wires = listOf(
                w(boardPin(PinRole.POWER_OUT), pp("srv1", "VCC")),
                w(boardPin(PinRole.GROUND), pp("srv1", "GND")),
                w(gpio(13), pp("srv1", "SIG"))
            )
        )
        assertTrue("expected motor-on-3v3, got ${rules(p)}", "motor-on-3v3" in rules(p))
    }

    @Test
    fun `rail power budget is enforced`() {
        val p = project(
            parts = listOf(part("n1", "neopixel-strip"), part("n2", "neopixel-strip")),
            wires = listOf(
                w(boardPin(PinRole.POWER_OUT), pp("n1", "VCC")),
                w(boardPin(PinRole.GROUND), pp("n1", "GND")),
                w(boardPin(PinRole.POWER_OUT), pp("n2", "VCC")),
                w(boardPin(PinRole.GROUND), pp("n2", "GND"))
            )
        )
        val f = Validator.validate(p).firstOrNull { it.rule == "power-budget" }
        assertTrue("expected a power-budget finding, got ${rules(p)}", f != null)
        assertTrue(f!!.severity == Severity.ERROR)
    }

    @Test
    fun `button without a pull resistor gets a floating hint`() {
        val p = project(
            parts = listOf(part("btn1", "pushbutton")),
            wires = listOf(
                w(gpio(32), pp("btn1", "A")),
                w(boardPin(PinRole.GROUND), pp("btn1", "B"))
            )
        )
        assertTrue("expected floating-input, got ${rules(p)}", "floating-input" in rules(p))
    }

    @Test
    fun `two outputs wired together is an error`() {
        val p = project(
            parts = listOf(part("p1", "pir-hcsr501"), part("p2", "pir-hcsr501"), part("mb1", "mb102")),
            wires = listOf(
                w(pp("mb1", "5V"), pp("p1", "VCC")),
                w(pp("mb1", "GND"), pp("p1", "GND")),
                w(pp("mb1", "5V"), pp("p2", "VCC")),
                w(pp("mb1", "GND"), pp("p2", "GND")),
                w(pp("p1", "OUT"), pp("p2", "OUT"))
            )
        )
        assertTrue("expected output-output, got ${rules(p)}", "output-output" in rules(p))
    }

    @Test
    fun `5V-only part fed 3V3 warns about under-voltage`() {
        val p = project(
            parts = listOf(part("lcd1", "lcd-1602-i2c")),
            wires = listOf(
                w(boardPin(PinRole.POWER_OUT), pp("lcd1", "VCC")),
                w(boardPin(PinRole.GROUND), pp("lcd1", "GND")),
                w(gpio(21), pp("lcd1", "SDA")),
                w(gpio(22), pp("lcd1", "SCL"))
            )
        )
        assertTrue("expected under-voltage, got ${rules(p)}", "under-voltage" in rules(p))
    }
}
