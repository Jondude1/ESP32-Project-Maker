package com.jondude.esp32projectmaker.model

import kotlinx.serialization.Serializable

/** Electrical role of a pin. This is the *logic* layer — appearance lives in
 *  data/Appearance.kt so boards/parts can be reskinned without touching this. */
enum class PinRole {
    /** A pin that sources power (board 3V3/5V pin, MB102 rail, battery +). */
    POWER_OUT,

    /** A pin that consumes power (a part's VCC, a board's VIN/EN-fed input). */
    POWER_IN,

    /** Ground. */
    GROUND,

    /** Signal sink: something must drive this pin (servo SIG, LCD inputs…). */
    INPUT,

    /** Signal source: this pin drives a level (sensor OUT, HC-SR04 ECHO…). */
    OUTPUT,

    /** Bidirectional / general-purpose (GPIOs, I2C SDA, DHT data…). */
    IO,

    /** Electrically inert for rule purposes (resistor legs, button legs…). */
    PASSIVE
}

enum class PinSide { LEFT, RIGHT, TOP, BOTTOM }

/** Capability tags used by the validation engine and the board view. */
object Caps {
    const val ADC1 = "ADC1"
    const val ADC2 = "ADC2"
    const val DAC = "DAC"
    const val TOUCH = "TOUCH"
    const val UART0_TX = "UART0_TX"
    const val UART0_RX = "UART0_RX"
    const val I2C_SDA = "I2C_SDA"
    const val I2C_SCL = "I2C_SCL"
    const val SPI_MOSI = "SPI_MOSI"
    const val SPI_MISO = "SPI_MISO"
    const val SPI_SCK = "SPI_SCK"
    const val SPI_CS = "SPI_CS"
    const val PWM = "PWM"
    const val RESERVED = "RESERVED" // flash / PSRAM pins — present on header, must not be used
    const val USB = "USB"
}

@Serializable
data class BoardPinDef(
    val id: String,               // unique within the board, e.g. "GPIO21", "3V3", "EN"
    val label: String,            // silkscreen label
    val gpio: Int? = null,
    val side: PinSide,
    val index: Int,               // position along that side, 0 = top (LEFT/RIGHT) or left (TOP/BOTTOM)
    val role: PinRole,
    /** Voltage this pin outputs (for sources) or its logic level (for IO). */
    val volts: Double = 3.3,
    /** Highest voltage this pin may ever see. */
    val maxVolts: Double = 3.6,
    /** Lowest supply/logic voltage this pin needs to work (0 = don't care). */
    val minVolts: Double = 0.0,
    val inputOnly: Boolean = false,
    val strapping: Boolean = false,
    val capabilities: Set<String> = emptySet(),
    val note: String? = null
)

@Serializable
data class BoardDef(
    val id: String,
    val name: String,
    val chip: String,
    val description: String,
    /** What the board's 3.3 V regulator can reasonably supply to a project, mA. */
    val railLimitMa: Int = 500,
    /** Real board width (across the two pin rows) in millimetres — the bench draws it at widthMm × DP_PER_MM. */
    val widthMm: Float,
    /** Real bench body length in millimetres (pin-bearing PCB, antenna keep-out not drawn). Pins span >= 85% of it. */
    val lengthMm: Float,
    val pins: List<BoardPinDef>
) {
    fun pin(id: String): BoardPinDef? = pins.firstOrNull { it.id == id }
    fun pinsOn(side: PinSide): List<BoardPinDef> = pins.filter { it.side == side }.sortedBy { it.index }
}

@Serializable
data class PartPinDef(
    val id: String,
    val label: String,
    val role: PinRole,
    val side: PinSide = PinSide.BOTTOM,
    val index: Int = 0,
    val volts: Double = 3.3,
    val maxVolts: Double = 3.6,
    val minVolts: Double = 0.0
)

