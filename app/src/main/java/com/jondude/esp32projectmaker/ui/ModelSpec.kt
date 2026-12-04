package com.jondude.esp32projectmaker.ui

import com.jondude.esp32projectmaker.data.DetailKind
import com.jondude.esp32projectmaker.data.PartAppearance
import com.jondude.esp32projectmaker.data.appearanceFor
import com.jondude.esp32projectmaker.data.boardAppearance
import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.PartDef

/**
 * Pure-Kotlin drawing primitives shared by selector thumbnails, the bench renderer,
 * and host-side evidence image rendering. No Compose or Android imports.
 *
 * All coordinates are fractions of the rendered body (fx/fw of body width,
 * fy/fh of body height). Colours are 32-bit ARGB stored in Long.
 */

enum class Align { LEFT, CENTER, RIGHT }

sealed interface DrawPrim {
    /** Rounded rectangle; [corner] is a fraction of min(rw, rh); [strokeWidthFrac] of min(bodyW, bodyH). */
    data class RRect(
        val fx: Float,
        val fy: Float,
        val fw: Float,
        val fh: Float,
        val corner: Float,
        val fill: Long,
        val stroke: Long? = null,
        val strokeWidthFrac: Float = 0.01f
    ) : DrawPrim

    /** Circle; [fr] is radius as a fraction of min(bodyW, bodyH). */
    data class Circ(
        val fcx: Float,
        val fcy: Float,
        val fr: Float,
        val fill: Long,
        val stroke: Long? = null
    ) : DrawPrim

    /** Line segment; [widthFrac] is stroke width as a fraction of min(bodyW, bodyH). */
    data class LineP(
        val fx1: Float,
        val fy1: Float,
        val fx2: Float,
        val fy2: Float,
        val color: Long,
        val widthFrac: Float
    ) : DrawPrim

    /** Text anchored horizontally by [align] and vertically centred on [fy]; [sizeFrac] of body height. */
    data class TextP(
        val fx: Float,
        val fy: Float,
        val sizeFrac: Float,
        val text: String,
        val color: Long,
        val bold: Boolean = false,
        val align: Align = Align.CENTER
    ) : DrawPrim

    /** Filled polygon in body fraction coordinates. */
    data class PolyP(
        val points: List<Pair<Float, Float>>,
        val fill: Long
    ) : DrawPrim
}

private const val TRANSPARENT = 0x00000000L

private fun withAlpha(argb: Long, alphaByte: Int): Long =
    ((alphaByte.toLong() and 0xFFL) shl 24) or (argb and 0x00FFFFFFL)

/** Deterministic visual model for a placed or listed part. */
fun partModelSpec(def: PartDef): List<DrawPrim> {
    val a = appearanceFor(def)
    return when (a.detail) {
        DetailKind.BOARD_PCB -> listOf(
            DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, withAlpha(a.tertiary, 0x44)),
            DrawPrim.RRect(0.30f, 0.08f, 0.40f, 0.24f, 0.06f, a.secondary)
        )

        DetailKind.BREADBOARD -> breadboardPrims(a)
        DetailKind.LED_DOME -> ledDomePrims(a)
        DetailKind.NEOPIXEL_STRIP -> neopixelStripPrims(a)
        DetailKind.OLED_DISPLAY -> oledDisplayPrims(a)
        DetailKind.TFT_DISPLAY -> tftDisplayPrims(a, touch = false)
        DetailKind.TOUCH_DISPLAY -> tftDisplayPrims(a, touch = true)
        DetailKind.LCD_DISPLAY -> lcdDisplayPrims(a)
        DetailKind.MATRIX_DISPLAY -> matrixDisplayPrims(a)
        DetailKind.SEGMENT_DISPLAY -> segmentDisplayPrims(a)
        DetailKind.CAMERA -> cameraPrims(a)
        DetailKind.DHT_SENSOR -> dhtSensorPrims(a)
        DetailKind.PIR_SENSOR -> pirSensorPrims(a)
        DetailKind.ULTRASONIC -> ultrasonicPrims(a)
        DetailKind.GAS_SENSOR -> gasSensorPrims(a)
        DetailKind.SOIL_SENSOR -> soilSensorPrims(a)
        DetailKind.TEMP_PROBE -> tempProbePrims(a)
        DetailKind.IR_RECEIVER -> irReceiverPrims(a)
        DetailKind.RFID_READER -> rfidReaderPrims(a)
        DetailKind.MODULE_PCB -> modulePcbPrims(a, def.name)
        DetailKind.PCA9685 -> pca9685Prims(a)
        DetailKind.SERVO -> when (def.id) {
            "servo-mg996r" -> mg996rPrims(a)
            "servo-mg90s" -> mg90sPrims(a)
            else -> servoPrims(a, def.id)
        }
        DetailKind.STEPPER -> stepperPrims(a)
        DetailKind.DC_MOTOR -> dcMotorPrims(a)
        DetailKind.MOTOR_DRIVER -> motorDriverPrims(a)
        DetailKind.RELAY_MODULE -> relayModulePrims(a, def.id)
        DetailKind.SOLENOID -> solenoidPrims(a)
        DetailKind.BUZZER -> buzzerPrims(a)
        DetailKind.RESISTOR -> resistorPrims(a, def.id)
        DetailKind.POTENTIOMETER -> potentiometerPrims(a)
        DetailKind.CAPACITOR -> capacitorPrims(a)
        DetailKind.DIODE -> diodePrims(a)
        DetailKind.TRANSISTOR -> transistorPrims(a)
        DetailKind.BUTTON -> buttonPrims(a)
        DetailKind.TOGGLE_SWITCH -> toggleSwitchPrims(a)
        DetailKind.ROTARY_ENCODER -> rotaryEncoderPrims(a)
        DetailKind.KEYPAD -> keypadPrims(a)
        DetailKind.JOYSTICK -> joystickPrims(a)
        DetailKind.REED_SWITCH -> reedSwitchPrims(a)
        DetailKind.BATTERY_9V -> battery9vPrims(a)
        DetailKind.BATTERY_CELL -> batteryCellPrims(a)
        DetailKind.BATTERY_TILE -> batteryTilePrims(a)
        DetailKind.POWER_MODULE -> powerModulePrims(a)
        DetailKind.BENCH_PSU -> psuPrims(a)
        DetailKind.SD_MODULE -> sdModulePrims(a)
        DetailKind.LEVEL_SHIFTER -> levelShifterPrims(a)
        DetailKind.CABLE -> cablePrims(a)
        DetailKind.TOF_SENSOR -> tofSensorPrims(a)
        DetailKind.GESTURE_SENSOR -> gestureSensorPrims(a)
        DetailKind.MMWAVE_SENSOR -> mmwaveSensorPrims(a)
        DetailKind.MIC_MODULE -> micModulePrims(a)
        DetailKind.GENERIC -> genericPrims(a, def.name)
    }
}

/** Deterministic visual model for an ESP32 development board PCB (pins drawn separately by renderers). */
fun boardModelSpec(board: BoardDef): List<DrawPrim> {
    val a = boardAppearance(board)
    val edgeStroke = withAlpha(a.tertiary, 0x44)
    val silkFaint = withAlpha(a.tertiary, 0x55)
    val traceFaint = withAlpha(a.tertiary, 0x38)
    return listOf(
        // PCB substrate
        DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, edgeStroke, 0.015f),
        // Inset silkscreen border
        DrawPrim.RRect(0.05f, 0.03f, 0.90f, 0.94f, 0.04f, TRANSPARENT, silkFaint, 0.012f),
        // PCB antenna hatch at top above shield can
        DrawPrim.LineP(0.34f, 0.035f, 0.66f, 0.035f, silkFaint, 0.012f),
        // Metallic RF shield can
        DrawPrim.RRect(0.30f, 0.06f, 0.40f, 0.24f, 0.06f, a.secondary, 0xFF78909C, 0.014f),
        // Inner brushed label area on can
        DrawPrim.RRect(0.33f, 0.09f, 0.34f, 0.18f, 0.04f, 0xFFAEB6BE),
        // Chip designation on module can
        DrawPrim.TextP(0.50f, 0.18f, 0.024f, board.chip, 0xFF37474F, bold = true),
        // Silkscreen trace detail below can
        DrawPrim.LineP(0.28f, 0.38f, 0.72f, 0.38f, traceFaint, 0.012f),
        // Board name silkscreen above USB
        DrawPrim.TextP(0.50f, 0.84f, 0.028f, board.name, a.tertiary, bold = true),
        // Reset & boot tact buttons flanking USB
        DrawPrim.Circ(0.30f, 0.90f, 0.045f, 0xFF263238, 0xFFC0C6CC),
        DrawPrim.Circ(0.70f, 0.90f, 0.045f, 0xFF263238, 0xFFC0C6CC),
        // USB receptacle shell + cavity
        DrawPrim.RRect(0.42f, 0.94f, 0.16f, 0.06f, 0.15f, 0xFFC0C6CC, 0xFF78909C, 0.012f),
        DrawPrim.RRect(0.45f, 0.955f, 0.10f, 0.035f, 0.15f, 0xFF263238)
    )
}

