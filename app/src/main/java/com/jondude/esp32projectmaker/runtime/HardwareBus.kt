package com.jondude.esp32projectmaker.runtime

import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.domain.PinInfo
import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.BoardPinDef
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PinRole
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.runtime.devices.Apds9960Device
import com.jondude.esp32projectmaker.runtime.devices.Bme280Device
import com.jondude.esp32projectmaker.runtime.devices.CameraDevice
import com.jondude.esp32projectmaker.runtime.devices.Pca9685Device
import com.jondude.esp32projectmaker.runtime.devices.Vl53l5cxDevice
import com.jondude.esp32projectmaker.runtime.devices.St7735Device
import com.jondude.esp32projectmaker.runtime.devices.Ssd1306Device
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class GpioMode { IN, OUT, IN_PULLUP, IN_PULLDOWN }

/**
 * The virtual hardware bus: ONE source of truth for pin state, nets and part behaviour.
 * The interpreter runs on a background thread; every public method takes [lock], so the UI
 * (flows) and the interpreter see consistent state.
 *
 * ### Effective nets
 * Start from the wire nets (`Nets`), then merge pins joined *inside* parts:
 * - `resistor-*`: A–B always joined (a zero-ohm model — resistance is not simulated; pull-up and
 *   series resistors therefore just merge nets).
 * - `pushbutton` and `reed-switch`: A–B joined only while pressed ([setButtonPressed]).
 * - `toggle-switch`: COM–A by default, COM–B after [setToggle] (instanceId, true).
 * Other parts (LDR, pot, capacitor…) do not merge; they are read by dedicated rules below.
 *
 * ### Voltage rules
 * A net's voltage comes from its sources: board/part `POWER_OUT` pins (their volts), `GROUND` pins
 * (0 V), GPIOs in OUT mode (3.3 V high / 0 V low; PWM with duty > 0 counts as high), and part outputs
 * (PIR OUT = environment motion; HC-SR04 ECHO high for `distance * 58 µs` after a TRIG pulse).
 * Conflicts: any 0 V source wins (a pull-up resistor is "weak"); otherwise the highest source.
 * No sources → floating (`null`). Digital level = voltage > 1.65 V.
 */
class HardwareBus(val project: Project, val board: BoardDef = boardById(project.boardId)) {

    /** The simulated world. Reads are live; call [updateEnvironment] to also refresh LED state. */
    val environment = MutableStateFlow(EnvironmentState())

    @Volatile var stopRequested: Boolean = false

    private val lock = Any()
    private val pins: Map<PinRef, PinInfo> = resolvePins(project, board)
    private val partOf: Map<String, String> = project.parts.associate { it.instanceId to it.partId }

    private class Gpio {
        var mode = GpioMode.IN
        var level = false
        var pwmDuty = -1 // -1 = PWM off
        var pwmFreq = 0
    }
    private val gpios = HashMap<Int, Gpio>()
    private val pressed = HashSet<String>()
    private val toggledB = HashSet<String>()
    private val trigWasHigh = HashMap<String, Boolean>()
    private val echoUntilNanos = HashMap<String, Long>()
    private val t0 = System.nanoTime()

    private var netOf: Map<PinRef, Set<PinRef>> = emptyMap()

    private val _ledLit = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val ledLit: StateFlow<Map<String, Boolean>> = _ledLit.asStateFlow()

    private val oleds = HashMap<String, Ssd1306Device>()
    private val bmes = HashMap<String, Bme280Device>()
    private val pcas = HashMap<String, Pca9685Device>()
    private val vl53s = HashMap<String, Vl53l5cxDevice>()
    private val apdss = HashMap<String, Apds9960Device>()
    private val servoPulses = HashMap<Int, Int>()
    private val servoParts = setOf("servo-sg90", "servo-mg996r", "servo-mg90s")
    private val _servoAngles = MutableStateFlow<Map<String, Double>>(emptyMap())
    /** Servo instanceId → current angle in degrees (0..180), republished on every mutation; absent = no signal. */
    val servoAngles: StateFlow<Map<String, Double>> = _servoAngles.asStateFlow()
    private val _oledFrames = MutableStateFlow<Map<String, BooleanArray>>(emptyMap())
    /** instanceId → 128×64 row-major pixels, republished after every I2C write. */
    val oledFrames: StateFlow<Map<String, BooleanArray>> = _oledFrames.asStateFlow()

