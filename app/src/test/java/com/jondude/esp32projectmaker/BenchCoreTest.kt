package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.benchcore.AnalogReadRequest
import com.jondude.esp32projectmaker.benchcore.AnalogWriteEvent
import com.jondude.esp32projectmaker.benchcore.BenchCodec
import com.jondude.esp32projectmaker.benchcore.BenchCoreClient
import com.jondude.esp32projectmaker.benchcore.BenchCoreRunner
import com.jondude.esp32projectmaker.benchcore.BenchCoreSettings
import com.jondude.esp32projectmaker.benchcore.BenchMessage
import com.jondude.esp32projectmaker.benchcore.BenchTransport
import com.jondude.esp32projectmaker.benchcore.BenchTransportListener
import com.jondude.esp32projectmaker.benchcore.CompileErrorMessage
import com.jondude.esp32projectmaker.benchcore.DEFAULT_BENCHCORE_LIBRARIES
import com.jondude.esp32projectmaker.benchcore.DEFAULT_BENCHCORE_URL
import com.jondude.esp32projectmaker.benchcore.DhtReadRequest
import com.jondude.esp32projectmaker.benchcore.DigitalReadRequest
import com.jondude.esp32projectmaker.benchcore.DigitalWriteEvent
import com.jondude.esp32projectmaker.benchcore.ErrorResponse
import com.jondude.esp32projectmaker.benchcore.I2cReadRequest
import com.jondude.esp32projectmaker.benchcore.I2cWriteEvent
import com.jondude.esp32projectmaker.benchcore.MicReadRequest
import com.jondude.esp32projectmaker.benchcore.NeoPixelEvent
import com.jondude.esp32projectmaker.benchcore.PresenceReadRequest
import com.jondude.esp32projectmaker.benchcore.ServoPulseEvent
import com.jondude.esp32projectmaker.benchcore.PinModeEvent
import com.jondude.esp32projectmaker.benchcore.ProcessErrorMessage
import com.jondude.esp32projectmaker.benchcore.ProtocolErrorMessage
import com.jondude.esp32projectmaker.benchcore.RunMessage
import com.jondude.esp32projectmaker.benchcore.SerialEvent
import com.jondude.esp32projectmaker.benchcore.SerialInMessage
import com.jondude.esp32projectmaker.benchcore.SpiWriteEvent
import com.jondude.esp32projectmaker.benchcore.StartedMessage
import com.jondude.esp32projectmaker.benchcore.StopMessage
import com.jondude.esp32projectmaker.benchcore.StoppedMessage
import com.jondude.esp32projectmaker.benchcore.ValueResponse
import com.jondude.esp32projectmaker.benchcore.benchCoreHttpBaseUrl
import com.jondude.esp32projectmaker.benchcore.normalizeBenchCoreWsUrl
import com.jondude.esp32projectmaker.data.ArduinoDemos
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.MosaicoProject
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import com.jondude.esp32projectmaker.runtime.BenchBridge
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.RunEngine
import com.jondude.esp32projectmaker.runtime.RunLock
import com.jondude.esp32projectmaker.runtime.RunState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

class BenchCoreTest {

    private class FakeTransport : BenchTransport {
        var connectedUrl: String? = null
        var listener: BenchTransportListener? = null
        val sent = mutableListOf<String>()
        var closed = false
        var closeCode: Int? = null

        override fun connect(url: String, listener: BenchTransportListener) {
            connectedUrl = url
            this.listener = listener
        }

        override fun send(text: String): Boolean {
            if (closed) return false
            sent.add(text)
            return true
        }

        override fun close(code: Int, reason: String) {
            closed = true
            closeCode = code
        }