// ---------------------------------------------------------------- Part recipes

private fun breadboardPrims(a: PartAppearance): List<DrawPrim> = buildList {
    add(DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFFD6CEBE, 0.015f))
    // Power rails: red (+) and blue (−) top & bottom
    add(DrawPrim.RRect(0.05f, 0.11f, 0.90f, 0.035f, 0.5f, a.tertiary))
    add(DrawPrim.RRect(0.05f, 0.19f, 0.90f, 0.035f, 0.5f, a.secondary))
    add(DrawPrim.RRect(0.05f, 0.775f, 0.90f, 0.035f, 0.5f, a.secondary))
    add(DrawPrim.RRect(0.05f, 0.855f, 0.90f, 0.035f, 0.5f, a.tertiary))
    // Centre DIP channel groove
    add(DrawPrim.LineP(0.04f, 0.50f, 0.96f, 0.50f, 0xFFBDB5A5, 0.04f))
    // Suggestive tie-point holes (5 columns x 3 rows in the middle band)
    val rows = listOf(0.32f, 0.42f, 0.64f)
    for (fy in rows) {
        for (c in 0 until 5) {
            val fx = 0.16f + c * 0.17f
            add(DrawPrim.Circ(fx, fy, 0.026f, 0xFF5D574F))
        }
    }
}

private fun ledDomePrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.LineP(0.38f, 0.66f, 0.38f, 0.98f, a.tertiary, 0.07f),
    DrawPrim.LineP(0.62f, 0.66f, 0.62f, 0.94f, a.tertiary, 0.07f),
    DrawPrim.RRect(0.14f, 0.56f, 0.72f, 0.14f, 0.25f, a.fill, 0x44000000, 0.02f),
    DrawPrim.Circ(0.50f, 0.42f, 0.35f, a.secondary, a.fill),
    DrawPrim.Circ(0.50f, 0.42f, 0.30f, a.accent),
    DrawPrim.Circ(0.41f, 0.34f, 0.10f, 0x66FFFFFF),
    DrawPrim.Circ(0.38f, 0.31f, 0.04f, 0xAAFFFFFF)
)

private fun neopixelStripPrims(a: PartAppearance): List<DrawPrim> = buildList {
    add(DrawPrim.RRect(0f, 0.08f, 1f, 0.84f, 0.12f, a.fill, 0xFF37474F, 0.04f))
    add(DrawPrim.LineP(0.04f, 0.20f, 0.96f, 0.20f, 0x66C9A227, 0.04f))
    add(DrawPrim.LineP(0.04f, 0.80f, 0.96f, 0.80f, 0x66C9A227, 0.04f))
    for (i in 0 until 5) {
        val cx = 0.14f + 0.18f * i
        add(DrawPrim.RRect(cx - 0.055f, 0.22f, 0.11f, 0.56f, 0.15f, a.secondary, 0xFF90A4AE, 0.03f))
        add(DrawPrim.Circ(cx, 0.50f, 0.18f, a.accent))
    }
}

private fun oledDisplayPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.secondary, 0xFF1565C0, 0.015f),
    DrawPrim.Circ(0.09f, 0.09f, 0.045f, 0xFF101820, 0xFFC9A227),
    DrawPrim.Circ(0.91f, 0.09f, 0.045f, 0xFF101820, 0xFFC9A227),
    DrawPrim.Circ(0.09f, 0.91f, 0.045f, 0xFF101820, 0xFFC9A227),
    DrawPrim.Circ(0.91f, 0.91f, 0.045f, 0xFF101820, 0xFFC9A227),
    DrawPrim.RRect(0.06f, 0.18f, 0.88f, 0.64f, 0.04f, a.tertiary, 0xFF263238, 0.015f),
    DrawPrim.RRect(0.11f, 0.24f, 0.78f, 0.52f, 0.02f, withAlpha(a.accent, 0x33)),
    DrawPrim.RRect(0.32f, 0.82f, 0.36f, 0.10f, 0.10f, 0xFF8D6E63)
)

private fun tftDisplayPrims(a: PartAppearance, touch: Boolean): List<DrawPrim> = buildList {
    add(DrawPrim.RRect(0f, 0f, 1f, 1f, 0.05f, a.secondary, 0xFF263238, 0.015f))
    add(DrawPrim.Circ(0.07f, 0.06f, 0.035f, 0xFF101820, 0xFFC9A227))
    add(DrawPrim.Circ(0.93f, 0.06f, 0.035f, 0xFF101820, 0xFFC9A227))
    add(DrawPrim.Circ(0.07f, 0.94f, 0.035f, 0xFF101820, 0xFFC9A227))
    add(DrawPrim.Circ(0.93f, 0.94f, 0.035f, 0xFF101820, 0xFFC9A227))
    add(DrawPrim.RRect(0.08f, 0.08f, 0.84f, 0.76f, 0.03f, a.tertiary, 0xFF37474F, 0.015f))
    add(DrawPrim.RRect(0.12f, 0.12f, 0.76f, 0.68f, 0.02f, withAlpha(a.accent, 0x22)))
    add(DrawPrim.PolyP(listOf(0.12f to 0.12f, 0.56f to 0.12f, 0.12f to 0.52f), 0x1EFFFFFF))
    add(DrawPrim.RRect(0.28f, 0.88f, 0.44f, 0.08f, 0.15f, 0xFFC0C6CC, 0xFF546E7A, 0.012f))
    if (touch) {
        add(DrawPrim.RRect(0.88f, 0.34f, 0.09f, 0.28f, 0.10f, 0xFFBF6E2E))
    }
}

private fun lcdDisplayPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.05f, a.fill, 0xFF1B5E20, 0.015f),
    DrawPrim.Circ(0.04f, 0.09f, 0.04f, 0xFF101820, 0xFFC9A227),
    DrawPrim.Circ(0.96f, 0.09f, 0.04f, 0xFF101820, 0xFFC9A227),
    DrawPrim.Circ(0.04f, 0.91f, 0.04f, 0xFF101820, 0xFFC9A227),
    DrawPrim.Circ(0.96f, 0.91f, 0.04f, 0xFF101820, 0xFFC9A227),
    DrawPrim.RRect(0.07f, 0.12f, 0.86f, 0.76f, 0.05f, a.tertiary, 0xFF101820, 0.02f),
    DrawPrim.RRect(0.12f, 0.20f, 0.76f, 0.60f, 0.03f, a.accent, 0xFF558B2F, 0.015f),
    DrawPrim.RRect(0.16f, 0.28f, 0.68f, 0.17f, 0.08f, 0x221B5E20),
    DrawPrim.RRect(0.16f, 0.55f, 0.68f, 0.17f, 0.08f, 0x221B5E20)
)

private fun matrixDisplayPrims(a: PartAppearance): List<DrawPrim> = buildList {
    add(DrawPrim.RRect(0f, 0f, 1f, 1f, 0.05f, a.fill, 0xFF424242, 0.015f))
    add(DrawPrim.RRect(0.07f, 0.07f, 0.86f, 0.86f, 0.03f, a.secondary))
    for (r in 0 until 5) {
        for (c in 0 until 5) {
            add(DrawPrim.Circ(0.18f + c * 0.16f, 0.18f + r * 0.16f, 0.055f, a.accent))
        }
    }
}

private fun segmentDisplayPrims(a: PartAppearance): List<DrawPrim> = buildList {
    add(DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF424242, 0.015f))
    add(DrawPrim.RRect(0.06f, 0.14f, 0.88f, 0.72f, 0.04f, a.secondary))
    val digitFill = withAlpha(a.accent, 0x33)
    val digitStroke = withAlpha(a.accent, 0xCC)
    for (i in 0 until 4) {
        val x = 0.105f + i * 0.21f
        add(DrawPrim.RRect(x, 0.24f, 0.15f, 0.52f, 0.12f, digitFill, digitStroke, 0.035f))
        add(DrawPrim.LineP(x + 0.02f, 0.50f, x + 0.13f, 0.50f, digitStroke, 0.035f))
    }
    add(DrawPrim.Circ(0.50f, 0.39f, 0.032f, a.accent))
    add(DrawPrim.Circ(0.50f, 0.61f, 0.032f, a.accent))
}

