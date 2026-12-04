package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.AssemblySpec
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.BoardBench
import com.jondude.esp32projectmaker.model.BoardLink
import com.jondude.esp32projectmaker.model.JointSpec
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire

/**
 * "Fletcher — robot arm (Advanced Build)": Jon's real build pack (arm-v1/WORK-ORDER.md §5) as a two-bench project.
 *
 * Body bench, ESP32-S3-DevKitC-1:
 * ```
 *  I2C GPIO8 SDA / GPIO9 SCL   PCA9685 (0x40), VL53L5CX (0x29), APDS-9960 (0x39)
 *  PCA9685 ch0..4              base, shoulder, elbow (MG996R) · wrist, roll (MG90S)
 *  LD2410C                     sensor TX -> GPIO18, sensor RX -> GPIO17 (MicroPython: LD2410C(tx=17, rx=18))
 *  INMP441 (stage 2)           SCK GPIO14, WS GPIO15, SD GPIO16
 *  LED eye ring DIN            GPIO48
 *  Servo rail                  5 V 5 A supply -> PCA9685 V+ -> servos; ground shared at the PCA9685
 *  Logic rail                  board 3V3 -> PCA9685 VCC and the I2C sensors; LD2410C 5 V from the board's 5V pin
 * ```
 * Eye bench, XIAO ESP32-S3 Sense: independent (own USB-C power, Wi-Fi/MQTT) — see [LINK].
 */
object FletcherProject {

    const val ID = "fletcher-arm"
    const val BODY_BENCH = "body"
    const val EYE_BENCH = "eye"

    private val red = "#D32F2F"; private val black = "#212121"
    private val sda = "#F9A825"; private val scl = "#FB8C00"
    private val uartTx = "#7B1FA2"; private val uartRx = "#8E24AA"
    private val signal = "#43A047"

    private val LINK = BoardLink(
        id = "link-wifi",
        name = "Wi-Fi / MQTT — no wire",
        kind = "WIRELESS",
        fromBenchId = BODY_BENCH, fromPin = null,
        toBenchId = EYE_BENCH, toPin = null,
        note = "The eye is never wired to the body: it runs on its own USB-C power and talks over Wi-Fi/MQTT " +
            "(WORK-ORDER §5). This link documents the relationship; the sim runs each board independently."
    )