    private val tfts = HashMap<String, St7735Device>()
    private val cameras = HashMap<String, CameraDevice>()
    private val _tftFrames = MutableStateFlow<Map<String, IntArray>>(emptyMap())
    /** instanceId → 160×128 ARGB pixels of every ST7735-driven display (tft-st7735, touch-display), republished after each pixel write. */
    val tftFrames: StateFlow<Map<String, IntArray>> = _tftFrames.asStateFlow()

    private val _neoPixelColors = MutableStateFlow<Map<String, List<Int>>>(emptyMap())
    /** NeoPixel strip instanceId → per-LED 0xRRGGBB, as last written by the code (absent = never written). */
    val neoPixelColors: StateFlow<Map<String, List<Int>>> = _neoPixelColors.asStateFlow()

    private val _lastTouch = MutableStateFlow<Pair<Int, Int>?>(null)
    /**
     * SIMULATED touch controller: the (x, y) of the last bench tap on the touch-display, in 160×128 display
     * pixels, not yet read by the code. Set by [touch] (the UI), consumed by [touchRead] like a pending touch IRQ.
     */
    val lastTouch: StateFlow<Pair<Int, Int>?> = _lastTouch.asStateFlow()

    private val rc522Regs = IntArray(64).also { it[0x37] = 0x92 }
    private var rc522PendingRead = -1
    private var rc522PendingWrite = -1
    private val uartBuffers = HashMap<Int, ArrayDeque<Byte>>()
    val consoleSink = MutableStateFlow<((String) -> Unit)?>(null)

    init {
        for (p in project.parts) when (p.partId) {
            "oled-ssd1306" -> oleds[p.instanceId] = Ssd1306Device()
            "bme280" -> bmes[p.instanceId] = Bme280Device { environment.value }
            "tft-st7735", "touch-display" -> tfts[p.instanceId] = St7735Device()
            "camera-ov2640-spi" -> cameras[p.instanceId] = CameraDevice { environment.value.lightPct }
            "pca9685" -> pcas[p.instanceId] = Pca9685Device()
            "vl53l5cx" -> vl53s[p.instanceId] = Vl53l5cxDevice { environment.value }
            "apds9960" -> apdss[p.instanceId] = Apds9960Device { environment.value }
        }
        synchronized(lock) { rebuildNets(); refresh() }
        _oledFrames.value = oleds.mapValues { it.value.pixels() }
        _tftFrames.value = tfts.mapValues { it.value.pixels() }
    }

    // ------------------------------------------------------------------ nets
    private fun rebuildNets() {
        val parent = HashMap<PinRef, PinRef>()
        fun find(x: PinRef): PinRef {
            var r = x
            while (parent[r] != r) r = parent[r] ?: run { parent[r] = r; r }
            return r
        }
        fun union(a: PinRef, b: PinRef) {
            parent.putIfAbsent(a, a); parent.putIfAbsent(b, b)
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[ra] = rb
        }
        for (w in project.wires) union(w.from, w.to)
        for ((inst, partId) in partOf) {
            when {
                partId.startsWith("resistor-") -> union(PinRef(inst, "A"), PinRef(inst, "B"))
                (partId == "pushbutton" || partId == "reed-switch") && inst in pressed ->
                    union(PinRef(inst, "A"), PinRef(inst, "B"))
                partId == "toggle-switch" ->
                    union(PinRef(inst, "COM"), PinRef(inst, if (inst in toggledB) "B" else "A"))
            }
        }
        val groups = parent.keys.groupBy { find(it) }.values.map { it.toSet() }
        netOf = groups.flatMap { g -> g.map { it to g } }.toMap()
    }

    private fun netFor(ref: PinRef): Set<PinRef> = netOf[ref] ?: setOf(ref)

    /** The effective net containing [ref] (at least the pin itself). */
    fun netMembers(ref: PinRef): Set<PinRef> = synchronized(lock) { netFor(ref) }

