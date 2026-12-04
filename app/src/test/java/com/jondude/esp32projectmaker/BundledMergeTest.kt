package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.ProjectStore
import com.jondude.esp32projectmaker.data.firstBootProjects
import com.jondude.esp32projectmaker.data.mergeBundledProjects
import com.jondude.esp32projectmaker.model.Project
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BundledMergeTest {
    private val all = firstBootProjects()
    private val allIds = all.map { it.id }
    private val userTwo = all.filter { it.id != "fletcher-arm" }
    private val fullMarker = allIds.toSet()

    private fun tempDir(): File = Files.createTempDirectory("bundled-merge").toFile().apply { deleteOnExit() }

    @Test fun `upgrade path appends fletcher for a pre-marker save`() {
        assertEquals(2, userTwo.size)
        val (merged, marker) = mergeBundledProjects(userTwo, null)
        assertEquals(userTwo.map { it.id } + "fletcher-arm", merged.map { it.id })
        assertEquals(fullMarker, marker)

        // Store level: legacy file with no seededBundledIds key.
        val dir = tempDir()
        val projectsJson = Json.encodeToString(ListSerializer(Project.serializer()), userTwo)
        File(dir, "projects.json").writeText(
            """{"projects":$projectsJson,"lastProjectId":"${userTwo.first().id}"}"""
        )
        val loaded = ProjectStore(dir).load()
        assertNull(loaded.seededBundledIds)
        assertEquals(userTwo.map { it.id }, loaded.projects.map { it.id })
        assertEquals(userTwo.first().id, loaded.lastProjectId)
        val (m2, _) = mergeBundledProjects(loaded.projects, loaded.seededBundledIds)
        assertEquals(userTwo.map { it.id } + "fletcher-arm", m2.map { it.id })
    }

    @Test fun `deleted bundled project is never re-added`() {
        val (merged, marker) = mergeBundledProjects(userTwo, fullMarker)
        assertEquals(userTwo.map { it.id }, merged.map { it.id })
        assertEquals(fullMarker, marker)
    }

    @Test fun `fresh install is unchanged`() {
        val (merged, marker) = mergeBundledProjects(emptyList(), null)
        assertEquals(allIds, merged.map { it.id })
        assertEquals(fullMarker, marker)

        val loaded = ProjectStore(tempDir()).load()
        assertEquals(emptyList<Project>(), loaded.projects)
        assertNull(loaded.lastProjectId)
        assertNull(loaded.seededBundledIds)
    }

    @Test fun `merge is idempotent and marker survives a save-load round trip`() {
        val (first, marker) = mergeBundledProjects(userTwo, null)
        val (second, marker2) = mergeBundledProjects(first, marker)
        assertEquals(first.map { it.id }, second.map { it.id })
        assertEquals(second.map { it.id }.distinct(), second.map { it.id })
        assertEquals(marker, marker2)

        val dir = tempDir()
        val store = ProjectStore(dir)
        store.save(first, first.first().id, marker)
        val loaded = store.load()
        assertEquals(marker, loaded.seededBundledIds)
        assertEquals(first.map { it.id }, loaded.projects.map { it.id })
    }
}
