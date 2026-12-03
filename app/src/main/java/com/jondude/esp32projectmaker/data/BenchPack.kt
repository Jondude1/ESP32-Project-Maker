package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.Project
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

const val BENCH_PACK_FORMAT = "esp32-project-maker/bench-pack"
const val BENCH_PACK_VERSION = 1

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

    val seenInstances = HashSet<String>()
    for (placed in project.parts) {
        if (placed.instanceId.isBlank() || placed.instanceId == BOARD_INSTANCE) {
            return fail("This bench pack has an invalid part instance name '${placed.instanceId}'.")
        }
        if (!seenInstances.add(placed.instanceId)) {
            return fail("This bench pack has two parts with the same instance name '${placed.instanceId}'.")
        }
        if (partById(placed.partId) == null) {
            return fail("This bench pack uses an unknown part '${placed.partId}' (instance '${placed.instanceId}').")
        }
    }

    val resolved = resolvePins(project, board)
    for (wire in project.wires) {
        if (wire.from !in resolved) {
            return fail("Wire '${wire.id}' in this bench pack points to a missing pin '${wire.from}'.")
        }
        if (wire.to !in resolved) {
            return fail("Wire '${wire.id}' in this bench pack points to a missing pin '${wire.to}'.")
        }
    }

    return Result.success(project)
}

private fun fail(message: String): Result<Project> =
    Result.failure(IllegalArgumentException(message))
