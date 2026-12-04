package com.jondude.esp32projectmaker.flash

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Raw HTTP result. [code] is 0 when the request never completed ([body] then holds the failure message). */
data class HttpReply(val code: Int, val body: String)

/** Minimal HTTP abstraction so JVM tests can inject a fake. */
interface FlashTransport {
    fun get(url: String, headers: Map<String, String>): HttpReply
    fun post(url: String, headers: Map<String, String>, jsonBody: String): HttpReply
}

class OkHttpFlashTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(900, TimeUnit.SECONDS) // a real compile on Athena can take several minutes
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) : FlashTransport {
    override fun get(url: String, headers: Map<String, String>): HttpReply = run(url, headers, null)
    override fun post(url: String, headers: Map<String, String>, jsonBody: String): HttpReply = run(url, headers, jsonBody)

    private fun run(url: String, headers: Map<String, String>, body: String?): HttpReply = try {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        if (body == null) b.get() else b.post(body.toRequestBody("application/json".toMediaType()))
        client.newCall(b.build()).execute().use { HttpReply(it.code, it.body?.string().orEmpty()) }
    } catch (e: Throwable) {
        HttpReply(0, e.message ?: e.javaClass.simpleName)
    }
}

data class FlashHealth(val version: String, val espflash: Boolean, val firmware: List<String>)
data class FlashDevice(val port: String, val chip: String, val mac: String, val flashSize: String)
data class FlashJob(val status: String, val log: String, val resultJson: String?, val error: String? = null)

/** Outcome of a call: either [value] or a plain-language [error]. */
data class FlashResult<T>(val value: T?, val error: String?) {
    val ok get() = error == null
}

internal val flashJson = Json { ignoreUnknownKeys = true }

/** Plain message for a non-2xx/failed reply; shared by the flash and compile clients. */
internal fun describeFailure(r: HttpReply, what: String): String {
    val detail = runCatching {
        flashJson.parseToJsonElement(r.body).jsonObject["error"]?.let { (it as? JsonPrimitive)?.contentOrNull }
    }.getOrNull()
    return when {
        r.code == 0 -> "Couldn't reach $what: ${r.body}"
        r.code == 401 -> "The Pi rejected the token — check the token in the flash settings."
        else -> "$what answered HTTP ${r.code}" + (detail?.let { ": $it" } ?: "")
    }
}

/** Talks to flashd on the bench Pi. Never throws; failures come back as [FlashResult.error]. */
class FlashClient(
    private val transport: FlashTransport,
    private val settings: () -> FlashSettingsData
) {
    private fun base() = settings().baseUrl.trimEnd('/')
    private fun auth() = mapOf("Authorization" to "Bearer ${settings().token}")

    fun health(): FlashHealth? = try {
        val r = transport.get(base() + "/health", emptyMap())
        if (r.code != 200) null else {
            val o = flashJson.parseToJsonElement(r.body).jsonObject
            if ((o["ok"] as? JsonPrimitive)?.booleanOrNull != true) null else FlashHealth(
                version = (o["version"] as? JsonPrimitive)?.contentOrNull ?: "?",
                espflash = (o["espflash"] as? JsonPrimitive)?.booleanOrNull ?: false,
                firmware = (o["firmware"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
            )
        }
    } catch (_: Throwable) { null }

    fun detect(): FlashResult<List<FlashDevice>> = try {
        val r = transport.get(base() + "/detect", auth())
        if (r.code != 200) FlashResult(null, describeFailure(r, "the Pi")) else {
            val arr = flashJson.parseToJsonElement(r.body).jsonObject["devices"] as? JsonArray ?: JsonArray(emptyList())
            FlashResult(arr.map { e ->
                val o = e.jsonObject
                fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
                FlashDevice(s("port"), s("chip"), s("mac"), s("flashSize"))
            }, null)
        }
    } catch (e: Throwable) { FlashResult(null, "Couldn't read the Pi's board list: ${e.message ?: e.javaClass.simpleName}") }

    fun postJob(requestJson: String): FlashResult<String> = try {
        val r = transport.post(base() + "/jobs", auth(), requestJson)
        if (r.code != 202 && r.code != 200) FlashResult(null, describeFailure(r, "the Pi")) else {
            val id = (flashJson.parseToJsonElement(r.body).jsonObject["jobId"] as? JsonPrimitive)?.contentOrNull
            if (id.isNullOrBlank()) FlashResult(null, "The Pi accepted the job but returned no job id.") else FlashResult(id, null)
        }
    } catch (e: Throwable) { FlashResult(null, "Couldn't start the flash job: ${e.message ?: e.javaClass.simpleName}") }

    fun getJob(id: String): FlashResult<FlashJob> = try {
        val r = transport.get(base() + "/jobs/$id", auth())
        if (r.code != 200) FlashResult(null, describeFailure(r, "the Pi")) else {
            val o = flashJson.parseToJsonElement(r.body).jsonObject
            val result = o["result"] as? JsonObject
            FlashResult(
                FlashJob(
                    status = (o["status"] as? JsonPrimitive)?.contentOrNull ?: "unknown",
                    log = (o["log"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    resultJson = result?.toString(),
                    error = (result?.get("error") as? JsonPrimitive)?.contentOrNull
                ), null
            )
        }
    } catch (e: Throwable) { FlashResult(null, "Couldn't read the flash job: ${e.message ?: e.javaClass.simpleName}") }
}
