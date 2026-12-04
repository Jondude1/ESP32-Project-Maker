package com.jondude.esp32projectmaker.domain

import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.Caps
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PinRole
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.benchProject
import com.jondude.esp32projectmaker.model.effectiveBenches
import kotlin.math.abs

enum class Severity { ERROR, WARNING, INFO, HINT }

data class Finding(
    val severity: Severity,
    val rule: String,
    val message: String,
    val fix: String? = null,
    val pins: List<PinRef> = emptyList(),
    val benchId: String? = null
)

/**
 * The live rule engine. Pure functions over the project graph — no Android,
 * no Compose — so the whole rule list is unit-tested on the JVM.
 */
object Validator {
    /** Metal-gear servos whose stall current far exceeds anything a board's power pins can give. */
    private val STRICT_SERVOS = setOf("servo-mg996r", "servo-mg90s")

    fun validate(project: Project): List<Finding> {
        val board = boardById(project.boardId)
        val pins = resolvePins(project, board)
        val nets = Nets(project)
        val findings = mutableListOf<Finding>()

        fun info(ref: PinRef): PinInfo? = pins[ref]
        fun name(ref: PinRef): String {
            val pi = pins[ref] ?: return ref.toString()
            return if (pi.isBoard) "${board.name} ${pi.label}" else "${pi.ownerName} ${pi.label}"
        }

        // ---- per-net rules -------------------------------------------------
        for (net in nets.nets) {
            val members = net.mapNotNull { pins[it] }
            val sources = members.filter { it.role == PinRole.POWER_OUT || it.role == PinRole.OUTPUT }
            val sourceVolts = sources.maxOfOrNull { it.volts } ?: 0.0

            // Over-voltage: a source drives more than some pin on the net tolerates.
            if (sources.isNotEmpty()) {
                for (m in members) {
                    if (m.role == PinRole.GROUND || m.role == PinRole.PASSIVE) continue
                    if (sourceVolts > m.maxVolts + 0.01) {
                        val src = sources.maxByOrNull { it.volts }!!
                        findings += Finding(
                            Severity.ERROR, "over-voltage",
                            "${fmt(sourceVolts)} V from ${name(src.ref)} reaches ${name(m.ref)}, which tolerates at most ${fmt(m.maxVolts)} V. On real hardware this can permanently damage it.",
                            fix = "Insert a logic level shifter or a voltage divider (e.g. 1 kΩ + 2 kΩ) on this line, or power the source from 3.3 V.",
                            pins = listOf(src.ref, m.ref)
                        )
                    }
                    // Under-voltage: a pin that needs a minimum supply is fed less.
                    if (m.minVolts > 0.0 && sourceVolts > 0.0 && sourceVolts < m.minVolts - 0.01) {
                        findings += Finding(
                            Severity.WARNING, "under-voltage",
                            "${name(m.ref)} needs at least ${fmt(m.minVolts)} V but its net only provides ${fmt(sourceVolts)} V — it will brown out or misbehave.",
                            fix = "Power it from a proper ${fmt(m.minVolts)} V+ supply (MB102 or the driver's own rail) and share a common ground.",
                            pins = listOf(m.ref)
                        )
                    }
                }
            }

            // Output fighting output.
            val hardOutputs = members.filter { it.role == PinRole.OUTPUT }
            val powerOuts = members.filter { it.role == PinRole.POWER_OUT }
            if (hardOutputs.size >= 2) {
                findings += Finding(
                    Severity.ERROR, "output-output",
                    "Two outputs are wired together (${hardOutputs.joinToString { name(it.ref) }}). When they disagree, they fight and can burn out.",
                    fix = "Outputs must each go to inputs — remove one of these wires.",
                    pins = hardOutputs.map { it.ref }
                )
            }
            if (hardOutputs.isNotEmpty() && powerOuts.isNotEmpty()) {
                findings += Finding(
                    Severity.ERROR, "output-output",
                    "An output (${name(hardOutputs.first().ref)}) is wired straight into a power rail (${name(powerOuts.first().ref)}).",
                    fix = "Outputs drive inputs, never power rails.",
                    pins = listOf(hardOutputs.first().ref, powerOuts.first().ref)
                )
            }
            // Two board GPIOs jumpered directly together (no part on the net).
            val boardGpios = members.filter { it.isBoard && it.boardPin?.gpio != null }
            if (boardGpios.size >= 2 && members.all { it.isBoard }) {
                findings += Finding(
                    Severity.WARNING, "gpio-gpio",
                    "${boardGpios.joinToString { name(it.ref) }} are wired directly together. If code sets both as outputs they'll fight.",
                    fix = "Only jumper two GPIOs if one is always an input — or route through the part you meant to connect.",
                    pins = boardGpios.map { it.ref }
                )
            }
        }

        // ---- per-board-pin rules ------------------------------------------
        for ((ref, pi) in pins) {
            if (!pi.isBoard) continue
            val bp = pi.boardPin ?: continue
            if (!nets.connected(ref)) continue

            if (bp.capabilities.contains(Caps.RESERVED)) {
                findings += Finding(
                    Severity.ERROR, "reserved-pin",
                    "${name(ref)} is reserved on this board. ${bp.note ?: ""}",
                    fix = "Move this wire to a free GPIO.",
                    pins = listOf(ref)
                )
            }
            if (bp.strapping) {
                findings += Finding(
                    Severity.WARNING, "strapping-pin",
                    "${name(ref)} is a strapping pin. ${bp.note ?: "Its level at reset decides boot behaviour."}",
                    fix = "Fine for slow signals that idle in the safe state; avoid it for relays/servos that can pull the pin at power-on.",
                    pins = listOf(ref)
                )
            }
            if (bp.inputOnly) {
                val sinks = nets.netOf(ref).orEmpty().mapNotNull { pins[it] }
                    .filter { !it.isBoard && it.role == PinRole.INPUT }
                for (sink in sinks) {
                    findings += Finding(
                        Severity.ERROR, "input-only",
                        "${name(ref)} is input-only on the ${board.chip} — it can never drive ${name(sink.ref)}, which needs an output.",
                        fix = "Move this wire to a normal GPIO (anything except 34–39 on ESP32).",
                        pins = listOf(ref, sink.ref)
                    )
                }
                val net = nets.netOf(ref).orEmpty()
                if (net.any { pins[it]?.partId?.startsWith("resistor") == true }) {
                    findings += Finding(
                        Severity.INFO, "input-only-pullup",
                        "${name(ref)} has no internal pull-up/pull-down (input-only pins never do) — the external resistor on its net is doing that job. Good.",
                        pins = listOf(ref)
                    )
                }
            }
            if (bp.capabilities.contains(Caps.UART0_TX) || bp.capabilities.contains(Caps.UART0_RX)) {
                findings += Finding(
                    Severity.INFO, "uart0",
                    "${name(ref)} is a UART0 pin — wiring it means giving up USB Serial debugging on this pin while it's connected.",
                    pins = listOf(ref)
                )
            }
            if (bp.capabilities.contains(Caps.ADC2)) {
                findings += Finding(
                    Severity.INFO, "adc2-wifi",
                    "${name(ref)} is an ADC2 pin: analogue reads on ADC2 fail while Wi-Fi is running. Fine for digital use.",
                    pins = listOf(ref)
                )
            }
        }

        // ---- per-part rules -------------------------------------------------
        for (placed in project.parts) {
            val def = partById(placed.partId) ?: continue
            for (pinDef in def.pins) {
                val ref = PinRef(placed.instanceId, pinDef.id)
                when (pinDef.role) {
                    PinRole.POWER_IN -> {
                        val net = nets.netOf(ref)
                        if (net == null) {
                            findings += Finding(
                                Severity.WARNING, "unpowered",
                                "${def.name} ${pinDef.label} isn't connected — the part has no power.",
                                fix = "Wire ${pinDef.label} to a supply pin (3V3 / 5V / MB102 rail) that matches its voltage.",
                                pins = listOf(ref)
                            )
                        } else if (net.none { pins[it]?.role == PinRole.POWER_OUT }) {
                            findings += Finding(
                                Severity.WARNING, "unpowered",
                                "${def.name} ${pinDef.label} is wired, but nothing on its net supplies power.",
                                fix = "Connect that net to an actual power output (board 3V3/5V, MB102, battery via a regulator…).",
                                pins = listOf(ref)
                            )
                        }
                    }
                    PinRole.GROUND -> {
                        if (!nets.connected(ref)) {
                            findings += Finding(
                                Severity.WARNING, "no-ground",
                                "${def.name} GND isn't connected — circuits need a shared ground to work at all.",
                                fix = "Wire GND to a GND pin on the board (or the supply's ground).",
                                pins = listOf(ref)
                            )
                        }
                    }
                    else -> Unit
                }
            }

            // Servo / motor hanging off the board's 3.3 V rail.
            if (def.servoOrMotor) {
                val vccRef = def.pins.firstOrNull { it.role == PinRole.POWER_IN }?.let { PinRef(placed.instanceId, it.id) }
                val net = vccRef?.let { nets.netOf(it) }.orEmpty()
                val onBoard33 = net.any {
                    val pi = pins[it]
                    pi != null && pi.isBoard && pi.role == PinRole.POWER_OUT && abs(pi.volts - 3.3) < 0.2
                }
                if (onBoard33 && def.id !in STRICT_SERVOS) {
                    findings += Finding(
                        Severity.WARNING, "motor-on-3v3",
                        "${def.name} is powered from the board's 3.3 V rail. Servos and motors surge — the regulator will sag and reset the chip (the classic 'servo makes it reboot' bug).",
                        fix = "Power it from 5 V (MB102 or a separate supply), keep grounds common, and add a 100 µF+ capacitor across its supply.",
                        pins = listOfNotNull(vccRef)
                    )
                }
            }

            // Servos (parts named servo-*): never from the board's power pins (MG996R/MG90S), and a PCA9685 V+ rail needs a real supply.
            if (def.servoOrMotor && def.id.startsWith("servo-")) {
                val vccRef = def.pins.firstOrNull { it.id == "VCC" }?.let { PinRef(placed.instanceId, it.id) }
                val net = vccRef?.let { nets.netOf(it) }.orEmpty()
                if (def.id in STRICT_SERVOS && net.any { pins[it]?.let { p -> p.isBoard && (p.role == PinRole.POWER_OUT || p.role == PinRole.POWER_IN) } == true }) {
                    findings += Finding(
                        Severity.ERROR, "servo-power-board",
                        "${def.name} is powered from the board. Its 5 V pin is the regulator/USB path — a metal-gear servo draws far more than that (an MG996R stalls at ~2.5 A) and will brown out or damage the board.",
                        fix = "Power the servo from the PCA9685 V+ rail or a bench PSU (e.g. 5 V 5 A), and join the supply's ground to the board's GND.",
                        pins = listOfNotNull(vccRef)
                    )
                }
                val pcaOut = net.firstOrNull { pins[it]?.partId == "pca9685" && it.pinId == "VPWR" }
                if (pcaOut != null) {
                    val vplus = nets.netOf(PinRef(pcaOut.instanceId, "VPLUS")).orEmpty()
                    val fed = vplus.any {
                        val p = pins[it]
                        p != null && p.role == PinRole.POWER_OUT && !p.isBoard && !(p.partId == "pca9685" && it.pinId == "VPWR")
                    }
                    if (!fed) {
                        findings += Finding(
                            Severity.ERROR, "servo-power-unfed",
                            "${def.name} takes its power from a PCA9685 V+ out pin, but that PCA9685's V+ rail isn't fed by a real supply — nothing (or only the board) powers it.",
                            fix = "Wire the PCA9685 V+ to a bench PSU (psu-5v5a), MB102 rail or regulator output, and join its ground to the board's GND.",
                            pins = listOfNotNull(vccRef, PinRef(pcaOut.instanceId, "VPLUS"))
                        )
                    }
                }
            }

            // LED with no series resistor anywhere on either leg's net.
            if (def.id.startsWith("led-") && def.id != "led-rgb") {
                val aRef = PinRef(placed.instanceId, "A")
                val kRef = PinRef(placed.instanceId, "K")
                if (nets.connected(aRef)) {
                    val bothNets = listOfNotNull(nets.netOf(aRef), nets.netOf(kRef))
                    val hasResistor = bothNets.any { net -> net.any { pins[it]?.partId?.startsWith("resistor") == true } }
                    val drivenByGpio = nets.netOf(aRef).orEmpty().any { pins[it]?.isBoard == true && pins[it]?.boardPin?.gpio != null }
                    if (drivenByGpio && !hasResistor) {
                        findings += Finding(
                            Severity.HINT, "led-no-resistor",
                            "This LED is driven straight from a GPIO with no series resistor — on the real bench it would draw too much current and die young.",
                            fix = "Put a 220 Ω resistor in series with either leg.",
                            pins = listOf(aRef)
                        )
                    }
                }
            }

            // Pushbutton floating-input hint.
            if (def.id == "pushbutton") {
                val aRef = PinRef(placed.instanceId, "A")
                val bRef = PinRef(placed.instanceId, "B")
                val aNet = nets.netOf(aRef)
                val bNet = nets.netOf(bRef)
                fun Set<PinRef>?.hasGpio() = this.orEmpty().any { pins[it]?.isBoard == true && pins[it]?.boardPin?.gpio != null }
                fun Set<PinRef>?.hasRail() = this.orEmpty().any {
                    val r = pins[it]?.role; r == PinRole.GROUND || r == PinRole.POWER_OUT
                }
                fun Set<PinRef>?.hasResistor() = this.orEmpty().any { pins[it]?.partId?.startsWith("resistor") == true }
                val gpioNet = when {
                    aNet.hasGpio() && bNet.hasRail() -> aNet
                    bNet.hasGpio() && aNet.hasRail() -> bNet
                    else -> null
                }
                if (gpioNet != null && !gpioNet.hasResistor() && !gpioNet.hasRail()) {
                    findings += Finding(
                        Severity.HINT, "floating-input",
                        "This button's GPIO has no pull resistor on its net — when the button is open, the pin floats and reads random values.",
                        fix = "Use the ESP32's internal pull-up in code (INPUT_PULLUP, wire button to GND), or add a 10 kΩ resistor.",
                        pins = gpioNet.filter { pins[it]?.isBoard == true }
                    )
                }
            }
        }

        // ---- I2C address conflicts -----------------------------------------
        val i2cParts = project.parts.mapNotNull { placed ->
            val def = partById(placed.partId) ?: return@mapNotNull null
            val addr = def.i2cAddress ?: return@mapNotNull null
            Triple(placed, def, addr)
        }
        for (i in i2cParts.indices) {
            for (j in i + 1 until i2cParts.size) {
                val (p1, d1, a1) = i2cParts[i]
                val (p2, d2, a2) = i2cParts[j]
                if (a1 != a2) continue
                val sda1 = PinRef(p1.instanceId, "SDA")
                val sda2 = PinRef(p2.instanceId, "SDA")
                val n1 = nets.netOf(sda1)
                if (n1 != null && n1.contains(sda2)) {
                    findings += Finding(
                        Severity.ERROR, "i2c-conflict",
                        "${d1.name} and ${d2.name} share I2C address 0x${a1.toString(16).uppercase()} on the same bus — they'll answer over each other.",
                        fix = "Change one device's address (solder jumper / ADDR pin) or put them on separate I2C buses.",
                        pins = listOf(sda1, sda2)
                    )
                }
            }
        }

        // ---- 3.3 V rail power budget ----------------------------------------
        for ((ref, pi) in pins) {
            if (!pi.isBoard || pi.role != PinRole.POWER_OUT) continue
            if (abs(pi.volts - 3.3) > 0.2) continue
            val net = nets.netOf(ref) ?: continue
            var draw = 0.0
            val consumers = mutableListOf<String>()
            for (placed in project.parts) {
                val def = partById(placed.partId) ?: continue
                val powered = def.pins.any { it.role == PinRole.POWER_IN && net.contains(PinRef(placed.instanceId, it.id)) }
                if (powered && def.currentMa > 0) {
                    draw += def.currentMa
                    consumers += def.name
                }
            }
            if (draw > board.railLimitMa) {
                findings += Finding(
                    Severity.ERROR, "power-budget",
                    "Parts on the board's 3.3 V rail draw ≈${draw.toInt()} mA (${consumers.joinToString()}), over the ≈${board.railLimitMa} mA the regulator can supply. Expect brown-outs and resets.",
                    fix = "Move hungry parts to an MB102 / separate 5 V supply (with common ground).",
                    pins = listOf(ref)
                )
            } else if (draw > board.railLimitMa * 0.8) {
                findings += Finding(
                    Severity.WARNING, "power-budget",
                    "Parts on the board's 3.3 V rail draw ≈${draw.toInt()} mA of the ≈${board.railLimitMa} mA available — close to the edge.",
                    fix = "Keep an eye on it, or move a hungry part to its own supply.",
                    pins = listOf(ref)
                )
            }
        }

        return findings.sortedWith(compareBy({ it.severity.ordinal }, { it.rule }))
    }

