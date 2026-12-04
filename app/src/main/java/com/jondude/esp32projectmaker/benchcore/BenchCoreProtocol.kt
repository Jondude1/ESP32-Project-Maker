package com.jondude.esp32projectmaker.benchcore

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val DEFAULT_BENCHCORE_URL = "ws://100.67.98.121:8650/session"

/**
 * Every WebSocket JSON message defined in `benchcore/PROTOCOL.md` (v0.1.0),
 * discriminated on the string `"type"` field.
 */
@Serializable
sealed interface BenchMessage

// ------------------------------------------------------------------ Client -> Server

@Serializable
@SerialName("run")
data class RunMessage(
    val sketch: String,
    val libraries: List<String> = emptyList()
) : BenchMessage

@Serializable
@SerialName("stop")
data object StopMessage : BenchMessage

@Serializable
@SerialName("value")
data class ValueResponse(
    val id: Int,
    val value: JsonElement
) : BenchMessage {
    companion object {
        fun ofInt(id: Int, value: Int): ValueResponse =
            ValueResponse(id = id, value = JsonPrimitive(value))

        fun ofBytes(id: Int, bytes: ByteArray): ValueResponse =
            ValueResponse(id = id, value = JsonArray(bytes.map { JsonPrimitive(it.toInt() and 0xFF) }))

        fun ofPresence(id: Int, present: Boolean, distanceCm: Double): ValueResponse =
            ValueResponse(
                id = id,
                value = buildJsonObject {
                    put("present", if (present) 1 else 0)
                    put("distanceCm", distanceCm)
                }
            )

        fun ofDht(id: Int, temp: Double, hum: Double): ValueResponse =
            ValueResponse(
                id = id,
                value = buildJsonObject {
                    put("temp", temp)
                    put("hum", hum)
                }
            )
    }
}

@Serializable
@SerialName("error")
data class ErrorResponse(
    val id: Int,
    val message: String
) : BenchMessage

@Serializable
@SerialName("serialIn")
data class SerialInMessage(
    val data: String
) : BenchMessage

// ------------------------------------------------------------------ Server -> Client (Control)

@Serializable
@SerialName("started")
data class StartedMessage(
    val maxRunSeconds: Int = 600
) : BenchMessage

@Serializable
@SerialName("compile_error")
data class CompileErrorMessage(
    val stage: String,
    val message: String
) : BenchMessage

@Serializable
@SerialName("protocol_error")
data class ProtocolErrorMessage(
    val message: String
) : BenchMessage

@Serializable
@SerialName("process_error")
data class ProcessErrorMessage(
    val message: String,
    val code: Int? = null,
    val stderr: String? = null
) : BenchMessage

@Serializable
@SerialName("stopped")
data class StoppedMessage(
    val reason: String,
    val code: Int? = null
) : BenchMessage

// ------------------------------------------------------------------ Server -> Client (Hardware events)

@Serializable
@SerialName("pinMode")
data class PinModeEvent(
    val gpio: Int,
    val mode: String
) : BenchMessage

@Serializable
@SerialName("digitalWrite")
data class DigitalWriteEvent(
    val gpio: Int,
    val value: Int
) : BenchMessage

@Serializable
@SerialName("analogWrite")
data class AnalogWriteEvent(
    val gpio: Int,
    val duty: Int
) : BenchMessage

@Serializable
@SerialName("serial")
data class SerialEvent(
    val data: String
) : BenchMessage

@Serializable
@SerialName("i2cWrite")
data class I2cWriteEvent(
    val addr: Int,
    val data: List<Int>
) : BenchMessage

@Serializable
@SerialName("spiWrite")
data class SpiWriteEvent(
    val data: List<Int>
) : BenchMessage

@Serializable
@SerialName("neoPixel")
data class NeoPixelEvent(
    val gpio: Int,
    val colors: List<List<Int>>
) : BenchMessage

@Serializable
@SerialName("servoPulse")
data class ServoPulseEvent(
    val gpio: Int,
    val pulseUs: Int
) : BenchMessage

// ------------------------------------------------------------------ Server -> Client (Synchronous requests)

@Serializable
@SerialName("digitalRead")
data class DigitalReadRequest(
    val id: Int,
    val gpio: Int
) : BenchMessage

@Serializable
@SerialName("analogRead")
data class AnalogReadRequest(
    val id: Int,
    val gpio: Int
) : BenchMessage

@Serializable
@SerialName("i2cRead")
data class I2cReadRequest(
    val id: Int,
    val addr: Int,
    val n: Int
) : BenchMessage

@Serializable
@SerialName("dhtRead")
data class DhtReadRequest(
    val id: Int,
    val gpio: Int
) : BenchMessage

@Serializable
@SerialName("presenceRead")
data class PresenceReadRequest(
    val id: Int,
    val tx: Int,
    val rx: Int
) : BenchMessage

@Serializable
@SerialName("micRead")
data class MicReadRequest(
    val id: Int,
    val gpio: Int
) : BenchMessage

// ------------------------------------------------------------------ HTTP endpoint models

@Serializable
data class HealthResponse(
    val ok: Boolean = false,
    val service: String = "",
    val version: String = "",
    val compiler: String = ""
)

@Serializable
data class LibraryEntry(
    val name: String,
    val version: String = "",
    val note: String = "",
    val type: String = "",
    val headers: List<String> = emptyList()
)

