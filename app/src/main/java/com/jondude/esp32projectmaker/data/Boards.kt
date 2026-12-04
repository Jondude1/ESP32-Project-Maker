package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.BoardPinDef
import com.jondude.esp32projectmaker.model.Caps
import com.jondude.esp32projectmaker.model.PinRole
import com.jondude.esp32projectmaker.model.PinSide

/**
 * Pin-accurate board definitions. GPIO numbers, capabilities (ADC/DAC/touch/
 * bus defaults), input-only and strapping flags follow the Espressif
 * datasheets and the Arduino core pin mappings for each chip.
 */

private fun gpioPin(
    gpio: Int, side: PinSide, index: Int, caps: Set<String>,
    inputOnly: Boolean = false, strapping: Boolean = false, note: String? = null,
    label: String = "GPIO$gpio"
) = BoardPinDef(
    id = "GPIO$gpio", label = label, gpio = gpio, side = side, index = index,
    role = PinRole.IO, volts = 3.3, maxVolts = 3.6,
    inputOnly = inputOnly, strapping = strapping, capabilities = caps, note = note
)

/** Rail/reset pins. Ids embed side+index ("3V3@L0") so boards with several
 *  GND/3V3 pins never collide; labels stay silkscreen-clean. */
private fun rail(side: PinSide, index: Int, kind: String): BoardPinDef {
    val id = "$kind@${side.name.first()}$index"
    return when (kind) {
        "3V3" -> BoardPinDef(id, "3V3", null, side, index, PinRole.POWER_OUT, volts = 3.3, maxVolts = 3.6)
        "5V" -> BoardPinDef(id, "5V", null, side, index, PinRole.POWER_OUT, volts = 5.0, maxVolts = 12.0, minVolts = 4.5,
            note = "On the real board this pin is the 5 V rail: it can power the board, and when the board is on USB it " +
                "supplies 5 V. The sim models the board as powered (like its 3.3 V rail), so the pin supplies 5 V here.")
        "VIN" -> BoardPinDef(id, "VIN", null, side, index, PinRole.POWER_OUT, volts = 5.0, maxVolts = 12.0, minVolts = 4.5,
            note = "On the real board this pin is the 5 V rail: it can power the board, and when the board is on USB it " +
                "supplies 5 V. The sim models the board as powered (like its 3.3 V rail), so the pin supplies 5 V here.")
        "GND" -> BoardPinDef(id, "GND", null, side, index, PinRole.GROUND, volts = 0.0, maxVolts = 30.0)
        "EN" -> BoardPinDef(id, "EN", null, side, index, PinRole.INPUT, volts = 3.3, maxVolts = 3.6,
            note = "Chip enable / reset. Pulled up on the board; leave unconnected in normal use.")
        else -> error("unknown rail $kind")
    }
}

/** ESP32 (original) capabilities by GPIO number. */
private fun esp32Caps(g: Int): Set<String> {
    val c = mutableSetOf(Caps.PWM)
    when (g) {
        32, 33, 34, 35, 36, 39 -> c += Caps.ADC1
        0, 2, 4, 12, 13, 14, 15, 25, 26, 27 -> c += Caps.ADC2
    }
    if (g == 25 || g == 26) c += Caps.DAC
    if (g in setOf(0, 2, 4, 12, 13, 14, 15, 27, 32, 33)) c += Caps.TOUCH
    if (g == 1) c += Caps.UART0_TX
    if (g == 3) c += Caps.UART0_RX
    if (g == 21) c += Caps.I2C_SDA
    if (g == 22) c += Caps.I2C_SCL
    if (g == 23) c += Caps.SPI_MOSI
    if (g == 19) c += Caps.SPI_MISO
    if (g == 18) c += Caps.SPI_SCK
    if (g == 5) c += Caps.SPI_CS
    return c
}