        fun open() = listener!!.onOpen()
        fun receive(msg: BenchMessage) = listener!!.onMessage(BenchCodec.encode(msg))
        fun receiveRaw(raw: String) = listener!!.onMessage(raw)
        fun fail(err: Throwable) = listener!!.onError(err)
        fun serverClose(code: Int = 1000, reason: String = "normal") = listener!!.onClosed(code, reason)
        fun sentMessages(): List<BenchMessage> = sent.map { BenchCodec.decode(it).getOrThrow() }
    }

    // ------------------------------------------------------------------ 1. Codec round-trip & malformed JSON

    @Test fun `protocol codec round-trips every message type`() {
        val all: List<BenchMessage> = listOf(
            RunMessage(sketch = "void setup(){} void loop(){}", libraries = listOf("Adafruit SSD1306", "DHT sensor library")),
            StopMessage,
            ValueResponse.ofInt(1, 1),
            ValueResponse.ofInt(2, 2048),
            ValueResponse.ofBytes(3, byteArrayOf(0x60, 0xFF.toByte())),
            ValueResponse.ofDht(4, 26.5, 41.0),
            ErrorResponse(id = 5, message = "DHT not wired on GPIO 33"),
            SerialInMessage(data = "hello\n"),
            StartedMessage(maxRunSeconds = 600),
            CompileErrorMessage(stage = "libraries", message = "Unsupported library: WiFi.h"),
            CompileErrorMessage(stage = "compile", message = "sketch.ino:4:1: error: expected ';'"),
            ProtocolErrorMessage(message = "expected run"),
            ProcessErrorMessage(message = "crashed", code = -11, stderr = "segfault"),
            StoppedMessage(reason = "stop", code = -9),
            StoppedMessage(reason = "exit", code = 0),
            PinModeEvent(gpio = 32, mode = "out"),
            DigitalWriteEvent(gpio = 32, value = 1),
            AnalogWriteEvent(gpio = 32, duty = 128),
            SerialEvent(data = "Temp: 26.50 C\r\n"),
            I2cWriteEvent(addr = 60, data = listOf(0, 175)),
            SpiWriteEvent(data = listOf(42, 0, 0, 0, 159)),
            NeoPixelEvent(gpio = 48, colors = listOf(listOf(255, 0, 0), listOf(0, 255, 0))),
            DigitalReadRequest(id = 10, gpio = 4),
            AnalogReadRequest(id = 11, gpio = 34),
            I2cReadRequest(id = 12, addr = 60, n = 2),
            DhtReadRequest(id = 13, gpio = 33),
            ServoPulseEvent(gpio = 13, pulseUs = 1500),
            PresenceReadRequest(id = 14, tx = 17, rx = 18),
            MicReadRequest(id = 15, gpio = 16),
            ValueResponse.ofPresence(16, true, 120.0)
        )
        for (msg in all) {
            val encoded = BenchCodec.encode(msg)
            assertTrue("missing type discriminator in $encoded", encoded.contains("\"type\""))
            val decoded = BenchCodec.decode(encoded).getOrThrow()
            assertEquals("round-trip mismatch for $msg", msg, decoded)
        }
    }

    @Test fun `protocol codec rejects malformed JSON and unknown types without crashing client`() {
        val badFrames = listOf(
            "",
            "{not json",
            "[]",
            "\"hello\"",
            "42",
            "{}",
            """{"type": 123}""",
            """{"type": "unknownMessage", "foo": 1}""",
            """{"type": "digitalWrite", "gpio": 32}""" // missing required `value`
        )
        for (raw in badFrames) {
            assertTrue("expected failure for: $raw", BenchCodec.decode(raw).isFailure)
        }

        val bus = HardwareBus(DemoProject.create())
        BenchBridge.bus = bus
        val console = mutableListOf<String>()
        val states = mutableListOf<RunState>()
        val transport = FakeTransport()
        try {
            val client = BenchCoreClient(transport, { console.add(it) }, { states.add(it) })
            client.start(DEFAULT_BENCHCORE_URL, "void setup(){} void loop(){}", emptyList())
            transport.open()
            transport.receive(StartedMessage(600))
            for (raw in badFrames) transport.receiveRaw(raw)
            // Session stays healthy and still processes valid events afterwards.
            transport.receive(PinModeEvent(32, "out"))
            transport.receive(DigitalWriteEvent(32, 1))
            assertEquals(true, bus.ledLit.value["led1"])
            assertEquals(RunState.RUNNING, states.last())
            assertTrue(console.any { it.contains("malformed") })
        } finally {
            BenchBridge.bus = null
        }
    }

