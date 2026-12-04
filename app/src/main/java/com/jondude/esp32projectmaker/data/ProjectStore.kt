package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.Project
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Plain-file project storage (one JSON file). Deliberately boring. */
class ProjectStore(dir: File) {

    @Serializable
    private data class StoreFile(
        val projects: List<Project> = emptyList(),
        val lastProjectId: String? = null
    )

    private val file = File(dir, "projects.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun load(): Pair<List<Project>, String?> {
        if (!file.exists()) return emptyList<Project>() to null
        return try {
            val store = json.decodeFromString(StoreFile.serializer(), file.readText())
            store.projects.map { migrateShippedLayout(it) } to store.lastProjectId
        } catch (e: Exception) {
            emptyList<Project>() to null
        }
    }

    fun save(projects: List<Project>, lastProjectId: String?) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(StoreFile.serializer(), StoreFile(projects, lastProjectId)))
        } catch (e: Exception) {
            // Storage failures must never crash the bench; autosave retries on the next edit.
        }
    }
}

/** Projects created on a fresh install (no saved file): Mosaico first, then the old demo bench, then Fletcher. The first one opens. */
fun firstBootProjects(): List<Project> = listOf(MosaicoProject.create(), DemoProject.create(), FletcherProject.create())

/** Generation of the shipped bench layouts: 3 = real-millimetre scale (v0.2.1). */
const val SHIPPED_LAYOUT_VERSION = 3

/**
 * Saves from before the mm-scale rework keep their old (dp-unit) positions, which would now overlap the bigger parts.
 * Shipped benches (demo / mosaico) with an older layoutVersion take the new shipped positions; wires, code and any
 * parts the user added themselves are left alone. Other projects are returned unchanged.
 */
fun migrateShippedLayout(p: Project): Project {
    if (p.layoutVersion >= SHIPPED_LAYOUT_VERSION) return p
    val fresh = when (p.id) {
        MosaicoProject.ID -> MosaicoProject.create()
        "demo" -> DemoProject.create()
        else -> return p
    }
    val pos = fresh.parts.associateBy { it.instanceId }
    return p.copy(
        boardX = fresh.boardX, boardY = fresh.boardY,
        parts = p.parts.map { pp -> pos[pp.instanceId]?.let { pp.copy(x = it.x, y = it.y) } ?: pp },
        layoutVersion = SHIPPED_LAYOUT_VERSION
    )
}