private fun esp32Pin(g: Int, side: PinSide, index: Int): BoardPinDef {
    val inputOnly = g in setOf(34, 35, 36, 39)
    val strapping = g in setOf(0, 2, 12, 15)
    val note = when {
        inputOnly -> "Input-only pin: no output driver and no internal pull-up/pull-down on the ESP32."
        g == 12 -> "Strapping pin: must be LOW at reset, or the flash voltage is set wrong and the chip may not boot."
        g == 0 -> "Strapping pin: must be HIGH at reset for normal boot (LOW enters download mode)."
        g == 2 -> "Strapping pin: must be LOW/floating at reset to boot from flash."
        g == 15 -> "Strapping pin: HIGH at reset enables boot logging on UART0."
        g == 5 -> "Strapping pin (minor): affects SDIO timing at reset; usually safe as an output after boot."
        else -> null
    }
    val label = when (g) {
        36 -> "VP (36)"; 39 -> "VN (39)"; 1 -> "TX0 (1)"; 3 -> "RX0 (3)"
        17 -> "TX2 (17)"; 16 -> "RX2 (16)"; else -> "GPIO$g"
    }
    return gpioPin(g, side, index, esp32Caps(g), inputOnly, strapping || g == 5, note, label)
}

private fun flashPin(g: Int, side: PinSide, index: Int) = BoardPinDef(
    id = "GPIO$g", label = "GPIO$g", gpio = g, side = side, index = index,
    role = PinRole.IO, volts = 3.3, maxVolts = 3.6,
    capabilities = setOf(Caps.RESERVED),
    note = "Connected to the internal SPI flash on this board — do not use."
)

/** The classic 30-pin ESP32 dev-kit layout (DevKitC V4 / DOIT-style). */
private fun esp32Devkit30(wrover: Boolean): List<BoardPinDef> {
    val leftGpio = listOf(36, 39, 34, 35, 32, 33, 25, 26, 27, 14, 12, 13)
    val rightGpio = listOf(1, 3, 23, 22, 21, 19, 18, 5, 17, 16, 4, 2, 15)
    val pins = mutableListOf<BoardPinDef>()
    pins += rail(PinSide.LEFT, 0, "EN")
    leftGpio.forEachIndexed { i, g -> pins += esp32Pin(g, PinSide.LEFT, i + 1) }
    pins += rail(PinSide.LEFT, 13, "GND")
    pins += rail(PinSide.LEFT, 14, "VIN")
    pins += rail(PinSide.RIGHT, 0, "3V3")
    pins += rail(PinSide.RIGHT, 1, "GND")
    rightGpio.forEachIndexed { i, g ->
        pins += if (wrover && (g == 16 || g == 17)) {
            BoardPinDef(
                id = "GPIO$g", label = "GPIO$g", gpio = g, side = PinSide.RIGHT, index = i + 2,
                role = PinRole.IO, capabilities = setOf(Caps.RESERVED),
                note = "Used by the WROVER's PSRAM — not available on this board."
            )
        } else esp32Pin(g, PinSide.RIGHT, i + 2)
    }
    return pins
}

private val devkitcV4 = BoardDef(
    id = "esp32-devkitc-v4",
    name = "ESP32 DevKitC V4",
    chip = "ESP32 (WROOM-32)",
    description = "The classic 30-pin ESP32 dev board. Dual-core Xtensa, Wi-Fi + Bluetooth, DAC on GPIO25/26.",
    railLimitMa = 500,
    widthMm = 27.9f, lengthMm = 44f,
    pins = esp32Devkit30(wrover = false)
)

private val wroverKit = BoardDef(
    id = "esp32-wrover-kit",
    name = "ESP32-WROVER-KIT",
    chip = "ESP32 (WROVER, +PSRAM)",
    description = "WROVER module with 8 MB PSRAM. GPIO16/17 are consumed by PSRAM and are not usable.",
    railLimitMa = 500,
    widthMm = 27.9f, lengthMm = 44f,
    pins = esp32Devkit30(wrover = true)
)