private fun cameraPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF3949AB, 0.015f),
    DrawPrim.RRect(0.36f, 0.72f, 0.28f, 0.24f, 0.05f, 0xFFBF6E2E),
    DrawPrim.RRect(0.22f, 0.14f, 0.56f, 0.56f, 0.12f, 0xFF1C2228, 0xFF455A64, 0.02f),
    DrawPrim.Circ(0.50f, 0.42f, 0.24f, a.secondary, 0xFF546E7A),
    DrawPrim.Circ(0.50f, 0.42f, 0.14f, withAlpha(a.tertiary, 0x88), a.tertiary),
    DrawPrim.Circ(0.45f, 0.37f, 0.045f, 0x99FFFFFF)
)

private fun dhtSensorPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.08f, a.fill, a.secondary, 0.02f),
    DrawPrim.Circ(0.50f, 0.10f, 0.07f, a.secondary),
    DrawPrim.LineP(0.14f, 0.24f, 0.86f, 0.24f, a.secondary, 0.055f),
    DrawPrim.LineP(0.14f, 0.36f, 0.86f, 0.36f, a.secondary, 0.055f),
    DrawPrim.LineP(0.14f, 0.48f, 0.86f, 0.48f, a.secondary, 0.055f),
    DrawPrim.LineP(0.14f, 0.60f, 0.86f, 0.60f, a.secondary, 0.055f),
    DrawPrim.LineP(0.36f, 0.21f, 0.36f, 0.63f, a.secondary, 0.04f),
    DrawPrim.LineP(0.64f, 0.21f, 0.64f, 0.63f, a.secondary, 0.04f),
    DrawPrim.Circ(0.50f, 0.78f, 0.08f, a.tertiary, a.secondary)
)

private fun pirSensorPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF1B5E20, 0.015f),
    DrawPrim.Circ(0.50f, 0.46f, 0.34f, a.secondary, a.tertiary),
    DrawPrim.Circ(0.50f, 0.46f, 0.22f, TRANSPARENT, a.tertiary),
    DrawPrim.Circ(0.50f, 0.46f, 0.10f, TRANSPARENT, a.tertiary),
    DrawPrim.Circ(0.16f, 0.84f, 0.09f, 0xFFFB8C00, 0xFFC0C6CC),
    DrawPrim.Circ(0.84f, 0.84f, 0.09f, 0xFFFB8C00, 0xFFC0C6CC)
)

private fun ultrasonicPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF0D47A1, 0.015f),
    DrawPrim.Circ(0.24f, 0.50f, 0.36f, a.secondary, a.tertiary),
    DrawPrim.Circ(0.24f, 0.50f, 0.22f, a.tertiary, 0xFF455A64),
    DrawPrim.Circ(0.76f, 0.50f, 0.36f, a.secondary, a.tertiary),
    DrawPrim.Circ(0.76f, 0.50f, 0.22f, a.tertiary, 0xFF455A64),
    DrawPrim.RRect(0.43f, 0.12f, 0.14f, 0.26f, 0.45f, 0xFFC0C6CC, 0xFF78909C, 0.015f),
    DrawPrim.TextP(0.50f, 0.84f, 0.16f, "HC-SR04", 0xFFFFFFFF, bold = true)
)

private fun gasSensorPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF0D47A1, 0.015f),
    DrawPrim.Circ(0.42f, 0.50f, 0.36f, a.secondary, a.tertiary),
    DrawPrim.Circ(0.42f, 0.50f, 0.24f, 0xFFCFD8DC, a.tertiary),
    DrawPrim.LineP(0.26f, 0.50f, 0.58f, 0.50f, a.tertiary, 0.025f),
    DrawPrim.LineP(0.42f, 0.28f, 0.42f, 0.72f, a.tertiary, 0.025f),
    DrawPrim.RRect(0.76f, 0.28f, 0.18f, 0.44f, 0.12f, 0xFF0D47A1, 0xFFC0C6CC, 0.02f),
    DrawPrim.Circ(0.85f, 0.16f, 0.05f, 0xFFEF5350)
)

private fun soilSensorPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.08f, 0f, 0.84f, 0.96f, 0.10f, a.fill, 0xFF37474F, 0.02f),
    DrawPrim.RRect(0.04f, 0.02f, 0.92f, 0.24f, 0.08f, a.secondary, 0xFF546E7A, 0.02f),
    DrawPrim.RRect(0.32f, 0.09f, 0.36f, 0.10f, 0.10f, 0xFF101418),
    DrawPrim.LineP(0.10f, 0.30f, 0.90f, 0.30f, 0xFFFFFFFF, 0.03f),
    DrawPrim.RRect(0.18f, 0.36f, 0.24f, 0.54f, 0.15f, a.secondary, a.tertiary, 0.02f),
    DrawPrim.RRect(0.58f, 0.36f, 0.24f, 0.54f, 0.15f, a.secondary, a.tertiary, 0.02f)
)

private fun tempProbePrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.20f, 0.56f, 0.60f, 0.40f, 0.15f, a.fill, 0xFF424242, 0.02f),
    DrawPrim.RRect(0.24f, 0.04f, 0.52f, 0.56f, 0.35f, a.secondary, a.tertiary, 0.02f),
    DrawPrim.LineP(0.38f, 0.12f, 0.38f, 0.54f, 0xAAFFFFFF, 0.06f)
)

private fun irReceiverPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.08f, a.fill, 0xFF546E7A, 0.02f),
    DrawPrim.RRect(0.20f, 0.16f, 0.60f, 0.60f, 0.10f, a.tertiary, 0xFF78909C, 0.02f),
    DrawPrim.Circ(0.50f, 0.46f, 0.24f, a.secondary, 0xFF424242),
    DrawPrim.Circ(0.44f, 0.40f, 0.06f, 0x44FFFFFF),
    DrawPrim.LineP(0.28f, 0.26f, 0.72f, 0.66f, a.tertiary, 0.03f),
    DrawPrim.LineP(0.72f, 0.26f, 0.28f, 0.66f, a.tertiary, 0.03f)
)

private fun rfidReaderPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.05f, a.fill, 0xFF0D47A1, 0.015f),
    DrawPrim.RRect(0.08f, 0.10f, 0.64f, 0.80f, 0.10f, TRANSPARENT, a.secondary, 0.025f),
    DrawPrim.RRect(0.15f, 0.18f, 0.50f, 0.64f, 0.10f, TRANSPARENT, a.secondary, 0.022f),
    DrawPrim.RRect(0.22f, 0.26f, 0.36f, 0.48f, 0.10f, TRANSPARENT, a.secondary, 0.020f),
    DrawPrim.RRect(0.76f, 0.34f, 0.16f, 0.32f, 0.10f, 0xFF212121),
    DrawPrim.TextP(0.40f, 0.50f, 0.15f, "RFID", a.tertiary, bold = true)
)

private fun modulePcbPrims(a: PartAppearance, name: String): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.08f, a.fill, 0x55FFFFFF, 0.02f),
    DrawPrim.RRect(0.32f, 0.24f, 0.36f, 0.36f, 0.08f, 0xFF212121, 0xFF455A64, 0.02f),
    DrawPrim.LineP(0.24f, 0.34f, 0.32f, 0.34f, 0xFFC0C6CC, 0.035f),
    DrawPrim.LineP(0.24f, 0.50f, 0.32f, 0.50f, 0xFFC0C6CC, 0.035f),
    DrawPrim.LineP(0.68f, 0.34f, 0.76f, 0.34f, 0xFFC0C6CC, 0.035f),
    DrawPrim.LineP(0.68f, 0.50f, 0.76f, 0.50f, 0xFFC0C6CC, 0.035f),
    DrawPrim.Circ(0.16f, 0.24f, 0.06f, 0xFFC0C6CC),
    DrawPrim.Circ(0.84f, 0.24f, 0.06f, 0xFFC0C6CC),
    DrawPrim.TextP(0.50f, 0.80f, 0.16f, name.substringBefore(' ').uppercase(), a.tertiary, bold = true)
)