    private fun sourceVolts(ref: PinRef): Double? {
        val info = pins[ref] ?: return null
        when (info.role) {
            PinRole.POWER_OUT -> return info.volts
            PinRole.GROUND -> return 0.0
            else -> Unit
        }
        if (info.isBoard) {
            val g = info.boardPin?.gpio ?: return null
            val st = gpios[g] ?: return null
            if (st.mode != GpioMode.OUT) return null
            return if (st.pwmDuty >= 0) (if (st.pwmDuty > 0) 3.3 else 0.0) else (if (st.level) 3.3 else 0.0)
        }
        return when (info.partId to ref.pinId) {
            "pir-hcsr501" to "OUT" -> if (environment.value.motion) 3.3 else 0.0
            "ld2410c" to "OUT" -> if (environment.value.presence) 3.3 else 0.0
            "hc-sr04" to "ECHO" -> if (System.nanoTime() < (echoUntilNanos[ref.instanceId] ?: 0L)) 3.3 else 0.0
            else -> null
        }
    }

    private fun voltageOf(net: Set<PinRef>): Double? {
        var best: Double? = null
        for (r in net) {
            val v = sourceVolts(r) ?: continue
            if (v <= 0.0) return 0.0
            if (best == null || v > best) best = v
        }
        return best
    }

    /** Voltage on the net touching [ref], or null if nothing drives it (floating). */
    fun netVoltage(ref: PinRef): Double? = synchronized(lock) { voltageOf(netFor(ref)) }

    /** Digital level on the net touching [ref]; null = floating. */
    fun netLevel(ref: PinRef): Boolean? = netVoltage(ref)?.let { it > 1.65 }

    // ------------------------------------------------------------------ GPIO
    private fun boardPin(gpio: Int): BoardPinDef =
        board.pins.firstOrNull { it.gpio == gpio }
            ?: throw IllegalArgumentException("GPIO$gpio does not exist on ${board.name}")

    private fun state(gpio: Int) = gpios.getOrPut(gpio) { Gpio() }

    fun setGpioMode(gpio: Int, mode: GpioMode) = synchronized(lock) {
        val bp = boardPin(gpio)
        if (bp.inputOnly && mode != GpioMode.IN)
            throw IllegalArgumentException("GPIO$gpio is input-only on ${board.chip}: no output driver and no internal pull resistors")
        val st = state(gpio)
        st.mode = mode
        if (mode != GpioMode.OUT) st.pwmDuty = -1
        afterMutation()
    }

    fun gpioMode(gpio: Int): GpioMode = synchronized(lock) { state(gpio).mode }

    fun writeGpio(gpio: Int, high: Boolean) = synchronized(lock) {
        val bp = boardPin(gpio)
        if (bp.inputOnly) throw IllegalArgumentException("GPIO$gpio is input-only: it cannot be written")
        val st = state(gpio)
        // Like MicroPython, writing a level to a pin in input mode just stores it (no pin drive).
        st.level = high
        st.pwmDuty = -1
        servoPulses.remove(gpio)
        afterMutation()
    }

    /** Output level last written (what the pin drives when in OUT mode). */
    fun gpioOutputLevel(gpio: Int): Boolean = synchronized(lock) { state(gpio).level }

    fun readGpio(gpio: Int): Boolean = synchronized(lock) {
        val bp = boardPin(gpio)
        val st = state(gpio)
        val v = voltageOf(netFor(PinRef(BOARD_INSTANCE, bp.id)))
        when {
            v != null -> v > 1.65
            st.mode == GpioMode.IN_PULLUP -> true
            st.mode == GpioMode.IN_PULLDOWN -> false
            else -> false
        }
    }

    fun readAdc(gpio: Int): Int = synchronized(lock) {
        val bp = boardPin(gpio)
        val net = netFor(PinRef(BOARD_INSTANCE, bp.id))
        val env = environment.value
        fun part(r: PinRef) = pins[r]?.partId
        when {
            // Potentiometer wiper on this net: potPct of full scale.
            net.any { part(it) == "pot-10k" && it.pinId == "WIPER" } -> scale(env.potPct)
            // LDR leg on this net: light level of full scale (resistance isn't modelled; brighter = higher).
            net.any { part(it) == "ldr" } -> scale(env.lightPct)
            // MQ-2 analog out: fixed mid-low reading (no gas slider).
            net.any { part(it) == "mq2" && it.pinId == "AOUT" } -> 1200
            else -> when (voltageOf(net)?.let { it > 1.65 }) { true -> 4095; else -> 0 }
        }
    }

