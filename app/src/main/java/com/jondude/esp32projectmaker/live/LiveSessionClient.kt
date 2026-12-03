package com.jondude.esp32projectmaker.live

import com.jondude.esp32projectmaker.agent.AgentTools
import com.jondude.esp32projectmaker.agent.BenchController
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicInteger

const val LIVE_ACTOR_LABEL = "Helios (live session)"
const val LIVE_ACTOR_PREFIX = "Helios (live): "

enum class LiveSessionStatus {
    OFF,
    CONNECTING,
    ON,
    ERROR
}

data class LiveSessionState(
    val status: LiveSessionStatus = LiveSessionStatus.OFF,
    val detail: String? = null
)

/**
 * App-side Live Helios session client.
 *
 * Connects OUT to the LiveRelay WebSocket (`?role=app&token=...`), sends a `hello` frame on open,
 * dispatches incoming `request` frames through [AgentTools] (same tool surface, RunLock, and undo
 * stack as the in-app Guide), announces every tool action with prefix [LIVE_ACTOR_PREFIX], and
 * replies with a `result` frame carrying the same `id`.
 *
 * Reconnect policy: at most ONE retry attempt on unexpected failure/drop, then surfaces [LiveSessionStatus.ERROR].
 * Auth failures (HTTP 401/403 or close codes 401/1008/4401) and session-replacement close (4001)
 * surface [LiveSessionStatus.ERROR] immediately with no retry.
 */
