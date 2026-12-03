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
            store.projects to store.lastProjectId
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
