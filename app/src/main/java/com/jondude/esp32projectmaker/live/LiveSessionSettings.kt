package com.jondude.esp32projectmaker.live

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

const val DEFAULT_LIVE_RELAY_URL = "ws://100.67.98.121:8651/session"

/**
 * Persisted Live Helios session relay configuration.
 * The relay token lives ONLY in `filesDir/live_session_settings.json` — never in source,
 * never logged (`toString()` redacts it).
 */
@Serializable
data class LiveSessionConfig(
    val address: String = DEFAULT_LIVE_RELAY_URL,
    val token: String = ""
) {
    val hasToken: Boolean get() = token.isNotBlank()

    override fun toString(): String =
        "LiveSessionConfig(address=$address, token=${if (token.isBlank()) "<empty>" else "<redacted>"})"
}

/**
 * Plain-file settings store (`live_session_settings.json` in `filesDir`, mirroring
 * `HermesSettings` and `BenchCoreSettings`). Pure JVM — directly unit-testable.
 */
class LiveSessionSettings(dir: File) {

    private val file = File(dir, "live_session_settings.json")
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): LiveSessionConfig {
        if (!file.exists()) return LiveSessionConfig()
        return try {
            val raw = json.decodeFromString(LiveSessionConfig.serializer(), file.readText())
            raw.copy(
                address = raw.address.trim().ifBlank { DEFAULT_LIVE_RELAY_URL },
                token = raw.token.trim()
            )
        } catch (_: Exception) {
            LiveSessionConfig()
        }
    }

    fun save(config: LiveSessionConfig): LiveSessionConfig {
        val cleaned = config.copy(
            address = config.address.trim().ifBlank { DEFAULT_LIVE_RELAY_URL },
            token = config.token.trim()
        )
        try {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(LiveSessionConfig.serializer(), cleaned))
        } catch (_: Exception) {
            // Storage failures must never crash the app.
        }
        return cleaned
    }
}

/**
 * Normalizes a user-entered relay address into a WebSocket base URL (no query string)
 * ending in `/session` if no path was provided.
 */
fun normalizeLiveRelayBaseUrl(rawAddress: String): String {
    val trimmed = rawAddress.trim().ifBlank { DEFAULT_LIVE_RELAY_URL }
    val withScheme = when {
        trimmed.startsWith("ws://", ignoreCase = true) || trimmed.startsWith("wss://", ignoreCase = true) -> trimmed
        trimmed.startsWith("http://", ignoreCase = true) -> "ws://" + trimmed.substring(7)
        trimmed.startsWith("https://", ignoreCase = true) -> "wss://" + trimmed.substring(8)
        else -> "ws://$trimmed"
    }
    val withoutQuery = withScheme.substringBefore('?').trimEnd('/')
    return try {
        val uri = URI(withoutQuery)
        val path = uri.path.orEmpty()
        if (path.isBlank() || path == "/") "$withoutQuery/session" else withoutQuery
    } catch (_: Exception) {
        if (withoutQuery.endsWith("/session")) withoutQuery else "$withoutQuery/session"
    }
}

/** Builds the authenticated relay WebSocket URL (`?role=app&token=...`). Never log the return value. */
fun buildLiveSessionUrl(address: String, token: String, role: String = "app"): String {
    val base = normalizeLiveRelayBaseUrl(address)
    val encRole = URLEncoder.encode(role.trim(), StandardCharsets.UTF_8.name())
    val encToken = URLEncoder.encode(token.trim(), StandardCharsets.UTF_8.name())
    return "$base?role=$encRole&token=$encToken"
}

/** Safe, token-free endpoint string suitable for UI status lines and logs. */
fun describeRelayEndpoint(address: String): String {
    val base = normalizeLiveRelayBaseUrl(address)
    return try {
        val uri = URI(base)
        val host = uri.host ?: return base
        if (uri.port > 0) "$host:${uri.port}" else host
    } catch (_: Exception) {
        base
    }
}
