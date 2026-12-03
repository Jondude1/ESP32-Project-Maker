package com.jondude.esp32projectmaker.teach

import com.jondude.esp32projectmaker.agent.CodeLanguage
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE

/**
 * Shipped teach-mode lesson: "Sense the room" on an ESP32 DevKitC V4 bench.
 *
 * Builds a complete, validator-clean circuit:
 * - DHT22 temp/humidity sensor: VCC -> 3V3, GND -> GND, DATA -> GPIO4
 * - SSD1306 128x64 OLED (I2C): VCC -> 3V3, GND -> GND, SDA -> GPIO21, SCL -> GPIO22
 * - Red LED + 220 Ω current-limiting resistor (same series topology as DemoProject):
 *   GPIO32 -> resistor-220 A, resistor-220 B -> led-red A, led-red K -> GND
 * - MicroPython written in 3 plain-language teaching blocks whose pins match the wiring exactly.
 */
object SenseTheRoom {

    const val BOARD_ID = "esp32-devkitc-v4"

    val CODE_BLOCK_1_SETUP = """
# "Sense the room" — DHT22 on GPIO4, SSD1306 OLED on I2C (SDA 21 / SCL 22),
# and a red LED (through a 220 ohm resistor) on GPIO32.

# --- 1. Imports & hardware setup ----------------------------------------
import utime
import dht
import ssd1306
from machine import Pin, I2C

led = Pin(32, Pin.OUT)                   # GPIO32 drives the red LED
sensor = dht.DHT22(Pin(4))               # DHT22 DATA pin is wired to GPIO4
i2c = I2C(0, scl=Pin(22), sda=Pin(21))   # I2C bus 0 on the DevKitC default pins
oled = ssd1306.SSD1306_I2C(128, 64, i2c) # 128x64 OLED display at address 0x3C
""".trimStart().trimEnd()

    val CODE_BLOCK_2_READ_AND_OLED = """
# --- 2. Main loop: read the sensor, print, and draw on the OLED ----------
count = 0
while True:
    # Ask the DHT22 for a fresh reading, then pull temperature and humidity.
    sensor.measure()
    temp = sensor.temperature()          # degrees C from the simulated room
    hum = sensor.humidity()              # percent relative humidity
    count += 1
    print("#%d  Temp: %.1f C  Hum: %.1f %%" % (count, temp, hum))

    # Redraw the OLED: clear the screen, write three lines, then push it out.
    oled.fill(0)
    oled.text("Sense the room", 0, 0)
    oled.text("Temp: %.1f C" % temp, 0, 20)
    oled.text("Hum:  %.1f %%" % hum, 0, 32)
    oled.show()
""".trimStart().trimEnd()

    val CODE_BLOCK_3_WARM_LED = """
    # --- 3. Warm-room LED indicator --------------------------------------
    # Light the red LED when temperature reaches 25 C or warmer; off below that.
    if temp >= 25.0:
        led.value(1)
    else:
        led.value(0)
    utime.sleep_ms(1000)                 # wait 1 second before the next reading
""".trimStart('\n').trimEnd()

    val FULL_EXPECTED_CODE: String =
        CODE_BLOCK_1_SETUP + "\n\n" + CODE_BLOCK_2_READ_AND_OLED + "\n" + CODE_BLOCK_3_WARM_LED

