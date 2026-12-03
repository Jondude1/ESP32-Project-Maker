package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PinRole
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire

/**
 * The starter bench: ESP32 DevKitC + DHT22 + SSD1306 OLED + LED on GPIO32,
 * wired the way you'd wire it for real. It validates clean — the tests pin
 * that down, so if a rule change makes the demo dirty, a test fails.
 */
object DemoProject {

    fun create(): Project {
        val board = boardById("esp32-devkitc-v4")
        fun gpio(n: Int): PinRef = PinRef(BOARD_INSTANCE, "GPIO$n")
        fun rail(role: PinRole): PinRef =
            PinRef(BOARD_INSTANCE, board.pins.first { it.role == role }.id)
        val vcc = rail(PinRole.POWER_OUT)
        val gnd = rail(PinRole.GROUND)
        fun partWire(id: String, a: PinRef, b: PinRef, color: String) =
            Wire(id, a, b, color)
        fun pp(instance: String, pin: String) = PinRef(instance, pin)

        val wires = listOf(
            // DHT22 power + data on GPIO33
            partWire("w1", vcc, pp("dht1", "VCC"), "#FB8C00"),
            partWire("w2", gnd, pp("dht1", "GND"), "#212121"),
            partWire("w3", gpio(33), pp("dht1", "DATA"), "#FDD835"),
            // OLED power + I2C on the default pins
            partWire("w4", vcc, pp("oled1", "VCC"), "#FB8C00"),
            partWire("w5", gnd, pp("oled1", "GND"), "#212121"),
            partWire("w6", gpio(21), pp("oled1", "SDA"), "#43A047"),
            partWire("w7", gpio(22), pp("oled1", "SCL"), "#1E88E5"),
            // LED on GPIO32 through a 220 Ω resistor
            partWire("w8", gpio(32), pp("res1", "A"), "#FDD835"),
            partWire("w9", pp("res1", "B"), pp("led1", "A"), "#FDD835"),
            partWire("w10", pp("led1", "K"), gnd, "#212121")
        )

        return Project(
            id = "demo",
            name = "Demo — DHT22 + OLED + LED",
            boardId = board.id,
            boardX = 40f,
            boardY = 40f,
            parts = listOf(
                // Spread out so nothing overlaps at the fitted zoom (positions only; wiring is unchanged).
                PlacedPart("dht1", "dht22", 380f, 40f),
                PlacedPart("oled1", "oled-ssd1306", 560f, 40f),
                PlacedPart("res1", "resistor-220", 380f, 300f),
                PlacedPart("led1", "led-red", 560f, 300f),
                PlacedPart("bb1", "breadboard-830", 330f, 480f)
            ),
            wires = wires
        )
    }
}
