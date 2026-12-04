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
        val lastProjectId: String? = null,
        val seededBundledIds: List<String>? = null
    )

    private val file = File(dir, "projects.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun load(): LoadedStore {
        if (!file.exists()) return LoadedStore(emptyList(), null, null)
        return try {
            val store = json.decodeFromString(StoreFile.serializer(), file.readText())
            LoadedStore(
                store.projects.map { migrateShippedLayout(it) },
                store.lastProjectId,
                store.seededBundledIds?.toSet()
            )
        } catch (e: Exception) {
            LoadedStore(emptyList(), null, null)
        }
    }

    fun save(projects: List<Project>, lastProjectId: String?, seededBundledIds: Set<String>) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(
                json.encodeToString(
                    StoreFile.serializer(),
                    StoreFile(projects, lastProjectId, seededBundledIds.toList())
                )
            )
        } catch (e: Exception) {
            // Storage failures must never crash the bench; autosave retries on the next edit.
        }
    }
}

/** Result of [ProjectStore.load]; [seededBundledIds] is null when the file predates the v0.6.1 marker. */
data class LoadedStore(
    val projects: List<Project>,
    val lastProjectId: String?,
    val seededBundledIds: Set<String>?
)

/**
 * Appends bundled projects shipped in an update that the user has never been offered. A null marker (pre-v0.6.1 file)
 * counts as empty; bundled projects already in the marker but absent from [saved] were deleted on purpose and stay gone.
 * The returned marker is always the current bundled id set.
 */
fun mergeBundledProjects(
    saved: List<Project>,
    seededBundledIds: Set<String>?,
    bundled: List<Project> = firstBootProjects()
): Pair<List<Project>, Set<String>> {
    val savedIds = saved.mapTo(HashSet()) { it.id }
    val alreadySeeded = seededBundledIds ?: emptySet()
    val additions = bundled.filter { it.id !in savedIds && it.id !in alreadySeeded }
    return (saved + additions) to bundled.mapTo(HashSet()) { it.id }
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