    @Test fun `url normalization and http conversion handle ws, http and bare host`() {
        assertEquals("ws://100.67.98.121:8650/session", normalizeBenchCoreWsUrl("100.67.98.121:8650"))
        assertEquals("ws://100.67.98.121:8650/session", normalizeBenchCoreWsUrl("http://100.67.98.121:8650"))
        assertEquals("ws://100.67.98.121:8650/session", normalizeBenchCoreWsUrl("ws://100.67.98.121:8650/session/"))
        assertEquals("http://100.67.98.121:8650", benchCoreHttpBaseUrl("ws://100.67.98.121:8650/session"))
        assertEquals("https://bench.example/api", benchCoreHttpBaseUrl("wss://bench.example/api/session"))
    }

    // ------------------------------------------------------------------ 2. Client + FakeTransport + real HardwareBus

    @Test fun `digitalWrite and analogWrite events drive the demo LED via HardwareBus`() {
        val bus = HardwareBus(DemoProject.create())
        BenchBridge.bus = bus
        val console = mutableListOf<String>()
        val states = mutableListOf<RunState>()
        val transport = FakeTransport()
        try {
            val client = BenchCoreClient(transport, { console.add(it) }, { states.add(it) })
            client.start(DEFAULT_BENCHCORE_URL, ArduinoDemos.DEMO, ArduinoDemos.DEMO_LIBRARIES)
            transport.open()
            val firstSent = transport.sentMessages().single() as RunMessage
            assertEquals(ArduinoDemos.DEMO, firstSent.sketch)
            assertEquals(ArduinoDemos.DEMO_LIBRARIES, firstSent.libraries)

            transport.receive(StartedMessage(600))
            assertEquals(false, bus.ledLit.value["led1"])

            transport.receive(PinModeEvent(32, "out"))
            transport.receive(DigitalWriteEvent(32, 1))
            assertEquals(true, bus.ledLit.value["led1"])

            transport.receive(DigitalWriteEvent(32, 0))
            assertEquals(false, bus.ledLit.value["led1"])

            transport.receive(AnalogWriteEvent(32, 128))
            assertEquals(true, bus.ledLit.value["led1"])
            assertTrue(bus.pwmDuty(32) in 500..520)

            transport.receive(AnalogWriteEvent(32, 0))
            assertEquals(false, bus.ledLit.value["led1"])
        } finally {
            BenchBridge.bus = null
        }
    }

    @Test fun `digitalRead and analogRead requests answer from live Mosaico bus`() {
        val bus = HardwareBus(MosaicoProject.create())
        BenchBridge.bus = bus
        val transport = FakeTransport()
        try {
            val client = BenchCoreClient(transport, {}, {})
            client.start(DEFAULT_BENCHCORE_URL, ArduinoDemos.MOSAICO, ArduinoDemos.MOSAICO_LIBRARIES)
            transport.open()
            transport.receive(StartedMessage(600))

            // PIR on GPIO4: starts false -> 0, flips true -> 1
            bus.updateEnvironment { it.copy(motion = false, lightPct = 20) }
            transport.receive(DigitalReadRequest(id = 7, gpio = 4))
            val r1 = transport.sentMessages().last() as ValueResponse
            assertEquals(7, r1.id)
            assertEquals(0, r1.value.jsonPrimitive.int)

            bus.updateEnvironment { it.copy(motion = true, lightPct = 80) }
            transport.receive(DigitalReadRequest(id = 8, gpio = 4))
            val r2 = transport.sentMessages().last() as ValueResponse
            assertEquals(8, r2.id)
            assertEquals(1, r2.value.jsonPrimitive.int)

            // LDR on GPIO1 follows lightPct (80% of 4095 = 3276)
            transport.receive(AnalogReadRequest(id = 9, gpio = 1))
            val r3 = transport.sentMessages().last() as ValueResponse
            assertEquals(9, r3.id)
            assertEquals(3276, r3.value.jsonPrimitive.int)
        } finally {
            BenchBridge.bus = null
        }
    }