    private fun fmt(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
}

/** Validates every bench of [project] plus the links between them. */
fun Validator.validateProject(project: Project): List<Finding> {
    val benches = project.effectiveBenches()
    val multi = benches.size >= 2
    val out = mutableListOf<Finding>()
    for (bench in benches) {
        for (f in validate(project.benchProject(bench))) {
            out += f.copy(benchId = bench.benchId, message = if (multi) "[${bench.name}] ${f.message}" else f.message)
        }
    }
    benches.groupBy { it.benchId }.filter { it.value.size > 1 }.keys.forEach { id ->
        out += Finding(Severity.ERROR, "link-duplicate", "Two boards share the id '$id'.", fix = "Rename or remove one of them.", benchId = id)
    }
    val resolved = benches.distinctBy { it.benchId }.associate { b ->
        b.benchId to resolvePins(project.benchProject(b), boardById(b.boardId))
    }
    for (link in project.links) {
        fun check(benchId: String, pin: PinRef?): String? {
            val pins = resolved[benchId] ?: return "board '$benchId' doesn't exist"
            if (pin != null && pin !in pins) return "pin $pin isn't on board '$benchId'"
            return null
        }
        val problem = check(link.fromBenchId, link.fromPin) ?: check(link.toBenchId, link.toPin)
        if (problem != null) {
            out += Finding(Severity.ERROR, "link-broken", "Link '${link.name}' is broken: $problem.", fix = "Edit the link or remove it.")
        }
    }
    return out.sortedWith(compareBy({ it.severity.ordinal }, { it.rule }))
}
