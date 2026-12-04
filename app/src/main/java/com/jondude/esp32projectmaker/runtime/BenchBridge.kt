package com.jondude.esp32projectmaker.runtime

/**
 * The single narrow API the interpreter's `_bench` module calls (JNI from the native MicroPython
 * build). Primitives and byte arrays only. Delegates to the *current* bus; every call is a
 * cooperative-stop checkpoint. Bus exceptions propagate; the C side turns them into Python errors.
 */
object BenchBridge {
    @Volatile var bus: HardwareBus? = null

    private fun b(): HardwareBus = (bus ?: throw IllegalStateException("no bench attached")).also { it.checkStop() }

    @JvmStatic fun pinMode(pin: Int, mode: Int) = b().setGpioMode(pin, GpioMode.entries[mode])
    @JvmStatic fun pinWrite(pin: Int, value: Int) = b().writeGpio(pin, value != 0)
    @JvmStatic fun pinRead(pin: Int): Int = if (b().readGpio(pin)) 1 else 0
    @JvmStatic fun adcRead(pin: Int): Int = b().readAdc(pin)
    @JvmStatic fun pwmSet(pin: Int, freq: Int, duty: Int) = b().setPwm(pin, freq, duty)
    @JvmStatic fun pwmStop(pin: Int) = b().stopPwm(pin)
    @JvmStatic fun ticksMs(): Long = b().ticksMs()
    @JvmStatic fun sleepMs(ms: Long) = b().sleepMs(ms)
    @JvmStatic fun i2cScan(): IntArray = b().i2cScan().toIntArray()
    @JvmStatic fun i2cWrite(addr: Int, data: ByteArray) = b().i2cWrite(addr, data)
    @JvmStatic fun i2cRead(addr: Int, n: Int): ByteArray = b().i2cRead(addr, n)
    @JvmStatic fun i2cWriteRead(addr: Int, out: ByteArray, n: Int): ByteArray = b().i2cWriteRead(addr, out, n)
    @JvmStatic fun spiWrite(data: ByteArray) = b().spiWrite(data)
    @JvmStatic fun spiRead(n: Int): ByteArray = b().spiRead(n)
    @JvmStatic fun spiWriteRead(out: ByteArray): ByteArray = b().spiWriteRead(out)
    @JvmStatic fun neoPixelWrite(pin: Int, rgb: ByteArray) = b().neoPixelWrite(pin, rgb)
    @JvmStatic fun touchRead(): IntArray = b().touchRead()
    @JvmStatic fun uartWrite(id: Int, data: ByteArray) = b().uartWrite(id, data)
    @JvmStatic fun uartRead(id: Int, n: Int): ByteArray = b().uartRead(id, n)
    @JvmStatic fun uartAny(id: Int): Int = b().uartAny(id)
    @JvmStatic fun dhtRead(pin: Int): DoubleArray = b().readDht(pin).let { doubleArrayOf(it.first, it.second) }
    @JvmStatic fun sonarCm(trig: Int, echo: Int): Double = b().measureDistanceCm(trig, echo)
    @JvmStatic fun ld2410Read(tx: Int, rx: Int): DoubleArray =
        b().ld2410Read(tx, rx).let { doubleArrayOf(if (it.first) 1.0 else 0.0, it.second) }
    @JvmStatic fun micLevel(pin: Int): Int = b().micLevel(pin)
    @JvmStatic fun servoPulse(pin: Int, us: Int) = b().setServoPulse(pin, us)
    @JvmStatic fun printLine(line: String) { bus?.print(line) }
}