    @Test fun `dhtRead returns environment values on wired GPIO and error reply on unwired GPIO`() {
        val bus = HardwareBus(DemoProject.create())
        bus.updateEnvironment { it.copy(temperatureC = 26.5, humidityPct = 41.0) }
        BenchBridge.bus = bus
        val transport = FakeTransport()
        try {
            val client = BenchCoreClient(transport, {}, {})
            client.start(DEFAULT_BENCHCORE_URL, ArduinoDemos.DEMO, ArduinoDemos.DEMO_LIBRARIES)
            transport.open()
            transport.receive(StartedMessage(600))

            // Demo DHT22 is on GPIO33
            transport.receive(DhtReadRequest(id = 4, gpio = 33))
            val okReply = transport.sentMessages().last() as ValueResponse
            assertEquals(4, okReply.id)
            val obj = okReply.value as JsonObject
            assertEquals(26.5, obj["temp"]!!.jsonPrimitive.double, 0.001)
            assertEquals(41.0, obj["hum"]!!.jsonPrimitive.double, 0.001)

            // Unwired GPIO14 throws NoDeviceException -> client replies with ErrorResponse
            transport.receive(DhtReadRequest(id = 5, gpio = 14))
            val errReply = transport.sentMessages().last() as ErrorResponse
            assertEquals(5, errReply.id)
            assertTrue(errReply.message.contains("GPIO14") || errReply.message.contains("DHT"))
        } finally {
            BenchBridge.bus = null
        }
    }

