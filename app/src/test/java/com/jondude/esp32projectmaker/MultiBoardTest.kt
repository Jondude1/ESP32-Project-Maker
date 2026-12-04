package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.agent.BenchSnapshot
import com.jondude.esp32projectmaker.agent.AgentTools
import com.jondude.esp32projectmaker.agent.buildBenchSnapshot
import com.jondude.esp32projectmaker.agent.formatBenchSnapshot
import com.jondude.esp32projectmaker.data.BENCH_PACK_FORMAT
import com.jondude.esp32projectmaker.data.decodeBenchPack
import com.jondude.esp32projectmaker.data.encodeBenchPack
import com.jondude.esp32projectmaker.domain.Severity
import com.jondude.esp32projectmaker.domain.Validator
import com.jondude.esp32projectmaker.domain.validateProject
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.BoardBench
import com.jondude.esp32projectmaker.model.BoardLink
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.activeBenchProject
import com.jondude.esp32projectmaker.model.benchProject
import com.jondude.esp32projectmaker.model.effectiveBenches
import com.jondude.esp32projectmaker.model.withBench
import com.jondude.esp32projectmaker.runtime.RunEngine
import com.jondude.esp32projectmaker.runtime.RunState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiBoardTest {
    private val legacy = Project(
        id = "p", name = "P", boardId = "esp32-devkitc-v4",
        parts = listOf(PlacedPart("bme-1", "bme280", 400f, 100f)),
        microPythonCode = "print('hi')"
    )

    private fun twoBench(links: List<BoardLink> = emptyList()): Project = legacy.copy(
        benches = listOf(
            BoardBench("body", "Body", "esp32-devkitc-v4", parts = listOf(PlacedPart("bme-1", "bme280", 400f, 100f))),
            BoardBench("eye", "Eye", "esp32-devkitc-v4", parts = listOf(PlacedPart("bme-2", "bme280", 400f, 100f)))
        ),
        links = links
    )

    private fun uart(fromBench: String = "body", toBench: String = "eye", toPin: PinRef? = PinRef(BOARD_INSTANCE, "GPIO18")) =
        BoardLink("l1", "Body to eye", "UART", fromBench, PinRef(BOARD_INSTANCE, "GPIO17"), toBench, toPin)

    @Test
    fun `legacy project yields one synthesized main bench`() {
        val b = legacy.effectiveBenches().single()
        assertEquals("main", b.benchId)
        assertEquals(legacy.parts, b.parts)
        assertEquals("print('hi')", b.microPythonCode)
        assertEquals(legacy.boardId, b.boardId)
    }

    @Test
    fun `withBench main on legacy project keeps benches empty`() {
        val edited = legacy.effectiveBenches().single().copy(microPythonCode = "x=1")
        val out = legacy.withBench(edited)
        assertTrue(out.benches.isEmpty())
        assertEquals("x=1", out.microPythonCode)
    }

    @Test
    fun `adding a bench materialises the list and mirrors legacy fields`() {
        val added = BoardBench("board-2", "Second", "esp32-devkitc-v4", microPythonCode = "second")
        val out = legacy.withBench(added)
        assertEquals(listOf("main", "board-2"), out.benches.map { it.benchId })
        assertEquals("second", out.microPythonCode)
        assertEquals("second", out.activeBenchProject("board-2").microPythonCode)
        assertEquals("print('hi')", out.activeBenchProject("main").microPythonCode)
    }

    @Test
    fun `benchProject flattens bench fields and keeps id and name`() {
        val p = twoBench()
        val flat = p.benchProject(p.benches[1])
        assertEquals("p", flat.id)
        assertEquals("bme-2", flat.parts.single().instanceId)
    }

    @Test
    fun `validateProject prefixes findings per bench`() {
        val findings = Validator.validateProject(twoBench()).filter { it.rule == "unpowered" }
        assertEquals(2, findings.size)
        assertTrue(findings.any { it.benchId == "body" && it.message.startsWith("[Body] ") })
        assertTrue(findings.any { it.benchId == "eye" && it.message.startsWith("[Eye] ") })
    }

    @Test
    fun `single bench findings are not prefixed`() {
        val findings = Validator.validateProject(legacy).filter { it.rule == "unpowered" }
        assertTrue(findings.isNotEmpty())
        assertTrue(findings.none { it.message.startsWith("[") })
    }

    @Test
    fun `link to missing bench is an error`() {
        val f = Validator.validateProject(twoBench(listOf(uart(toBench = "ghost"))))
        assertTrue(f.any { it.rule == "link-broken" && it.severity == Severity.ERROR })
    }

    @Test
    fun `link with bad pin is an error`() {
        val f = Validator.validateProject(twoBench(listOf(uart(toPin = PinRef(BOARD_INSTANCE, "GPIO999")))))
        assertTrue(f.any { it.rule == "link-broken" })
    }

    @Test
    fun `valid uart link has no link findings`() {
        val f = Validator.validateProject(twoBench(listOf(uart())))
        assertTrue(f.none { it.rule.startsWith("link-") })
    }

    @Test
    fun `duplicate bench ids are an error`() {
        val p = twoBench().let { it.copy(benches = it.benches + it.benches[0]) }
        assertTrue(Validator.validateProject(p).any { it.rule == "link-duplicate" })
    }

    @Test
    fun `two-bench project round-trips through bench pack v2`() {
        val p = twoBench(listOf(uart()))
        val decoded = decodeBenchPack(encodeBenchPack(p))
        assertTrue(decoded.exceptionOrNull()?.message, decoded.isSuccess)
        assertEquals(p, decoded.getOrThrow())
    }

    @Test
    fun `v1 pack without benches still imports`() {
        val json = """{"format":"$BENCH_PACK_FORMAT","version":1,"project":{"id":"x","name":"Old","boardId":"esp32-devkitc-v4"}}"""
        val decoded = decodeBenchPack(json)
        assertTrue(decoded.exceptionOrNull()?.message, decoded.isSuccess)
        assertTrue(decoded.getOrThrow().benches.isEmpty())
    }

    @Test
    fun `v2 pack with link to missing bench is rejected`() {
        val msg = decodeBenchPack(encodeBenchPack(twoBench(listOf(uart(toBench = "ghost"))))).exceptionOrNull()?.message
        assertTrue(msg, msg != null && msg.contains("missing board 'ghost'"))
    }

    @Test
    fun `v2 pack with bad wire in a bench is rejected`() {
        val p = twoBench()
        val bad = p.copy(
            benches = listOf(
                p.benches[0].copy(
                    wires = listOf(
                        com.jondude.esp32projectmaker.model.Wire("w", PinRef("nope", "A"), PinRef(BOARD_INSTANCE, "GPIO17"), "#fff")
                    )
                ),
                p.benches[1]
            )
        )
        assertTrue(decodeBenchPack(encodeBenchPack(bad)).isFailure)
    }

    @Test
    fun `snapshot of two-bench project lists both benches and the active one`() {
        val full = twoBench()
        val snap: BenchSnapshot = buildBenchSnapshot(
            project = full.activeBenchProject("eye"), findings = emptyList(), console = emptyList(),
            runState = RunState.IDLE, activeEngine = RunEngine.MICROPYTHON, full = full, activeBenchId = "eye"
        )
        assertEquals(listOf("body", "eye"), snap.benches.map { it.benchId })
        assertEquals("eye", snap.activeBenchId)
        val text = formatBenchSnapshot(snap).text
        assertTrue(text, text.contains("2 boards") && text.contains("* eye") && text.contains("- body"))
    }

    @Test
    fun `count_parts mentions the active board when multi-board`() {
        val fake = FakeBenchController(twoBench().activeBenchProject("eye"))
        fake.fullProject = twoBench()
        fake.activeBenchId = "eye"
        val out = AgentTools(fake).execute("count_parts", kotlinx.serialization.json.JsonObject(emptyMap()))
        assertTrue(out.announcement, out.announcement.contains("active board (Eye); the project has 2 boards"))
        assertFalse(out.announcement.isEmpty())
    }
}