@Serializable
data class LibrariesResponse(
    val libraries: List<LibraryEntry> = emptyList()
)

/** Built-in fallback copy of the 8 entries served by BenchCore `GET /libraries`. */
val DEFAULT_BENCHCORE_LIBRARIES: List<LibraryEntry> = listOf(
    LibraryEntry(
        name = "Serial",
        version = "core",
        type = "core",
        headers = emptyList(),
        note = "Serial: begin, print/println (string/int/float/char), printf, write, available, read, peek, readString, readStringUntil, parseInt; input via serialIn."
    ),
    LibraryEntry(
        name = "Wire",
        version = "core",
        type = "core",
        headers = listOf("Wire.h"),
        note = "I2C master: beginTransmission/write/endTransmission, requestFrom/available/read. endTransmission always reports ACK (0)."
    ),
    LibraryEntry(
        name = "SPI",
        version = "core",
        type = "core",
        headers = listOf("SPI.h"),
        note = "SPI master, write-only: transfer/transfer16/writeBytes; reads return 0. DC/CS are plain GPIOs."
    ),
    LibraryEntry(
        name = "Adafruit GFX Library",
        version = "1.0.0-benchcore",
        type = "library",
        headers = listOf("Adafruit_GFX.h"),
        note = "Text (classic 5x7 font), lines, rects, circles, bitmaps; API subset of Adafruit_GFX 1.11."
    ),
    LibraryEntry(
        name = "Adafruit SSD1306",
        version = "1.0.0-benchcore",
        type = "library",
        headers = listOf("Adafruit_SSD1306.h"),
        note = "I2C 128x64 / 128x32 OLED; emits real SSD1306 I2C traffic through Wire."
    ),
    LibraryEntry(
        name = "Adafruit ST7735 and ST7789 Library",
        version = "1.0.0-benchcore",
        type = "library",
        headers = listOf("Adafruit_ST7735.h"),
        note = "ST7735 160x128 TFT (hardware SPI); emits CASET/RASET/RAMWR traffic with DC via digitalWrite. ST7789 not included."
    ),
    LibraryEntry(
        name = "DHT sensor library",
        version = "1.0.0-benchcore",
        type = "library",
        headers = listOf("DHT.h"),
        note = "DHT11/DHT22 temperature + humidity through the dhtRead device call."
    ),
    LibraryEntry(
        name = "Adafruit NeoPixel",
        version = "1.0.0-benchcore",
        type = "library",
        headers = listOf("Adafruit_NeoPixel.h"),
        note = "WS2812 strips up to 1024 LEDs; show() sends the colour array to the app."
    )
)

// ------------------------------------------------------------------ Codec & URL helpers

object BenchCodec {
    @OptIn(ExperimentalSerializationApi::class)
    val json: Json = Json {
        classDiscriminator = "type"
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun encode(message: BenchMessage): String =
        json.encodeToString(BenchMessage.serializer(), message)

    fun decode(text: String): Result<BenchMessage> = runCatching {
        val elem = json.parseToJsonElement(text)
        if (elem !is JsonObject) throw IllegalArgumentException("BenchCore frame is not a JSON object")
        val typeElem = elem["type"]
        if (typeElem !is JsonPrimitive || !typeElem.isString) {
            throw IllegalArgumentException("BenchCore frame missing string 'type' field")
        }
        json.decodeFromJsonElement(BenchMessage.serializer(), elem)
    }

    fun decodeHealth(text: String): Result<HealthResponse> = runCatching {
        json.decodeFromString(HealthResponse.serializer(), text)
    }

    fun decodeLibraries(text: String): Result<LibrariesResponse> = runCatching {
        json.decodeFromString(LibrariesResponse.serializer(), text)
    }
}

/** Normalizes a user-edited BenchCore address into a `ws://` (or `wss://`) `/session` URL. */
fun normalizeBenchCoreWsUrl(raw: String): String {
    val trimmed = raw.trim().ifBlank { DEFAULT_BENCHCORE_URL }
    val withScheme = when {
        trimmed.startsWith("ws://", ignoreCase = true) -> trimmed
        trimmed.startsWith("wss://", ignoreCase = true) -> trimmed
        trimmed.startsWith("http://", ignoreCase = true) -> "ws://" + trimmed.substring(7)
        trimmed.startsWith("https://", ignoreCase = true) -> "wss://" + trimmed.substring(8)
        else -> "ws://$trimmed"
    }
    val withoutTrailing = withScheme.trimEnd('/')
    val schemeEnd = withoutTrailing.indexOf("://") + 3
    val slashAfterHost = withoutTrailing.indexOf('/', schemeEnd)
    return if (slashAfterHost < 0) "$withoutTrailing/session" else withoutTrailing
}

/** Converts a BenchCore WS or HTTP address into the HTTP base URL (e.g. `http://100.67.98.121:8650`). */
fun benchCoreHttpBaseUrl(raw: String): String {
    val ws = normalizeBenchCoreWsUrl(raw)
    val http = when {
        ws.startsWith("wss://", ignoreCase = true) -> "https://" + ws.substring(6)
        ws.startsWith("ws://", ignoreCase = true) -> "http://" + ws.substring(5)
        else -> ws
    }
    val trimmed = http.trimEnd('/')
    return if (trimmed.endsWith("/session")) trimmed.removeSuffix("/session") else trimmed
}
