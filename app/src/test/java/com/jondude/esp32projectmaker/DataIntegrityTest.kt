package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.ALL_BOARDS
import com.jondude.esp32projectmaker.data.ALL_PARTS
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.model.PinRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataIntegrityTest {

    @Test
    fun `all spec launch boards are present`() {
        val expected = setOf(
            "esp32-devkitc-v4", "nodemcu-32s", "esp32-wrover-kit",
            "esp32s3-devkitc-1", "esp32s2-saola-1", "esp32c3-devkitm-1",
            "esp32c6-devkitc-1", "esp32h2-devkitm-1",
            "xiao-esp32c3", "xiao-esp32s3"
        )
        assertEquals(expected, ALL_BOARDS.map { it.id }.toSet())
    }

    @Test
    fun `board pins are unique and well-formed`() {
        for (board in ALL_BOARDS) {
            assertTrue("${board.id} has no pins", board.pins.isNotEmpty())
            val ids = board.pins.map { it.id }
            assertEquals("${board.id} has duplicate pin ids", ids.size, ids.toSet().size)
            val slots = board.pins.map { it.side to it.index }
            assertEquals("${board.id} has two pins in one physical slot", slots.size, slots.toSet().size)
            assertTrue("${board.id} lacks a power-out pin", board.pins.any { it.role == PinRole.POWER_OUT })
            assertTrue("${board.id} lacks a ground pin", board.pins.any { it.role == PinRole.GROUND })
            for (pin in board.pins) {
                if (pin.gpio != null) {
                    assertTrue("${board.id} GPIO${pin.gpio} out of range", pin.gpio in 0..48)
                    assertEquals("${board.id} pin id/gpio mismatch", "GPIO${pin.gpio}", pin.id)
                }
                assertTrue("${board.id}/${pin.id} maxVolts below its own volts", pin.maxVolts >= pin.volts - 0.01 || pin.role == PinRole.GROUND)
            }
            // ESP32 input-only pins must be flagged wherever they appear.
            if (board.chip.startsWith("ESP32 (") || board.chip == "ESP32 (WROOM-32)") {
                for (g in listOf(34, 35, 36, 39)) {
                    val pin = board.pin("GPIO$g")
                    if (pin != null) assertTrue("${board.id} GPIO$g must be input-only", pin.inputOnly)
                }
            }
        }
    }

    @Test
    fun `required minimum parts are present`() {
        val required = setOf(
            "breadboard-830", "breadboard-400", "jumper-wires",
            "resistor-220", "resistor-1k", "resistor-4k7", "resistor-10k",
            "pot-10k", "ldr",
            "led-red", "led-green", "led-blue", "led-yellow", "led-rgb",
            "pushbutton", "toggle-switch",
            "dht22", "bme280", "pir-hcsr501", "hc-sr04", "soil-moisture",
            "oled-ssd1306", "lcd-1602-i2c", "buzzer-active",
            "servo-sg90", "relay-1ch", "dc-motor", "l298n",
            "mb102", "battery-9v", "level-shifter-4ch", "microsd-module",
            "rotary-encoder", "keypad-4x4", "neopixel-strip", "max7219-matrix"
        )
        val present = ALL_PARTS.map { it.id }.toSet()
        val missing = required - present
        assertTrue("missing parts: $missing", missing.isEmpty())
    }

    @Test
    fun `part pins are unique and every pin has a role`() {
        val ids = ALL_PARTS.map { it.id }
        assertEquals("duplicate part ids", ids.size, ids.toSet().size)
        for (part in ALL_PARTS) {
            val pinIds = part.pins.map { it.id }
            assertEquals("${part.id} has duplicate pin ids", pinIds.size, pinIds.toSet().size)
            val slots = part.pins.map { it.side to it.index }
            assertEquals("${part.id} has two pins in one slot", slots.size, slots.toSet().size)
            for (pin in part.pins) {
                assertNotNull("${part.id}/${pin.id} has no role", pin.role)
            }
        }
    }

    @Test
    fun `demo project references only pins that exist`() {
        val demo = DemoProject.create()
        val board = ALL_BOARDS.first { it.id == demo.boardId }
        val resolved = resolvePins(demo, board)
        for (wire in demo.wires) {
            assertTrue("demo wire from unknown pin ${wire.from}", resolved.containsKey(wire.from))
            assertTrue("demo wire to unknown pin ${wire.to}", resolved.containsKey(wire.to))
        }
        for (placed in demo.parts) {
            assertNotNull("demo uses unknown part ${placed.partId}",
                ALL_PARTS.firstOrNull { it.id == placed.partId })
        }
    }
}
