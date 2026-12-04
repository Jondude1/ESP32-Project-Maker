package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.PartDef

/**
 * APPEARANCE ONLY. Colours, shapes and visual detail metadata for bench and
 * thumbnail rendering. Nothing electrical lives here — Boards.kt / Parts.kt /
 * the validation engine remain untouched.
 */

enum class ShapeKind { RECT, ROUND, STRIP, BOARD, BREADBOARD }

enum class DetailKind {
    BOARD_PCB, BREADBOARD, LED_DOME, NEOPIXEL_STRIP, OLED_DISPLAY, TFT_DISPLAY,
    LCD_DISPLAY, MATRIX_DISPLAY, SEGMENT_DISPLAY, TOUCH_DISPLAY, CAMERA,
    DHT_SENSOR, PIR_SENSOR, ULTRASONIC, GAS_SENSOR, SOIL_SENSOR, TEMP_PROBE,
    IR_RECEIVER, RFID_READER, MODULE_PCB, SERVO, STEPPER, DC_MOTOR,
    MOTOR_DRIVER, RELAY_MODULE, SOLENOID, BUZZER, RESISTOR, POTENTIOMETER,
    CAPACITOR, DIODE, TRANSISTOR, BUTTON, TOGGLE_SWITCH, ROTARY_ENCODER,
    KEYPAD, JOYSTICK, REED_SWITCH, BATTERY_9V, BATTERY_CELL, BATTERY_TILE,
    POWER_MODULE, SD_MODULE, LEVEL_SHIFTER, CABLE, GENERIC,
    TOF_SENSOR, GESTURE_SENSOR, MMWAVE_SENSOR, MIC_MODULE,
    PCA9685, BENCH_PSU
}

data class PartAppearance(
    /** ARGB fill colour. */
    val fill: Long,
    val shape: ShapeKind = ShapeKind.RECT,
    /** ARGB accent (LED lens, screen, etc.). */
    val accent: Long = 0xFF222222,
    val detail: DetailKind = DetailKind.GENERIC,
    /** ARGB secondary colour (PCB colour, dome plastic, module can, etc.). */
    val secondary: Long = 0xFF37474F,
    /** ARGB tertiary colour (labels, horns, glass glare, silkscreen, etc.). */
    val tertiary: Long = 0xFFFFFFFF
)

private fun app(
    fill: Long,
    shape: ShapeKind = ShapeKind.RECT,
    accent: Long = 0xFF222222,
    detail: DetailKind = DetailKind.GENERIC,
    secondary: Long = 0xFF37474F,
    tertiary: Long = 0xFFFFFFFF
) = PartAppearance(fill, shape, accent, detail, secondary, tertiary)