private fun servoPrims(a: PartAppearance, id: String = "servo-sg90"): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.00f, 0.34f, 0.12f, 0.32f, 0.20f, a.fill, a.tertiary, 0.03f),
    DrawPrim.RRect(0.88f, 0.34f, 0.12f, 0.32f, 0.20f, a.fill, a.tertiary, 0.03f),
    DrawPrim.RRect(0.10f, 0.08f, 0.80f, 0.84f, 0.12f, a.fill, a.tertiary, 0.03f),
    DrawPrim.RRect(0.10f, 0.38f, 0.80f, 0.24f, 0.05f, a.tertiary),
    DrawPrim.Circ(0.35f, 0.50f, 0.34f, a.secondary, 0xFFB0BEC5),
    DrawPrim.LineP(0.24f, 0.50f, 0.46f, 0.50f, 0xFF90A4AE, 0.05f),
    DrawPrim.LineP(0.35f, 0.24f, 0.35f, 0.76f, 0xFF90A4AE, 0.05f),
    DrawPrim.TextP(0.70f, 0.50f, 0.24f, when (id) { "servo-mg996r" -> "MG996R"; "servo-mg90s" -> "MG90S"; else -> "SG90" }, 0xFFFFFFFF, bold = true),
    DrawPrim.LineP(0.72f, 0.90f, 0.72f, 1.00f, 0xFF5D4037, 0.05f),
    DrawPrim.LineP(0.78f, 0.90f, 0.78f, 1.00f, 0xFFD32F2F, 0.05f),
    DrawPrim.LineP(0.84f, 0.90f, 0.84f, 1.00f, 0xFFFB8C00, 0.05f)
)

private fun stepperPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF0D47A1, 0.015f),
    DrawPrim.Circ(0.45f, 0.50f, 0.38f, a.secondary, a.tertiary),
    DrawPrim.Circ(0.45f, 0.34f, 0.13f, 0xFFFFD54F, a.tertiary),
    DrawPrim.RRect(0.76f, 0.30f, 0.20f, 0.40f, 0.15f, 0xFF1E88E5, 0xFF0D47A1, 0.02f),
    DrawPrim.Circ(0.12f, 0.50f, 0.07f, a.secondary, a.tertiary),
    DrawPrim.Circ(0.78f, 0.50f, 0.07f, a.secondary, a.tertiary)
)

private fun dcMotorPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.12f, 0.10f, 0.68f, 0.80f, 0.18f, a.secondary, a.fill, 0.025f),
    DrawPrim.RRect(0.04f, 0.16f, 0.12f, 0.68f, 0.20f, 0xFF37474F),
    DrawPrim.RRect(0.16f, 0.22f, 0.60f, 0.16f, 0.30f, 0x55FFFFFF),
    DrawPrim.RRect(0.80f, 0.34f, 0.06f, 0.32f, 0.20f, a.fill),
    DrawPrim.LineP(0.86f, 0.50f, 0.99f, 0.50f, a.tertiary, 0.10f)
)

private fun motorDriverPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.05f, a.fill, 0xFF7F0000, 0.015f),
    DrawPrim.RRect(0.26f, 0.08f, 0.48f, 0.38f, 0.06f, a.secondary, 0xFF607D8B, 0.015f),
    DrawPrim.LineP(0.38f, 0.10f, 0.38f, 0.44f, 0xFF546E7A, 0.025f),
    DrawPrim.LineP(0.50f, 0.10f, 0.50f, 0.44f, 0xFF546E7A, 0.025f),
    DrawPrim.LineP(0.62f, 0.10f, 0.62f, 0.44f, 0xFF546E7A, 0.025f),
    DrawPrim.RRect(0.04f, 0.26f, 0.16f, 0.46f, 0.08f, a.tertiary, 0xFF0D47A1, 0.015f),
    DrawPrim.RRect(0.80f, 0.26f, 0.16f, 0.46f, 0.08f, a.tertiary, 0xFF0D47A1, 0.015f),
    DrawPrim.RRect(0.28f, 0.78f, 0.44f, 0.16f, 0.10f, a.tertiary, 0xFF0D47A1, 0.015f),
    DrawPrim.Circ(0.32f, 0.60f, 0.08f, 0xFF263238, 0xFFC0C6CC),
    DrawPrim.Circ(0.68f, 0.60f, 0.08f, 0xFF263238, 0xFFC0C6CC)
)

private val RELAY_CH_REGEX = Regex("(\\d+)ch")

private fun relayModulePrims(a: PartAppearance, id: String): List<DrawPrim> = buildList {
    val ch = (RELAY_CH_REGEX.find(id)?.groupValues?.get(1)?.toIntOrNull() ?: 1).coerceIn(1, 8)
    add(DrawPrim.RRect(0f, 0f, 1f, 1f, 0.05f, a.fill, 0xFF093170, 0.015f))
    add(DrawPrim.RRect(0.08f, 0.06f, 0.84f, 0.18f, 0.08f, a.tertiary, 0xFF1B5E20, 0.015f))
    val gap = if (ch > 2) 0.04f else 0.06f
    val avail = 0.88f - gap * (ch - 1)
    val bw = avail / ch
    for (i in 0 until ch) {
        add(DrawPrim.RRect(0.06f + i * (bw + gap), 0.28f, bw, 0.52f, 0.06f, a.secondary, 0xFF424242, 0.015f))
    }
    add(DrawPrim.Circ(0.14f, 0.89f, 0.045f, 0xFFFF1744))
    add(DrawPrim.Circ(0.26f, 0.89f, 0.045f, 0xFF69F0AE))
}

private fun solenoidPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.06f, 0.10f, 0.72f, 0.80f, 0.10f, a.fill, 0xFF263238, 0.025f),
    DrawPrim.RRect(0.14f, 0.20f, 0.56f, 0.60f, 0.08f, a.secondary, 0xFF0D47A1, 0.02f),
    DrawPrim.RRect(0.76f, 0.34f, 0.22f, 0.32f, 0.25f, a.tertiary, 0xFF78909C, 0.02f),
    DrawPrim.LineP(0.32f, 0.22f, 0.32f, 0.78f, 0x44FFFFFF, 0.03f),
    DrawPrim.LineP(0.52f, 0.22f, 0.52f, 0.78f, 0x44FFFFFF, 0.03f)
)

private fun buzzerPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.Circ(0.50f, 0.50f, 0.46f, a.fill, 0xFF455A64),
    DrawPrim.Circ(0.50f, 0.50f, 0.36f, TRANSPARENT, 0xFF37474F),
    DrawPrim.Circ(0.50f, 0.50f, 0.14f, a.secondary, 0xFF546E7A),
    DrawPrim.TextP(0.28f, 0.28f, 0.22f, "+", a.tertiary, bold = true)
)

private fun resistorPrims(a: PartAppearance, id: String): List<DrawPrim> {
    val band2 = when (id) {
        "resistor-220" -> 0xFFD32F2FL
        "resistor-4k7" -> 0xFF7B1FA2L
        "resistor-10k" -> 0xFFFB8C00L
        else -> 0xFF212121L
    }
    return listOf(
        DrawPrim.LineP(-0.04f, 0.50f, 0.20f, 0.50f, a.tertiary, 0.14f),
        DrawPrim.LineP(0.80f, 0.50f, 1.04f, 0.50f, a.tertiary, 0.14f),
        DrawPrim.RRect(0.18f, 0.14f, 0.64f, 0.72f, 0.35f, a.fill, 0xFFA1887F, 0.04f),
        DrawPrim.RRect(0.28f, 0.15f, 0.08f, 0.70f, 0.05f, a.secondary),
        DrawPrim.RRect(0.45f, 0.15f, 0.08f, 0.70f, 0.05f, band2),
        DrawPrim.RRect(0.64f, 0.15f, 0.08f, 0.70f, 0.05f, 0xFFC9A227)
    )
}

private fun potentiometerPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.06f, 0.06f, 0.88f, 0.88f, 0.12f, a.fill, 0xFF37474F, 0.02f),
    DrawPrim.Circ(0.50f, 0.48f, 0.36f, a.secondary, 0xFF546E7A),
    DrawPrim.Circ(0.50f, 0.48f, 0.20f, a.tertiary, 0xFF78909C),
    DrawPrim.LineP(0.50f, 0.48f, 0.50f, 0.16f, 0xFFFFFFFF, 0.07f)
)

private fun capacitorPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.12f, 0.08f, 0.76f, 0.84f, 0.22f, a.fill, 0xFF455A64, 0.025f),
    DrawPrim.RRect(0.66f, 0.14f, 0.18f, 0.72f, 0.08f, a.tertiary),
    DrawPrim.RRect(0.16f, 0.04f, 0.68f, 0.18f, 0.30f, a.secondary, 0xFF78909C, 0.02f),
    DrawPrim.TextP(0.75f, 0.50f, 0.20f, "−", 0xFF212121, bold = true)
)