private val nodemcu32s = BoardDef(
    id = "nodemcu-32s",
    name = "NodeMCU-32S",
    chip = "ESP32 (WROOM-32)",
    description = "38-pin ESP32 board. Exposes the SD/flash pins (GPIO6–11) — they are wired to the flash chip and must not be used.",
    railLimitMa = 500,
    widthMm = 25.5f, lengthMm = 55f,
    pins = buildList {
        add(rail(PinSide.LEFT, 0, "EN"))
        listOf(36, 39, 34, 35, 32, 33, 25, 26, 27, 14, 12, 13).forEachIndexed { i, g -> add(esp32Pin(g, PinSide.LEFT, i + 1)) }
        listOf(9, 10, 11, 6).forEachIndexed { i, g -> add(flashPin(g, PinSide.LEFT, i + 13)) }
        add(rail(PinSide.LEFT, 17, "GND"))
        add(rail(PinSide.LEFT, 18, "VIN"))
        add(rail(PinSide.RIGHT, 0, "3V3"))
        add(rail(PinSide.RIGHT, 1, "GND"))
        listOf(1, 3, 23, 22, 21, 19, 18, 5, 17, 16, 4, 0, 2, 15).forEachIndexed { i, g -> add(esp32Pin(g, PinSide.RIGHT, i + 2)) }
        listOf(7, 8).forEachIndexed { i, g -> add(flashPin(g, PinSide.RIGHT, i + 16)) }
        add(rail(PinSide.RIGHT, 18, "GND"))
    }
)

/** ESP32-S3 capabilities by GPIO. */
private fun s3Caps(g: Int): Set<String> {
    val c = mutableSetOf(Caps.PWM)
    if (g in 1..10) c += Caps.ADC1
    if (g in 11..20) c += Caps.ADC2
    if (g in 1..14) c += Caps.TOUCH
    if (g == 43) c += Caps.UART0_TX
    if (g == 44) c += Caps.UART0_RX
    if (g == 8) c += Caps.I2C_SDA
    if (g == 9) c += Caps.I2C_SCL
    if (g == 11) c += Caps.SPI_MOSI
    if (g == 13) c += Caps.SPI_MISO
    if (g == 12) c += Caps.SPI_SCK
    if (g == 10) c += Caps.SPI_CS
    if (g == 19 || g == 20) c += Caps.USB
    return c
}

private fun s3Pin(g: Int, side: PinSide, index: Int): BoardPinDef {
    val strapping = g in setOf(0, 3, 45, 46)
    val note = when (g) {
        0 -> "Strapping pin: HIGH at reset for normal boot."
        3 -> "Strapping pin: controls JTAG source at reset."
        45 -> "Strapping pin: controls flash voltage (VDD_SPI) at reset — must be LOW for 3.3 V flash."
        46 -> "Strapping pin: must be LOW at reset for normal boot."
        19, 20 -> "Native USB D-/D+ — using them as GPIO disables the USB port."
        else -> null
    }
    return gpioPin(g, side, index, s3Caps(g), strapping = strapping, note = note)
}

private val s3Devkit = BoardDef(
    id = "esp32s3-devkitc-1",
    name = "ESP32-S3-DevKitC-1",
    chip = "ESP32-S3 (WROOM-1)",
    description = "Dual-core S3 with vector instructions, native USB, and touch on GPIO1–14. No DAC.",
    railLimitMa = 500,
    widthMm = 28.6f, lengthMm = 65f,
    pins = buildList {
        add(rail(PinSide.LEFT, 0, "3V3"))
        add(rail(PinSide.LEFT, 1, "EN"))
        listOf(4, 5, 6, 7, 15, 16, 17, 18, 8, 3, 46, 9, 10, 11, 12, 13, 14).forEachIndexed { i, g -> add(s3Pin(g, PinSide.LEFT, i + 2)) }
        add(rail(PinSide.LEFT, 19, "GND"))
        add(rail(PinSide.LEFT, 20, "5V"))
        add(rail(PinSide.LEFT, 21, "GND"))
        add(rail(PinSide.RIGHT, 0, "GND"))
        listOf(43, 44, 1, 2, 42, 41, 40, 39, 38, 37, 36, 35, 0, 45, 48, 47, 21, 20, 19).forEachIndexed { i, g -> add(s3Pin(g, PinSide.RIGHT, i + 1)) }
        add(rail(PinSide.RIGHT, 20, "3V3"))
        add(rail(PinSide.RIGHT, 21, "GND"))
    }
)

/** ESP32-S2 capabilities by GPIO. */
private fun s2Caps(g: Int): Set<String> {
    val c = mutableSetOf(Caps.PWM)
    if (g in 1..10) c += Caps.ADC1
    if (g in 11..20) c += Caps.ADC2
    if (g == 17 || g == 18) c += Caps.DAC
    if (g in 1..14) c += Caps.TOUCH
    if (g == 43) c += Caps.UART0_TX
    if (g == 44) c += Caps.UART0_RX
    if (g == 8) c += Caps.I2C_SDA
    if (g == 9) c += Caps.I2C_SCL
    if (g == 19 || g == 20) c += Caps.USB
    return c
}

