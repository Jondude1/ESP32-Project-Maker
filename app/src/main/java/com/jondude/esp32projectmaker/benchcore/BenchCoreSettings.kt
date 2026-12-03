package com.jondude.esp32projectmaker.benchcore

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Plain-file settings store (`benchcore_settings.json` next to `projects.json` in `filesDir`).
 * Persists the BenchCore WebSocket address across launches with zero Android framework dependency
 * so it is directly JVM-unit-testable.
 */
class BenchCoreSettings(dir: File) {

    @Serializable
    private data class SettingsFile(
        val address: String = DEFAULT_BENCHCORE_URL
    )

    private val file = File(dir, "benchcore_settings.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    fun load(): String {
        if (!file.exists()) return DEFAULT_BENCHCORE_URL
        return try {
            val loaded = json.decodeFromString(SettingsFile.serializer(), file.readText())
            loaded.address.trim().ifBlank { DEFAULT_BENCHCORE_URL }
        } catch (_: Exception) {
            DEFAULT_BENCHCORE_URL
        }
    }

    fun save(address: String) {
        try {
            file.parentFile?.mkdirs()
            val cleaned = address.trim().ifBlank { DEFAULT_BENCHCORE_URL }
            file.writeText(json.encodeToString(SettingsFile.serializer(), SettingsFile(cleaned)))
        } catch (_: Exception) {
            // Storage failures must never crash the bench.
        }
    }
}