    @Test fun `i2cWrite, i2cRead, spiWrite and neoPixel route through BenchBridge to devices`() {
        // Demo bench + powered BME280 for i2cRead check
        val demoWithBme = DemoProject.create().let { p ->
            p.copy(
                parts = p.parts + PlacedPart("bme1", "bme280", 0f, 0f),
                wires = p.wires + listOf(
                    Wire("wb1", PinRef(BOARD_INSTANCE, "3V3@R0"), PinRef("bme1", "VCC"), "#FB8C00"),
                    Wire("wb2", PinRef(BOARD_INSTANCE, "GND@R1"), PinRef("bme1", "GND"), "#212121")
                )
            )
        }
        val demoBus = HardwareBus(demoWithBme)
        BenchBridge.bus = demoBus
        val t1 = FakeTransport()
        try {
            val client = BenchCoreClient(t1, {}, {})
            client.start(DEFAULT_BENCHCORE_URL, "", emptyList())
            t1.open()
            // OLED horizontal mode + 1 pixel at (0,0)
            t1.receive(I2cWriteEvent(0x3C, listOf(0x00, 0x20, 0x00, 0x21, 0, 127, 0x22, 0, 7, 0xAF)))
            t1.receive(I2cWriteEvent(0x3C, listOf(0x40, 0x01)))
            assertEquals(true, demoBus.oledPixels("oled1")!![0])

            // BME280 chip-id register 0xD0 -> 0x60
            t1.receive(I2cWriteEvent(0x76, listOf(0xD0)))
            t1.receive(I2cReadRequest(id = 20, addr = 0x76, n = 1))
            val idResp = t1.sentMessages().last() as ValueResponse
            assertEquals(20, idResp.id)
            assertEquals(0x60, (idResp.value as JsonArray)[0].jsonPrimitive.int)

            // Unknown I2C address -> error reply
            t1.receive(I2cReadRequest(id = 21, addr = 0x55, n = 1))
            assertTrue(t1.sentMessages().last() is ErrorResponse)
        } finally {
            BenchBridge.bus = null
        }

        // Mosaico bench: ST7735 SPI + NeoPixel GPIO48
        val mosaicoBus = HardwareBus(MosaicoProject.create())
        BenchBridge.bus = mosaicoBus
        val t2 = FakeTransport()
        try {
            val client = BenchCoreClient(t2, {}, {})
            client.start(DEFAULT_BENCHCORE_URL, "", emptyList())
            t2.open()
            t2.receive(NeoPixelEvent(gpio = 48, colors = listOf(listOf(255, 0, 0), listOf(0, 255, 16))))
            assertEquals(listOf(0xFF0000, 0x00FF10), mosaicoBus.neoPixelColors.value["strip"])

            // ST7735 single red pixel at (0, 0)
            t2.receive(PinModeEvent(10, "out"))
            t2.receive(PinModeEvent(9, "out"))
            t2.receive(DigitalWriteEvent(10, 0)) // CS low
            t2.receive(DigitalWriteEvent(9, 0))  // DC cmd
            t2.receive(SpiWriteEvent(listOf(0x2A)))
            t2.receive(DigitalWriteEvent(9, 1))  // DC data
            t2.receive(SpiWriteEvent(listOf(0, 0, 0, 0)))
            t2.receive(DigitalWriteEvent(9, 0))
            t2.receive(SpiWriteEvent(listOf(0x2B)))
            t2.receive(DigitalWriteEvent(9, 1))
            t2.receive(SpiWriteEvent(listOf(0, 0, 0, 0)))
            t2.receive(DigitalWriteEvent(9, 0))
            t2.receive(SpiWriteEvent(listOf(0x2C)))
            t2.receive(DigitalWriteEvent(9, 1))
            t2.receive(SpiWriteEvent(listOf(0xF8, 0x00)))
            t2.receive(DigitalWriteEvent(10, 1)) // CS high
            assertEquals(0xFFFF0000.toInt(), mosaicoBus.tftPixels("screen")!![0])
        } finally {
            BenchBridge.bus = null
        }
    }

    @Test fun `compile_error lands in console with exact stage heading and ERROR state`() {
        val bus = HardwareBus(DemoProject.create())
        BenchBridge.bus = bus
        try {
            // stage = libraries
            val libConsole = mutableListOf<String>()
            val libStates = mutableListOf<RunState>()
            val t1 = FakeTransport()
            val c1 = BenchCoreClient(t1, { libConsole.add(it) }, { libStates.add(it) })
            c1.start(DEFAULT_BENCHCORE_URL, "#include <WiFi.h>", emptyList())
            t1.open()
            val libErr = "Unsupported library: #include <WiFi.h> is not available in BenchCore."
            t1.receive(CompileErrorMessage(stage = "libraries", message = libErr))
            assertEquals(RunState.ERROR, libStates.last())
            assertTrue(libConsole.contains("BenchCore could not build this sketch:"))
            assertTrue(libConsole.contains(libErr))
            assertTrue(t1.closed)

            // stage = compile
            val cmpConsole = mutableListOf<String>()
            val cmpStates = mutableListOf<RunState>()
            val t2 = FakeTransport()
            val c2 = BenchCoreClient(t2, { cmpConsole.add(it) }, { cmpStates.add(it) })
            c2.start(DEFAULT_BENCHCORE_URL, "void setup() { broken }", emptyList())
            t2.open()
            val gccErr = "sketch.ino:1:16: error: 'broken' was not declared in this scope"
            t2.receive(CompileErrorMessage(stage = "compile", message = gccErr))
            assertEquals(RunState.ERROR, cmpStates.last())
            assertTrue(cmpConsole.contains("Compiler said:"))
            assertTrue(cmpConsole.contains(gccErr))
            assertTrue(t2.closed)
        } finally {
            BenchBridge.bus = null
        }
    }