    private fun scale(pct: Int) = (pct.coerceIn(0, 100) * 4095 / 100.0).toInt()

    // ------------------------------------------------------------------ PWM
    fun setPwm(gpio: Int, freqHz: Int, duty0to1023: Int) = synchronized(lock) {
        val bp = boardPin(gpio)
        if (bp.inputOnly) throw IllegalArgumentException("GPIO$gpio is input-only: no PWM")
        val st = state(gpio)
        st.mode = GpioMode.OUT
        st.pwmFreq = freqHz
        st.pwmDuty = duty0to1023.coerceIn(0, 1023)
        servoPulses.remove(gpio)
        afterMutation()
    }

    fun stopPwm(gpio: Int) = synchronized(lock) {
        boardPin(gpio)
        state(gpio).pwmDuty = -1
        servoPulses.remove(gpio)
        afterMutation()
    }

    /** -1 when PWM is not running on the pin. */
    fun pwmDuty(gpio: Int): Int = synchronized(lock) { state(gpio).pwmDuty }
    fun pwmFreq(gpio: Int): Int = synchronized(lock) { state(gpio).pwmFreq }

    /**
     * Explicit servo pulse width on a GPIO (BenchCore's `servoPulse` event — the sketch's servo library speaks in µs,
     * not PWM duty). Overrides PWM-derived pulse until the next PWM/digital write to that GPIO.
     */
    fun setServoPulse(gpio: Int, pulseUs: Int) = synchronized(lock) {
        boardPin(gpio)
        servoPulses[gpio] = pulseUs
        afterMutation()
    }

    /**
     * Pulse width (µs) commanding servo [instanceId]: from the PCA9685 channel on its SIG net, else from the board
     * GPIO on that net (explicit [setServoPulse] first, else `duty/1023 × period` of active PWM), else null.
     */
    fun servoPulseUs(instanceId: String): Double? = synchronized(lock) { servoPulseLocked(instanceId) }

    private fun servoPulseLocked(instanceId: String): Double? {
        if (partOf[instanceId] !in servoParts) return null
        val net = netFor(PinRef(instanceId, "SIG"))
        for (r in net) {
            if (partOf[r.instanceId] != "pca9685" || !r.pinId.startsWith("CH")) continue
            val ch = r.pinId.removePrefix("CH").toIntOrNull() ?: continue
            pcas[r.instanceId]?.pulseUs(ch)?.let { return it }
            continue // PCA channel emits no pulse: no signal from this source, let the GPIO fallback run
        }
        for (r in net) {
            val gpio = pins[r]?.takeIf { it.isBoard }?.boardPin?.gpio ?: continue
            servoPulses[gpio]?.let { return it.toDouble() }
            val st = gpios[gpio] ?: continue
            if (st.pwmDuty >= 0 && st.pwmFreq > 0) return st.pwmDuty / 1023.0 * (1_000_000.0 / st.pwmFreq)
        }
        return null
    }

    /** Servo angle: 500 µs → 0°, 2500 µs → 180°, clamped. */
    fun servoAngleDeg(instanceId: String): Double? = synchronized(lock) { servoAngleLocked(instanceId) }

    private fun servoAngleLocked(instanceId: String): Double? =
        servoPulseLocked(instanceId)?.let { ((it - 500.0) / 2000.0 * 180.0).coerceIn(0.0, 180.0) }

    /** PCA9685 channel [channel] pulse width in µs, or null if [instanceId] is not a placed PCA9685 or the channel emits no pulse. */
    fun pcaChannelPulseUs(instanceId: String, channel: Int): Double? = pcas[instanceId]?.pulseUs(channel)

    // ------------------------------------------------------------------ UI-facing inputs
    fun setButtonPressed(instanceId: String, isPressed: Boolean) = synchronized(lock) {
        if (isPressed) pressed.add(instanceId) else pressed.remove(instanceId)
        rebuildNets(); afterMutation()
    }