private fun diodePrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.LineP(-0.04f, 0.50f, 0.20f, 0.50f, a.tertiary, 0.14f),
    DrawPrim.LineP(0.80f, 0.50f, 1.04f, 0.50f, a.tertiary, 0.14f),
    DrawPrim.RRect(0.18f, 0.14f, 0.64f, 0.72f, 0.18f, a.fill, 0xFF424242, 0.04f),
    DrawPrim.RRect(0.65f, 0.15f, 0.10f, 0.70f, 0.05f, a.secondary)
)

private fun transistorPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.Circ(0.50f, 0.42f, 0.36f, a.fill, 0xFF424242),
    DrawPrim.RRect(0.14f, 0.42f, 0.72f, 0.32f, 0.06f, a.fill),
    DrawPrim.LineP(0.18f, 0.72f, 0.82f, 0.72f, a.secondary, 0.05f),
    DrawPrim.LineP(0.28f, 0.74f, 0.28f, 0.98f, a.tertiary, 0.06f),
    DrawPrim.LineP(0.50f, 0.74f, 0.50f, 0.98f, a.tertiary, 0.06f),
    DrawPrim.LineP(0.72f, 0.74f, 0.72f, 0.98f, a.tertiary, 0.06f)
)

private fun buttonPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.06f, 0.06f, 0.88f, 0.88f, 0.12f, a.fill, a.secondary, 0.025f),
    DrawPrim.Circ(0.18f, 0.18f, 0.06f, 0xFFC0C6CC),
    DrawPrim.Circ(0.82f, 0.18f, 0.06f, 0xFFC0C6CC),
    DrawPrim.Circ(0.18f, 0.82f, 0.06f, 0xFFC0C6CC),
    DrawPrim.Circ(0.82f, 0.82f, 0.06f, 0xFFC0C6CC),
    DrawPrim.Circ(0.50f, 0.50f, 0.30f, a.secondary),
    DrawPrim.Circ(0.50f, 0.50f, 0.24f, a.tertiary, 0xFFB71C1C),
    DrawPrim.Circ(0.44f, 0.44f, 0.07f, 0x44FFFFFF)
)

private fun toggleSwitchPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.10f, 0.16f, 0.80f, 0.68f, 0.10f, a.fill, a.tertiary, 0.025f),
    DrawPrim.Circ(0.50f, 0.50f, 0.26f, a.secondary, a.tertiary),
    DrawPrim.LineP(0.50f, 0.50f, 0.50f, 0.14f, a.secondary, 0.14f),
    DrawPrim.Circ(0.50f, 0.14f, 0.11f, 0xFFE0E0E0, 0xFF78909C)
)

private fun rotaryEncoderPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.08f, a.fill, 0xFF455A64, 0.02f),
    DrawPrim.RRect(0.24f, 0.12f, 0.52f, 0.76f, 0.08f, a.secondary, 0xFF78909C, 0.02f),
    DrawPrim.Circ(0.50f, 0.50f, 0.28f, a.tertiary, 0xFFB0BEC5),
    DrawPrim.Circ(0.50f, 0.50f, 0.16f, 0xFFE0E0E0, 0xFF546E7A),
    DrawPrim.LineP(0.42f, 0.38f, 0.58f, 0.38f, a.tertiary, 0.04f)
)

private fun keypadPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.05f, a.fill, 0xFF455A64, 0.015f),
    DrawPrim.RRect(0.08f, 0.08f, 0.84f, 0.80f, 0.04f, 0xFF1C262B, a.secondary, 0.015f),
    DrawPrim.RRect(0.73f, 0.10f, 0.17f, 0.76f, 0.04f, withAlpha(a.tertiary, 0x55)),
    DrawPrim.LineP(0.29f, 0.08f, 0.29f, 0.88f, a.secondary, 0.015f),
    DrawPrim.LineP(0.50f, 0.08f, 0.50f, 0.88f, a.secondary, 0.015f),
    DrawPrim.LineP(0.71f, 0.08f, 0.71f, 0.88f, a.secondary, 0.015f),
    DrawPrim.LineP(0.08f, 0.28f, 0.92f, 0.28f, a.secondary, 0.015f),
    DrawPrim.LineP(0.08f, 0.48f, 0.92f, 0.48f, a.secondary, 0.015f),
    DrawPrim.LineP(0.08f, 0.68f, 0.92f, 0.68f, a.secondary, 0.015f),
    DrawPrim.RRect(0.32f, 0.89f, 0.36f, 0.09f, 0.05f, 0xFF37474F)
)

private fun joystickPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF37474F, 0.015f),
    DrawPrim.RRect(0.16f, 0.16f, 0.68f, 0.56f, 0.08f, 0xFF263238, 0xFF546E7A, 0.02f),
    DrawPrim.Circ(0.50f, 0.44f, 0.28f, 0xFF101418, a.secondary),
    DrawPrim.Circ(0.50f, 0.44f, 0.20f, a.secondary),
    DrawPrim.Circ(0.50f, 0.44f, 0.15f, a.tertiary, 0xFF8E0000),
    DrawPrim.Circ(0.45f, 0.39f, 0.05f, 0x55FFFFFF)
)

private fun reedSwitchPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.LineP(-0.04f, 0.50f, 0.18f, 0.50f, a.tertiary, 0.14f),
    DrawPrim.LineP(0.82f, 0.50f, 1.04f, 0.50f, a.tertiary, 0.14f),
    DrawPrim.RRect(0.16f, 0.14f, 0.68f, 0.72f, 0.45f, a.secondary, 0xFF80CBC4, 0.06f),
    DrawPrim.LineP(0.18f, 0.45f, 0.56f, 0.45f, 0xFF546E7A, 0.09f),
    DrawPrim.LineP(0.44f, 0.55f, 0.82f, 0.55f, 0xFF546E7A, 0.09f),
    DrawPrim.LineP(0.26f, 0.28f, 0.74f, 0.28f, 0x88FFFFFF, 0.06f)
)

private fun battery9vPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.04f, 0.10f, 0.92f, 0.88f, 0.08f, a.fill, 0xFF263238, 0.02f),
    DrawPrim.RRect(0.04f, 0.10f, 0.92f, 0.14f, 0.08f, 0xFF1C2228),
    DrawPrim.Circ(0.32f, 0.07f, 0.09f, a.tertiary, 0xFF78909C),
    DrawPrim.Circ(0.68f, 0.07f, 0.12f, a.tertiary, 0xFF78909C),
    DrawPrim.RRect(0.04f, 0.24f, 0.92f, 0.34f, 0.02f, a.secondary),
    DrawPrim.TextP(0.32f, 0.38f, 0.14f, "+", 0xFFFFFFFF, bold = true),
    DrawPrim.TextP(0.50f, 0.74f, 0.16f, "9V", 0xFFFFFFFF, bold = true)
)

private fun batteryCellPrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0.32f, 0.01f, 0.36f, 0.06f, 0.30f, a.secondary, 0xFF78909C, 0.02f),
    DrawPrim.RRect(0.08f, 0.06f, 0.84f, 0.90f, 0.12f, a.fill, a.tertiary, 0.02f),
    DrawPrim.RRect(0.12f, 0.07f, 0.76f, 0.04f, 0.20f, 0xFFECEFF1),
    DrawPrim.RRect(0.18f, 0.14f, 0.14f, 0.76f, 0.30f, 0x33FFFFFF),
    DrawPrim.TextP(0.50f, 0.22f, 0.09f, "+", 0xFFFFFFFF, bold = true),
    DrawPrim.TextP(0.50f, 0.84f, 0.09f, "−", 0xFFFFFFFF, bold = true)
)

private fun batteryTilePrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.12f, a.fill, 0xFFE65100, 0.02f),
    DrawPrim.RRect(0.10f, 0.10f, 0.80f, 0.80f, 0.10f, a.accent, 0xFFFB8C00, 0.015f),
    DrawPrim.RRect(0.34f, 0.78f, 0.32f, 0.14f, 0.20f, a.tertiary, 0xFF546E7A, 0.015f),
    DrawPrim.Circ(0.76f, 0.24f, 0.07f, a.secondary),
    DrawPrim.TextP(0.50f, 0.48f, 0.22f, "PWR", 0xFFBF360C, bold = true)
)