    private fun body(): BoardBench {
        val board = boardById("esp32s3-devkitc-1")
        fun pinId(label: String, side: Char): String =
            board.pins.first { it.label == label && it.id.contains("@$side") }.id
        fun gpio(n: Int) = PinRef(BOARD_INSTANCE, "GPIO$n")
        val v3 = PinRef(BOARD_INSTANCE, pinId("3V3", 'L'))
        val gnd = PinRef(BOARD_INSTANCE, pinId("GND", 'L'))
        val v5 = PinRef(BOARD_INSTANCE, board.pins.first { it.label == "5V" }.id)
        fun p(inst: String, pin: String) = PinRef(inst, pin)
        var n = 0
        fun w(a: PinRef, b: PinRef, color: String) = Wire("f${++n}", a, b, color)

        val servoChannels = listOf(
            "servo-base" to 0, "servo-shoulder" to 1, "servo-elbow" to 2, "servo-wrist" to 3, "servo-roll" to 4
        )
        val wires = buildList {
            // Servo rail: 5 V 5 A supply -> PCA9685 V+ (never the board); the supply's ground is the driver's ground.
            add(w(p("psu", "POS"), p("pca", "VPLUS"), red))
            add(w(p("psu", "NEG"), p("pca", "GND"), black))
            add(w(p("psu", "POS2"), p("eye", "VCC"), red))
            add(w(p("psu", "NEG2"), p("eye", "GND"), black))
            // PCA9685 logic + I2C.
            add(w(v3, p("pca", "VCC"), red))
            add(w(gnd, p("pca", "GND"), black))
            add(w(gpio(8), p("pca", "SDA"), sda))
            add(w(gpio(9), p("pca", "SCL"), scl))
            // Servos: V+ out, ground, signal on its channel.
            for ((inst, ch) in servoChannels) {
                add(w(p("pca", "VPWR"), p(inst, "VCC"), red))
                add(w(p("pca", "GND"), p(inst, "GND"), black))
                add(w(p(inst, "SIG"), p("pca", "CH$ch"), signal))
            }
            // Head sensors share the body's I2C bus (a 4-wire loom up the arm).
            for (inst in listOf("tof", "gesture")) {
                add(w(v3, p(inst, "VCC"), red))
                add(w(gnd, p(inst, "GND"), black))
                add(w(gpio(8), p(inst, "SDA"), sda))
                add(w(gpio(9), p(inst, "SCL"), scl))
            }
            // Presence radar (work order §5): VCC from the board's 5 V pin, GND to a board GND pin, UART on GPIO17/18.
            add(w(v5, p("presence", "VCC"), red))
            add(w(gnd, p("presence", "GND"), black))
            add(w(p("presence", "TX"), gpio(18), uartTx))
            add(w(p("presence", "RX"), gpio(17), uartRx))
            // Stage-2 microphone (I2S).
            add(w(v3, p("mic", "VDD"), red))
            add(w(gnd, p("mic", "GND"), black))
            add(w(p("mic", "SCK"), gpio(14), signal))
            add(w(p("mic", "WS"), gpio(15), signal))
            add(w(p("mic", "SD"), gpio(16), signal))
            // LED eye ring data.
            add(w(p("eye", "DIN"), gpio(48), signal))
        }

        // Real-mm scale; the board sits at (60, 60). Sensors and driver to its right, servo column further right,
        // supply below, radar + mic along the bottom. Every pair is >= 60 dp apart.
        val parts = listOf(
            PlacedPart("eye", "neopixel-strip", 500f, 60f),
            PlacedPart("tof", "vl53l5cx", 560f, 260f),
            PlacedPart("gesture", "apds9960", 900f, 260f),
            PlacedPart("pca", "pca9685", 560f, 520f),
            PlacedPart("servo-base", "servo-mg996r", 1400f, 260f),
            PlacedPart("servo-shoulder", "servo-mg996r", 1400f, 540f),
            PlacedPart("servo-elbow", "servo-mg996r", 1400f, 820f),
            PlacedPart("servo-wrist", "servo-mg90s", 1400f, 1100f),
            PlacedPart("servo-roll", "servo-mg90s", 1400f, 1296f),
            PlacedPart("psu", "psu-5v5a", 60f, 900f),
            PlacedPart("presence", "ld2410c", 500f, 1580f),
            PlacedPart("mic", "inmp441", 1000f, 1580f)
        )

        return BoardBench(
            benchId = BODY_BENCH,
            name = "Body — ESP32-S3",
            boardId = board.id,
            boardX = 60f, boardY = 60f,
            parts = parts, wires = wires,
            microPythonCode = FletcherScript.BODY,
            arduinoCode = FletcherArduino.BODY,
            arduinoLibraries = FletcherArduino.BODY_LIBRARIES,
            layoutVersion = SHIPPED_LAYOUT_VERSION
        )
    }

