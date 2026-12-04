package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.BoardBench
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import com.jondude.esp32projectmaker.model.benchProject
import com.jondude.esp32projectmaker.model.effectiveBenches
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

const val BENCH_PACK_FORMAT = "esp32-project-maker/bench-pack"
const val BENCH_PACK_VERSION = 2

@Serializable
data class BenchPack(
    val format: String = BENCH_PACK_FORMAT,
    val version: Int = BENCH_PACK_VERSION,
    val project: Project,
    val exportedBy: String = "ESP32 Project Maker",
    val note: String? = null
)

private val benchPackJson = Json {
    prettyPrint = true
    encodeDefaults = true
    ignoreUnknownKeys = true
}

/** Encodes [project] as a portable, pretty-printed bench pack JSON document. */
fun encodeBenchPack(project: Project, note: String? = null): String {
    val pack = BenchPack(
        format = BENCH_PACK_FORMAT,
        version = BENCH_PACK_VERSION,
        project = project,
        note = note
    )
    return benchPackJson.encodeToString(BenchPack.serializer(), pack)
}

/**
 * Decodes and validates a bench pack JSON document.
 * Any error returns a [Result.failure] with a plain-language message suitable for display to the user.
 */
fun decodeBenchPack(json: String): Result<Project> {
    if (json.isBlank()) {
        return fail("That file is empty — it doesn't look like a bench pack.")
    }

    val root = try {
        benchPackJson.parseToJsonElement(json) as? JsonObject
            ?: return fail("This file isn't a valid bench pack (expected a JSON object).")
    } catch (e: Exception) {
        return fail("Couldn't read this file as a bench pack: invalid JSON.")
    }

    val format = (root["format"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    if (format != BENCH_PACK_FORMAT) {
        val found = format ?: "missing"
        return fail("This file isn't an ESP32 Project Maker bench pack (expected format '$BENCH_PACK_FORMAT', got '$found').")
    }

    val version = (root["version"] as? JsonPrimitive)?.intOrNull
        ?: return fail("This bench pack is missing a valid format version number.")
    if (version < 1) {
        return fail("This bench pack has an invalid format version ($version).")
    }
    if (version > BENCH_PACK_VERSION) {
        return fail("This bench pack uses format version $version, which is newer than this app supports (version $BENCH_PACK_VERSION). Update the app to open it.")
    }

    if (root["project"] !is JsonObject) {
        return fail("This bench pack is missing its project data.")
    }

    val pack = try {
        benchPackJson.decodeFromJsonElement(BenchPack.serializer(), root)
    } catch (e: Exception) {
        return fail("Couldn't read the project inside this bench pack: ${e.message ?: "malformed project fields"}.")
    }

    val project = pack.project

    // boardById falls back silently to DevKitC — check ALL_BOARDS directly so unknown boards fail cleanly.
    val board = ALL_BOARDS.firstOrNull { it.id == project.boardId }
        ?: return fail("This bench pack uses board '${project.boardId}', which isn't available in this version of the app.")

    validateBoardContents("This bench pack", project.boardId, project.parts, project.wires, project, null)?.let { return fail(it) }

    val seenBenchIds = HashSet<String>()
    for (b in project.benches) {
        if (b.benchId.isBlank() || !seenBenchIds.add(b.benchId)) {
            return fail("This bench pack has two boards with the same id '${b.benchId}'.")
        }
        validateBoardContents("Board '${b.name}' in this bench pack", b.boardId, b.parts, b.wires, project, b)?.let { return fail(it) }
    }

    if (project.links.isNotEmpty()) {
        val resolvedByBench = project.effectiveBenches().associate { b ->
            b.benchId to resolvePins(project.benchProject(b), boardById(b.boardId))
        }
        for (link in project.links) {
            for ((benchId, pin) in listOf(link.fromBenchId to link.fromPin, link.toBenchId to link.toPin)) {
                val pins = resolvedByBench[benchId]
                    ?: return fail("Link '${link.name}' in this bench pack points to a missing board '$benchId'.")
                if (pin != null && pin !in pins) {
                    return fail("Link '${link.name}' in this bench pack points to a missing pin '$pin' on board '$benchId'.")
                }
            }
        }
    }

    return Result.success(project)
}

/** Returns a plain-language problem with one board's parts/wires, or null when they are fine. */
private fun validateBoardContents(
    who: String,
    boardId: String,
    parts: List<PlacedPart>,
    wires: List<Wire>,
    project: Project,
    bench: BoardBench?
): String? {
    // boardById falls back silently to DevKitC — check ALL_BOARDS directly so unknown boards fail cleanly.
    val board = ALL_BOARDS.firstOrNull { it.id == boardId }
        ?: return "$who uses board '$boardId', which isn't available in this version of the app."
    val seenInstances = HashSet<String>()
    for (placed in parts) {
        if (placed.instanceId.isBlank() || placed.instanceId == BOARD_INSTANCE) {
            return "$who has an invalid part instance name '${placed.instanceId}'."
        }
        if (!seenInstances.add(placed.instanceId)) {
            return "$who has two parts with the same instance name '${placed.instanceId}'."
        }
        if (partById(placed.partId) == null) {
            return "$who uses an unknown part '${placed.partId}' (instance '${placed.instanceId}')."
        }
    }
    val flat = if (bench != null) project.benchProject(bench) else project
    val resolved = resolvePins(flat, board)
    for (wire in wires) {
        if (wire.from !in resolved) return "Wire '${wire.id}' in ${who.replaceFirstChar { it.lowercase() }} points to a missing pin '${wire.from}'."
        if (wire.to !in resolved) return "Wire '${wire.id}' in ${who.replaceFirstChar { it.lowercase() }} points to a missing pin '${wire.to}'."
    }
    return null
}

private fun fail(message: String): Result<Project> =
    Result.failure(IllegalArgumentException(message))
