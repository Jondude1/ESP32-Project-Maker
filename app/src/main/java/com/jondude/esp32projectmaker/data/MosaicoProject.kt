package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire

/**
 * "Our Mosaico": a modular ESP32-S3 system in the spirit of Espressif's ESP-Mosaico. It is the first project
 * on a fresh install and validates clean (no errors, no warnings — a test pins that).
 *
 * ESP32-S3-DevKitC-1 pin map, as wired:
 * ```
 *  Battery tile 5V  -> board 5V, PIR VCC, NeoPixel VCC      Battery tile GND -> board GND, every part's GND
 *  Board 3V3        -> display VCC, camera VCC, LDR leg A
 *  PIR OUT          GPIO4
 *  LDR leg B        GPIO1 (ADC1) — and 10 kΩ from GPIO1 to GND as the divider's lower leg
 *  NeoPixel DIN     GPIO48 (the real DevKitC-1's onboard RGB pin)
 *  Display (ST7735) SCK GPIO12, MOSI GPIO11, CS GPIO10, DC GPIO9, RST GPIO14
 *  Touch            T_CS GPIO15, T_IRQ GPIO16
 *  Camera (SPI)     SCK GPIO12 + MOSI GPIO11 (shared), MISO GPIO13, CS GPIO17
 *  Camera (SCCB)    SDA GPIO8, SCL GPIO18
 * ```
 * None of the strapping pins (0, 3, 45, 46) are used.
 */
object MosaicoProject {

    const val ID = "mosaico"

    fun create(): Project {
        val board = boardById("esp32s3-devkitc-1")
        fun pinId(label: String, side: Char): String =
            board.pins.first { it.label == label && it.id.contains("@$side") }.id
        fun gpio(n: Int) = PinRef(BOARD_INSTANCE, "GPIO$n")
        val board5v = PinRef(BOARD_INSTANCE, pinId("5V", 'L'))
        val board3v3 = PinRef(BOARD_INSTANCE, pinId("3V3", 'L'))
        val boardGndL = PinRef(BOARD_INSTANCE, pinId("GND", 'L'))
        val boardGndR = PinRef(BOARD_INSTANCE, pinId("GND", 'R'))
        fun p(inst: String, pin: String) = PinRef(inst, pin)

        val red = "#D32F2F"; val orange = "#FB8C00"; val black = "#212121"
        val yellow = "#FDD835"; val green = "#43A047"; val blue = "#1E88E5"; val purple = "#8E24AA"; val white = "#FAFAFA"
        var n = 0
        fun w(a: PinRef, b: PinRef, color: String) = Wire("m${++n}", a, b, color)

        val wires = listOf(
            // Power: battery tile feeds the 5 V loads and the board's 5 V input
            w(p("bat", "5V"), board5v, red),
            w(p("bat", "5V"), p("pir", "VCC"), red),
            w(p("bat", "5V"), p("strip", "VCC"), red),
            // Ground: everything returns to the battery tile / board GND
            w(p("bat", "GND"), boardGndL, black),
            w(p("bat", "GND"), p("pir", "GND"), black),
            w(p("bat", "GND"), p("strip", "GND"), black),
            w(p("bat", "GND"), p("screen", "GND"), black),
            w(p("bat", "GND"), p("cam", "GND"), black),
            w(boardGndR, p("rdiv", "B"), black),
            // 3.3 V: display, camera, top of the LDR divider
            w(board3v3, p("screen", "VCC"), orange),
            w(board3v3, p("cam", "VCC"), orange),
            w(board3v3, p("ldr", "A"), orange),
            // Light sensor divider into ADC1 (GPIO1)
            w(p("ldr", "B"), gpio(1), yellow),
            w(gpio(1), p("rdiv", "A"), yellow),
            // Interaction module
            w(p("pir", "OUT"), gpio(4), green),
            w(p("strip", "DIN"), gpio(48), purple),
            // Display SPI + touch
            w(p("screen", "SCK"), gpio(12), blue),
            w(p("screen", "MOSI"), gpio(11), green),
            w(p("screen", "CS"), gpio(10), yellow),
            w(p("screen", "DC"), gpio(9), purple),
            w(p("screen", "RST"), gpio(14), white),
            w(p("screen", "T_CS"), gpio(15), yellow),
            w(p("screen", "T_IRQ"), gpio(16), green),
            // Camera: shared SPI clock/data, own MISO + CS, own I2C pair
            w(p("cam", "SCK"), gpio(12), blue),
            w(p("cam", "MOSI"), gpio(11), green),
            w(p("cam", "MISO"), gpio(13), purple),
            w(p("cam", "CS"), gpio(17), yellow),
            w(p("cam", "SDA"), gpio(8), green),
            w(p("cam", "SCL"), gpio(18), blue)
        )

        return Project(
            id = ID,
            name = "Mosaico — ESP32-S3 modular demo",
            boardId = board.id,
            boardX = 500f,
            boardY = 540f,
            parts = listOf(
                // Real-mm scale: core board centre, display right, interaction cluster on top, camera bottom right,
                // battery tile left; nothing behind the board and >= 60 dp between neighbours.
                PlacedPart("strip", "neopixel-strip", 500f, 40f),
                PlacedPart("pir", "pir-hcsr501", 500f, 215f),
                PlacedPart("ldr", "ldr", 900f, 215f),
                PlacedPart("rdiv", "resistor-10k", 900f, 380f),
                PlacedPart("screen", "touch-display", 880f, 540f),
                PlacedPart("cam", "camera-ov2640-spi", 900f, 1090f),
                PlacedPart("bat", "battery-tile", 60f, 800f)
            ),
            wires = wires,
            microPythonCode = MosaicoScript.MICROPYTHON,
            layoutVersion = SHIPPED_LAYOUT_VERSION
        )
    }
}