private val s2Saola = BoardDef(
    id = "esp32s2-saola-1",
    name = "ESP32-S2-Saola-1",
    chip = "ESP32-S2 (WROVER)",
    description = "Single-core S2 with native USB, DAC on GPIO17/18 and touch. Wi-Fi only, no Bluetooth.",
    railLimitMa = 500,
    widthMm = 28.0f, lengthMm = 59f,
    pins = buildList {
        add(rail(PinSide.LEFT, 0, "5V"))
        add(rail(PinSide.LEFT, 1, "GND"))
        add(rail(PinSide.LEFT, 2, "3V3"))
        add(rail(PinSide.LEFT, 3, "EN"))
        (0..15).forEachIndexed { i, g ->
            add(gpioPin(g, PinSide.LEFT, i + 4, s2Caps(g), strapping = g == 0,
                note = if (g == 0) "Strapping pin: HIGH at reset for normal boot." else null))
        }
        add(rail(PinSide.RIGHT, 0, "GND"))
        listOf(16, 17, 18, 19, 20, 21, 26, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 45, 46).forEachIndexed { i, g ->
            add(gpioPin(g, PinSide.RIGHT, i + 1, s2Caps(g), strapping = g in setOf(45, 46),
                note = when (g) {
                    45 -> "Strapping pin: controls flash voltage at reset."
                    46 -> "Strapping pin: must be LOW at reset."
                    else -> null
                }))
        }
    }
)

/** ESP32-C3 capabilities by GPIO. */
private fun c3Caps(g: Int): Set<String> {
    val c = mutableSetOf(Caps.PWM)
    if (g in 0..4) c += Caps.ADC1
    if (g == 5) c += Caps.ADC2
    if (g == 21) c += Caps.UART0_TX
    if (g == 20) c += Caps.UART0_RX
    if (g == 8) c += Caps.I2C_SDA
    if (g == 9) c += Caps.I2C_SCL
    if (g == 10) c += Caps.SPI_MOSI
    if (g == 9) c += Caps.SPI_MISO
    if (g == 8) c += Caps.SPI_SCK
    if (g == 18 || g == 19) c += Caps.USB
    return c
}

private fun c3Pin(g: Int, side: PinSide, index: Int): BoardPinDef {
    val strapping = g in setOf(2, 8, 9)
    val note = when (g) {
        2 -> "Strapping pin: must be HIGH/floating at reset."
        8 -> "Strapping pin: must be HIGH at reset to boot."
        9 -> "Strapping pin: LOW at reset enters download mode (it's the BOOT button pin)."
        18, 19 -> "Native USB D-/D+."
        else -> null
    }
    return gpioPin(g, side, index, c3Caps(g), strapping = strapping, note = note)
}

private val c3Devkit = BoardDef(
    id = "esp32c3-devkitm-1",
    name = "ESP32-C3-DevKitM-1",
    chip = "ESP32-C3 (MINI-1)",
    description = "RISC-V single-core with Wi-Fi + BLE 5. Small GPIO count, native USB console.",
    railLimitMa = 500,
    widthMm = 25.4f, lengthMm = 44f,
    pins = buildList {
        add(rail(PinSide.LEFT, 0, "EN"))
        add(rail(PinSide.LEFT, 1, "3V3"))
        (0..10).forEachIndexed { i, g -> add(c3Pin(g, PinSide.LEFT, i + 2)) }
        add(rail(PinSide.LEFT, 13, "GND"))
        add(rail(PinSide.LEFT, 14, "5V"))
        add(rail(PinSide.RIGHT, 0, "GND"))
        add(c3Pin(21, PinSide.RIGHT, 1))
        add(c3Pin(20, PinSide.RIGHT, 2))
        add(c3Pin(19, PinSide.RIGHT, 3))
        add(c3Pin(18, PinSide.RIGHT, 4))
        add(rail(PinSide.RIGHT, 5, "GND"))
        add(rail(PinSide.RIGHT, 6, "3V3"))
        add(rail(PinSide.RIGHT, 7, "GND"))
        add(rail(PinSide.RIGHT, 8, "GND"))
        add(rail(PinSide.RIGHT, 9, "3V3"))
        add(rail(PinSide.RIGHT, 10, "GND"))
        add(rail(PinSide.RIGHT, 11, "GND"))
        add(rail(PinSide.RIGHT, 12, "3V3"))
        add(rail(PinSide.RIGHT, 13, "GND"))
        add(rail(PinSide.RIGHT, 14, "GND"))
    }
)