    val lesson: Lesson = Lesson(
        id = "sense-the-room",
        title = "Sense the room",
        summary = "Wire a DHT22 sensor, an SSD1306 OLED screen, and a warm-room red LED on an ESP32 DevKitC V4, then run MicroPython to see live readings.",
        requiredBoardId = BOARD_ID,
        steps = listOf(
            LessonStep.Say(
                id = "intro",
                title = "What we're building",
                text = "Let's build a room monitor on the ESP32 DevKitC V4: a DHT22 temperature/humidity sensor, a 128×64 OLED screen to show live readings, and a red LED (with a 220 Ω resistor) that lights up when the room gets warm (25 °C+). You can do each step yourself on the bench or tap 'Do it for me' and watch it happen."
            ),
            // --- Place parts ------------------------------------------------
            LessonStep.PlacePart(
                id = "place-dht22",
                title = "Place the DHT22 sensor",
                instruction = "Add a DHT22 temp/humidity sensor from the Parts bin (Sensors) — this measures the room's temperature and humidity over a single data pin.",
                partId = "dht22",
                x = 420f,
                y = 40f
            ),
            LessonStep.PlacePart(
                id = "place-oled",
                title = "Place the SSD1306 OLED display",
                instruction = "Add an OLED display SSD1306 128×64 (I2C) from the Parts bin (Displays) — we'll show live temperature and humidity right on this mini screen.",
                partId = "oled-ssd1306",
                x = 680f,
                y = 40f
            ),
            LessonStep.PlacePart(
                id = "place-led",
                title = "Place the red LED",
                instruction = "Add a red LED from the Parts bin (Displays) — it will act as our warm-room indicator light.",
                partId = "led-red",
                x = 680f,
                y = 420f
            ),
            LessonStep.PlacePart(
                id = "place-resistor",
                title = "Place a 220 Ω resistor",
                instruction = "Add a 220 Ω resistor from the Parts bin (Passives). Always put a series resistor with an LED so the ESP32 GPIO pin doesn't push too much current through it.",
                partId = "resistor-220",
                x = 420f,
                y = 420f
            ),
            // --- Wire DHT22 -------------------------------------------------
            LessonStep.Wire(
                id = "wire-dht-vcc",
                title = "Power the DHT22 (3.3 V)",
                instruction = "Wire the DHT22's VCC pin to the board's 3V3 pin so the sensor gets regulated 3.3 V power.",
                fromSpec = PinSpec("dht22", "VCC"),
                toSpec = PinSpec(BOARD_INSTANCE, "3V3")
            ),
            LessonStep.Wire(
                id = "wire-dht-gnd",
                title = "Ground the DHT22",
                instruction = "Wire the DHT22's GND pin to a GND pin on the board to complete its power return path.",
                fromSpec = PinSpec("dht22", "GND"),
                toSpec = PinSpec(BOARD_INSTANCE, "GND")
            ),
            LessonStep.Wire(
                id = "wire-dht-data",
                title = "Connect DHT22 DATA to GPIO4",
                instruction = "Wire the DHT22's DATA pin to board GPIO4 — the ESP32 will read digital temperature and humidity pulses on this pin.",
                fromSpec = PinSpec("dht22", "DATA"),
                toSpec = PinSpec(BOARD_INSTANCE, "GPIO4")
            ),
            // --- Wire OLED --------------------------------------------------
            LessonStep.Wire(
                id = "wire-oled-vcc",
                title = "Power the OLED (3.3 V)",
                instruction = "Wire the OLED's VCC pin to board 3V3 so the display shares the clean 3.3 V logic rail.",
                fromSpec = PinSpec("oled-ssd1306", "VCC"),
                toSpec = PinSpec(BOARD_INSTANCE, "3V3")
            ),
            LessonStep.Wire(
                id = "wire-oled-gnd",
                title = "Ground the OLED",
                instruction = "Wire the OLED's GND pin to board GND so the screen and ESP32 share a common ground reference.",
                fromSpec = PinSpec("oled-ssd1306", "GND"),
                toSpec = PinSpec(BOARD_INSTANCE, "GND")
            ),
            LessonStep.Wire(
                id = "wire-oled-sda",
                title = "Connect OLED SDA to GPIO21",
                instruction = "Wire the OLED's SDA (I2C data) pin to board GPIO21 — the ESP32's default I2C data line.",
                fromSpec = PinSpec("oled-ssd1306", "SDA"),
                toSpec = PinSpec(BOARD_INSTANCE, "GPIO21")
            ),
            LessonStep.Wire(
                id = "wire-oled-scl",
                title = "Connect OLED SCL to GPIO22",
                instruction = "Wire the OLED's SCL (I2C clock) pin to board GPIO22 — the ESP32's default I2C clock line.",
                fromSpec = PinSpec("oled-ssd1306", "SCL"),
                toSpec = PinSpec(BOARD_INSTANCE, "GPIO22")
            ),
            // --- Wire LED through 220 Ω resistor (DemoProject topology) ----
            LessonStep.Wire(
                id = "wire-gpio32-res",
                title = "Drive the resistor from GPIO32",
                instruction = "Wire board GPIO32 to leg A of the 220 Ω resistor. GPIO32 is a safe general-purpose output pin, and the resistor limits the current heading into the LED.",
                fromSpec = PinSpec(BOARD_INSTANCE, "GPIO32"),
                toSpec = PinSpec("resistor-220", "A")
            ),
            LessonStep.Wire(
                id = "wire-res-led-anode",
                title = "Connect the resistor to LED anode (+)",
                instruction = "Wire leg B of the 220 Ω resistor to the red LED's A (+) anode pin so current flows from GPIO32, through the resistor, and into the LED's positive leg.",
                fromSpec = PinSpec("resistor-220", "B"),
                toSpec = PinSpec("led-red", "A")
            ),
            LessonStep.Wire(
                id = "wire-led-cathode-gnd",
                title = "Ground the LED cathode (−)",
                instruction = "Wire the red LED's K (−) cathode pin to board GND to finish the LED circuit. Every check on this bench should now be error-free!",
                fromSpec = PinSpec("led-red", "K"),
                toSpec = PinSpec(BOARD_INSTANCE, "GND")
            ),
            // --- Code in 3 plain-language blocks ----------------------------
            LessonStep.SetCode(
                id = "code-setup",
                title = "Code block 1: Imports & hardware setup",
                instruction = "Add the first MicroPython block to set up the LED on GPIO32, the DHT22 on GPIO4, and the SSD1306 OLED on I2C (SDA 21 / SCL 22).",
                language = CodeLanguage.MICROPYTHON,
                code = CODE_BLOCK_1_SETUP,
                explainBefore = "First we tell MicroPython which bench pins each part is wired to: GPIO32 as an output for the LED, GPIO4 for the DHT22 data line, and hardware I2C on GPIO21/22 for the OLED screen.",
                explainAfter = "Hardware setup is in main.py — every pin number in code matches the exact wires you just placed on the bench.",
                append = false
            ),
            LessonStep.SetCode(
                id = "code-read-oled",
                title = "Code block 2: Read sensor, print & draw on OLED",
                instruction = "Add the main loop block that asks the DHT22 for temperature and humidity, prints them to the console, and draws them on the OLED screen.",
                language = CodeLanguage.MICROPYTHON,
                code = CODE_BLOCK_2_READ_AND_OLED,
                explainBefore = "Next we add a loop that calls sensor.measure(), prints the numbers to the console, clears the OLED framebuffer with oled.fill(0), writes the text lines, and pushes them to the screen with oled.show().",
                explainAfter = "The read-and-display loop is in place — every pass refreshes both the console log and the 128×64 OLED pixels.",
                append = true,
                separator = "\n\n"
            ),
            LessonStep.SetCode(
                id = "code-warm-led",
                title = "Code block 3: Light the LED when the room is warm",
                instruction = "Add the warm-room check inside the loop so the red LED lights up at 25 °C or warmer and pauses 1 second between readings.",
                language = CodeLanguage.MICROPYTHON,
                code = CODE_BLOCK_3_WARM_LED,
                explainBefore = "Finally we add an if/else right inside the loop: when temp >= 25.0 °C we drive GPIO32 HIGH (led.value(1)) to light the LED through its 220 Ω resistor; otherwise we turn it off and sleep 1 second.",
                explainAfter = "All three blocks are assembled into a complete, runnable main.py script.",
                append = true,
                separator = "\n"
            ),
            // --- Run --------------------------------------------------------
            LessonStep.Run(
                id = "run-micropython",
                title = "Run MicroPython on the bench",
                instruction = "Press Run in the Code tab (or tap 'Do it for me') to boot your MicroPython script on the virtual ESP32.",
                language = CodeLanguage.MICROPYTHON
            ),
            // --- Wrap-up ----------------------------------------------------
            LessonStep.Say(
                id = "wrap-up",
                title = "You built it — now poke the room!",
                text = "Your room monitor is running! Open the World tab and drag the Temperature slider above 25 °C to watch the red LED light up on the bench and the OLED update live, then pull it below 25 °C to watch the LED switch off. You can also check the Code tab console to see every reading printed."
            )
        )
    )
}