@Serializable
data class PartDef(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    /** Typical current draw when powered, mA. */
    val currentMa: Double = 0.0,
    val i2cAddress: Int? = null,
    /** True for servos/motors — things that must not hang off a 3.3 V rail. */
    val servoOrMotor: Boolean = false,
    /** Real module footprint on the bench, in millimetres (drawn at mm × DP_PER_MM). */
    val widthMm: Float = 30f,
    val heightMm: Float = 20f,
    val pins: List<PartPinDef> = emptyList()
) {
    fun pin(id: String): PartPinDef? = pins.firstOrNull { it.id == id }
}

/** A reference to one concrete pin on the bench: an instance + a pin id. */
@Serializable
data class PinRef(val instanceId: String, val pinId: String) {
    override fun toString(): String = "$instanceId.$pinId"
}

@Serializable
data class PlacedPart(
    val instanceId: String,
    val partId: String,
    val x: Float,
    val y: Float
)

@Serializable
data class Wire(
    val id: String,
    val from: PinRef,
    val to: PinRef,
    /** Hex colour, e.g. "#D32F2F". */
    val color: String
)

/** One board's bench inside a multi-board project. */
@Serializable
data class BoardBench(
    val benchId: String,
    val name: String,
    val boardId: String,
    val boardX: Float = 60f,
    val boardY: Float = 60f,
    val parts: List<PlacedPart> = emptyList(),
    val wires: List<Wire> = emptyList(),
    val microPythonCode: String = "",
    val arduinoCode: String = "",
    val arduinoLibraries: List<String> = emptyList(),
    val layoutVersion: Int = 0
)

/** A declared connection between two benches. A null pin means the board itself (its USB / radio). */
@Serializable
data class BoardLink(
    val id: String,
    val name: String,
    val kind: String,
    val fromBenchId: String,
    val fromPin: PinRef? = null,
    val toBenchId: String,
    val toPin: PinRef? = null,
    val note: String = ""
)

val LINK_KINDS = listOf("UART", "I2C", "GPIO", "USB", "WIRELESS")

@Serializable
data class Project(
    val id: String,
    val name: String,
    val boardId: String,
    val boardX: Float = 60f,
    val boardY: Float = 60f,
    val parts: List<PlacedPart> = emptyList(),
    val wires: List<Wire> = emptyList(),
    /** MicroPython source for this bench. Defaults to empty so older saves still load. */
    val microPythonCode: String = "",
    /** Arduino C++ sketch source (sketch.ino) for BenchCore. Defaults to empty so older saves still load. */
    val arduinoCode: String = "",
    /** Declared BenchCore library names (one per line in UI). Defaults to empty so older saves still load. */
    val arduinoLibraries: List<String> = emptyList(),
    /** Bump-able layout generation of a shipped bench (0 = saved before the mm-scale rework); lets [migrateShippedLayout] re-lay old saves. */
    val layoutVersion: Int = 0,
    /** Multi-board: independent benches. Empty = single-board project using the legacy fields above. */
    val benches: List<BoardBench> = emptyList(),
    /** Multi-board: declared connections between benches (documentation + validation, not simulated). */
    val links: List<BoardLink> = emptyList(),
    /** Project view: articulated assembly (joints driven by servo angles). Null = no project view. */
    val assembly: AssemblySpec? = null,
    /** Project view: external STL models attached to placed parts. */
    val modelAttachments: List<ModelAttachment> = emptyList(),
    /** Phase 6: history of flash packages exported or flashed to real boards. */
    val flashRecords: List<FlashRecord> = emptyList()
)

/** One export/flash of a bench to real hardware. [result] is "flashed", "exported", or an error summary. */
@Serializable
data class FlashRecord(
    val benchId: String,
    val boardMac: String,
    val packageHash: String,
    val language: String,
    val flashedAtEpochMs: Long,
    val result: String,
    val bootLog: String = ""
)

/** The board always uses this instance id in a project. */
const val BOARD_INSTANCE = "board"
