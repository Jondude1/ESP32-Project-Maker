package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.ArduinoDemos
import com.jondude.esp32projectmaker.data.BENCH_PACK_FORMAT
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.DemoScript
import com.jondude.esp32projectmaker.data.MosaicoProject
import com.jondude.esp32projectmaker.data.decodeBenchPack
import com.jondude.esp32projectmaker.data.encodeBenchPack
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchPackTest {

    @Test
    fun `encode and decode round-trips DemoProject with code and libraries`() {
        val original = DemoProject.create().copy(
            microPythonCode = DemoScript.MICROPYTHON,
            arduinoCode = ArduinoDemos.DEMO,
            arduinoLibraries = ArduinoDemos.DEMO_LIBRARIES
        )
        val packed = encodeBenchPack(original, note = "Starter room sensor bench")
        assertTrue(packed.contains(BENCH_PACK_FORMAT))

        val decoded = decodeBenchPack(packed)
        assertTrue("Expected decode success, got: ${decoded.exceptionOrNull()}", decoded.isSuccess)
        assertEquals(original, decoded.getOrThrow())
    }

    @Test
    fun `encode and decode round-trips MosaicoProject`() {
        val original = MosaicoProject.create()
        val packed = encodeBenchPack(original)
        val decoded = decodeBenchPack(packed)
        assertTrue("Expected decode success, got: ${decoded.exceptionOrNull()}", decoded.isSuccess)
        assertEquals(original, decoded.getOrThrow())
    }

    @Test
    fun `decodeBenchPack rejects unknown partId with plain-language error`() {
        val badProject = Project(
            id = "bad-part",
            name = "Bad Part Bench",
            boardId = "esp32-devkitc-v4",
            parts = listOf(PlacedPart("mystery-1", "quantum-sensor-9000", 100f, 100f))
        )
        val packed = encodeBenchPack(badProject)
        val decoded = decodeBenchPack(packed)
        assertTrue(decoded.isFailure)
        val msg = decoded.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected error naming bad partId, got: $msg", msg.contains("quantum-sensor-9000"))
    }

    @Test
    fun `decodeBenchPack rejects unknown boardId`() {
        val badProject = Project(
            id = "bad-board",
            name = "Bad Board Bench",
            boardId = "esp99-warp-drive"
        )
        val packed = encodeBenchPack(badProject)
        val decoded = decodeBenchPack(packed)
        assertTrue(decoded.isFailure)
        val msg = decoded.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected error naming bad boardId, got: $msg", msg.contains("esp99-warp-drive"))
    }

    @Test
    fun `decodeBenchPack rejects wire referencing nonexistent pin`() {
        val badProject = Project(
            id = "bad-wire",
            name = "Bad Wire Bench",
            boardId = "esp32-devkitc-v4",
            parts = listOf(PlacedPart("led1", "led-red", 200f, 200f)),
            wires = listOf(
                Wire("w1", PinRef(BOARD_INSTANCE, "GPIO32"), PinRef("led1", "NO_SUCH_PIN"), "#FDD835")
            )
        )
        val packed = encodeBenchPack(badProject)
        val decoded = decodeBenchPack(packed)
        assertTrue(decoded.isFailure)
        val msg = decoded.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected error naming bad pin, got: $msg", msg.contains("NO_SUCH_PIN"))
    }

    @Test
    fun `decodeBenchPack rejects wrong format, future version, and invalid JSON`() {
        val wrongFormat = """{"format":"something-else","version":1,"project":{"id":"a","name":"a","boardId":"esp32-devkitc-v4"}}"""
        assertFalse(decodeBenchPack(wrongFormat).isSuccess)

        val futureVersion = """{"format":"$BENCH_PACK_FORMAT","version":99,"project":{"id":"a","name":"a","boardId":"esp32-devkitc-v4"}}"""
        val futureRes = decodeBenchPack(futureVersion)
        assertTrue(futureRes.isFailure)
        assertTrue(futureRes.exceptionOrNull()?.message.orEmpty().contains("99"))

        assertTrue(decodeBenchPack("not json at all").isFailure)
        assertTrue(decodeBenchPack("   ").isFailure)
    }
}