fun appearanceFor(part: PartDef): PartAppearance = when (part.id) {
    // Bench
    "breadboard-830", "breadboard-400" -> app(
        0xFFF5F0E6, ShapeKind.BREADBOARD,
        detail = DetailKind.BREADBOARD, secondary = 0xFF1E5AA8, tertiary = 0xFFC62828
    )
    "jumper-wires" -> app(
        0xFF607D8B,
        detail = DetailKind.CABLE, secondary = 0xFFD32F2F, tertiary = 0xFFFDD835
    )
    "usb-cable" -> app(
        0xFF37474F,
        detail = DetailKind.CABLE, secondary = 0xFFC0C6CC, tertiary = 0xFF212121
    )

    // Displays & indicators
    "led-red" -> app(
        0xFFB71C1C, ShapeKind.ROUND, 0xFFFF5252,
        detail = DetailKind.LED_DOME, secondary = 0xFFD32F2F, tertiary = 0xFFC0C6CC
    )
    "led-green" -> app(
        0xFF1B5E20, ShapeKind.ROUND, 0xFF69F0AE,
        detail = DetailKind.LED_DOME, secondary = 0xFF2E7D32, tertiary = 0xFFC0C6CC
    )
    "led-blue" -> app(
        0xFF0D47A1, ShapeKind.ROUND, 0xFF448AFF,
        detail = DetailKind.LED_DOME, secondary = 0xFF1565C0, tertiary = 0xFFC0C6CC
    )
    "led-yellow" -> app(
        0xFFF9A825, ShapeKind.ROUND, 0xFFFFFF8D,
        detail = DetailKind.LED_DOME, secondary = 0xFFFBC02D, tertiary = 0xFFC0C6CC
    )
    "led-rgb" -> app(
        0xFFECEFF1, ShapeKind.ROUND, 0xFF90A4AE,
        detail = DetailKind.LED_DOME, secondary = 0xFFCFD8DC, tertiary = 0xFFC0C6CC
    )
    "neopixel-strip" -> app(
        0xFF263238, ShapeKind.STRIP, 0xFFFF4081,
        detail = DetailKind.NEOPIXEL_STRIP, secondary = 0xFFF5F5F5, tertiary = 0xFF90A4AE
    )
    "oled-ssd1306" -> app(
        0xFF102027, ShapeKind.RECT, 0xFF80DEEA,
        detail = DetailKind.OLED_DISPLAY, secondary = 0xFF0D47A1, tertiary = 0xFF05080A
    )
    "tft-st7735" -> app(
        0xFF102027, ShapeKind.RECT, 0xFF4FC3F7,
        detail = DetailKind.TFT_DISPLAY, secondary = 0xFF8E1414, tertiary = 0xFF05080A
    )
    "touch-display" -> app(
        0xFF102027, ShapeKind.RECT, 0xFF4FC3F7,
        detail = DetailKind.TOUCH_DISPLAY, secondary = 0xFF1C262B, tertiary = 0xFF05080A
    )
    "lcd-1602-i2c" -> app(
        0xFF1B5E20, ShapeKind.RECT, 0xFFC5E1A5,
        detail = DetailKind.LCD_DISPLAY, secondary = 0xFF1B5E20, tertiary = 0xFF263238
    )
    "max7219-matrix" -> app(
        0xFF212121, ShapeKind.RECT, 0xFFFF1744,
        detail = DetailKind.MATRIX_DISPLAY, secondary = 0xFF14181B, tertiary = 0xFFB0BEC5
    )
    "7seg-4digit" -> app(
        0xFF212121, ShapeKind.RECT, 0xFFFF1744,
        detail = DetailKind.SEGMENT_DISPLAY, secondary = 0xFF101418, tertiary = 0xFFFF5252
    )
    "buzzer-active" -> app(
        0xFF212121,
        detail = DetailKind.BUZZER, secondary = 0xFF0D0F12, tertiary = 0xFFFFFFFF
    )
    "buzzer-passive" -> app(
        0xFF263238,
        detail = DetailKind.BUZZER, secondary = 0xFF0D0F12, tertiary = 0xFFE0E0E0
    )

    // Sensors
    "dht11" -> app(
        0xFF42A5F5, ShapeKind.RECT, 0xFF1565C0,
        detail = DetailKind.DHT_SENSOR, secondary = 0xFF1565C0, tertiary = 0xFFE3F2FD
    )
    "dht22" -> app(
        0xFFECEFF1, ShapeKind.RECT, 0xFF90A4AE,
        detail = DetailKind.DHT_SENSOR, secondary = 0xFF90A4AE, tertiary = 0xFF607D8B
    )
    "pir-hcsr501" -> app(
        0xFF2E7D32,
        detail = DetailKind.PIR_SENSOR, secondary = 0xFFFAFAFA, tertiary = 0xFFE0E0E0
    )
    "hc-sr04" -> app(
        0xFF1565C0,
        detail = DetailKind.ULTRASONIC, secondary = 0xFFC0C6CC, tertiary = 0xFF78909C
    )
    "mq2" -> app(
        0xFF1565C0,
        detail = DetailKind.GAS_SENSOR, secondary = 0xFFB0BEC5, tertiary = 0xFF546E7A
    )
    "soil-moisture" -> app(
        0xFF212121,
        detail = DetailKind.SOIL_SENSOR, secondary = 0xFF37474F, tertiary = 0xFFFFD54F
    )
    "ds18b20" -> app(
        0xFF212121,
        detail = DetailKind.TEMP_PROBE, secondary = 0xFFC0C6CC, tertiary = 0xFF78909C
    )
    "ir-receiver" -> app(
        0xFF37474F,
        detail = DetailKind.IR_RECEIVER, secondary = 0xFF212121, tertiary = 0xFFC0C6CC
    )
    "rfid-rc522" -> app(
        0xFF1565C0,
        detail = DetailKind.RFID_READER, secondary = 0xFF90CAF9, tertiary = 0xFFFFFFFF
    )
    "bme280" -> app(
        0xFF4A148C,
        detail = DetailKind.MODULE_PCB, secondary = 0xFFC0C6CC, tertiary = 0xFFFFFFFF
    )
    "mpu6050" -> app(
        0xFF1565C0,
        detail = DetailKind.MODULE_PCB, secondary = 0xFF212121, tertiary = 0xFFFFFFFF
    )

    // Modules
    "camera-ov2640-spi" -> app(
        0xFF1A237E, ShapeKind.ROUND, 0xFF90CAF9,
        detail = DetailKind.CAMERA, secondary = 0xFF101418, tertiary = 0xFF4FC3F7
    )
    "microsd-module" -> app(
        0xFF1565C0,
        detail = DetailKind.SD_MODULE, secondary = 0xFF263238, tertiary = 0xFFC0C6CC
    )

    // Actuators
    "servo-sg90" -> app(
        0xFF1565C0, ShapeKind.RECT, 0xFFFFCA28,
        detail = DetailKind.SERVO, secondary = 0xFFFAFAFA, tertiary = 0xFF0D47A1
    )
    "stepper-28byj48" -> app(
        0xFF1565C0,
        detail = DetailKind.STEPPER, secondary = 0xFFC0C6CC, tertiary = 0xFF455A64
    )
    "dc-motor" -> app(
        0xFF546E7A,
        detail = DetailKind.DC_MOTOR, secondary = 0xFFC0C6CC, tertiary = 0xFF90A4AE
    )
    "l298n" -> app(
        0xFFB71C1C,
        detail = DetailKind.MOTOR_DRIVER, secondary = 0xFFB0BEC5, tertiary = 0xFF1565C0
    )
    "relay-1ch", "relay-2ch", "relay-4ch" -> app(
        0xFF0D47A1,
        detail = DetailKind.RELAY_MODULE, secondary = 0xFF212121, tertiary = 0xFF2E7D32
    )
    "solenoid" -> app(
        0xFF455A64,
        detail = DetailKind.SOLENOID, secondary = 0xFF1565C0, tertiary = 0xFFC0C6CC
    )

    // Passives
    "resistor-220" -> app(
        0xFFD7B98A,
        detail = DetailKind.RESISTOR, secondary = 0xFFD32F2F, tertiary = 0xFFC0C6CC
    )
    "resistor-1k" -> app(
        0xFFD7B98A,
        detail = DetailKind.RESISTOR, secondary = 0xFF6D4C41, tertiary = 0xFFC0C6CC
    )
    "resistor-4k7" -> app(
        0xFFD7B98A,
        detail = DetailKind.RESISTOR, secondary = 0xFFFDD835, tertiary = 0xFFC0C6CC
    )
    "resistor-10k" -> app(
        0xFFD7B98A,
        detail = DetailKind.RESISTOR, secondary = 0xFF6D4C41, tertiary = 0xFFC0C6CC
    )
    "pot-10k" -> app(
        0xFF546E7A,
        detail = DetailKind.POTENTIOMETER, secondary = 0xFF263238, tertiary = 0xFFC0C6CC
    )
    "ldr" -> app(
        0xFFD7B98A, ShapeKind.RECT, 0xFFBF360C,
        detail = DetailKind.GENERIC, secondary = 0xFFBF360C, tertiary = 0xFF5D4037
    )
    "capacitor-100uf" -> app(
        0xFF263238,
        detail = DetailKind.CAPACITOR, secondary = 0xFFC0C6CC, tertiary = 0xFF90CAF9
    )
    "diode-1n4007" -> app(
        0xFF212121,
        detail = DetailKind.DIODE, secondary = 0xFFC0C6CC, tertiary = 0xFFB0BEC5
    )
    "transistor-2n2222" -> app(
        0xFF212121,
        detail = DetailKind.TRANSISTOR, secondary = 0xFF424242, tertiary = 0xFFC0C6CC
    )
    "level-shifter-4ch" -> app(
        0xFF1565C0,
        detail = DetailKind.LEVEL_SHIFTER, secondary = 0xFF212121, tertiary = 0xFFFFFFFF
    )

    // Input
    "pushbutton" -> app(
        0xFF455A64,
        detail = DetailKind.BUTTON, secondary = 0xFF37474F, tertiary = 0xFFD32F2F
    )
    "toggle-switch" -> app(
        0xFF1565C0,
        detail = DetailKind.TOGGLE_SWITCH, secondary = 0xFFC0C6CC, tertiary = 0xFF37474F
    )
    "rotary-encoder" -> app(
        0xFF1E293B,
        detail = DetailKind.ROTARY_ENCODER, secondary = 0xFFC0C6CC, tertiary = 0xFF37474F
    )
    "keypad-4x4" -> app(
        0xFF263238,
        detail = DetailKind.KEYPAD, secondary = 0xFF546E7A, tertiary = 0xFFD32F2F
    )
    "joystick" -> app(
        0xFF1B263B,
        detail = DetailKind.JOYSTICK, secondary = 0xFF37474F, tertiary = 0xFFD32F2F
    )
    "reed-switch" -> app(
        0xFF455A64,
        detail = DetailKind.REED_SWITCH, secondary = 0xFFB2DFDB, tertiary = 0xFFC0C6CC
    )

    // Power
    "battery-9v" -> app(
        0xFF37474F, ShapeKind.RECT, 0xFFFF7043,
        detail = DetailKind.BATTERY_9V, secondary = 0xFFFF7043, tertiary = 0xFFC0C6CC
    )
    "cell-18650" -> app(
        0xFF00897B,
        detail = DetailKind.BATTERY_CELL, secondary = 0xFFC0C6CC, tertiary = 0xFF004D40
    )
    "battery-tile" -> app(
        0xFFEF6C00, ShapeKind.RECT, 0xFFFFE0B2,
        detail = DetailKind.BATTERY_TILE, secondary = 0xFF4CAF50, tertiary = 0xFFC0C6CC
    )
    "mb102" -> app(
        0xFFFFFFFF, ShapeKind.RECT, 0xFFD32F2F,
        detail = DetailKind.POWER_MODULE, secondary = 0xFF263238, tertiary = 0xFF4CAF50
    )
    "buck-converter" -> app(
        0xFF1565C0,
        detail = DetailKind.POWER_MODULE, secondary = 0xFF263238, tertiary = 0xFFEF5350
    )

    // Phase 6
    "pca9685" -> app(
        0xFF10489A, ShapeKind.RECT, 0xFF212121,
        detail = DetailKind.PCA9685, secondary = 0xFF1E2228, tertiary = 0xFFFFFFFF
    )
    "servo-mg996r" -> app(
        0xFF22262B, ShapeKind.RECT, 0xFFFFCA28,
        detail = DetailKind.SERVO, secondary = 0xFFECEFF1, tertiary = 0xFF3E454D
    )
    "servo-mg90s" -> app(
        0xFF1B4F8A, ShapeKind.RECT, 0xFFFFCA28,
        detail = DetailKind.SERVO, secondary = 0xFFF2F5F8, tertiary = 0xFF0E325C
    )
    "vl53l5cx" -> app(
        0xFF181C21, ShapeKind.RECT, 0xFF4FC3F7,
        detail = DetailKind.TOF_SENSOR, secondary = 0xFF0D1014, tertiary = 0xFF90CAF9
    )
    "apds9960" -> app(
        0xFF201D2A, ShapeKind.RECT, 0xFF9575CD,
        detail = DetailKind.GESTURE_SENSOR, secondary = 0xFF0E1015, tertiary = 0xFFEDE7F6
    )
    "ld2410c" -> app(
        0xFFF4F1EA, ShapeKind.RECT, 0xFFD4A024,
        detail = DetailKind.MMWAVE_SENSOR, secondary = 0xFFC99720, tertiary = 0xFF2B2620
    )
    "inmp441" -> app(
        0xFF1C2026, ShapeKind.ROUND, 0xFFD4AF37,
        detail = DetailKind.MIC_MODULE, secondary = 0xFFD4AF37, tertiary = 0xFFFFFFFF
    )
    "psu-5v5a" -> app(
        0xFF3A424A, ShapeKind.RECT, 0xFFD32F2F,
        detail = DetailKind.BENCH_PSU, secondary = 0xFF262B31, tertiary = 0xFFF5F0E6
    )

    else -> when (part.category) {
        "Sensors" -> app(0xFF2E7D32, detail = DetailKind.MODULE_PCB)
        "Actuators" -> app(0xFF6A1B9A, detail = DetailKind.GENERIC)
        "Displays" -> app(0xFF37474F, detail = DetailKind.GENERIC)
        "Power" -> app(0xFFEF6C00, detail = DetailKind.POWER_MODULE)
        "Input" -> app(0xFF00838F, detail = DetailKind.GENERIC)
        "Passives" -> app(0xFF8D6E63, detail = DetailKind.GENERIC)
        "Modules" -> app(0xFF283593, detail = DetailKind.MODULE_PCB)
        else -> app(0xFF607D8B, detail = DetailKind.GENERIC)
    }
}

