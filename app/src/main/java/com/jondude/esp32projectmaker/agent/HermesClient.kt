package com.jondude.esp32projectmaker.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

enum class HermesStatus {
    NOT_CONFIGURED,
    READY,
    UNREACHABLE,
    BAD_TOKEN,
    CHECKING
}

data class HermesProvisionResult(
    val status: HermesStatus,
    val detail: String? = null,
    val config: HermesConfig? = null
)

data class HermesReachabilityResult(
    val status: HermesStatus,
    val detail: String? = null
)

@Serializable
data class ChatMessage(
    val role: String,
    val content: String
)

data class ChatResult(
    val ok: Boolean,
    val content: String? = null,
    val error: String? = null
)

/** Injectable chat contract so [AgentLoop] can be tested with scripted fake replies on the JVM. */
interface HermesChatGateway {
    suspend fun chat(config: HermesConfig, messages: List<ChatMessage>): ChatResult
}

/**
 * OkHttp client for Atlas-hub Hermes provisioning and OpenAI-shaped Hermes chat completions.
 *
 * Standing rules:
 * - All network calls run on [Dispatchers.IO] and catch all throwables (never throws to UI).
 * - Never sends a `tools` parameter to Hermes (Hermes ignores foreign tool specs; actions use
 *   the bench-script protocol handled by [AgentLoop] and [BenchScript]).
 * - Never logs tokens or API keys.
 */