private fun powerModulePrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF546E7A, 0.015f),
    DrawPrim.RRect(0.10f, 0.22f, 0.28f, 0.56f, 0.12f, a.secondary, 0xFF607D8B, 0.02f),
    DrawPrim.Circ(0.55f, 0.32f, 0.14f, 0xFFC0C6CC, 0xFF546E7A),
    DrawPrim.Circ(0.55f, 0.68f, 0.14f, 0xFFC0C6CC, 0xFF546E7A),
    DrawPrim.RRect(0.74f, 0.22f, 0.18f, 0.36f, 0.10f, 0xFF1565C0, 0xFFFFD54F, 0.02f),
    DrawPrim.Circ(0.83f, 0.76f, 0.07f, a.tertiary)
)

private fun sdModulePrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF0D47A1, 0.015f),
    DrawPrim.RRect(0.06f, 0.12f, 0.62f, 0.76f, 0.06f, a.tertiary, 0xFF78909C, 0.02f),
    DrawPrim.RRect(0.04f, 0.24f, 0.12f, 0.52f, 0.10f, a.secondary),
    DrawPrim.RRect(0.74f, 0.26f, 0.18f, 0.48f, 0.08f, 0xFF212121),
    DrawPrim.TextP(0.40f, 0.50f, 0.24f, "SD", 0xFF37474F, bold = true)
)

private fun levelShifterPrims(a: PartAppearance): List<DrawPrim> = buildList {
    add(DrawPrim.RRect(0f, 0f, 1f, 1f, 0.08f, a.fill, 0xFF0D47A1, 0.02f))
    add(DrawPrim.LineP(0.50f, 0.12f, 0.50f, 0.88f, 0x66FFFFFF, 0.03f))
    for (i in 0 until 4) {
        add(DrawPrim.RRect(0.38f, 0.16f + i * 0.19f, 0.24f, 0.11f, 0.15f, a.secondary))
    }
    add(DrawPrim.TextP(0.22f, 0.50f, 0.16f, "LV", a.tertiary, bold = true))
    add(DrawPrim.TextP(0.78f, 0.50f, 0.16f, "HV", a.tertiary, bold = true))
}

private fun cablePrims(a: PartAppearance): List<DrawPrim> = listOf(
    DrawPrim.LineP(0.14f, 0.28f, 0.86f, 0.28f, a.secondary, 0.14f),
    DrawPrim.LineP(0.14f, 0.50f, 0.86f, 0.50f, a.fill, 0.14f),
    DrawPrim.LineP(0.14f, 0.72f, 0.86f, 0.72f, a.tertiary, 0.14f),
    DrawPrim.RRect(0.02f, 0.14f, 0.16f, 0.72f, 0.15f, 0xFF212121, 0xFF607D8B, 0.03f),
    DrawPrim.RRect(0.82f, 0.14f, 0.16f, 0.72f, 0.15f, 0xFF212121, 0xFF607D8B, 0.03f),
    DrawPrim.LineP(0.00f, 0.50f, 0.04f, 0.50f, 0xFFC0C6CC, 0.16f),
    DrawPrim.LineP(0.96f, 0.50f, 1.00f, 0.50f, 0xFFC0C6CC, 0.16f)
)

private fun genericPrims(a: PartAppearance, name: String): List<DrawPrim> = listOf(
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.08f, a.fill, 0x44000000, 0.02f),
    DrawPrim.RRect(0.14f, 0.16f, 0.72f, 0.68f, 0.10f, withAlpha(a.accent, 0x44)),
    DrawPrim.TextP(0.50f, 0.50f, 0.22f, name.substringBefore(' ').uppercase(), a.tertiary, bold = true)
)

private fun pca9685Prims(a: PartAppearance): List<DrawPrim> = buildList {
    // Rich blue PCB substrate + inset silkscreen border
    add(DrawPrim.RRect(0f, 0f, 1f, 1f, 0.05f, a.fill, 0xFF092C63, 0.015f))
    add(DrawPrim.RRect(0.02f, 0.04f, 0.96f, 0.92f, 0.035f, TRANSPARENT, 0x38FFFFFF, 0.012f))
    // 4 gold-rimmed mounting holes
    for ((hx, hy) in listOf(0.04f to 0.10f, 0.96f to 0.10f, 0.04f to 0.90f, 0.96f to 0.90f)) {
        add(DrawPrim.Circ(hx, hy, 0.055f, 0xFF0A1626, 0xFFC9A227))
    }
    // 2-pin blue/teal screw terminal block (V+ / GND) on left
    add(DrawPrim.RRect(0.03f, 0.15f, 0.145f, 0.43f, 0.07f, 0xFF1E6BC7, 0xFF90CAF9, 0.018f))
    add(DrawPrim.RRect(0.045f, 0.18f, 0.115f, 0.17f, 0.08f, 0xFF154E96))
    add(DrawPrim.RRect(0.045f, 0.38f, 0.115f, 0.17f, 0.08f, 0xFF154E96))
    add(DrawPrim.Circ(0.102f, 0.265f, 0.068f, 0xFFC8CED4, 0xFF607D8B))
    add(DrawPrim.LineP(0.086f, 0.24f, 0.118f, 0.29f, 0xFF455A64, 0.018f))
    add(DrawPrim.Circ(0.102f, 0.465f, 0.068f, 0xFFC8CED4, 0xFF607D8B))
    add(DrawPrim.LineP(0.086f, 0.44f, 0.118f, 0.49f, 0xFF455A64, 0.018f))
    add(DrawPrim.TextP(0.185f, 0.265f, 0.09f, "+", 0xFFFF8A80, bold = true))
    add(DrawPrim.TextP(0.185f, 0.465f, 0.09f, "−", 0xFFCFD8DC, bold = true))
    // Big cylindrical electrolytic capacitor (signature PCA9685 bulk cap)
    add(DrawPrim.Circ(0.285f, 0.35f, 0.22f, 0xFF17202E, 0xFF546E7A))
    add(DrawPrim.RRect(0.205f, 0.22f, 0.038f, 0.26f, 0.30f, 0xFF90A4AE)) // silver cathode stripe
    add(DrawPrim.Circ(0.285f, 0.35f, 0.165f, 0xFFC8CED4, 0xFF78909C))
    add(DrawPrim.LineP(0.245f, 0.35f, 0.325f, 0.35f, 0xFF78909C, 0.015f))
    add(DrawPrim.LineP(0.285f, 0.25f, 0.285f, 0.45f, 0xFF78909C, 0.015f))
    // Centered TSSOP-28 PCA9685 driver IC with gull-wing pins
    for (p in 0 until 7) {
        val px = 0.445f + p * 0.024f
        add(DrawPrim.LineP(px, 0.15f, px, 0.55f, 0xFFC0C6CC, 0.014f))
    }
    add(DrawPrim.RRect(0.425f, 0.19f, 0.19f, 0.32f, 0.07f, a.secondary, 0xFF546E7A, 0.016f))
    add(DrawPrim.Circ(0.45f, 0.25f, 0.022f, 0xFF90A4AE))
    // Address solder jumper pads + power LED near top right
    for (j in 0 until 6) {
        val jx = 0.655f + j * 0.036f
        add(DrawPrim.RRect(jx, 0.14f, 0.022f, 0.09f, 0.15f, 0xFFC9A227))
    }
    add(DrawPrim.Circ(0.90f, 0.185f, 0.038f, 0xFF43A047, 0xFFA5D6A7))
    add(DrawPrim.TextP(0.785f, 0.38f, 0.13f, "PCA9685", a.tertiary, bold = true))
    add(DrawPrim.TextP(0.785f, 0.51f, 0.082f, "16-CH PWM", 0xCCFFFFFF))
    // 16-channel 3-row colour-coded servo header strip along bottom (4 banks x 4 channels)
    add(DrawPrim.RRect(0.055f, 0.61f, 0.89f, 0.31f, 0.06f, 0xFF1B1F24, 0xFF455A64, 0.012f))
    // Colour-coded rails: yellow PWM (top), red V+ (mid), black GND (bottom)
    add(DrawPrim.RRect(0.07f, 0.64f, 0.86f, 0.07f, 0.15f, 0xFFFBC02D))
    add(DrawPrim.RRect(0.07f, 0.73f, 0.86f, 0.07f, 0.15f, 0xFFD32F2F))
    add(DrawPrim.RRect(0.07f, 0.82f, 0.86f, 0.07f, 0.15f, 0xFF101316))
    for (bank in 0 until 4) {
        for (ch in 0 until 4) {
            val idx = bank * 4 + ch
            val cx = 0.098f + idx * 0.0505f + bank * 0.013f
            add(DrawPrim.Circ(cx, 0.675f, 0.020f, 0xFFFFE082))
            add(DrawPrim.Circ(cx, 0.765f, 0.020f, 0xFFFFCDD2))
            add(DrawPrim.Circ(cx, 0.855f, 0.020f, 0xFFC0C6CC))
        }
    }
}