class LiveSessionClient(
    private val tools: AgentTools,
    private val controller: BenchController,
    private val transportFactory: () -> LiveTransport = { OkHttpLiveTransport() },
    private val onState: (LiveSessionState) -> Unit = {},
    private val onAnnouncement: (announcement: String, ok: Boolean) -> Unit = { _, _ -> },
    private val runAction: ((() -> Unit) -> Unit) = { it() }
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private val sessionSeq = AtomicInteger(0)

    private var activeTransport: LiveTransport? = null
    private var activeConfig: LiveSessionConfig? = null
    private var activeGen: Int = 0
    private var hasRetried: Boolean = false
    private var currentState: LiveSessionState = LiveSessionState()

    val state: LiveSessionState
        get() = synchronized(lock) { currentState }

    fun start(address: String, token: String) {
        val cleanedAddress = address.trim().ifBlank { DEFAULT_LIVE_RELAY_URL }
        val cleanedToken = token.trim()
        if (cleanedToken.isEmpty()) {
            stopInternal(emitOff = false)
            emitState(LiveSessionState(LiveSessionStatus.ERROR, "Enter the relay token first"))
            return
        }
        val config = LiveSessionConfig(cleanedAddress, cleanedToken)
        val gen: Int
        synchronized(lock) {
            activeTransport?.close(1000, "restarting")
            activeTransport = null
            gen = sessionSeq.incrementAndGet()
            activeGen = gen
            activeConfig = config
            hasRetried = false
        }
        emitState(LiveSessionState(LiveSessionStatus.CONNECTING, "Connecting to ${describeRelayEndpoint(cleanedAddress)}…"))
        openTransport(gen, config)
    }

    fun stop() {
        stopInternal(emitOff = true)
    }

    /** Sends a fresh `hello` frame if a live session is currently ON (e.g. when the user switches projects). */
    fun notifyProjectChanged(projectName: String) {
        val transport = synchronized(lock) {
            if (currentState.status == LiveSessionStatus.ON) activeTransport else null
        } ?: return
        sendHello(transport, projectName)
    }

    private fun stopInternal(emitOff: Boolean) {
        val old: LiveTransport?
        synchronized(lock) {
            activeGen = sessionSeq.incrementAndGet()
            activeConfig = null
            hasRetried = false
            old = activeTransport
            activeTransport = null
        }
        old?.close(1000, "session ended")
        if (emitOff) {
            emitState(LiveSessionState(LiveSessionStatus.OFF, null))
        }
    }

    private fun openTransport(gen: Int, config: LiveSessionConfig) {
        val transport = transportFactory()
        synchronized(lock) {
            if (activeGen != gen) {
                transport.close(1000, "stale")
                return
            }
            activeTransport = transport
        }
        val url = buildLiveSessionUrl(config.address, config.token, role = "app")
        transport.connect(url, object : LiveTransportListener {
            override fun onOpen() {
                if (!isCurrent(gen)) return
                emitState(LiveSessionState(LiveSessionStatus.ON, "Connected to ${describeRelayEndpoint(config.address)}"))
                runAction {
                    if (!isCurrent(gen)) return@runAction
                    val projectName = runCatching { controller.currentProject().name }.getOrDefault("")
                    sendHello(transport, projectName)
                }
            }

            override fun onMessage(text: String) {
                if (!isCurrent(gen)) return
                handleIncoming(gen, transport, text)
            }

            override fun onClosed(code: Int, reason: String) {
                if (!isCurrent(gen)) return
                handleDisconnect(gen, httpCode = null, closeCode = code, reason = reason, error = null)
            }

            override fun onError(error: Throwable, httpCode: Int?) {
                if (!isCurrent(gen)) return
                handleDisconnect(gen, httpCode = httpCode, closeCode = null, reason = null, error = error)
            }
        })
    }

    private fun isCurrent(gen: Int): Boolean = synchronized(lock) { activeGen == gen }

    private fun sendHello(transport: LiveTransport, projectName: String) {
        val frame = buildJsonObject {
            put("type", "hello")
            put("project", projectName)
        }
        transport.send(json.encodeToString(JsonObject.serializer(), frame))
    }

    private fun handleIncoming(gen: Int, transport: LiveTransport, text: String) {
        val obj = try {
            json.parseToJsonElement(text).jsonObject
        } catch (_: Exception) {
            return
        }
        val type = (obj["type"] as? JsonPrimitive)?.contentOrNull ?: return
        if (type != "request") return

        val id = (obj["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val tool = (obj["tool"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val args = (obj["args"] as? JsonObject) ?: JsonObject(emptyMap())

        if (tool.isEmpty()) {
            sendErrorResult(transport, id, "Missing 'tool' in request frame.")
            return
        }

        runAction {
            if (!isCurrent(gen)) return@runAction
            if (tool == "ping") {
                val proj = controller.currentProject()
                val reply = buildJsonObject {
                    put("type", "result")
                    put("id", id)
                    put("ok", true)
                    put("announcement", "pong")
                    put("data", buildJsonObject {
                        put("pong", true)
                        put("project", proj.name)
                        put("boardId", proj.boardId)
                        put("actor", LIVE_ACTOR_LABEL)
                    })
                }
                transport.send(json.encodeToString(JsonObject.serializer(), reply))
                return@runAction
            }

            val outcome = try {
                tools.execute(tool, args)
            } catch (t: Throwable) {
                val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                onAnnouncement("$LIVE_ACTOR_PREFIX$tool failed: $msg", false)
                sendErrorResult(transport, id, msg)
                return@runAction
            }

            onAnnouncement("$LIVE_ACTOR_PREFIX${outcome.announcement}", outcome.ok)

            if (outcome.ok) {
                val reply = buildJsonObject {
                    put("type", "result")
                    put("id", id)
                    put("ok", true)
                    put("announcement", outcome.announcement)
                    put("data", outcome.data ?: JsonObject(emptyMap()))
                }
                transport.send(json.encodeToString(JsonObject.serializer(), reply))
            } else {
                sendErrorResult(transport, id, outcome.announcement)
            }
        }
    }

    private fun sendErrorResult(transport: LiveTransport, id: String, error: String) {
        val reply = buildJsonObject {
            put("type", "result")
            put("id", id)
            put("ok", false)
            put("error", error)
        }
        transport.send(json.encodeToString(JsonObject.serializer(), reply))
    }

    private fun handleDisconnect(
        gen: Int,
        httpCode: Int?,
        closeCode: Int?,
        reason: String?,
        error: Throwable?
    ) {
        val rawMsg = error?.message.orEmpty()
        val isAuthError = httpCode == 401 || httpCode == 403 ||
            closeCode == 401 || closeCode == 1008 || closeCode == 4401 ||
            rawMsg.contains("HTTP 401", ignoreCase = true) ||
            rawMsg.contains("HTTP 403", ignoreCase = true) ||
            rawMsg.contains("unauthorized", ignoreCase = true)

        if (isAuthError) {
            synchronized(lock) {
                if (activeGen != gen) return
                activeTransport = null
            }
            emitState(LiveSessionState(LiveSessionStatus.ERROR, "Relay rejected the token (HTTP 401 / unauthorized)"))
            return
        }

        if (closeCode == 4001) {
            synchronized(lock) {
                if (activeGen != gen) return
                activeTransport = null
            }
            emitState(LiveSessionState(LiveSessionStatus.ERROR, "Session replaced by another app connection"))
            return
        }

        // Single retry attempt on unexpected failure, then surface ERROR with no retry loop.
        val retryConfig: LiveSessionConfig? = synchronized(lock) {
            if (activeGen != gen) return
            activeTransport = null
            if (!hasRetried && activeConfig != null) {
                hasRetried = true
                activeConfig
            } else {
                null
            }
        }

        if (retryConfig != null) {
            emitState(
                LiveSessionState(
                    LiveSessionStatus.CONNECTING,
                    "Connection failed — retrying once (${describeRelayEndpoint(retryConfig.address)})…"
                )
            )
            openTransport(gen, retryConfig)
            return
        }

        val detail = formatFailureDetail(httpCode, closeCode, reason, error)
        emitState(LiveSessionState(LiveSessionStatus.ERROR, detail))
    }

    private fun formatFailureDetail(
        httpCode: Int?,
        closeCode: Int?,
        reason: String?,
        error: Throwable?
    ): String {
        val base = when {
            httpCode != null -> "Relay returned HTTP $httpCode"
            error != null -> sanitizeToken(error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName)
            closeCode != null -> {
                val r = reason?.takeIf { it.isNotBlank() }
                if (r != null) "Disconnected ($closeCode: $r)" else "Disconnected (code $closeCode)"
            }
            else -> "Connection lost"
        }
        return base
    }

    private fun sanitizeToken(text: String): String {
        val tok = synchronized(lock) { activeConfig?.token.orEmpty() }
        var cleaned = text.replace(Regex("token=[^&\\s]+", RegexOption.IGNORE_CASE), "token=<redacted>")
        if (tok.isNotBlank()) {
            cleaned = cleaned.replace(tok, "<redacted>")
        }
        return cleaned
    }

    private fun emitState(newState: LiveSessionState) {
        synchronized(lock) {
            currentState = newState
        }
        onState(newState)
    }
}