/** ESP32-C6 capabilities by GPIO. */
private fun c6Caps(g: Int): Set<String> {
    val c = mutableSetOf(Caps.PWM)
    if (g in 0..6) c += Caps.ADC1
    if (g == 16) c += Caps.UART0_TX
    if (g == 17) c += Caps.UART0_RX
    if (g == 8) c += Caps.I2C_SDA
    if (g == 9) c += Caps.I2C_SCL
    if (g == 18 || g == 19) c += Caps.USB
    return c
}

private val c6Devkit = BoardDef(
    id = "esp32c6-devkitc-1",
    name = "ESP32-C6-DevKitC-1",
    chip = "ESP32-C6 (WROOM-1)",
    description = "RISC-V with Wi-Fi 6, BLE 5, Zigbee/Thread radios. Strapping pins: GPIO0/4/5/8/9/15.",
    railLimitMa = 500,
    widthMm = 28.0f, lengthMm = 53f,
    pins = buildList {
        add(rail(PinSide.LEFT, 0, "3V3"))
        add(rail(PinSide.LEFT, 1, "EN"))
        (0..13).forEachIndexed { i, g ->
            add(gpioPin(g, PinSide.LEFT, i + 2, c6Caps(g), strapping = g in setOf(0, 4, 5, 8, 9),
                note = if (g in setOf(0, 4, 5, 8, 9)) "Strapping pin on the C6 — its level at reset affects boot/flash configuration." else null))
        }
        add(rail(PinSide.LEFT, 16, "GND"))
        add(rail(PinSide.LEFT, 17, "5V"))
        add(rail(PinSide.RIGHT, 0, "GND"))
        listOf(30, 29, 28, 27, 26, 25, 24, 23, 22, 21, 20, 19, 18, 17, 16, 15).forEachIndexed { i, g ->
            add(gpioPin(g, PinSide.RIGHT, i + 1, c6Caps(g), strapping = g == 15,
                note = if (g == 15) "Strapping pin: controls JTAG source at reset on the C6." else null))
        }
        add(rail(PinSide.RIGHT, 17, "3V3"))
    }
)

/** ESP32-H2 capabilities by GPIO. */
private fun h2Caps(g: Int): Set<String> {
    val c = mutableSetOf(Caps.PWM)
    if (g in 1..5) c += Caps.ADC1
    if (g == 24) c += Caps.UART0_TX
    if (g == 23) c += Caps.UART0_RX
    if (g == 8) c += Caps.I2C_SDA
    if (g == 9) c += Caps.I2C_SCL
    return c
}

private val h2Devkit = BoardDef(
    id = "esp32h2-devkitm-1",
    name = "ESP32-H2-DevKitM-1",
    chip = "ESP32-H2",
    description = "RISC-V with BLE 5 + 802.15.4 (Thread/Zigbee). No Wi-Fi. Strapping pins: GPIO8/9/25.",
    railLimitMa = 500,
    widthMm = 25.4f, lengthMm = 44f,
    pins = buildList {
        add(rail(PinSide.LEFT, 0, "EN"))
        add(rail(PinSide.LEFT, 1, "3V3"))
        listOf(0, 1, 2, 3, 4, 5, 8, 9, 10, 11, 12).forEachIndexed { i, g ->
            add(gpioPin(g, PinSide.LEFT, i + 2, h2Caps(g), strapping = g in setOf(8, 9),
                note = if (g in setOf(8, 9)) "Strapping pin on the H2." else null))
        }
        add(rail(PinSide.LEFT, 13, "GND"))
        add(rail(PinSide.LEFT, 14, "5V"))
        add(rail(PinSide.RIGHT, 0, "GND"))
        listOf(27, 26, 25, 24, 23, 22, 14, 13).forEachIndexed { i, g ->
            add(gpioPin(g, PinSide.RIGHT, i + 1, h2Caps(g), strapping = g == 25,
                note = if (g == 25) "Strapping pin: must be LOW at reset on the H2." else null))
        }
        add(rail(PinSide.RIGHT, 9, "GND"))
        add(rail(PinSide.RIGHT, 10, "3V3"))
        add(rail(PinSide.RIGHT, 11, "GND"))
        add(rail(PinSide.RIGHT, 12, "GND"))
        add(rail(PinSide.RIGHT, 13, "3V3"))
        add(rail(PinSide.RIGHT, 14, "GND"))
    }
)