    fun setToggle(instanceId: String, towardB: Boolean) = synchronized(lock) {
        if (towardB) toggledB.add(instanceId) else toggledB.remove(instanceId)
        rebuildNets(); afterMutation()
    }

    fun updateEnvironment(transform: (EnvironmentState) -> EnvironmentState) = synchronized(lock) {
        environment.value = transform(environment.value)
        refresh()
    }

    /** Recompute derived state (LEDs, HC-SR04 trigger edges). */
    fun refresh() = synchronized(lock) { afterMutation() }

    private fun afterMutation() {
        // HC-SR04: a falling edge on TRIG after it was high starts an ECHO pulse of distance*58 µs.
        for ((inst, partId) in partOf) if (partId == "hc-sr04") {
            val high = voltageOf(netFor(PinRef(inst, "TRIG")))?.let { it > 1.65 } == true
            if (trigWasHigh[inst] == true && !high) {
                val micros = environment.value.distanceCm * 58.0
                echoUntilNanos[inst] = System.nanoTime() + (micros * 1000).toLong()
            }
            trigWasHigh[inst] = high
        }
        val lit = HashMap<String, Boolean>()
        for ((inst, partId) in partOf) if (partId.startsWith("led-")) {
            val cathodeGround = voltageOf(netFor(PinRef(inst, "K"))) == 0.0
            val anodes = if (partId == "led-rgb") listOf("R", "G", "B") else listOf("A")
            lit[inst] = cathodeGround && anodes.any { (voltageOf(netFor(PinRef(inst, it))) ?: 0.0) > 1.65 }
        }
        if (lit != _ledLit.value) _ledLit.value = lit
        val angles = HashMap<String, Double>()
        for ((inst, partId) in partOf) if (partId in servoParts) servoAngleLocked(inst)?.let { angles[inst] = it }
        if (angles != _servoAngles.value) _servoAngles.value = angles
    }

    // ------------------------------------------------------------------ part controls
    /** Every named control of every placed part (DHT/BME280 temperature+humidity, button pressed, PIR motion, HC-SR04 distance, LDR light, pot value). */
    fun controls(): List<PartControl> = project.parts.flatMap { p ->
        controlSpecsFor(p.partId).map { it.copy(instanceId = p.instanceId) }
    }

    private fun controlOf(instanceId: String, name: String): PartControl =
        controls().firstOrNull { it.instanceId == instanceId && it.name == name }
            ?: throw IllegalArgumentException("no control '$name' on part '$instanceId'")

    /** Sets a named control. Sliders clamp to their range; toggles are on for any value > 0.5. Environment-backed values refresh the bus. */
    fun setControl(instanceId: String, name: String, value: Double) {
        val c = controlOf(instanceId, name)
        val v = value.coerceIn(c.min, c.max)
        when (name) {
            "pressed" -> setButtonPressed(instanceId, v > 0.5)
            "temperature" -> updateEnvironment { it.copy(temperatureC = Math.round(v * 10) / 10.0) }
            "humidity" -> updateEnvironment { it.copy(humidityPct = Math.round(v).toDouble()) }
            "motion" -> updateEnvironment { it.copy(motion = v > 0.5) }
            "distance" -> updateEnvironment { it.copy(distanceCm = Math.round(v).toDouble()) }
            "light" -> updateEnvironment { it.copy(lightPct = Math.round(v).toInt()) }
            "value" -> updateEnvironment { it.copy(potPct = Math.round(v).toInt()) }
            "presence" -> updateEnvironment { it.copy(presence = v > 0.5) }
            "sound" -> updateEnvironment { it.copy(soundLevelPct = Math.round(v).toInt()) }
            "gesture" -> updateEnvironment { it.copy(gesture = Apds9960Device.GESTURES[Math.round(v).toInt().coerceIn(0, 6)]) }
        }
    }

    fun getControl(instanceId: String, name: String): Double {
        controlOf(instanceId, name)
        val env = environment.value
        return when (name) {
            "pressed" -> synchronized(lock) { if (instanceId in pressed) 1.0 else 0.0 }
            "temperature" -> env.temperatureC
            "humidity" -> env.humidityPct
            "motion" -> if (env.motion) 1.0 else 0.0
            "distance" -> env.distanceCm
            "light" -> env.lightPct.toDouble()
            "value" -> env.potPct.toDouble()
            "presence" -> if (env.presence) 1.0 else 0.0
            "sound" -> env.soundLevelPct.toDouble()
            "gesture" -> Apds9960Device.gestureCode(env.gesture).toDouble()
            else -> throw IllegalArgumentException("no control '$name' on part '$instanceId'")
        }
    }