fun boardAppearance(board: BoardDef): PartAppearance = when {
    board.chip.startsWith("ESP32-S3") -> app(
        0xFF212124, ShapeKind.BOARD,
        detail = DetailKind.BOARD_PCB, secondary = 0xFFC0C6CC, tertiary = 0xFFFFFFFF
    )
    board.chip.startsWith("ESP32-S2") -> app(
        0xFF8E1414, ShapeKind.BOARD,
        detail = DetailKind.BOARD_PCB, secondary = 0xFFC0C6CC, tertiary = 0xFFFFFFFF
    )
    board.chip.startsWith("ESP32-C3") -> app(
        0xFFF5F5F0, ShapeKind.BOARD,
        detail = DetailKind.BOARD_PCB, secondary = 0xFFC0C6CC, tertiary = 0xFF212121
    )
    board.chip.startsWith("ESP32-C6") -> app(
        0xFF212124, ShapeKind.BOARD,
        detail = DetailKind.BOARD_PCB, secondary = 0xFFC0C6CC, tertiary = 0xFFFFFFFF
    )
    board.chip.startsWith("ESP32-H2") -> app(
        0xFF1B5E20, ShapeKind.BOARD,
        detail = DetailKind.BOARD_PCB, secondary = 0xFFC0C6CC, tertiary = 0xFFFFFFFF
    )
    else -> app(
        0xFF1A237E, ShapeKind.BOARD,
        detail = DetailKind.BOARD_PCB, secondary = 0xFFC0C6CC, tertiary = 0xFFFFFFFF
    )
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