private val xiaoC3 = BoardDef(
    id = "xiao-esp32c3",
    name = "Seeed XIAO ESP32C3",
    chip = "ESP32-C3",
    description = "Tiny 11-pin XIAO board. D0–D10 map to GPIO2–10/20/21.",
    railLimitMa = 350,
    widthMm = 17.8f, lengthMm = 20.5f,
    pins = buildList {
        val left = listOf(2 to "D0", 3 to "D1", 4 to "D2", 5 to "D3", 6 to "D4", 7 to "D5", 21 to "D6")
        left.forEachIndexed { i, (g, d) ->
            val caps = c3Caps(g) + when (g) { 6 -> setOf(Caps.I2C_SDA); 7 -> setOf(Caps.I2C_SCL); else -> emptySet() }
            add(gpioPin(g, PinSide.LEFT, i, caps, strapping = g in setOf(2, 8, 9), label = "$d ($g)"))
        }
        add(rail(PinSide.RIGHT, 0, "5V"))
        add(rail(PinSide.RIGHT, 1, "GND"))
        add(rail(PinSide.RIGHT, 2, "3V3"))
        listOf(10 to "D10", 9 to "D9", 8 to "D8", 20 to "D7").forEachIndexed { i, (g, d) ->
            val caps = c3Caps(g) + when (g) { 10 -> setOf(Caps.SPI_MOSI); 9 -> setOf(Caps.SPI_MISO); 8 -> setOf(Caps.SPI_SCK); else -> emptySet() }
            add(gpioPin(g, PinSide.RIGHT, i + 3, caps, strapping = g in setOf(8, 9), label = "$d ($g)"))
        }
    }
)

private val xiaoS3 = BoardDef(
    id = "xiao-esp32s3",
    name = "Seeed XIAO ESP32S3",
    chip = "ESP32-S3",
    description = "Tiny XIAO with the S3: native USB, D0–D10 map to GPIO1–9/43/44.",
    railLimitMa = 350,
    widthMm = 17.8f, lengthMm = 20.5f,
    pins = buildList {
        val left = listOf(1 to "D0", 2 to "D1", 3 to "D2", 4 to "D3", 5 to "D4", 6 to "D5", 43 to "D6")
        left.forEachIndexed { i, (g, d) ->
            val caps = s3Caps(g) + when (g) { 5 -> setOf(Caps.I2C_SDA); 6 -> setOf(Caps.I2C_SCL); else -> emptySet() }
            add(gpioPin(g, PinSide.LEFT, i, caps, strapping = g == 3, label = "$d ($g)"))
        }
        add(rail(PinSide.RIGHT, 0, "5V"))
        add(rail(PinSide.RIGHT, 1, "GND"))
        add(rail(PinSide.RIGHT, 2, "3V3"))
        listOf(9 to "D10", 8 to "D9", 7 to "D8", 44 to "D7").forEachIndexed { i, (g, d) ->
            val caps = s3Caps(g) + when (g) { 9 -> setOf(Caps.SPI_MOSI); 8 -> setOf(Caps.SPI_MISO); 7 -> setOf(Caps.SPI_SCK); else -> emptySet() }
            add(gpioPin(g, PinSide.RIGHT, i + 3, caps, label = "$d ($g)"))
        }
    }
)

val ALL_BOARDS: List<BoardDef> = listOf(
    devkitcV4, nodemcu32s, wroverKit, s3Devkit, s2Saola,
    c3Devkit, c6Devkit, h2Devkit, xiaoC3, xiaoS3
)

fun boardById(id: String): BoardDef = ALL_BOARDS.firstOrNull { it.id == id } ?: devkitcV4