private fun mg996rPrims(a: PartAppearance): List<DrawPrim> = listOf(
    // Heavy mounting flanges left & right with twin brass-rimmed screw holes
    DrawPrim.RRect(0.00f, 0.16f, 0.12f, 0.68f, 0.14f, a.fill, 0xFF4E565F, 0.02f),
    DrawPrim.RRect(0.88f, 0.16f, 0.12f, 0.68f, 0.14f, a.fill, 0xFF4E565F, 0.02f),
    DrawPrim.Circ(0.055f, 0.31f, 0.075f, 0xFF101316, 0xFFC9A227),
    DrawPrim.Circ(0.055f, 0.69f, 0.075f, 0xFF101316, 0xFFC9A227),
    DrawPrim.Circ(0.945f, 0.31f, 0.075f, 0xFF101316, 0xFFC9A227),
    DrawPrim.Circ(0.945f, 0.69f, 0.075f, 0xFF101316, 0xFFC9A227),
    // Dark metal main case + upper/lower housing bevels
    DrawPrim.RRect(0.10f, 0.05f, 0.80f, 0.90f, 0.09f, a.fill, 0xFF565E68, 0.022f),
    DrawPrim.RRect(0.12f, 0.09f, 0.76f, 0.15f, 0.08f, 0x1EFFFFFF),
    DrawPrim.LineP(0.12f, 0.25f, 0.88f, 0.25f, a.tertiary, 0.02f),
    DrawPrim.LineP(0.12f, 0.75f, 0.88f, 0.75f, a.tertiary, 0.02f),
    // Machined output gearbox boss + 4-arm servo horn on left
    DrawPrim.Circ(0.29f, 0.50f, 0.36f, 0xFF2E343B, 0xFF6C7682),
    DrawPrim.RRect(0.15f, 0.42f, 0.28f, 0.16f, 0.45f, a.secondary, 0xFF90A4AE, 0.018f),
    DrawPrim.RRect(0.26f, 0.16f, 0.06f, 0.68f, 0.45f, a.secondary, 0xFF90A4AE, 0.018f),
    DrawPrim.Circ(0.29f, 0.50f, 0.17f, 0xFFB8C2CC, 0xFF607D8B),
    DrawPrim.Circ(0.29f, 0.50f, 0.075f, 0xFFD4AF37, 0xFF5D4037),
    // Tiny horn linkage holes
    DrawPrim.Circ(0.19f, 0.50f, 0.025f, 0xFF455A64),
    DrawPrim.Circ(0.39f, 0.50f, 0.025f, 0xFF455A64),
    DrawPrim.Circ(0.29f, 0.24f, 0.025f, 0xFF455A64),
    DrawPrim.Circ(0.29f, 0.76f, 0.025f, 0xFF455A64),
    // Gold-framed metallic specification label on right
    DrawPrim.RRect(0.47f, 0.17f, 0.39f, 0.66f, 0.08f, 0xFF14171A, 0xFFD4A838, 0.024f),
    DrawPrim.TextP(0.665f, 0.41f, 0.23f, "MG996R", 0xFFF5F0E6, bold = true),
    DrawPrim.TextP(0.665f, 0.67f, 0.13f, "METAL GEAR", 0xFFE6C05C, bold = true),
    // 3-wire lead (brown / red / orange)
    DrawPrim.LineP(0.75f, 0.90f, 0.75f, 1.00f, 0xFF5D4037, 0.055f),
    DrawPrim.LineP(0.80f, 0.90f, 0.80f, 1.00f, 0xFFD32F2F, 0.055f),
    DrawPrim.LineP(0.85f, 0.90f, 0.85f, 1.00f, 0xFFFB8C00, 0.055f)
)

private fun mg90sPrims(a: PartAppearance): List<DrawPrim> = listOf(
    // Anodized blue mounting ears with silver screw holes
    DrawPrim.RRect(0.00f, 0.24f, 0.12f, 0.52f, 0.16f, a.fill, a.tertiary, 0.025f),
    DrawPrim.RRect(0.88f, 0.24f, 0.12f, 0.52f, 0.16f, a.fill, a.tertiary, 0.025f),
    DrawPrim.Circ(0.055f, 0.50f, 0.095f, 0xFF0D1B2A, 0xFFC0C6CC),
    DrawPrim.Circ(0.945f, 0.50f, 0.095f, 0xFF0D1B2A, 0xFFC0C6CC),
    // Metallic blue micro-servo housing + brushed sheen
    DrawPrim.RRect(0.10f, 0.07f, 0.80f, 0.86f, 0.10f, a.fill, a.tertiary, 0.025f),
    DrawPrim.RRect(0.12f, 0.10f, 0.76f, 0.22f, 0.08f, 0x2E90CAF9),
    // Silver metallic gearbox collar + double micro horn
    DrawPrim.Circ(0.30f, 0.50f, 0.35f, 0xFFB8C4CE, 0xFF455A64),
    DrawPrim.RRect(0.16f, 0.41f, 0.28f, 0.18f, 0.48f, a.secondary, 0xFF90A4AE, 0.02f),
    DrawPrim.Circ(0.30f, 0.50f, 0.15f, 0xFFE0E6EC, 0xFF607D8B),
    DrawPrim.Circ(0.30f, 0.50f, 0.06f, 0xFF607D8B),
    // Side nameplate sticker
    DrawPrim.RRect(0.50f, 0.20f, 0.36f, 0.60f, 0.08f, 0xFF0E2A4A, 0xFF90CAF9, 0.022f),
    DrawPrim.TextP(0.68f, 0.50f, 0.24f, "MG90S", 0xFFFFFFFF, bold = true),
    // 3-wire lead
    DrawPrim.LineP(0.73f, 0.90f, 0.73f, 1.00f, 0xFF5D4037, 0.055f),
    DrawPrim.LineP(0.79f, 0.90f, 0.79f, 1.00f, 0xFFD32F2F, 0.055f),
    DrawPrim.LineP(0.85f, 0.90f, 0.85f, 1.00f, 0xFFFB8C00, 0.055f)
)

private fun tofSensorPrims(a: PartAppearance): List<DrawPrim> = listOf(
    // Tiny matte black PCB + subtle silkscreen border
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.07f, a.fill, 0xFF455A64, 0.02f),
    DrawPrim.RRect(0.04f, 0.06f, 0.92f, 0.88f, 0.05f, TRANSPARENT, 0x33FFFFFF, 0.015f),
    // 4 tiny gold mounting holes
    DrawPrim.Circ(0.09f, 0.14f, 0.055f, 0xFF0A0D10, 0xFFC9A227),
    DrawPrim.Circ(0.91f, 0.14f, 0.055f, 0xFF0A0D10, 0xFFC9A227),
    DrawPrim.Circ(0.09f, 0.86f, 0.055f, 0xFF0A0D10, 0xFFC9A227),
    DrawPrim.Circ(0.91f, 0.86f, 0.055f, 0xFF0A0D10, 0xFFC9A227),
    // Tiny flanking SMD capacitors
    DrawPrim.RRect(0.11f, 0.34f, 0.06f, 0.16f, 0.15f, 0xFFC9A227, 0xFF795548, 0.015f),
    DrawPrim.RRect(0.83f, 0.34f, 0.06f, 0.16f, 0.15f, 0xFFC9A227, 0xFF795548, 0.015f),
    // Central optical VL53L5CX package with dual lens windows
    DrawPrim.RRect(0.21f, 0.15f, 0.58f, 0.48f, 0.08f, a.secondary, 0xFF607D8B, 0.02f),
    DrawPrim.Circ(0.37f, 0.39f, 0.16f, 0xFF1C0C18, 0xFF455A64),
    DrawPrim.Circ(0.37f, 0.39f, 0.095f, 0xFF38102A, a.tertiary),
    DrawPrim.Circ(0.34f, 0.35f, 0.032f, 0x88FFFFFF),
    DrawPrim.Circ(0.63f, 0.39f, 0.16f, 0xFF07131C, 0xFF455A64),
    DrawPrim.Circ(0.63f, 0.39f, 0.095f, 0xFF0E2C40, a.accent),
    DrawPrim.Circ(0.60f, 0.35f, 0.032f, 0x99FFFFFF),
    DrawPrim.TextP(0.50f, 0.80f, 0.15f, "VL53L5CX", 0xFFE0E6EC, bold = true)
)

