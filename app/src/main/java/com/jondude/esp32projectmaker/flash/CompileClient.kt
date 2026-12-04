package com.jondude.esp32projectmaker.flash

import com.jondude.esp32projectmaker.data.FlashBinary
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.util.Base64

/** Result of a compile: [binaries] on success, else [stage] + [message] (shown verbatim in the UI). */
data class CompileOutcome(
    val ok: Boolean,
    val binaries: List<FlashBinary> = emptyList(),
    val stage: String = "",
    val message: String = ""
)

/** Client for the home-stack compile service (`POST {compileUrl}/compile`). Never throws. */
class CompileClient(
    private val transport: FlashTransport,
    private val settings: () -> FlashSettingsData
) {
    fun compile(boardId: String, chip: String, sketch: String, libraries: List<String>): CompileOutcome = try {
        val body = JsonObject(
            mapOf(
                "boardId" to JsonPrimitive(boardId),
                "chip" to JsonPrimitive(chip),
                "sketch" to JsonPrimitive(sketch),
                "libraries" to JsonArray(libraries.map { JsonPrimitive(it) })
            )
        ).toString()
        val r = transport.post(settings().compileUrl.trimEnd('/') + "/compile", emptyMap(), body)
        parse(r)
    } catch (e: Throwable) {
        CompileOutcome(false, stage = "client", message = "Compile failed: ${e.message ?: e.javaClass.simpleName}")
    }

    private fun parse(r: HttpReply): CompileOutcome {
        val o = try { flashJson.parseToJsonElement(r.body).jsonObject } catch (_: Throwable) {
            return CompileOutcome(
                false, stage = "client",
                message = if (r.code == 0) "Couldn't reach the compile service: ${r.body}"
                else "The compile service answered HTTP ${r.code} with something unreadable."
            )
        }
        fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if ((o["ok"] as? JsonPrimitive)?.booleanOrNull != true) {
            return CompileOutcome(false, stage = s("stage"), message = s("message").ifBlank { "The compile service reported a failure." })
        }
        val dec = Base64.getDecoder()
        val bins = (o["binaries"] as? JsonArray).orEmpty().map { e ->
            val b = e.jsonObject
            fun f(k: String) = (b[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            FlashBinary(f("name"), f("address"), dec.decode(f("base64")))
        }
        if (bins.isEmpty()) return CompileOutcome(false, stage = "client", message = "The compile service returned no binaries.")
        return CompileOutcome(true, binaries = bins)
    }
}
