package com.jondude.esp32projectmaker.flash

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

const val DEFAULT_FLASHD_URL = "http://192.168.4.44:8652"
const val DEFAULT_COMPILE_URL = "http://100.67.98.121:8653"

@Serializable
data class FlashSettingsData(
    val baseUrl: String = DEFAULT_FLASHD_URL,
    val token: String = "",
    val compileUrl: String = DEFAULT_COMPILE_URL
) {
    override fun toString(): String =
        "FlashSettingsData(baseUrl=$baseUrl, token=${if (token.isEmpty()) "" else "<redacted>"}, compileUrl=$compileUrl)"
}

/** Plain-file settings store (`flash_settings.json` in `filesDir`), JVM-testable like BenchCoreSettings. */
class FlashSettings(dir: File) {
    private val file = File(dir, "flash_settings.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    fun load(): FlashSettingsData {
        if (!file.exists()) return FlashSettingsData()
        return try {
            val s = json.decodeFromString(FlashSettingsData.serializer(), file.readText())
            s.copy(
                baseUrl = s.baseUrl.trim().ifBlank { DEFAULT_FLASHD_URL },
                token = s.token.trim(),
                compileUrl = s.compileUrl.trim().ifBlank { DEFAULT_COMPILE_URL }
            )
        } catch (_: Exception) {
            FlashSettingsData()
        }
    }

    fun save(s: FlashSettingsData) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(
                json.encodeToString(
                    FlashSettingsData.serializer(),
                    s.copy(
                        baseUrl = s.baseUrl.trim().ifBlank { DEFAULT_FLASHD_URL },
                        token = s.token.trim(),
                        compileUrl = s.compileUrl.trim().ifBlank { DEFAULT_COMPILE_URL }
                    )
                )
            )
        } catch (_: Exception) {
            // Storage failures must never crash the app.
        }
    }
}
