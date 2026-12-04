package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.BoardBench
import com.jondude.esp32projectmaker.model.Project
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest
import java.util.Base64

const val FLASH_PACKAGE_FORMAT = "esp32-project-maker/flash-package"
const val FLASH_PACKAGE_VERSION = 1
const val LANG_MICROPYTHON = "micropython"
const val LANG_ARDUINO = "arduino"

/** The pyshims assets (the app/src/main/assets/pyshims folder) that ship with every MicroPython package. */
val SHIM_FILES: List<String> = listOf(
    "apds9960.py", "camera.py", "dht.py", "inmp441.py", "ld2410c.py", "machine.py", "neopixel.py",
    "pca9685.py", "servo.py", "ssd1306.py", "st7735.py", "utime.py", "vl53l5cx.py"
)

/** A compiled binary segment from the compile service. [address] looks like "0x10000". */
class FlashBinary(val path: String, val address: String, val bytes: ByteArray)

/** One manifest entry; field names mirror flashd's `manifestFile` Go struct. */
data class FlashFileEntry(
    val path: String,
    val sha256: String,
    val sizeBytes: Int,
    val address: String?,
    val runsOnHardware: Boolean
)

/** Mirrors flashd's `manifest` struct; [files] contents travel separately in the request. */
data class FlashManifest(
    val projectId: String,
    val projectName: String,
    val createdAtEpochMs: Long,
    val language: String,
    val chip: String,
    val benchId: String,
    val boardName: String,
    val files: List<FlashFileEntry>,
    val packageHash: String
) {
    fun toJson(): JsonObject = JsonObject(
        mapOf(
            "format" to JsonPrimitive(FLASH_PACKAGE_FORMAT),
            "version" to JsonPrimitive(FLASH_PACKAGE_VERSION),
            "projectId" to JsonPrimitive(projectId),
            "projectName" to JsonPrimitive(projectName),
            "createdAtEpochMs" to JsonPrimitive(createdAtEpochMs),
            "language" to JsonPrimitive(language),
            "chip" to JsonPrimitive(chip),
            "benchId" to JsonPrimitive(benchId),
            "boardName" to JsonPrimitive(boardName),
            "files" to JsonArray(files.map { f ->
                JsonObject(
                    mapOf(
                        "path" to JsonPrimitive(f.path),
                        "sha256" to JsonPrimitive(f.sha256),
                        "sizeBytes" to JsonPrimitive(f.sizeBytes),
                        "address" to (f.address?.let { JsonPrimitive(it) } ?: JsonNull),
                        "runsOnHardware" to JsonPrimitive(f.runsOnHardware)
                    )
                )
            }),
            "packageHash" to JsonPrimitive(packageHash)
        )
    )
}

/** A built package: manifest plus the raw bytes of every file, keyed by path. */
class FlashPackage(val manifest: FlashManifest, val contents: Map<String, ByteArray>) {
    /** The `POST /jobs` body flashd expects: {manifest, files:{path:base64}, expectedMac, flashFirmware, port}. */
    fun requestJson(expectedMac: String = "", flashFirmware: Boolean = false, port: String = ""): String {
        val enc = Base64.getEncoder()
        val req = JsonObject(
            mapOf(
                "manifest" to manifest.toJson(),
                "files" to JsonObject(contents.mapValues { JsonPrimitive(enc.encodeToString(it.value)) }),
                "expectedMac" to JsonPrimitive(expectedMac),
                "flashFirmware" to JsonPrimitive(flashFirmware),
                "port" to JsonPrimitive(port)
            )
        )
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), req)
    }
}

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

/**
 * packageHash = sha256 (hex) of the UTF-8 text made of one "path:sha256" line per file,
 * sorted by path and joined with "\n" (no trailing newline). Depends only on file names and contents.
 */
fun computePackageHash(files: List<FlashFileEntry>): String =
    sha256Hex(files.sortedBy { it.path }.joinToString("\n") { "${it.path}:${it.sha256}" }.toByteArray(Charsets.UTF_8))

/**
 * flashd's firmware mapping keys on "esp32-s3"/"esp32" substrings. Board defs carry display chips like
 * "ESP32-S3 (WROOM-1)"; this yields "esp32s3", "esp32c3", "esp32" etc.
 */
fun flashChipString(boardChip: String): String {
    val m = Regex("esp32[-_ ]?(s2|s3|c3|c6|h2)?", RegexOption.IGNORE_CASE).find(boardChip) ?: return "esp32"
    return "esp32" + m.groupValues[1].lowercase()
}

private fun entry(path: String, bytes: ByteArray, address: String?, runs: Boolean) =
    FlashFileEntry(path, sha256Hex(bytes), bytes.size, address, runs)

private fun assemble(
    project: Project, bench: BoardBench, language: String, now: Long,
    parts: List<Pair<FlashFileEntry, ByteArray>>
): FlashPackage {
    val board = ALL_BOARDS.firstOrNull { it.id == bench.boardId }
    val entries = parts.map { it.first }
    val manifest = FlashManifest(
        projectId = project.id, projectName = project.name, createdAtEpochMs = now,
        language = language, chip = flashChipString(board?.chip ?: ""),
        benchId = bench.benchId, boardName = board?.name ?: bench.boardId,
        files = entries, packageHash = computePackageHash(entries)
    )
    return FlashPackage(manifest, parts.associate { it.first.path to it.second })
}

/** main.py + every shim, all runsOnHardware. [shimContents] maps file name to text (tests inject, Android reads assets). */
fun buildMicroPythonPackage(
    project: Project, bench: BoardBench, shimContents: Map<String, String>, now: Long = System.currentTimeMillis()
): FlashPackage {
    val parts = ArrayList<Pair<FlashFileEntry, ByteArray>>()
    val main = bench.microPythonCode.toByteArray(Charsets.UTF_8)
    parts += Pair(entry("main.py", main, null, true), main)
    for (name in SHIM_FILES) {
        val text = shimContents[name] ?: continue
        val b = text.toByteArray(Charsets.UTF_8)
        parts += Pair(entry(name, b, null, true), b)
    }
    return assemble(project, bench, LANG_MICROPYTHON, now, parts)
}

/** sketch.ino (source record, not run on hardware) plus one entry per compiled binary segment. */
fun buildArduinoPackage(
    project: Project, bench: BoardBench, binaries: List<FlashBinary>, now: Long = System.currentTimeMillis()
): FlashPackage {
    val parts = ArrayList<Pair<FlashFileEntry, ByteArray>>()
    val sketch = bench.arduinoCode.toByteArray(Charsets.UTF_8)
    parts += Pair(entry("sketch.ino", sketch, null, false), sketch)
    for (b in binaries) parts += Pair(entry(b.path, b.bytes, b.address, true), b.bytes)
    return assemble(project, bench, LANG_ARDUINO, now, parts)
}