    private fun eye(): BoardBench {
        val board = boardById("xiao-esp32s3")
        fun pinId(label: String, side: Char): String =
            board.pins.first { it.label == label && it.id.contains("@$side") }.id
        fun gpio(n: Int) = PinRef(BOARD_INSTANCE, "GPIO$n")
        val v3 = PinRef(BOARD_INSTANCE, pinId("3V3", 'R'))
        val gnd = PinRef(BOARD_INSTANCE, pinId("GND", 'R'))
        fun p(inst: String, pin: String) = PinRef(inst, pin)
        var n = 0
        fun w(a: PinRef, b: PinRef, color: String) = Wire("e${++n}", a, b, color)

        // On the real Sense the camera is on a fixed internal pin map (see arm-v1/firmware/atlas-arm-eye.yaml);
        // the sim wires the SPI camera module to the XIAO's header pins so the bench shows the connections.
        val wires = listOf(
            w(v3, p("cam", "VCC"), red),
            w(gnd, p("cam", "GND"), black),
            w(p("cam", "SCK"), gpio(7), signal),    // D8
            w(p("cam", "MOSI"), gpio(9), signal),   // D10
            w(p("cam", "MISO"), gpio(8), signal),   // D9
            w(p("cam", "CS"), gpio(1), signal),     // D0
            w(p("cam", "SDA"), gpio(5), sda),       // D4, the XIAO's I2C data pin
            w(p("cam", "SCL"), gpio(6), scl)        // D5, the XIAO's I2C clock pin
        )
        return BoardBench(
            benchId = EYE_BENCH,
            name = "Eye — XIAO ESP32-S3 Sense",
            boardId = board.id,
            boardX = 60f, boardY = 60f,
            parts = listOf(PlacedPart("cam", "camera-ov2640-spi", 500f, 60f)),
            wires = wires,
            microPythonCode = FletcherScript.EYE,
            arduinoCode = FletcherArduino.EYE,
            arduinoLibraries = emptyList(),
            layoutVersion = SHIPPED_LAYOUT_VERSION
        )
    }

    /**
     * Project-view assembly (side view, y DOWN, 0° = forward/right, −90° = up; see [JointSpec]).
     * Signs: shoulder −1 so a lower servo angle leans the arm forward (PARK 60 → −60°, ALERT 100 → −100°);
     * elbow and wrist +1 so PARK (elbow 120) folds the forearm down-forward and ALERT raises it.
     */
    val ASSEMBLY = AssemblySpec(
        joints = listOf(
            JointSpec("base", "Base yaw", BODY_BENCH, "servo-base", null, linkLengthMm = 0f, yawAxis = true),
            JointSpec("shoulder", "Shoulder", BODY_BENCH, "servo-shoulder", "base",
                linkLengthMm = 110f, neutralServoDeg = 90.0, restDirectionDeg = -90.0, sign = -1.0),
            JointSpec("elbow", "Elbow", BODY_BENCH, "servo-elbow", "shoulder",
                linkLengthMm = 95f, neutralServoDeg = 90.0, restDirectionDeg = 0.0, sign = 1.0),
            JointSpec("wrist", "Wrist (head)", BODY_BENCH, "servo-wrist", "elbow",
                linkLengthMm = 40f, neutralServoDeg = 90.0, restDirectionDeg = 0.0, sign = 1.0),
            // Roll spins the head about its own axis: drawn as a tick on the head circle, no segment length.
            JointSpec("roll", "Head roll", BODY_BENCH, "servo-roll", "wrist",
                linkLengthMm = 0f, neutralServoDeg = 90.0, restDirectionDeg = 0.0, sign = 1.0)
        ),
        viewScaleMm = 260f
    )

    fun create(): Project {
        val bodyBench = body()
        val eyeBench = eye()
        // Legacy fields mirror the first bench so stale readers (bench-pack v1, migrations) see the body.
        return Project(
            id = ID,
            name = "Fletcher — robot arm (Advanced Build)",
            boardId = bodyBench.boardId,
            boardX = bodyBench.boardX, boardY = bodyBench.boardY,
            parts = bodyBench.parts, wires = bodyBench.wires,
            microPythonCode = bodyBench.microPythonCode,
            arduinoCode = bodyBench.arduinoCode,
            arduinoLibraries = bodyBench.arduinoLibraries,
            layoutVersion = SHIPPED_LAYOUT_VERSION,
            benches = listOf(bodyBench, eyeBench),
            links = listOf(LINK),
            assembly = ASSEMBLY
        )
    }
}
