package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.PartDef

/**
 * APPEARANCE ONLY. Colours and crude shapes for the functional Phase 1
 * renderer. Nothing electrical lives here — the Antigravity polish pass can
 * replace this whole file (and the renderer that reads it) without touching
 * Boards.kt / Parts.kt / the validation engine.
 */

enum class ShapeKind { RECT, ROUND, STRIP, BOARD, BREADBOARD }

data class PartAppearance(
    /** ARGB fill colour. */
    val fill: Long,
    val shape: ShapeKind = ShapeKind.RECT,
    /** ARGB accent (LED lens, screen, etc.). */
    val accent: Long = 0xFF222222
)

private fun app(fill: Long, shape: ShapeKind = ShapeKind.RECT, accent: Long = 0xFF222222) =
    PartAppearance(fill, shape, accent)

fun appearanceFor(part: PartDef): PartAppearance = when (part.id) {
    "breadboard-830", "breadboard-400" -> app(0xFFF5F0E6, ShapeKind.BREADBOARD)
    "led-red" -> app(0xFFB71C1C, ShapeKind.ROUND, 0xFFFF5252)
    "led-green" -> app(0xFF1B5E20, ShapeKind.ROUND, 0xFF69F0AE)
    "led-blue" -> app(0xFF0D47A1, ShapeKind.ROUND, 0xFF448AFF)
    "led-yellow" -> app(0xFFF9A825, ShapeKind.ROUND, 0xFFFFFF8D)
    "led-rgb" -> app(0xFFECEFF1, ShapeKind.ROUND, 0xFF90A4AE)
    "neopixel-strip" -> app(0xFF263238, ShapeKind.STRIP, 0xFFFF4081)
    "oled-ssd1306" -> app(0xFF102027, ShapeKind.RECT, 0xFF80DEEA)
    "tft-st7735" -> app(0xFF102027, ShapeKind.RECT, 0xFF4FC3F7)
    "lcd-1602-i2c" -> app(0xFF1B5E20, ShapeKind.RECT, 0xFFC5E1A5)
    "max7219-matrix" -> app(0xFF212121, ShapeKind.RECT, 0xFFFF1744)
    "servo-sg90" -> app(0xFF1565C0, ShapeKind.RECT, 0xFFFFCA28)
    "battery-9v" -> app(0xFF37474F, ShapeKind.RECT, 0xFFFF7043)
    "battery-tile" -> app(0xFFEF6C00, ShapeKind.RECT, 0xFFFFE0B2)
    "camera-ov2640-spi" -> app(0xFF1A237E, ShapeKind.ROUND, 0xFF90CAF9)
    "touch-display" -> app(0xFF102027, ShapeKind.RECT, 0xFF4FC3F7)
    "mb102" -> app(0xFFFFFFFF, ShapeKind.RECT, 0xFFD32F2F)
    else -> when (part.category) {
        "Sensors" -> app(0xFF2E7D32)
        "Actuators" -> app(0xFF6A1B9A)
        "Displays" -> app(0xFF37474F)
        "Power" -> app(0xFFEF6C00)
        "Input" -> app(0xFF00838F)
        "Passives" -> app(0xFF8D6E63)
        "Modules" -> app(0xFF283593)
        else -> app(0xFF607D8B)
    }
}

fun boardAppearance(board: BoardDef): PartAppearance = when {
    board.chip.startsWith("ESP32-S3") -> app(0xFF4A148C, ShapeKind.BOARD)
    board.chip.startsWith("ESP32-S2") -> app(0xFF00695C, ShapeKind.BOARD)
    board.chip.startsWith("ESP32-C") -> app(0xFFB71C1C, ShapeKind.BOARD)
    board.chip.startsWith("ESP32-H2") -> app(0xFF33691E, ShapeKind.BOARD)
    else -> app(0xFF1A237E, ShapeKind.BOARD) // classic ESP32 blue
}

/** Wire colours offered in the palette, hex strings as stored on Wire. */
val WIRE_PALETTE: List<String> = listOf(
    "#D32F2F", // red — power
    "#212121", // black — ground
    "#FB8C00", // orange — 3.3 V
    "#FDD835", // yellow — signal
    "#43A047", // green
    "#1E88E5", // blue
    "#8E24AA", // purple
    "#FAFAFA"  // white
)

/** Default wire colour by the pin you start from, following bench convention. */
fun defaultWireColor(roleVolts: Pair<String, Double>): String {
    val (role, volts) = roleVolts
    return when {
        role == "GROUND" -> "#212121"
        volts >= 4.5 -> "#D32F2F"
        volts >= 3.0 -> "#FB8C00"
        else -> "#FDD835"
    }
}