private fun gestureSensorPrims(a: PartAppearance): List<DrawPrim> = listOf(
    // Small dark breakout PCB + silkscreen outline
    DrawPrim.RRect(0f, 0f, 1f, 1f, 0.07f, a.fill, 0xFF5E5470, 0.02f),
    DrawPrim.RRect(0.05f, 0.06f, 0.90f, 0.88f, 0.05f, TRANSPARENT, 0x33FFFFFF, 0.015f),
    // Top corner gold mounting holes
    DrawPrim.Circ(0.13f, 0.15f, 0.06f, 0xFF0D0F14, 0xFFC9A227),
    DrawPrim.Circ(0.87f, 0.15f, 0.06f, 0xFF0D0F14, 0xFFC9A227),
    // Flanking SMD passives
    DrawPrim.RRect(0.11f, 0.38f, 0.09f, 0.13f, 0.15f, 0xFFC9A227, 0xFF4E342E, 0.015f),
    DrawPrim.RRect(0.80f, 0.38f, 0.09f, 0.13f, 0.15f, 0xFFC9A227, 0xFF4E342E, 0.015f),
    // Central APDS-9960 optical sensor package + split dark glass window
    DrawPrim.RRect(0.27f, 0.17f, 0.46f, 0.44f, 0.09f, a.secondary, 0xFF78909C, 0.02f),
    DrawPrim.RRect(0.32f, 0.24f, 0.16f, 0.30f, 0.35f, 0xFF2C1647, a.accent, 0.015f),
    DrawPrim.RRect(0.52f, 0.24f, 0.16f, 0.30f, 0.35f, 0xFF1F1238, a.accent, 0.015f),
    DrawPrim.Circ(0.38f, 0.32f, 0.03f, 0x88FFFFFF),
    DrawPrim.Circ(0.58f, 0.32f, 0.03f, 0x88FFFFFF),
    DrawPrim.TextP(0.50f, 0.79f, 0.14f, "APDS-9960", a.tertiary, bold = true)
)

private fun mmwaveSensorPrims(a: PartAppearance): List<DrawPrim> = buildList {
    // Crisp white 24 GHz radar PCB
    add(DrawPrim.RRect(0f, 0f, 1f, 1f, 0.12f, a.fill, 0xFFB8B0A0, 0.035f))
    // Microstrip feed lines for the 2-row patch antenna grid
    add(DrawPrim.LineP(0.04f, 0.28f, 0.51f, 0.28f, a.secondary, 0.045f))
    add(DrawPrim.LineP(0.04f, 0.72f, 0.51f, 0.72f, a.secondary, 0.045f))
    // 2x5 gold/copper microstrip patch antenna grid (iconic LD2410C array)
    for (col in 0 until 5) {
        val px = 0.04f + col * 0.095f
        add(DrawPrim.RRect(px, 0.13f, 0.066f, 0.30f, 0.10f, a.accent, 0xFF9E7214, 0.025f))
        add(DrawPrim.RRect(px, 0.57f, 0.066f, 0.30f, 0.10f, a.accent, 0xFF9E7214, 0.025f))
    }
    // Feed stub into the radar SoC
    add(DrawPrim.LineP(0.51f, 0.28f, 0.56f, 0.42f, a.secondary, 0.04f))
    add(DrawPrim.LineP(0.51f, 0.72f, 0.56f, 0.58f, a.secondary, 0.04f))
    // Dark silicon radar IC
    add(DrawPrim.RRect(0.56f, 0.18f, 0.12f, 0.64f, 0.12f, 0xFF212428, 0xFF607D8B, 0.03f))
    // Crisp dark silkscreen with generous clearance from IC
    add(DrawPrim.TextP(0.84f, 0.37f, 0.23f, "LD2410C", a.tertiary, bold = true))
    add(DrawPrim.TextP(0.84f, 0.70f, 0.19f, "24 GHz", 0xFF6B6257, bold = true))
}

private fun micModulePrims(a: PartAppearance): List<DrawPrim> = listOf(
    // Iconic small round matte-dark PCB disc
    DrawPrim.Circ(0.50f, 0.50f, 0.47f, a.fill, 0xFF546E7A),
    DrawPrim.Circ(0.50f, 0.50f, 0.41f, TRANSPARENT, 0x38FFFFFF),
    // Subtle gold side castellation pad hints
    DrawPrim.Circ(0.16f, 0.34f, 0.04f, a.secondary),
    DrawPrim.Circ(0.14f, 0.50f, 0.04f, a.secondary),
    DrawPrim.Circ(0.16f, 0.66f, 0.04f, a.secondary),
    DrawPrim.Circ(0.84f, 0.34f, 0.04f, a.secondary),
    DrawPrim.Circ(0.86f, 0.50f, 0.04f, a.secondary),
    DrawPrim.Circ(0.84f, 0.66f, 0.04f, a.secondary),
    // Prominent gold-plated acoustic ring + dark center mic port hole
    DrawPrim.Circ(0.50f, 0.45f, 0.24f, a.secondary, 0xFF9E7B1C),
    DrawPrim.Circ(0.50f, 0.45f, 0.16f, 0xFFE6C85A),
    DrawPrim.Circ(0.50f, 0.45f, 0.105f, 0xFF090B0D, 0xFF6D5518),
    DrawPrim.TextP(0.50f, 0.80f, 0.125f, "INMP441", a.tertiary, bold = true)
)

private fun psuPrims(a: PartAppearance): List<DrawPrim> = buildList {
    // Rugged slate-metal bench supply brick
    add(DrawPrim.RRect(0f, 0f, 1f, 1f, 0.06f, a.fill, 0xFF20252A, 0.018f))
    add(DrawPrim.RRect(0.015f, 0.03f, 0.97f, 0.10f, 0.06f, 0x16FFFFFF))
    // Corner enclosure screws
    for ((sx, sy) in listOf(0.035f to 0.08f, 0.70f to 0.08f, 0.035f to 0.92f, 0.70f to 0.92f)) {
        add(DrawPrim.Circ(sx, sy, 0.035f, 0xFFB0BEC5, 0xFF455A64))
    }
    // Left-edge cooling louver slots
    for (i in 0 until 5) {
        add(DrawPrim.RRect(0.05f, 0.18f + i * 0.14f, 0.09f, 0.06f, 0.35f, 0xFF1A1E22))
    }
    // Recessed industrial nameplate
    add(DrawPrim.RRect(0.18f, 0.13f, 0.53f, 0.74f, 0.06f, a.secondary, 0xFF607D8B, 0.016f))
    add(DrawPrim.RRect(0.18f, 0.13f, 0.53f, 0.17f, 0.06f, 0xFF00696D))
    add(DrawPrim.TextP(0.445f, 0.215f, 0.082f, "BENCH SUPPLY", 0xFFFFFFFF, bold = true))
    add(DrawPrim.TextP(0.445f, 0.49f, 0.21f, "5V  5A", a.tertiary, bold = true))
    add(DrawPrim.TextP(0.415f, 0.74f, 0.070f, "25W REGULATED DC", 0xFFB0BEC5))
    // Green power LED indicator
    add(DrawPrim.Circ(0.66f, 0.74f, 0.052f, 0x444CAF50))
    add(DrawPrim.Circ(0.66f, 0.74f, 0.030f, 0xFF69F0AE, 0xFF2E7D32))
    // Right-side 4-bay screw terminal block (+5V, GND, +5V, GND)
    add(DrawPrim.RRect(0.75f, 0.07f, 0.22f, 0.86f, 0.06f, 0xFF181C20, 0xFF546E7A, 0.018f))
    val bays = listOf(0.19f to true, 0.40f to false, 0.61f to true, 0.81f to false)
    for ((by, isPos) in bays) {
        val tabColor = if (isPos) a.accent else 0xFF37474F
        add(DrawPrim.RRect(0.765f, by - 0.08f, 0.045f, 0.16f, 0.18f, tabColor))
        add(DrawPrim.Circ(0.875f, by, 0.065f, 0xFFC8CED4, 0xFF607D8B))
        add(DrawPrim.LineP(0.855f, by - 0.03f, 0.895f, by + 0.03f, 0xFF37474F, 0.016f))
    }
    for (div in listOf(0.295f, 0.505f, 0.71f)) {
        add(DrawPrim.LineP(0.76f, div, 0.96f, div, 0xFF37474F, 0.015f))
    }
}
