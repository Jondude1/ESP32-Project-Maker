package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.PartDef
import com.jondude.esp32projectmaker.model.PartPinDef
import com.jondude.esp32projectmaker.model.PinRole
import com.jondude.esp32projectmaker.model.PinSide

/**
 * Parts bin, data-driven. Every pin carries its electrical role and voltage
 * limits — that is all the validation engine needs. How a part *looks* is in
 * Appearance.kt, deliberately separate.
 */

private fun pin(
    id: String, label: String, role: PinRole,
    side: PinSide = PinSide.BOTTOM,
    volts: Double = 3.3, maxVolts: Double = 3.6, minVolts: Double = 0.0
) = PartPinDef(id, label, role, side, 0, volts, maxVolts, minVolts)

/** Assign per-side indices in declaration order. */
private fun pins(vararg p: PartPinDef): List<PartPinDef> {
    val counters = mutableMapOf<PinSide, Int>()
    return p.map {
        val i = counters.getOrDefault(it.side, 0)
        counters[it.side] = i + 1
        it.copy(index = i)
    }
}

private fun vcc(side: PinSide = PinSide.TOP, volts: Double = 3.3, max: Double = 5.5, min: Double = 2.8) =
    pin("VCC", "VCC", PinRole.POWER_IN, side, volts, max, min)

private fun gnd(side: PinSide = PinSide.TOP) =
    pin("GND", "GND", PinRole.GROUND, side, volts = 0.0, maxVolts = 30.0)

private fun part(
    id: String, name: String, category: String, description: String,
    currentMa: Double = 0.0, i2cAddress: Int? = null, servoOrMotor: Boolean = false,
    w: Float = 30f, h: Float = 20f, pins: List<PartPinDef> = emptyList()
) = PartDef(id, name, category, description, currentMa, i2cAddress, servoOrMotor, w, h, pins)

// ---------------------------------------------------------------- Bench
private val breadboard830 = part(
    "breadboard-830", "Breadboard 830", "Bench",
    "Full-size solderless breadboard, 830 tie points. In this app wires are the nets — the board is your layout surface.",
    w = 165f, h = 55f
)
private val breadboard400 = part(
    "breadboard-400", "Breadboard 400", "Bench",
    "Half-size solderless breadboard, 400 tie points.",
    w = 82f, h = 55f
)
private val jumperSet = part(
    "jumper-wires", "Jumper wires (set)", "Bench",
    "M-M / M-F / F-F jumper wires in the usual colours. You don't place these — every wire you draw on the bench is one.",
    w = 40f, h = 15f
)
private val usbCable = part(
    "usb-cable", "USB cable", "Bench",
    "The board's USB lead — power, flashing and Serial. Shown for completeness; the board is assumed powered over USB unless you wire a supply.",
    w = 35f, h = 12f
)