    @Test fun `serial output routes through console sink and sendSerial sends serialIn`() {
        val bus = HardwareBus(DemoProject.create())
        val busConsole = mutableListOf<String>()
        bus.consoleSink.value = { busConsole.add(it) }
        BenchBridge.bus = bus
        val clientConsole = mutableListOf<String>()
        val states = mutableListOf<RunState>()
        val transport = FakeTransport()
        try {
            val client = BenchCoreClient(transport, { clientConsole.add(it) }, { states.add(it) })
            client.start(DEFAULT_BENCHCORE_URL, "void setup(){} void loop(){}", emptyList())
            transport.open()
            transport.receive(StartedMessage(600))
            transport.receive(SerialEvent("Temp: "))
            transport.receive(SerialEvent("26.5 C\r\nLine 2\n"))
            assertEquals(listOf("Temp: 26.5 C", "Line 2"), busConsole)

            assertTrue(client.sendSerial("ping\n"))
            assertEquals(SerialInMessage("ping\n"), transport.sentMessages().last())

            client.stop()
            assertEquals(StopMessage, transport.sentMessages().last())
            transport.receive(StoppedMessage(reason = "stop", code = -9))
            assertEquals(RunState.FINISHED, states.last())
        } finally {
            BenchBridge.bus = null
        }
    }

    @Test fun `process_error and connection failure end cleanly in ERROR state`() {
        val bus = HardwareBus(DemoProject.create())
        BenchBridge.bus = bus
        try {
            val c1Log = mutableListOf<String>()
            val c1States = mutableListOf<RunState>()
            val t1 = FakeTransport()
            val c1 = BenchCoreClient(t1, { c1Log.add(it) }, { c1States.add(it) })
            c1.start(DEFAULT_BENCHCORE_URL, "", emptyList())
            t1.open()
            t1.receive(StartedMessage(600))
            t1.receive(ProcessErrorMessage(message = "Segmentation fault", code = -11, stderr = "boom"))
            t1.receive(StoppedMessage(reason = "crashed", code = -11))
            assertEquals(RunState.ERROR, c1States.last())
            assertTrue(c1Log.any { it.contains("Segmentation fault") })
            assertTrue(c1Log.contains("boom"))

            val c2Log = mutableListOf<String>()
            val c2States = mutableListOf<RunState>()
            val t2 = FakeTransport()
            val c2 = BenchCoreClient(t2, { c2Log.add(it) }, { c2States.add(it) })
            c2.start(DEFAULT_BENCHCORE_URL, "", emptyList())
            t2.fail(IOException("Connection refused"))
            assertEquals(RunState.ERROR, c2States.last())
            assertTrue(c2Log.any { it.contains("Connection refused") })
        } finally {
            BenchBridge.bus = null
        }
    }

    // ------------------------------------------------------------------ 3. Runner, RunLock, Settings, Demos, Model

    @Test fun `BenchCoreRunner shares console, locks RunLock while running, and stops cleanly`() {
        val bus = HardwareBus(DemoProject.create())
        BenchBridge.bus = bus
        val sharedConsole = MutableStateFlow<List<String>>(emptyList())
        lateinit var lastTransport: FakeTransport
        val runner = BenchCoreRunner(
            transportFactory = { FakeTransport().also { lastTransport = it } },
            _console = sharedConsole
        )
        try {
            assertEquals(RunState.IDLE, runner.state.value)
            assertTrue(RunLock.canEdit(RunLock.combinedState(RunState.IDLE, runner.state.value, RunEngine.ARDUINO)))

            runner.start(DEFAULT_BENCHCORE_URL, ArduinoDemos.DEMO, ArduinoDemos.DEMO_LIBRARIES)
            assertEquals(RunState.RUNNING, runner.state.value)
            assertFalse(RunLock.canEdit(RunLock.combinedState(RunState.IDLE, runner.state.value, RunEngine.ARDUINO)))

            lastTransport.open()
            lastTransport.receive(StartedMessage(600))
            lastTransport.receive(SerialEvent("hello from benchcore\n"))
            assertTrue(sharedConsole.value.contains("hello from benchcore"))

            runner.stop()
            assertEquals(RunState.FINISHED, runner.state.value)
            assertTrue(RunLock.canEdit(RunLock.combinedState(RunState.IDLE, runner.state.value, RunEngine.ARDUINO)))
            assertTrue(lastTransport.closed)
            assertTrue(lastTransport.sentMessages().contains(StopMessage))
        } finally {
            BenchBridge.bus = null
        }
    }