    // ------------------------------------------------------------------ I2C
    private fun powered(inst: String): Boolean {
        val vcc = voltageOf(netFor(PinRef(inst, "VCC")))
        val gnd = voltageOf(netFor(PinRef(inst, "GND")))
        return vcc != null && vcc > 2.5 && gnd == 0.0
    }

    /** Devices present on the bench whose part def has an i2cAddress and whose VCC/GND sit on power/ground nets. */
    private fun i2cDevices(): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        for ((inst, partId) in partOf) {
            val def = partById(partId) ?: continue
            val addr = def.i2cAddress ?: continue
            if (def.pins.none { it.id == "VCC" } || powered(inst)) out.putIfAbsent(addr, inst)
        }
        return out
    }

    fun i2cScan(): List<Int> = synchronized(lock) { i2cDevices().keys.sorted() }

    private fun i2cTarget(addr: Int): String =
        i2cDevices()[addr] ?: throw NoDeviceException("I2C address 0x${addr.toString(16)}: no device answered (NACK)")

    fun i2cWrite(addr: Int, bytes: ByteArray) = synchronized(lock) {
        val inst = i2cTarget(addr)
        oleds[inst]?.write(bytes)
        bmes[inst]?.write(bytes)
        cameras[inst]?.i2cWrite(bytes)
        pcas[inst]?.write(bytes)
        vl53s[inst]?.write(bytes)
        apdss[inst]?.write(bytes)
        if (pcas.containsKey(inst)) afterMutation()
        if (oleds.containsKey(inst)) _oledFrames.value = oleds.mapValues { it.value.pixels() }
    }

    fun i2cRead(addr: Int, n: Int): ByteArray = synchronized(lock) {
        val inst = i2cTarget(addr)
        bmes[inst]?.read(n) ?: cameras[inst]?.i2cRead(n) ?: pcas[inst]?.read(n)
            ?: vl53s[inst]?.read(n) ?: apdss[inst]?.read(n) ?: ByteArray(n) // SSD1306 returns status bytes (0)
    }

    fun i2cWriteRead(addr: Int, out: ByteArray, n: Int): ByteArray = synchronized(lock) {
        i2cWrite(addr, out)
        i2cRead(addr, n)
    }

    /** Latest framebuffer of an OLED instance (for tests/UI). */
    fun oledPixels(instanceId: String): BooleanArray? = oleds[instanceId]?.pixels()
    fun oledDisplayOn(instanceId: String): Boolean? = oleds[instanceId]?.displayOn

    // ------------------------------------------------------------------ SPI
    private fun rc522Present() = partOf.values.any { it == "rfid-rc522" }

    /** An SPI device is selected while the net on its CS pin is driven low (a floating CS selects nothing). */
    private fun selectedSpi(): String? {
        for ((inst, partId) in partOf) {
            if (partId != "tft-st7735" && partId != "touch-display" && partId != "camera-ov2640-spi") continue
            if (voltageOf(netFor(PinRef(inst, "CS"))) == 0.0) return inst
        }
        return null
    }

    private fun dcHigh(inst: String): Boolean = (voltageOf(netFor(PinRef(inst, "DC"))) ?: 0.0) > 1.65

    /**
     * SPI write. Routed by chip select: the display or camera whose CS net is low gets the bytes (the display also
     * sees the current level of its DC net: low = command, high = data). With no such device selected, the RC522
     * gets a tiny register file (version reg 0x37 reads 0x92) and everything else is accepted and ignored.
     */
    fun spiWrite(bytes: ByteArray) = synchronized(lock) {
        val sel = selectedSpi()
        if (sel != null) {
            tfts[sel]?.let {
                it.write(dcHigh(sel), bytes)
                _tftFrames.value = tfts.mapValues { e -> e.value.pixels() }
            }
            cameras[sel]?.spiWrite(bytes)
            return@synchronized
        }
        if (!rc522Present() || bytes.isEmpty()) return@synchronized
        var i = 0
        if (rc522PendingWrite >= 0) { rc522Regs[rc522PendingWrite] = bytes[0].toInt() and 0xFF; rc522PendingWrite = -1; i = 1 }
        if (i < bytes.size) {
            val a = bytes[i].toInt() and 0xFF
            val reg = (a shr 1) and 0x3F
            if (a and 0x80 != 0) { rc522PendingRead = reg }
            else if (i + 1 < bytes.size) rc522Regs[reg] = bytes[i + 1].toInt() and 0xFF
            else rc522PendingWrite = reg
        }
    }

    fun spiRead(n: Int): ByteArray = synchronized(lock) {
        selectedSpi()?.let { sel -> cameras[sel]?.let { return@synchronized it.spiRead(n) } }
        val v = if (rc522Present() && rc522PendingRead >= 0) rc522Regs[rc522PendingRead] else 0xFF
        ByteArray(n) { v.toByte() }
    }

    fun spiWriteRead(out: ByteArray): ByteArray = synchronized(lock) {
        selectedSpi()?.let { sel -> cameras[sel]?.let { return@synchronized it.spiTransfer(out) } }
        if (!rc522Present() || out.isEmpty()) return@synchronized ByteArray(out.size) { 0xFF.toByte() }
        val a = out[0].toInt() and 0xFF
        val reg = (a shr 1) and 0x3F
        val res = ByteArray(out.size)
        if (a and 0x80 != 0) { for (k in 1 until out.size) res[k] = rc522Regs[reg].toByte() }
        else if (out.size > 1) rc522Regs[reg] = out[1].toInt() and 0xFF
        res
    }

    /** Latest framebuffer of an ST7735-driven display instance (160×128 ARGB), for tests/UI. */
    fun tftPixels(instanceId: String): IntArray? = tfts[instanceId]?.pixels()

    /** FIFO length the synthetic camera instance reports after a capture. */
    fun cameraFifoLength(instanceId: String): Int? = cameras[instanceId]?.fifoLength()

    // ------------------------------------------------------------------ NeoPixel + touch
    /**
     * Code drove a NeoPixel data line: [rgb] is 3 bytes (R, G, B) per LED, already de-GRB'd by the Python shim
     * (real WS2812 wire order is GRB — the shim owns that). Goes to the strip whose DIN shares a net with [gpio].
     */
    fun neoPixelWrite(gpio: Int, rgb: ByteArray) = synchronized(lock) {
        val net = netFor(PinRef(BOARD_INSTANCE, boardPin(gpio).id))
        val strip = net.firstOrNull { it.pinId == "DIN" && partOf[it.instanceId] == "neopixel-strip" }
            ?: throw NoDeviceException("no NeoPixel strip on GPIO$gpio")
        val colors = List(rgb.size / 3) { i ->
            ((rgb[i * 3].toInt() and 0xFF) shl 16) or ((rgb[i * 3 + 1].toInt() and 0xFF) shl 8) or (rgb[i * 3 + 2].toInt() and 0xFF)
        }
        _neoPixelColors.value = _neoPixelColors.value + (strip.instanceId to colors)
    }

    /** UI: a tap on the touch-display at (x, y) in 160×128 display pixels. Ignored if the bench has none. */
    fun touch(x: Int, y: Int) {
        if (tfts.keys.none { partOf[it] == "touch-display" }) return
        _lastTouch.value = x.coerceIn(0, St7735Device.WIDTH - 1) to y.coerceIn(0, St7735Device.HEIGHT - 1)
    }

    /** `[x, y]` of the pending tap (and clears it), or an empty array. */
    fun touchRead(): IntArray = synchronized(lock) {
        val t = _lastTouch.value ?: return@synchronized IntArray(0)
        _lastTouch.value = null
        intArrayOf(t.first, t.second)
    }

    // ------------------------------------------------------------------ UART (loopback)
    /** Each UART id is a loopback FIFO: bytes written can be read back. */
    fun uartWrite(id: Int, bytes: ByteArray) = synchronized(lock) {
        val q = uartBuffers.getOrPut(id) { ArrayDeque() }
        for (b in bytes) q.addLast(b)
        while (q.size > 4096) q.removeFirst()
    }
    fun uartRead(id: Int, n: Int): ByteArray = synchronized(lock) {
        val q = uartBuffers.getOrPut(id) { ArrayDeque() }
        val k = minOf(n, q.size)
        ByteArray(k) { q.removeFirst() }
    }
    fun uartAny(id: Int): Int = synchronized(lock) { uartBuffers[id]?.size ?: 0 }

    // ------------------------------------------------------------------ sensors
    /** (tempC, humidity) of the dht11/dht22 whose DATA pin shares a net with [gpio]; DHT11 rounds to integers. */
    fun readDht(gpio: Int): Pair<Double, Double> = synchronized(lock) {
        val net = netFor(PinRef(BOARD_INSTANCE, boardPin(gpio).id))
        val dht = net.firstOrNull { it.pinId == "DATA" && (partOf[it.instanceId] == "dht22" || partOf[it.instanceId] == "dht11") }
            ?: throw NoDeviceException("DHT timeout: no DHT sensor on GPIO$gpio")
        val env = environment.value
        if (partOf[dht.instanceId] == "dht11")
            Math.round(env.temperatureC).toDouble() to Math.round(env.humidityPct).toDouble()
        else env.temperatureC to env.humidityPct
    }

    /** Primitive form of the HC-SR04: distance if an hc-sr04 is wired to these TRIG/ECHO GPIOs. */
    fun measureDistanceCm(trigGpio: Int, echoGpio: Int): Double = synchronized(lock) {
        val tNet = netFor(PinRef(BOARD_INSTANCE, boardPin(trigGpio).id))
        val eNet = netFor(PinRef(BOARD_INSTANCE, boardPin(echoGpio).id))
        val ok = project.parts.any {
            it.partId == "hc-sr04" && PinRef(it.instanceId, "TRIG") in tNet && PinRef(it.instanceId, "ECHO") in eNet
        }
        if (!ok) throw NoDeviceException("no HC-SR04 wired to GPIO$trigGpio/GPIO$echoGpio")
        environment.value.distanceCm
    }

    /**
     * (present, distanceCm) of the LD2410C whose TX is wired to the board pin of [rxGpio] and whose RX is wired to
     * the board pin of [txGpio] (the board's TX talks to the sensor's RX). The distance is the World's shared cm value.
     */
    fun ld2410Read(txGpio: Int, rxGpio: Int): Pair<Boolean, Double> = synchronized(lock) {
        val boardTx = netFor(PinRef(BOARD_INSTANCE, boardPin(txGpio).id))
        val boardRx = netFor(PinRef(BOARD_INSTANCE, boardPin(rxGpio).id))
        val ok = project.parts.any {
            it.partId == "ld2410c" && PinRef(it.instanceId, "TX") in boardRx && PinRef(it.instanceId, "RX") in boardTx
        }
        if (!ok) throw NoDeviceException("no LD2410C wired to GPIO$txGpio/GPIO$rxGpio")
        val env = environment.value
        env.presence to env.distanceCm
    }

    /** Sound level 0..100 of the INMP441 whose SD pin shares a net with [sdGpio]. */
    fun micLevel(sdGpio: Int): Int = synchronized(lock) {
        val net = netFor(PinRef(BOARD_INSTANCE, boardPin(sdGpio).id))
        if (net.none { it.pinId == "SD" && partOf[it.instanceId] == "inmp441" })
            throw NoDeviceException("no INMP441 microphone on GPIO$sdGpio")
        environment.value.soundLevelPct
    }

    // ------------------------------------------------------------------ time / stop
    fun ticksMs(): Long = (System.nanoTime() - t0) / 1_000_000

    fun checkStop() { if (stopRequested) throw StopRequestedException() }

    /** Cooperative sleep: wakes at least every 10 ms to check Stop. */
    fun sleepMs(ms: Long) {
        val end = System.nanoTime() + ms * 1_000_000
        while (true) {
            checkStop()
            val left = (end - System.nanoTime()) / 1_000_000
            if (left <= 0) return
            Thread.sleep(minOf(left, 10L))
        }
    }

    fun print(line: String) { consoleSink.value?.invoke(line) }
}
