package com.jondude.esp32projectmaker.agent

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

const val DEFAULT_HUB_URL = "http://100.65.202.81:8765"
const val DEFAULT_HERMES_MODEL = "hermes-agent"

/**
 * Persisted Hermes provisioning & endpoint configuration.
 * Secrets (`hubToken`, `hermesKey`) live ONLY in `filesDir/hermes_settings.json` —
 * never in source, never logged (`toString()` redacts them).
 */
@Serializable
data class HermesConfig(
    val hubUrl: String = DEFAULT_HUB_URL,
    val hubToken: String = "",
    val hermesUrl: String = "",
    val hermesKey: String = "",
    val hermesModel: String = DEFAULT_HERMES_MODEL
) {
    val hasHubToken: Boolean get() = hubToken.isNotBlank()
    val isProvisioned: Boolean get() = hermesUrl.isNotBlank() && hermesKey.isNotBlank()

    override fun toString(): String =
        "HermesConfig(hubUrl=$hubUrl, hubToken=${if (hubToken.isBlank()) "<empty>" else "<redacted>"}, " +
            "hermesUrl=$hermesUrl, hermesKey=${if (hermesKey.isBlank()) "<empty>" else "<redacted>"}, " +
            "hermesModel=$hermesModel)"
}

/**
 * Plain-file settings store (`hermes_settings.json` in `filesDir`, mirroring `BenchCoreSettings`).
 * Zero Android framework dependency so it is directly JVM-unit-testable.
 */
class HermesSettings(dir: File) {

    private val file = File(dir, "hermes_settings.json")
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): HermesConfig {
        if (!file.exists()) return HermesConfig()
        return try {
            val raw = json.decodeFromString(HermesConfig.serializer(), file.readText())
            raw.copy(
                hubUrl = raw.hubUrl.trim().ifBlank { DEFAULT_HUB_URL },
                hubToken = raw.hubToken.trim(),
                hermesUrl = raw.hermesUrl.trim(),
                hermesKey = raw.hermesKey.trim(),
                hermesModel = raw.hermesModel.trim().ifBlank { DEFAULT_HERMES_MODEL }
            )
        } catch (_: Exception) {
            HermesConfig()
        }
    }

    fun save(config: HermesConfig) {
        try {
            file.parentFile?.mkdirs()
            val cleaned = config.copy(
                hubUrl = config.hubUrl.trim().ifBlank { DEFAULT_HUB_URL },
                hubToken = config.hubToken.trim(),
                hermesUrl = config.hermesUrl.trim(),
                hermesKey = config.hermesKey.trim(),
                hermesModel = config.hermesModel.trim().ifBlank { DEFAULT_HERMES_MODEL }
            )
            file.writeText(json.encodeToString(HermesConfig.serializer(), cleaned))
        } catch (_: Exception) {
            // Storage failures must never crash the app.
        }
    }

    /**
     * Saves a newly entered hub token. If the token changed, clears any previously provisioned
     * Hermes credentials so the next refresh fetches fresh ones from the hub.
     */
    fun saveHubToken(token: String): HermesConfig {
        val current = load()
        val trimmed = token.trim()
        val updated = if (trimmed != current.hubToken) {
            current.copy(hubToken = trimmed, hermesUrl = "", hermesKey = "")
        } else {
            current
        }
        save(updated)
        return updated
    }
}