    @Test fun `BenchCoreSettings persists address and falls back safely`() {
        val dir = Files.createTempDirectory("benchcore-settings-test").toFile()
        try {
            val settings = BenchCoreSettings(dir)
            assertEquals(DEFAULT_BENCHCORE_URL, settings.load())
            settings.save("ws://192.168.1.50:8650/session")
            assertEquals("ws://192.168.1.50:8650/session", settings.load())
            // Corrupt file falls back to default without throwing.
            dir.resolve("benchcore_settings.json").writeText("{corrupt")
            assertEquals(DEFAULT_BENCHCORE_URL, settings.load())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun `old format project json loads with default arduino fields and new format round-trips`() {
        val json = Json { ignoreUnknownKeys = true }
        val old = """{"id":"legacy","name":"Old Bench","boardId":"esp32-devkitc-v4","parts":[],"wires":[],"microPythonCode":"print(1)"}"""
        val loaded = json.decodeFromString(Project.serializer(), old)
        assertEquals("print(1)", loaded.microPythonCode)
        assertEquals("", loaded.arduinoCode)
        assertEquals(emptyList<String>(), loaded.arduinoLibraries)

        val updated = loaded.copy(
            arduinoCode = ArduinoDemos.DEMO,
            arduinoLibraries = ArduinoDemos.DEMO_LIBRARIES
        )
        val encoded = json.encodeToString(Project.serializer(), updated)
        val roundTripped = json.decodeFromString(Project.serializer(), encoded)
        assertEquals(ArduinoDemos.DEMO, roundTripped.arduinoCode)
        assertEquals(ArduinoDemos.DEMO_LIBRARIES, roundTripped.arduinoLibraries)
    }

    @Test fun `arduino demos match shipped bench pins and supported libraries`() {
        val supported = DEFAULT_BENCHCORE_LIBRARIES.map { it.name }.toSet()
        assertEquals(8, DEFAULT_BENCHCORE_LIBRARIES.size)
        for (lib in ArduinoDemos.DEMO_LIBRARIES + ArduinoDemos.MOSAICO_LIBRARIES) {
            assertTrue("Demo uses unsupported library: $lib", lib in supported)
        }
        // Demo pins: LED 32, DHT22 33, OLED SDA 21 / SCL 22
        assertTrue(ArduinoDemos.DEMO.contains("32"))
        assertTrue(ArduinoDemos.DEMO.contains("33"))
        assertTrue(ArduinoDemos.DEMO.contains("21"))
        assertTrue(ArduinoDemos.DEMO.contains("22"))
        assertTrue(ArduinoDemos.DEMO.contains("0x3C"))
        // Mosaico pins: LDR 1, PIR 4, NeoPixel 48, ST7735 SCK 12 / MOSI 11 / CS 10 / DC 9 / RST 14
        for (pin in listOf("1", "4", "48", "12", "11", "10", "9", "14")) {
            assertTrue("Mosaico Arduino demo missing pin $pin", ArduinoDemos.MOSAICO.contains(pin))
        }
        assertNotNull(BenchCodec.decodeHealth("""{"ok":true,"service":"benchcore","version":"0.1.0","compiler":"g++ 12.2.0"}""").getOrNull())
    }

    // ------------------------------------------------------------------ Phase 6 A1: servoPulse / presenceRead / micRead

    @Test fun `servoPulse, presenceRead and micRead parse and route through the bus`() {
        val ev = BenchCodec.decode("""{"type":"servoPulse","gpio":13,"pulseUs":1500}""").getOrThrow()
        assertEquals(ServoPulseEvent(13, 1500), ev)
        assertEquals(PresenceReadRequest(7, 17, 18), BenchCodec.decode("""{"type":"presenceRead","id":7,"tx":17,"rx":18}""").getOrThrow())
        assertEquals(MicReadRequest(8, 16), BenchCodec.decode("""{"type":"micRead","id":8,"gpio":16}""").getOrThrow())

        val shape = BenchCodec.decode(BenchCodec.encode(ValueResponse.ofPresence(9, true, 120.0))).getOrThrow() as ValueResponse
        val obj = shape.value as JsonObject
        assertEquals(setOf("present", "distanceCm"), obj.keys)
        assertEquals(1, obj["present"]!!.jsonPrimitive.int)
        assertEquals(120.0, obj["distanceCm"]!!.jsonPrimitive.double, 0.001)

        fun wire(id: String, a: PinRef, b: PinRef) = Wire(id, a, b, "#FDD835")
        val project = Project(
            id = "t", name = "t", boardId = "esp32s3-devkitc-1",
            parts = listOf(
                PlacedPart("ld1", "ld2410c", 0f, 0f), PlacedPart("mic1", "inmp441", 0f, 0f),
                PlacedPart("srv1", "servo-mg90s", 0f, 0f)
            ),
            wires = listOf(
                wire("a", PinRef("ld1", "TX"), PinRef(BOARD_INSTANCE, "GPIO18")),
                wire("b", PinRef("ld1", "RX"), PinRef(BOARD_INSTANCE, "GPIO17")),
                wire("c", PinRef("mic1", "SD"), PinRef(BOARD_INSTANCE, "GPIO16")),
                wire("d", PinRef("srv1", "SIG"), PinRef(BOARD_INSTANCE, "GPIO13"))
            )
        )
        val bus = HardwareBus(project)
        bus.updateEnvironment { it.copy(presence = true, distanceCm = 150.0, soundLevelPct = 64) }
        BenchBridge.bus = bus
        val transport = FakeTransport()
        try {
            val client = BenchCoreClient(transport, {}, {})
            client.start(DEFAULT_BENCHCORE_URL, ArduinoDemos.DEMO, ArduinoDemos.DEMO_LIBRARIES)
            transport.open()
            transport.receive(StartedMessage(600))

            transport.receive(ServoPulseEvent(gpio = 13, pulseUs = 2500))
            assertEquals(180.0, bus.servoAngleDeg("srv1")!!, 0.001)

            transport.receive(PresenceReadRequest(id = 20, tx = 17, rx = 18))
            val pr = transport.sentMessages().last() as ValueResponse
            assertEquals(20, pr.id)
            assertEquals(1, (pr.value as JsonObject)["present"]!!.jsonPrimitive.int)
            assertEquals(150.0, (pr.value as JsonObject)["distanceCm"]!!.jsonPrimitive.double, 0.001)
            transport.receive(PresenceReadRequest(id = 21, tx = 4, rx = 5))
            assertTrue(transport.sentMessages().last() is ErrorResponse)

            transport.receive(MicReadRequest(id = 22, gpio = 16))
            assertEquals(64, (transport.sentMessages().last() as ValueResponse).value.jsonPrimitive.int)
            transport.receive(MicReadRequest(id = 23, gpio = 4))
            val err = transport.sentMessages().last() as ErrorResponse
            assertEquals(23, err.id)
        } finally {
            BenchBridge.bus = null
        }
    }
}