class HermesClient(
    private val httpClient: OkHttpClient = defaultHermesHttpClient()
) : HermesChatGateway {

    private val json = Json { ignoreUnknownKeys = true }

    private val probeClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Fetches `{url, key, model}` from `GET {hubUrl}/atlas/hermes-config` using the stored
     * `hubToken` (Atlas provisioning pattern) and persists the provisioned credentials into [settings].
     */
    suspend fun provision(settings: HermesSettings): HermesProvisionResult = withContext(Dispatchers.IO) {
        val current = settings.load()
        if (current.hubToken.isBlank()) {
            return@withContext HermesProvisionResult(
                status = HermesStatus.NOT_CONFIGURED,
                detail = "Enter your hub token to connect"
            )
        }
        val endpoint = current.hubUrl.trim().trimEnd('/') + "/atlas/hermes-config"
        return@withContext try {
            val req = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer ${current.hubToken.trim()}")
                .get()
                .build()
            probeClient.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    return@use HermesProvisionResult(
                        status = HermesStatus.BAD_TOKEN,
                        detail = "the hub rejected the token"
                    )
                }
                if (!resp.isSuccessful) {
                    return@use HermesProvisionResult(
                        status = HermesStatus.UNREACHABLE,
                        detail = "Hub returned HTTP ${resp.code}"
                    )
                }
                val body = resp.body?.string().orEmpty()
                val parsed = parseProvisionPayload(body)
                    ?: return@use HermesProvisionResult(
                        status = HermesStatus.UNREACHABLE,
                        detail = "Hub returned an incomplete Hermes configuration"
                    )
                val updated = current.copy(
                    hermesUrl = parsed.first,
                    hermesKey = parsed.second,
                    hermesModel = parsed.third
                )
                settings.save(updated)
                HermesProvisionResult(
                    status = HermesStatus.READY,
                    detail = updated.hermesModel,
                    config = updated
                )
            }
        } catch (e: Throwable) {
            HermesProvisionResult(
                status = HermesStatus.UNREACHABLE,
                detail = e.message ?: e.javaClass.simpleName
            )
        }
    }

    /** Checks `GET {hermesUrl}/models` with the provisioned Bearer key -> READY or UNREACHABLE. */
    suspend fun checkReachable(settings: HermesSettings): HermesReachabilityResult =
        checkReachable(settings.load())

    suspend fun checkReachable(config: HermesConfig): HermesReachabilityResult = withContext(Dispatchers.IO) {
        if (config.hermesUrl.isBlank() || config.hermesKey.isBlank()) {
            return@withContext HermesReachabilityResult(
                status = HermesStatus.NOT_CONFIGURED,
                detail = "Hermes is not provisioned yet"
            )
        }
        val endpoint = config.hermesUrl.trim().trimEnd('/') + "/models"
        return@withContext try {
            val req = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer ${config.hermesKey.trim()}")
                .get()
                .build()
            probeClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    HermesReachabilityResult(
                        status = HermesStatus.READY,
                        detail = config.hermesModel.ifBlank { DEFAULT_HERMES_MODEL }
                    )
                } else {
                    HermesReachabilityResult(
                        status = HermesStatus.UNREACHABLE,
                        detail = "HTTP ${resp.code}"
                    )
                }
            }
        } catch (e: Throwable) {
            HermesReachabilityResult(
                status = HermesStatus.UNREACHABLE,
                detail = e.message ?: e.javaClass.simpleName
            )
        }
    }

    /** Convenience overload reading the current [HermesConfig] from [settings]. */
    suspend fun chat(settings: HermesSettings, messages: List<ChatMessage>): ChatResult =
        chat(settings.load(), messages)

    /**
     * Sends `POST {hermesUrl}/chat/completions` with `{model, messages, max_tokens: 1500}`
     * and returns the assistant message content. Never sends a `tools` parameter.
     */
    override suspend fun chat(config: HermesConfig, messages: List<ChatMessage>): ChatResult =
        withContext(Dispatchers.IO) {
            if (config.hermesUrl.isBlank() || config.hermesKey.isBlank()) {
                return@withContext ChatResult(ok = false, error = "Hermes is not configured.")
            }
            val endpoint = config.hermesUrl.trim().trimEnd('/') + "/chat/completions"
            val payload = buildChatRequestJson(config.hermesModel.ifBlank { DEFAULT_HERMES_MODEL }, messages)
            return@withContext try {
                val req = Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer ${config.hermesKey.trim()}")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val apiErr = extractErrorMessage(body)
                        val detail = if (!apiErr.isNullOrBlank()) "HTTP ${resp.code}: $apiErr" else "HTTP ${resp.code}"
                        return@use ChatResult(ok = false, error = detail)
                    }
                    val content = parseChatContent(body)
                    if (content == null) {
                        ChatResult(ok = false, error = "Hermes returned an empty or unreadable response")
                    } else {
                        ChatResult(ok = true, content = content)
                    }
                }
            } catch (e: Throwable) {
                ChatResult(ok = false, error = e.message ?: e.javaClass.simpleName)
            }
        }

    internal fun buildChatRequestJson(model: String, messages: List<ChatMessage>): String {
        val obj = buildJsonObject {
            put("model", model)
            put("messages", buildJsonArray {
                for (m in messages) {
                    add(buildJsonObject {
                        put("role", m.role)
                        put("content", m.content)
                    })
                }
            })
            put("max_tokens", MAX_TOKENS)
        }
        return obj.toString()
    }

    internal fun parseProvisionPayload(body: String): Triple<String, String, String>? {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val url = (root["url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val key = (root["key"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (url.isBlank() || key.isBlank()) return null
            val model = (root["model"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.ifBlank { DEFAULT_HERMES_MODEL } ?: DEFAULT_HERMES_MODEL
            Triple(url, key, model)
        } catch (_: Throwable) {
            null
        }
    }

    internal fun parseChatContent(body: String): String? {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val choices = root["choices"] as? JsonArray ?: return null
            val first = choices.firstOrNull() as? JsonObject ?: return null
            val message = first["message"] as? JsonObject ?: return null
            val contentEl = message["content"] ?: return null
            when (contentEl) {
                is JsonPrimitive -> contentEl.contentOrNull
                is JsonArray -> contentEl.mapNotNull { part ->
                    (part as? JsonObject)?.get("text")?.let { (it as? JsonPrimitive)?.contentOrNull }
                }.joinToString("").takeIf { it.isNotEmpty() }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractErrorMessage(body: String): String? {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val errObj = root["error"]
            when (errObj) {
                is JsonObject -> (errObj["message"] as? JsonPrimitive)?.contentOrNull
                is JsonPrimitive -> errObj.contentOrNull
                else -> (root["detail"] as? JsonPrimitive)?.contentOrNull
            }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val MAX_TOKENS = 1500
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHermesHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(240, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