// ---------------------------------------------------------------- Power
private val mb102 = part(
    "mb102", "MB102 breadboard supply", "Power",
    "Plugs onto a breadboard's rails; each side switchable 3.3 V / 5 V, ~700 mA total from a 7–12 V wall input.",
    w = 55f, h = 35f,
    pins = pins(
        pin("3V3", "3.3V", PinRole.POWER_OUT, PinSide.BOTTOM, volts = 3.3, maxVolts = 3.6),
        pin("5V", "5V", PinRole.POWER_OUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("GND", "GND", PinRole.GROUND, PinSide.BOTTOM, volts = 0.0, maxVolts = 30.0),
        pin("GND2", "GND", PinRole.GROUND, PinSide.BOTTOM, volts = 0.0, maxVolts = 30.0)
    )
)
private val battery9v = part(
    "battery-9v", "9 V battery", "Power",
    "PP3 9 V battery. Feed a board's VIN or an MB102 — never a 3.3 V or 5 V pin directly.",
    w = 26f, h = 48f,
    pins = pins(
        pin("POS", "+", PinRole.POWER_OUT, PinSide.TOP, volts = 9.0, maxVolts = 9.5),
        pin("NEG", "−", PinRole.GROUND, PinSide.TOP, volts = 0.0, maxVolts = 30.0)
    )
)
private val cell18650 = part(
    "cell-18650", "18650 cell + holder", "Power",
    "3.7 V nominal Li-ion cell. Needs a regulator for 3.3 V logic — do not feed a 3V3 pin raw.",
    w = 18f, h = 65f,
    pins = pins(
        pin("POS", "+", PinRole.POWER_OUT, PinSide.TOP, volts = 3.7, maxVolts = 4.2),
        pin("NEG", "−", PinRole.GROUND, PinSide.TOP, volts = 0.0, maxVolts = 30.0)
    )
)
private val buck = part(
    "buck-converter", "Buck converter (adjustable)", "Power",
    "LM2596-style step-down module. Set the output with the trim pot before connecting your board.",
    currentMa = 0.0, w = 43f, h = 21f,
    pins = pins(
        pin("IN+", "IN+", PinRole.POWER_IN, PinSide.LEFT, volts = 9.0, maxVolts = 35.0, minVolts = 4.0),
        pin("IN-", "IN−", PinRole.GROUND, PinSide.LEFT, volts = 0.0, maxVolts = 30.0),
        pin("OUT+", "OUT+", PinRole.POWER_OUT, PinSide.RIGHT, volts = 3.3, maxVolts = 5.5),
        pin("OUT-", "OUT−", PinRole.GROUND, PinSide.RIGHT, volts = 0.0, maxVolts = 30.0)
    )
)

// ---------------------------------------------------------------- Passives
private fun resistor(id: String, name: String, ohms: String) = part(
    id, name, "Passives", "$ohms resistor. Pins are interchangeable.",
    w = 15f, h = 5f,
    pins = pins(
        pin("A", "A", PinRole.PASSIVE, PinSide.LEFT, maxVolts = 30.0),
        pin("B", "B", PinRole.PASSIVE, PinSide.RIGHT, maxVolts = 30.0)
    )
)
private val pot = part(
    "pot-10k", "Potentiometer 10 kΩ", "Passives",
    "Three legs: ends to power and ground, wiper gives a variable voltage — the classic ADC demo.",
    w = 16f, h = 16f,
    pins = pins(
        pin("VCC", "1", PinRole.POWER_IN, PinSide.BOTTOM, volts = 3.3, maxVolts = 5.5, minVolts = 0.0),
        pin("WIPER", "Wiper", PinRole.OUTPUT, PinSide.BOTTOM, volts = 3.3, maxVolts = 5.5),
        pin("GND", "3", PinRole.GROUND, PinSide.BOTTOM, volts = 0.0, maxVolts = 30.0)
    )
)
private val ldr = part(
    "ldr", "LDR (photoresistor)", "Passives",
    "Light-dependent resistor; resistance falls as light rises. Usually one leg of a divider into an ADC pin.",
    w = 8f, h = 10f,
    pins = pins(
        pin("A", "A", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 30.0),
        pin("B", "B", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 30.0)
    )
)
private val capacitor = part(
    "capacitor-100uf", "Capacitor 100 µF", "Passives",
    "Electrolytic smoothing cap — the fix for servo brown-outs when placed across a supply rail.",
    w = 8f, h = 12f,
    pins = pins(
        pin("POS", "+", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 16.0),
        pin("NEG", "−", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 16.0)
    )
)
private val diode = part(
    "diode-1n4007", "Diode 1N4007", "Passives",
    "General-purpose rectifier; also the flyback diode you put across coils and solenoids.",
    w = 12f, h = 5f,
    pins = pins(
        pin("A", "Anode", PinRole.PASSIVE, PinSide.LEFT, maxVolts = 30.0),
        pin("K", "Cathode", PinRole.PASSIVE, PinSide.RIGHT, maxVolts = 30.0)
    )
)
private val transistor = part(
    "transistor-2n2222", "Transistor 2N2222", "Passives",
    "NPN transistor for switching loads a GPIO can't drive directly. Pins: emitter, base, collector (flat side facing you).",
    w = 10f, h = 8f,
    pins = pins(
        pin("E", "E", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 30.0),
        pin("B", "B", PinRole.INPUT, PinSide.BOTTOM, volts = 3.3, maxVolts = 5.0),
        pin("C", "C", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 30.0)
    )
)
private val levelShifter = part(
    "level-shifter-4ch", "Logic level shifter (4 ch)", "Passives",
    "Bidirectional 3.3 V ↔ 5 V shifter (BSS138 style). HV to the 5 V side, LV to the 3.3 V side, ground common.",
    w = 15f, h = 18f,
    pins = pins(
        pin("HV", "HV", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 6.0, minVolts = 4.5),
        pin("LV", "LV", PinRole.POWER_IN, PinSide.TOP, volts = 3.3, maxVolts = 3.6, minVolts = 2.8),
        pin("GND", "GND", PinRole.GROUND, PinSide.TOP, volts = 0.0, maxVolts = 30.0),
        pin("HV1", "HV1", PinRole.IO, PinSide.RIGHT, volts = 5.0, maxVolts = 6.0),
        pin("HV2", "HV2", PinRole.IO, PinSide.RIGHT, volts = 5.0, maxVolts = 6.0),
        pin("LV1", "LV1", PinRole.IO, PinSide.LEFT, volts = 3.3, maxVolts = 3.6),
        pin("LV2", "LV2", PinRole.IO, PinSide.LEFT, volts = 3.3, maxVolts = 3.6)
    )
)

// ---------------------------------------------------------------- Input
private val pushbutton = part(
    "pushbutton", "Pushbutton (tact)", "Input",
    "Momentary tact switch, shown as its two terminal pairs. Watch for floating inputs — use a pull-up/down.",
    w = 12f, h = 12f,
    pins = pins(
        pin("A", "A", PinRole.PASSIVE, PinSide.LEFT, maxVolts = 12.0),
        pin("B", "B", PinRole.PASSIVE, PinSide.RIGHT, maxVolts = 12.0)
    )
)
private val toggleSwitch = part(
    "toggle-switch", "Toggle switch (SPDT)", "Input",
    "Single-pole double-throw: the common leg connects to one side or the other.",
    w = 12f, h = 19f,
    pins = pins(
        pin("COM", "COM", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 12.0),
        pin("A", "A", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 12.0),
        pin("B", "B", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 12.0)
    )
)
private val encoder = part(
    "rotary-encoder", "Rotary encoder (KY-040)", "Input",
    "Incremental encoder with push button. CLK/DT are read as a quadrature pair; SW is the shaft press.",
    currentMa = 1.0, w = 32f, h = 20f,
    pins = pins(
        vcc(), gnd(),
        pin("CLK", "CLK", PinRole.OUTPUT, PinSide.BOTTOM),
        pin("DT", "DT", PinRole.OUTPUT, PinSide.BOTTOM),
        pin("SW", "SW", PinRole.OUTPUT, PinSide.BOTTOM)
    )
)
private val keypad = part(
    "keypad-4x4", "Keypad 4×4", "Input",
    "Membrane matrix keypad: 4 row pins + 4 column pins, scanned by the code.",
    w = 69f, h = 77f,
    pins = pins(
        *Array(8) { i ->
            pin(if (i < 4) "R${i + 1}" else "C${i - 3}", if (i < 4) "R${i + 1}" else "C${i - 3}",
                PinRole.IO, PinSide.BOTTOM)
        }
    )
)
private val joystick = part(
    "joystick", "Joystick module", "Input",
    "Two analogue axes (X/Y potentiometers) plus a push button.",
    currentMa = 1.0, w = 26f, h = 34f,
    pins = pins(
        vcc(), gnd(),
        pin("VRX", "VRx", PinRole.OUTPUT, PinSide.BOTTOM),
        pin("VRY", "VRy", PinRole.OUTPUT, PinSide.BOTTOM),
        pin("SW", "SW", PinRole.OUTPUT, PinSide.BOTTOM)
    )
)
private val reed = part(
    "reed-switch", "Reed switch", "Input",
    "Closes when a magnet comes near — the classic door/window sensor.",
    w = 20f, h = 6f,
    pins = pins(
        pin("A", "A", PinRole.PASSIVE, PinSide.LEFT, maxVolts = 12.0),
        pin("B", "B", PinRole.PASSIVE, PinSide.RIGHT, maxVolts = 12.0)
    )
)

// ---------------------------------------------------------------- Sensors
private fun dht(id: String, name: String, ma: Double) = part(
    id, name, "Sensors",
    "Temperature + humidity sensor, single-wire protocol. Needs a 4.7–10 kΩ pull-up on DATA in real builds (most modules include one).",
    currentMa = ma, w = 16f, h = 26f,
    pins = pins(
        vcc(),
        gnd(),
        pin("DATA", "DATA", PinRole.IO, PinSide.BOTTOM)
    )
)
private val bme280 = part(
    "bme280", "BME280 (I2C)", "Sensors",
    "Temperature, humidity and pressure over I2C. Address 0x76 (0x77 with SDO high).",
    currentMa = 1.0, i2cAddress = 0x76, w = 16f, h = 14f,
    pins = pins(
        vcc(), gnd(),
        pin("SDA", "SDA", PinRole.IO, PinSide.BOTTOM),
        pin("SCL", "SCL", PinRole.INPUT, PinSide.BOTTOM)
    )
)
private val ds18b20 = part(
    "ds18b20", "DS18B20 thermometer", "Sensors",
    "1-Wire digital thermometer. Needs a 4.7 kΩ pull-up on DQ.",
    currentMa = 1.5, w = 10f, h = 14f,
    pins = pins(
        vcc(),
        gnd(),
        pin("DQ", "DQ", PinRole.IO, PinSide.BOTTOM)
    )
)
private val pir = part(
    "pir-hcsr501", "PIR motion sensor HC-SR501", "Sensors",
    "Passive infrared motion detector. OUT goes 3.3 V HIGH on motion — ESP32-safe directly.",
    currentMa = 0.1, w = 32f, h = 24f,
    pins = pins(
        pin("VCC", "VCC", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 12.0, minVolts = 4.5),
        gnd(),
        pin("OUT", "OUT", PinRole.OUTPUT, PinSide.BOTTOM, volts = 3.3, maxVolts = 3.6)
    )
)
private val hcsr04 = part(
    "hc-sr04", "Ultrasonic HC-SR04", "Sensors",
    "Distance by sonar, 2–400 cm. Runs on 5 V and its ECHO pin outputs 5 V — level-shift or divide it before an ESP32 GPIO.",
    currentMa = 15.0, w = 45f, h = 20f,
    pins = pins(
        pin("VCC", "VCC", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 5.5, minVolts = 4.5),
        gnd(),
        pin("TRIG", "TRIG", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("ECHO", "ECHO", PinRole.OUTPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5)
    )
)
private val mq2 = part(
    "mq2", "Gas sensor MQ-2", "Sensors",
    "Smoke/LPG sensor with a heater (5 V, ~150 mA). Analogue out falls as gas rises.",
    currentMa = 150.0, w = 32f, h = 22f,
    pins = pins(
        pin("VCC", "VCC", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 5.5, minVolts = 4.8),
        gnd(),
        pin("AOUT", "AO", PinRole.OUTPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.0),
        pin("DOUT", "DO", PinRole.OUTPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.0)
    )
)
private val soil = part(
    "soil-moisture", "Soil moisture (capacitive)", "Sensors",
    "Capacitive soil probe — no exposed contacts to corrode. Analogue out: higher = drier.",
    currentMa = 5.0, w = 23f, h = 98f,
    pins = pins(
        vcc(), gnd(),
        pin("AOUT", "AOUT", PinRole.OUTPUT, PinSide.BOTTOM)
    )
)
private val irReceiver = part(
    "ir-receiver", "IR receiver (VS1838B)", "Sensors",
    "38 kHz infrared receiver for remote controls.",
    currentMa = 1.0, w = 18f, h = 24f,
    pins = pins(
        vcc(), gnd(),
        pin("OUT", "OUT", PinRole.OUTPUT, PinSide.BOTTOM)
    )
)
private val rc522 = part(
    "rfid-rc522", "RFID reader RC522 (SPI)", "Sensors",
    "13.56 MHz RFID over SPI. Strictly 3.3 V — 5 V will kill it.",
    currentMa = 25.0, w = 60f, h = 40f,
    pins = pins(
        pin("VCC", "3.3V", PinRole.POWER_IN, PinSide.TOP, volts = 3.3, maxVolts = 3.6, minVolts = 2.8),
        gnd(),
        pin("MOSI", "MOSI", PinRole.INPUT, PinSide.BOTTOM),
        pin("MISO", "MISO", PinRole.OUTPUT, PinSide.BOTTOM),
        pin("SCK", "SCK", PinRole.INPUT, PinSide.BOTTOM),
        pin("SDA", "SS", PinRole.INPUT, PinSide.BOTTOM),
        pin("RST", "RST", PinRole.INPUT, PinSide.BOTTOM)
    )
)
private val mpu6050 = part(
    "mpu6050", "MPU6050 gyro/accel (I2C)", "Sensors",
    "6-axis IMU over I2C. Address 0x68 (0x69 with AD0 high).",
    currentMa = 4.0, i2cAddress = 0x68, w = 21f, h = 16f,
    pins = pins(
        vcc(), gnd(),
        pin("SDA", "SDA", PinRole.IO, PinSide.BOTTOM),
        pin("SCL", "SCL", PinRole.INPUT, PinSide.BOTTOM),
        pin("INT", "INT", PinRole.OUTPUT, PinSide.BOTTOM)
    )
)

// ---------------------------------------------------------------- Displays & indicators
private fun led(id: String, name: String, colour: String) = part(
    id, name, "Displays", "5 mm $colour LED. Long leg = anode. Always use a series resistor (220 Ω is the usual pick).",
    currentMa = 20.0, w = 8f, h = 12f,
    pins = pins(
        pin("A", "A (+)", PinRole.INPUT, PinSide.BOTTOM, volts = 3.3, maxVolts = 5.0),
        pin("K", "K (−)", PinRole.PASSIVE, PinSide.BOTTOM, volts = 0.0, maxVolts = 5.0)
    )
)
private val ledRgb = part(
    "led-rgb", "RGB LED (common cathode)", "Displays",
    "Three LEDs in one package; the long leg is the shared cathode.",
    currentMa = 60.0, w = 10f, h = 14f,
    pins = pins(
        pin("R", "R", PinRole.INPUT, PinSide.BOTTOM, maxVolts = 5.0),
        pin("G", "G", PinRole.INPUT, PinSide.BOTTOM, maxVolts = 5.0),
        pin("B", "B", PinRole.INPUT, PinSide.BOTTOM, maxVolts = 5.0),
        pin("K", "K (−)", PinRole.PASSIVE, PinSide.BOTTOM, volts = 0.0, maxVolts = 5.0)
    )
)
private val neopixel = part(
    "neopixel-strip", "NeoPixel strip (WS2812B)", "Displays",
    "Addressable RGB strip, ~60 mA per pixel at full white. Data in at the arrow end; a 5 V supply sized for the pixel count.",
    currentMa = 300.0, servoOrMotor = false, w = 120f, h = 10f,
    pins = pins(
        pin("VCC", "5V", PinRole.POWER_IN, PinSide.LEFT, volts = 5.0, maxVolts = 5.5, minVolts = 4.5),
        pin("GND", "GND", PinRole.GROUND, PinSide.LEFT, volts = 0.0, maxVolts = 30.0),
        pin("DIN", "DIN", PinRole.INPUT, PinSide.LEFT, volts = 5.0, maxVolts = 5.5)
    )
)
private val oled = part(
    "oled-ssd1306", "OLED display SSD1306 128×64 (I2C)", "Displays",
    "0.96″ monochrome OLED over I2C. Address 0x3C (some boards 0x3D).",
    currentMa = 20.0, i2cAddress = 0x3C, w = 27f, h = 27f,
    pins = pins(
        vcc(), gnd(),
        pin("SDA", "SDA", PinRole.IO, PinSide.BOTTOM),
        pin("SCL", "SCL", PinRole.INPUT, PinSide.BOTTOM)
    )
)
private val tft = part(
    "tft-st7735", "TFT display ST7735 1.8″ (SPI)", "Displays",
    "160×128 colour TFT over SPI. 3.3 V logic; backlight from VCC.",
    currentMa = 40.0, w = 35f, h = 55f,
    pins = pins(
        vcc(), gnd(),
        pin("SCK", "SCK", PinRole.INPUT, PinSide.BOTTOM),
        pin("MOSI", "SDA", PinRole.INPUT, PinSide.BOTTOM),
        pin("CS", "CS", PinRole.INPUT, PinSide.BOTTOM),
        pin("DC", "DC", PinRole.INPUT, PinSide.BOTTOM),
        pin("RST", "RST", PinRole.INPUT, PinSide.BOTTOM)
    )
)
private val lcd = part(
    "lcd-1602-i2c", "LCD 16×2 with I2C backpack", "Displays",
    "Character LCD on a PCF8574 backpack. Most backpacks need 5 V. Address usually 0x27 (some 0x3F).",
    currentMa = 30.0, i2cAddress = 0x27, w = 80f, h = 36f,
    pins = pins(
        pin("VCC", "VCC", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 5.5, minVolts = 4.5),
        gnd(),
        pin("SDA", "SDA", PinRole.IO, PinSide.BOTTOM),
        pin("SCL", "SCL", PinRole.INPUT, PinSide.BOTTOM)
    )
)
private val max7219 = part(
    "max7219-matrix", "MAX7219 8×8 LED matrix", "Displays",
    "8×8 dot matrix on a MAX7219 driver, SPI-like 3-wire interface. 5 V supply.",
    currentMa = 120.0, w = 32f, h = 32f,
    pins = pins(
        pin("VCC", "VCC", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 5.5, minVolts = 4.5),
        gnd(),
        pin("DIN", "DIN", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("CS", "CS", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("CLK", "CLK", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5)
    )
)
private val sevenSeg = part(
    "7seg-4digit", "7-segment display (4 digit, TM1637)", "Displays",
    "Four-digit display on a TM1637 driver — two signal wires (CLK/DIO).",
    currentMa = 50.0, w = 42f, h = 24f,
    pins = pins(
        vcc(), gnd(),
        pin("CLK", "CLK", PinRole.INPUT, PinSide.BOTTOM),
        pin("DIO", "DIO", PinRole.IO, PinSide.BOTTOM)
    )
)
private val buzzerActive = part(
    "buzzer-active", "Buzzer (active)", "Displays",
    "Active buzzer: give it power and it beeps at its built-in tone.",
    currentMa = 30.0, w = 12f, h = 12f,
    pins = pins(
        pin("POS", "+", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("NEG", "−", PinRole.GROUND, PinSide.BOTTOM, volts = 0.0, maxVolts = 30.0)
    )
)
private val buzzerPassive = part(
    "buzzer-passive", "Buzzer (passive)", "Displays",
    "Passive buzzer: you supply the tone with PWM — that's how melodies are made.",
    currentMa = 25.0, w = 12f, h = 12f,
    pins = pins(
        pin("POS", "+", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("NEG", "−", PinRole.GROUND, PinSide.BOTTOM, volts = 0.0, maxVolts = 30.0)
    )
)

// ---------------------------------------------------------------- Actuators
private val servo = part(
    "servo-sg90", "Servo SG90", "Actuators",
    "Micro servo, 4.8–6 V, draws 250 mA+ and spikes far higher under load. Power it from 5 V, not the board's 3.3 V rail.",
    currentMa = 250.0, servoOrMotor = true, w = 32f, h = 12f,
    pins = pins(
        pin("VCC", "VCC (red)", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 6.0, minVolts = 4.5),
        pin("GND", "GND (brown)", PinRole.GROUND, PinSide.TOP, volts = 0.0, maxVolts = 30.0),
        pin("SIG", "SIG (orange)", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 6.0)
    )
)
private val stepper = part(
    "stepper-28byj48", "Stepper 28BYJ-48 + ULN2003", "Actuators",
    "Geared stepper on its ULN2003 driver board. Four inputs, 5 V supply.",
    currentMa = 240.0, servoOrMotor = true, w = 35f, h = 28f,
    pins = pins(
        pin("VCC", "+", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 12.0, minVolts = 4.5),
        pin("GND", "−", PinRole.GROUND, PinSide.TOP, volts = 0.0, maxVolts = 30.0),
        pin("IN1", "IN1", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("IN2", "IN2", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("IN3", "IN3", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("IN4", "IN4", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5)
    )
)
private val dcMotor = part(
    "dc-motor", "DC motor (toy)", "Actuators",
    "Small DC motor. Never drive from a GPIO — go through a driver (L298N, transistor). Stall current is the hungry number.",
    currentMa = 500.0, servoOrMotor = true, w = 25f, h = 20f,
    pins = pins(
        pin("POS", "+", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 12.0),
        pin("NEG", "−", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 12.0)
    )
)
private val l298n = part(
    "l298n", "Motor driver L298N", "Actuators",
    "Dual H-bridge for two DC motors (or one stepper). Motor supply 5–35 V; logic 5 V; has a 5 V output when the jumper is on.",
    currentMa = 40.0, w = 43f, h = 43f,
    pins = pins(
        pin("VM", "12V in", PinRole.POWER_IN, PinSide.LEFT, volts = 9.0, maxVolts = 35.0, minVolts = 4.8),
        pin("GND", "GND", PinRole.GROUND, PinSide.LEFT, volts = 0.0, maxVolts = 30.0),
        pin("V5", "5V out", PinRole.POWER_OUT, PinSide.LEFT, volts = 5.0, maxVolts = 5.5),
        pin("ENA", "ENA", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("IN1", "IN1", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("IN2", "IN2", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("IN3", "IN3", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("IN4", "IN4", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("ENB", "ENB", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5),
        pin("OUT1", "OUT1", PinRole.OUTPUT, PinSide.RIGHT, volts = 9.0, maxVolts = 35.0),
        pin("OUT2", "OUT2", PinRole.OUTPUT, PinSide.RIGHT, volts = 9.0, maxVolts = 35.0),
        pin("OUT3", "OUT3", PinRole.OUTPUT, PinSide.RIGHT, volts = 9.0, maxVolts = 35.0),
        pin("OUT4", "OUT4", PinRole.OUTPUT, PinSide.RIGHT, volts = 9.0, maxVolts = 35.0)
    )
)
private fun relay(id: String, name: String, channels: Int, ma: Double) = part(
    id, name, "Actuators",
    "$channels-channel relay module (opto-isolated, 5 V coil supply). Contact side (COM/NO/NC) switches the load; keep mains to the real bench, not the mockup.",
    currentMa = ma, w = (channels * 17f + 10f), h = 36f,
    pins = pins(
        pin("VCC", "VCC", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 5.5, minVolts = 4.5),
        gnd(PinSide.TOP),
        *Array(channels) { i -> pin("IN${i + 1}", "IN${i + 1}", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 5.5) },
        *Array(channels) { i -> pin("COM${i + 1}", "COM${i + 1}", PinRole.PASSIVE, PinSide.RIGHT, maxVolts = 30.0) },
        *Array(channels) { i -> pin("NO${i + 1}", "NO${i + 1}", PinRole.PASSIVE, PinSide.RIGHT, maxVolts = 30.0) },
        *Array(channels) { i -> pin("NC${i + 1}", "NC${i + 1}", PinRole.PASSIVE, PinSide.RIGHT, maxVolts = 30.0) }
    )
)
private val solenoid = part(
    "solenoid", "Solenoid (12 V, via transistor)", "Actuators",
    "Push/pull solenoid. Inductive load — always pair with a flyback diode and a transistor/driver stage.",
    currentMa = 600.0, servoOrMotor = true, w = 30f, h = 16f,
    pins = pins(
        pin("POS", "+", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 24.0),
        pin("NEG", "−", PinRole.PASSIVE, PinSide.BOTTOM, maxVolts = 24.0)
    )
)

// ---------------------------------------------------------------- Modules
private val microsd = part(
    "microsd-module", "microSD module (SPI)", "Modules",
    "microSD card over SPI. Most modules take 5 V in (onboard regulator) and level-shift to 3.3 V logic.",
    currentMa = 100.0, w = 42f, h = 24f,
    pins = pins(
        pin("VCC", "VCC", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 5.5, minVolts = 4.5),
        gnd(),
        pin("MISO", "MISO", PinRole.OUTPUT, PinSide.BOTTOM),
        pin("MOSI", "MOSI", PinRole.INPUT, PinSide.BOTTOM),
        pin("SCK", "SCK", PinRole.INPUT, PinSide.BOTTOM),
        pin("CS", "CS", PinRole.INPUT, PinSide.BOTTOM)
    )
)

// ---------------------------------------------------------------- Mosaico parts
private val batteryTile = part(
    "battery-tile", "Battery tile (Mosaico)", "Power",
    "Modular battery/power tile: regulated 5 V and 3.3 V outputs plus ground. Use 5 V for the PIR and NeoPixels.",
    w = 30f, h = 30f,
    pins = pins(
        pin("5V", "5V", PinRole.POWER_OUT, PinSide.TOP, volts = 5.0, maxVolts = 5.5),
        pin("3V3", "3V3", PinRole.POWER_OUT, PinSide.TOP, volts = 3.3, maxVolts = 3.6),
        pin("GND", "GND", PinRole.GROUND, PinSide.BOTTOM, volts = 0.0, maxVolts = 30.0)
    )
)
private val cameraOv2640 = part(
    "camera-ov2640-spi", "Camera module OV2640 (SPI)", "Modules",
    "ArduCAM-style 2 MP camera: frames over SPI, sensor setup (SCCB) over I2C. Strictly 3.3 V. Simulated with a synthetic frame.",
    currentMa = 70.0, i2cAddress = 0x30, w = 34f, h = 34f,
    pins = pins(
        pin("VCC", "3.3V", PinRole.POWER_IN, PinSide.TOP, volts = 3.3, maxVolts = 3.6, minVolts = 2.8),
        gnd(),
        pin("SCK", "SCK", PinRole.INPUT, PinSide.BOTTOM),
        pin("MOSI", "MOSI", PinRole.INPUT, PinSide.BOTTOM),
        pin("MISO", "MISO", PinRole.OUTPUT, PinSide.BOTTOM),
        pin("CS", "CS", PinRole.INPUT, PinSide.BOTTOM),
        pin("SDA", "SDA", PinRole.IO, PinSide.BOTTOM),
        pin("SCL", "SCL", PinRole.IO, PinSide.BOTTOM)
    )
)
private val touchDisplay = part(
    "touch-display", "Touch display 1.8\u2033 ST7735 (SPI)", "Displays",
    "160\u00d7128 colour TFT over SPI with a touch controller (T_CS / T_IRQ). On the bench the touch is simulated: tap the screen while a run is active.",
    currentMa = 60.0, w = 60f, h = 45f,
    pins = pins(
        vcc(), gnd(),
        pin("SCK", "SCK", PinRole.INPUT, PinSide.BOTTOM),
        pin("MOSI", "SDA", PinRole.INPUT, PinSide.BOTTOM),
        pin("CS", "CS", PinRole.INPUT, PinSide.BOTTOM),
        pin("DC", "DC", PinRole.INPUT, PinSide.BOTTOM),
        pin("RST", "RST", PinRole.INPUT, PinSide.BOTTOM),
        pin("T_CS", "T_CS", PinRole.INPUT, PinSide.RIGHT),
        pin("T_IRQ", "T_IRQ", PinRole.OUTPUT, PinSide.RIGHT)
    )
)

// ---------------------------------------------------------------- Phase 6 parts
private val pca9685 = part(
    "pca9685", "PCA9685 16-ch PWM driver (I2C)", "Modules",
    "16-channel 12-bit PWM driver over I2C (address 0x40). Servos plug into the channels; V+ is the servo power rail and must come from a real supply, never the board. The V+ out pin passes that rail on to the servo headers.",
    currentMa = 15.0, i2cAddress = 0x40, w = 62f, h = 25f,
    pins = pins(
        vcc(), gnd(),
        pin("SDA", "SDA", PinRole.IO, PinSide.TOP),
        pin("SCL", "SCL", PinRole.INPUT, PinSide.TOP),
        pin("VPLUS", "V+", PinRole.POWER_IN, PinSide.LEFT, volts = 5.0, maxVolts = 6.0, minVolts = 4.5),
        pin("VPWR", "V+ out", PinRole.POWER_OUT, PinSide.LEFT, volts = 5.0, maxVolts = 6.0),
        *Array(8) { i -> pin("CH$i", "CH$i", PinRole.OUTPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 6.0) },
        *Array(8) { i -> pin("CH${i + 8}", "CH${i + 8}", PinRole.OUTPUT, PinSide.RIGHT, volts = 5.0, maxVolts = 6.0) }
    )
)
private fun servoPins() = pins(
    pin("VCC", "VCC (red)", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 6.0, minVolts = 4.8),
    pin("GND", "GND (brown)", PinRole.GROUND, PinSide.TOP, volts = 0.0, maxVolts = 30.0),
    pin("SIG", "SIG (orange)", PinRole.INPUT, PinSide.BOTTOM, volts = 5.0, maxVolts = 6.0)
)
private val servoMg996r = part(
    "servo-mg996r", "Servo MG996R (metal gear)", "Actuators",
    "Standard metal-gear servo, 4.8–6 V. Stalls at ~2.5 A — power it from a real supply (PCA9685 V+ rail or a bench PSU), never the board.",
    currentMa = 900.0, servoOrMotor = true, w = 55f, h = 20f, pins = servoPins()
)
private val servoMg90s = part(
    "servo-mg90s", "Servo MG90S (metal gear micro)", "Actuators",
    "Metal-gear micro servo, 4.8–6 V, 250 mA+ and far more under load. Power it from a real supply, not the board.",
    currentMa = 250.0, servoOrMotor = true, w = 33f, h = 12f, pins = servoPins()
)
private val vl53l5cx = part(
    "vl53l5cx", "VL53L5CX ToF depth 8×8 (I2C)", "Sensors",
    "Multi-zone time-of-flight sensor: an 8×8 grid of distances over I2C (address 0x29). The sim models a register-lite subset driven by the shared World distance.",
    currentMa = 100.0, i2cAddress = 0x29, w = 25f, h = 15f,
    pins = pins(
        vcc(), gnd(),
        pin("SDA", "SDA", PinRole.IO, PinSide.BOTTOM),
        pin("SCL", "SCL", PinRole.INPUT, PinSide.BOTTOM),
        pin("INT", "INT", PinRole.OUTPUT, PinSide.BOTTOM)
    )
)
private val apds9960 = part(
    "apds9960", "APDS-9960 gesture + proximity (I2C)", "Sensors",
    "Gesture, proximity and colour sensor over I2C (address 0x39). The sim models gesture and proximity only.",
    currentMa = 15.0, i2cAddress = 0x39, w = 20f, h = 15f,
    pins = pins(
        vcc(), gnd(),
        pin("SDA", "SDA", PinRole.IO, PinSide.BOTTOM),
        pin("SCL", "SCL", PinRole.INPUT, PinSide.BOTTOM),
        pin("INT", "INT", PinRole.OUTPUT, PinSide.BOTTOM)
    )
)
private val ld2410c = part(
    "ld2410c", "LD2410C mmWave presence (UART)", "Sensors",
    "24 GHz mmWave presence radar over UART; OUT goes high while someone is present. The World distance is shared with the HC-SR04 and is in cm.",
    currentMa = 80.0, w = 35f, h = 7f,
    pins = pins(
        pin("VCC", "VCC", PinRole.POWER_IN, PinSide.TOP, volts = 5.0, maxVolts = 6.0, minVolts = 4.5),
        gnd(),
        pin("TX", "TX", PinRole.OUTPUT, PinSide.BOTTOM),
        pin("RX", "RX", PinRole.INPUT, PinSide.BOTTOM),
        pin("OUT", "OUT (presence)", PinRole.OUTPUT, PinSide.BOTTOM)
    )
)
private val inmp441 = part(
    "inmp441", "INMP441 mic (I2S)", "Sensors",
    "I2S MEMS microphone. The sim models sound level only, not audio samples.",
    currentMa = 2.0, w = 15f, h = 12f,
    pins = pins(
        pin("VDD", "VDD", PinRole.POWER_IN, PinSide.TOP, volts = 3.3, maxVolts = 3.6, minVolts = 1.8),
        gnd(),
        pin("SCK", "BCK", PinRole.INPUT, PinSide.BOTTOM),
        pin("WS", "WS", PinRole.INPUT, PinSide.BOTTOM),
        pin("SD", "SD", PinRole.OUTPUT, PinSide.BOTTOM),
        pin("LR", "L/R", PinRole.PASSIVE, PinSide.BOTTOM)
    )
)
private val psu5v5a = part(
    "psu-5v5a", "Bench PSU 5 V 5 A", "Power",
    "The servo-rail supply: 5 V at up to 5 A, screw-terminal outputs ×2.",
    w = 110f, h = 55f,
    pins = pins(
        pin("POS", "5V", PinRole.POWER_OUT, PinSide.RIGHT, volts = 5.0, maxVolts = 5.5),
        pin("NEG", "GND", PinRole.GROUND, PinSide.RIGHT, volts = 0.0, maxVolts = 30.0),
        pin("POS2", "5V", PinRole.POWER_OUT, PinSide.RIGHT, volts = 5.0, maxVolts = 5.5),
        pin("NEG2", "GND", PinRole.GROUND, PinSide.RIGHT, volts = 0.0, maxVolts = 30.0)
    )
)

val ALL_PARTS: List<PartDef> = listOf(
    // Bench
    breadboard830, breadboard400, jumperSet, usbCable,
    // Power
    mb102, battery9v, cell18650, buck,
    // Passives
    resistor("resistor-220", "Resistor 220 Ω", "220 Ω"),
    resistor("resistor-1k", "Resistor 1 kΩ", "1 kΩ"),
    resistor("resistor-4k7", "Resistor 4.7 kΩ", "4.7 kΩ"),
    resistor("resistor-10k", "Resistor 10 kΩ", "10 kΩ"),
    pot, ldr, capacitor, diode, transistor, levelShifter,
    // Input
    pushbutton, toggleSwitch, encoder, keypad, joystick, reed,
    // Sensors
    dht("dht11", "DHT11 temp/humidity", 2.5),
    dht("dht22", "DHT22 temp/humidity", 2.5),
    bme280, ds18b20, pir, hcsr04, mq2, soil, irReceiver, rc522, mpu6050,
    // Displays & indicators
    led("led-red", "LED red", "red"),
    led("led-green", "LED green", "green"),
    led("led-blue", "LED blue", "blue"),
    led("led-yellow", "LED yellow", "yellow"),
    ledRgb, neopixel, oled, tft, lcd, max7219, sevenSeg, buzzerActive, buzzerPassive,
    // Actuators
    servo, stepper, dcMotor, l298n,
    relay("relay-1ch", "Relay module 1-channel", 1, 90.0),
    relay("relay-2ch", "Relay module 2-channel", 2, 180.0),
    relay("relay-4ch", "Relay module 4-channel", 4, 360.0),
    solenoid,
    // Modules
    microsd,
    // Mosaico
    batteryTile, cameraOv2640, touchDisplay,
    // Phase 6
    pca9685, servoMg996r, servoMg90s, vl53l5cx, apds9960, ld2410c, inmp441, psu5v5a
)

fun partById(id: String): PartDef? = ALL_PARTS.firstOrNull { it.id == id }

val PART_CATEGORIES: List<String> = ALL_PARTS.map { it.category }.distinct()
