package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.agent.AgentLoop
import com.jondude.esp32projectmaker.agent.AgentTools
import com.jondude.esp32projectmaker.agent.ChatMessage
import com.jondude.esp32projectmaker.agent.ChatResult
import com.jondude.esp32projectmaker.agent.CodeLanguage
import com.jondude.esp32projectmaker.agent.DEFAULT_HERMES_MODEL
import com.jondude.esp32projectmaker.agent.DEFAULT_HUB_URL
import com.jondude.esp32projectmaker.agent.HermesChatGateway
import com.jondude.esp32projectmaker.agent.HermesClient
import com.jondude.esp32projectmaker.agent.HermesConfig
import com.jondude.esp32projectmaker.agent.HermesSettings
import com.jondude.esp32projectmaker.agent.HermesStatus
import com.jondude.esp32projectmaker.agent.NEEDS_BENCH_SCRIPT_MARKER
import com.jondude.esp32projectmaker.agent.TranscriptEntry
import com.jondude.esp32projectmaker.agent.TurnMode
import com.jondude.esp32projectmaker.agent.classifyTurn
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.runtime.RunState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class AgentLoopTest {

    private class ScriptedHermesGateway(replies: List<ChatResult>) : HermesChatGateway {
        private val queue = ArrayDeque(replies)
        val recordedRequests = mutableListOf<List<ChatMessage>>()

        override suspend fun chat(config: HermesConfig, messages: List<ChatMessage>): ChatResult {
            recordedRequests += messages.toList()
            return queue.removeFirstOrNull()
                ?: ChatResult(ok = false, error = "No more scripted replies")
        }
    }

    private val testConfig = HermesConfig(
        hubUrl = DEFAULT_HUB_URL,
        hubToken = "fake-hub-token",
        hermesUrl = "http://hermes.local/v1",
        hermesKey = "fake-hermes-key",
        hermesModel = DEFAULT_HERMES_MODEL
    )

    @Test
    fun `classifyTurn routes bench-action verbs to SCRIPT and pure questions to QUESTION`() {
        assertEquals(TurnMode.QUESTION, classifyTurn("why does the LED need a resistor?"))
        assertEquals(TurnMode.SCRIPT, classifyTurn("can you add an LED?"))
        assertEquals(TurnMode.QUESTION, classifyTurn("what is GPIO32?"))
        assertEquals(TurnMode.SCRIPT, classifyTurn("make it blink"))
        assertEquals(TurnMode.SCRIPT, classifyTurn("help me build a temperature monitor"))
        assertEquals(TurnMode.SCRIPT, classifyTurn("turn on the LED"))
        assertEquals(TurnMode.SCRIPT, classifyTurn("show me the DHT22"))
        assertEquals(TurnMode.QUESTION, classifyTurn("what is the I2C address of the OLED?"))
    }

    @Test
    fun `QUESTION reply with NEEDS BENCH SCRIPT marker strips marker and continues in SCRIPT mode`() = runBlocking {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        val hermes = ScriptedHermesGateway(
            listOf(
                // Call 0: QUESTION mode (shape 4) escalates with NEEDS BENCH SCRIPT
                ChatResult(
                    ok = true,
                    content = "I can put a buzzer on your bench for you.\nNEEDS BENCH SCRIPT"
                ),
                // Call 1: SCRIPT round 1 (shape 1)
                ChatResult(
                    ok = true,
                    content = "PLACE buzzer-active 450 280"
                ),
                // Call 2: SCRIPT round 2 (shape 2) confirms DONE
                ChatResult(
                    ok = true,
                    content = "DONE"
                ),
                // Call 3: Summary round (shape 3)
                ChatResult(
                    ok = true,
                    content = "Added an active buzzer (buzzer-active-1) to your bench."
                )
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        val entries = loop.sendUserMessage("Could we have a buzzer on the bench?", testConfig)

        assertEquals(1, fake.project.parts.size)
        assertEquals("buzzer-active-1", fake.project.parts.single().instanceId)

        val dids = entries.filterIsInstance<TranscriptEntry.AgentDid>()
        assertEquals(1, dids.size)
        assertTrue(dids.single().ok)

        val saids = entries.filterIsInstance<TranscriptEntry.AgentSaid>()
        assertEquals(2, saids.size)
        assertEquals("I can put a buzzer on your bench for you.", saids[0].text)
        assertEquals("Added an active buzzer (buzzer-active-1) to your bench.", saids[1].text)
        assertTrue(
            "Marker must never appear in transcript prose",
            saids.none { it.text.contains(NEEDS_BENCH_SCRIPT_MARKER, ignoreCase = true) }
        )
        assertTrue(saids.none { it.text.trim().equals("DONE", ignoreCase = true) })

        // Verify prompt shapes across the 4 fresh single-user calls.
        assertEquals(4, hermes.recordedRequests.size)
        for (req in hermes.recordedRequests) {
            assertEquals(1, req.size)
            assertEquals("user", req.single().role)
        }
        val qPrompt = hermes.recordedRequests[0].single().content
        assertTrue(qPrompt.contains("Jon asks: \"Could we have a buzzer on the bench?\""))
        assertTrue(qPrompt.contains(NEEDS_BENCH_SCRIPT_MARKER))
        assertFalse(qPrompt.contains("Jon says:"))

        val scriptR1Prompt = hermes.recordedRequests[1].single().content
        assertTrue(scriptR1Prompt.contains("Jon describes what he wants in his own words: \"Could we have a buzzer on the bench?\""))
        assertTrue(scriptR1Prompt.contains("Reply with the script lines only, no explanation."))

        val scriptR2Prompt = hermes.recordedRequests[2].single().content
        assertTrue(scriptR2Prompt.contains("reply with the single word: DONE"))

        val summaryPrompt = hermes.recordedRequests[3].single().content
        assertTrue(summaryPrompt.contains("Write the reply for Jon:"))
        assertTrue(summaryPrompt.contains("No script lines."))
    }

    @Test
    fun `PLACE and WIRE lines mutate bench, round 2 DONE runs summary round as final AgentSaid with no extra script call`() = runBlocking {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        val hermes = ScriptedHermesGateway(
            listOf(
                ChatResult(
                    ok = true,
                    content = """
                        PLACE led-red 500 300
                        PLACE resistor-220 420 300
                        WIRE board.GPIO32 -> resistor-220-1.A
                        WIRE resistor-220-1.B TO led-red-1.A
                        WIRE led-red-1.K -> board.GND
                    """.trimIndent()
                ),
                ChatResult(
                    ok = true,
                    content = "DONE"
                ),
                ChatResult(
                    ok = true,
                    content = "All wired up! Your red LED (led-red-1) is connected to GPIO32 through the 220 ohm resistor (resistor-220-1) and down to GND."
                )
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        val streamed = mutableListOf<TranscriptEntry>()
        val entries = loop.sendUserMessage("Add a red LED with a resistor on GPIO32", testConfig) { streamed += it }

        assertEquals(entries, streamed)

        // Bench state actually mutated.
        assertEquals(2, fake.project.parts.size)
        val led = fake.project.parts.first { it.partId == "led-red" }
        val res = fake.project.parts.first { it.partId == "resistor-220" }
        assertEquals("led-red-1", led.instanceId)
        assertEquals(500f, led.x)
        assertEquals(300f, led.y)
        assertEquals("resistor-220-1", res.instanceId)
        assertEquals(3, fake.project.wires.size)

        // Transcript has User, 5 ok AgentDid announcements, and ONE final AgentSaid from the summary round.
        assertTrue(entries.first() is TranscriptEntry.User)
        val dids = entries.filterIsInstance<TranscriptEntry.AgentDid>()
        assertEquals(5, dids.size)
        assertTrue(dids.all { it.ok })
        assertTrue(dids[0].announcement.contains("led-red-1"))
        assertTrue(dids[1].announcement.contains("resistor-220-1"))
        assertTrue(dids[2].announcement.contains("GPIO32"))

        val saids = entries.filterIsInstance<TranscriptEntry.AgentSaid>()
        assertEquals(1, saids.size)
        assertTrue(entries.last() is TranscriptEntry.AgentSaid)
        assertEquals(
            "All wired up! Your red LED (led-red-1) is connected to GPIO32 through the 220 ohm resistor (resistor-220-1) and down to GND.",
            saids.single().text
        )
        assertFalse(saids.any { it.text.contains("PLACE led-red") })
        assertFalse(saids.any { it.text.contains("WIRE board.GPIO32") })
        assertFalse(saids.any { it.text.trim().equals("DONE", ignoreCase = true) })

        // Exactly 3 calls: round 1 (shape 1), round 2 (shape 2 -> DONE), summary (shape 3). No extra script call after summary.
        assertEquals(3, hermes.recordedRequests.size)
        for (req in hermes.recordedRequests) {
            assertEquals("Each Hermes call must contain exactly one message", 1, req.size)
            assertEquals("Each Hermes message must have role=user", "user", req.single().role)
        }

        val round1Prompt = hermes.recordedRequests[0].single().content
        assertTrue(round1Prompt.startsWith("My simulator app understands a tiny bench scripting language."))
        assertTrue(round1Prompt.contains("The bench right now:"))
        assertTrue(round1Prompt.contains("esp32-devkitc-v4"))
        assertTrue(round1Prompt.contains("Jon describes what he wants in his own words: \"Add a red LED with a resistor on GPIO32\""))
        assertTrue(round1Prompt.contains("Reply with the script lines only, no explanation."))
        assertFalse(round1Prompt.contains("Jon says:"))

        val round2Prompt = hermes.recordedRequests[1].single().content
        assertTrue(round2Prompt.contains("Already done by earlier scripts in this turn:"))
        assertTrue(round2Prompt.contains("Placed LED red as led-red-1"))
        assertTrue(round2Prompt.contains("Placed Resistor 220 Ω as resistor-220-1"))
        assertTrue(round2Prompt.contains("led-red as led-red-1 at (500, 300)"))
        assertTrue(round2Prompt.contains("W1: board.GPIO32 -> resistor-220-1.A"))
        assertTrue(round2Prompt.contains("If everything Jon describes is already true on the bench, reply with the single word: DONE"))

        val summaryPrompt = hermes.recordedRequests[2].single().content
        assertTrue(summaryPrompt.contains("Write the reply for Jon: a short plain-language summary of what was done and what to try next. No script lines."))
    }

    @Test
    fun `SETCODE unfenced captures code up to RUN line and RUN executes`() = runBlocking {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        val rawBlinkCode = """
            from machine import Pin
            import time

            led = Pin(32, Pin.OUT)
            while True:
                led.value(1)
                time.sleep(0.5)
                led.value(0)
                time.sleep(0.5)
        """.trimIndent()
        val hermes = ScriptedHermesGateway(
            listOf(
                ChatResult(
                    ok = true,
                    content = "SETCODE micropython\n$rawBlinkCode\nRUN micropython"
                ),
                // Also exercises case-insensitive + trailing-period DONE handling.
                ChatResult(
                    ok = true,
                    content = "done."
                ),
                ChatResult(
                    ok = true,
                    content = "Your blink code is loaded and running on MicroPython."
                )
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        val entries = loop.sendUserMessage("Make it blink", testConfig)

        assertEquals(rawBlinkCode, fake.code(CodeLanguage.MICROPYTHON))
        assertEquals(RunState.RUNNING, fake.runState)

        val dids = entries.filterIsInstance<TranscriptEntry.AgentDid>()
        assertEquals(2, dids.size)
        assertTrue(dids.all { it.ok })
        assertTrue(dids[0].announcement.contains("MicroPython"))
        assertTrue(dids[1].announcement.contains("Started MicroPython", ignoreCase = true) || dids[1].announcement.contains("run", ignoreCase = true))

        val saids = entries.filterIsInstance<TranscriptEntry.AgentSaid>()
        assertEquals(1, saids.size)
        assertEquals("Your blink code is loaded and running on MicroPython.", saids.single().text)
        assertEquals(3, hermes.recordedRequests.size)
    }

    @Test
    fun `pure prose reply produces AgentSaid only in one round with no state change`() = runBlocking {
        val fake = FakeBenchController(DemoProject.create())
        val before = fake.project
        val tools = AgentTools(fake)
        val hermes = ScriptedHermesGateway(
            listOf(
                ChatResult(
                    ok = true,
                    content = """
                        Your bench has a DHT22, an OLED, a red LED, a 220 ohm resistor, and a breadboard.
                        Place a resistor in series with any LED so it stays safe.
                        Run the code whenever you want to test the circuit.
                    """.trimIndent()
                )
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        val entries = loop.sendUserMessage("What is on my bench?", testConfig)

        assertEquals(2, entries.size)
        assertTrue(entries[0] is TranscriptEntry.User)
        val said = entries[1] as TranscriptEntry.AgentSaid
        assertTrue(said.text.contains("DHT22"))
        assertTrue(said.text.contains("Place a resistor"))
        assertTrue(entries.none { it is TranscriptEntry.AgentDid })
        assertEquals(before, fake.project)
        assertEquals(1, hermes.recordedRequests.size)
        assertEquals(1, hermes.recordedRequests[0].size)
        assertEquals("user", hermes.recordedRequests[0][0].role)
        assertTrue(hermes.recordedRequests[0][0].content.contains("Jon asks: \"What is on my bench?\""))
        assertFalse(hermes.recordedRequests[0][0].content.contains("Jon says:"))
    }

    @Test
    fun `SCRIPT round 1 pure prose reply ends turn without forcing extra rounds`() = runBlocking {
        val fake = FakeBenchController(DemoProject.create())
        val before = fake.project
        val tools = AgentTools(fake)
        val hermes = ScriptedHermesGateway(
            listOf(
                ChatResult(
                    ok = true,
                    content = "Your LED already has a 220 ohm resistor on the bench, so nothing needs to change."
                )
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        val entries = loop.sendUserMessage("Show me if anything needs changing", testConfig)

        assertEquals(before, fake.project)
        assertEquals(1, hermes.recordedRequests.size)
        assertEquals(2, entries.size)
        assertTrue(entries[1] is TranscriptEntry.AgentSaid)
        assertEquals(
            "Your LED already has a 220 ohm resistor on the bench, so nothing needs to change.",
            (entries[1] as TranscriptEntry.AgentSaid).text
        )
    }

    @Test
    fun `detour reply retries once with minimal prompt and double detour emits Note without leaking tool_call`() = runBlocking {
        // Part A: Detour followed by a good retry -> commands execute, zero detour text in transcript.
        val fake1 = FakeBenchController()
        val tools1 = AgentTools(fake1)
        val hermes1 = ScriptedHermesGateway(
            listOf(
                ChatResult(
                    ok = true,
                    content = "I can help! To act, use <tool_call> with tool_search and tool_describe or browser_vault."
                ),
                ChatResult(
                    ok = true,
                    content = "PLACE led-red 480 280"
                ),
                ChatResult(
                    ok = true,
                    content = "DONE"
                ),
                ChatResult(
                    ok = true,
                    content = "Placed the red LED (led-red-1) on your bench."
                )
            )
        )
        val loop1 = AgentLoop(hermes1, tools1, fake1)
        val entries1 = loop1.sendUserMessage("Add a red LED", testConfig)

        assertEquals(1, fake1.project.parts.size)
        assertEquals("led-red-1", fake1.project.parts.single().instanceId)
        assertTrue(entries1.any { it is TranscriptEntry.AgentDid && it.ok })
        assertTrue(entries1.none { it is TranscriptEntry.AgentSaid && it.text.contains("tool_call", ignoreCase = true) })
        assertTrue(entries1.none { it is TranscriptEntry.Note })
        // Request 0 = normal round 1, Request 1 = minimal retry, Request 2 = round 2 DONE, Request 3 = summary.
        assertEquals(4, hermes1.recordedRequests.size)
        val retryPrompt = hermes1.recordedRequests[1].single().content
        assertTrue(retryPrompt.length < hermes1.recordedRequests[0].single().content.length)
        assertTrue(retryPrompt.contains("Jon describes what he wants in his own words: \"Add a red LED\""))
        assertFalse(retryPrompt.contains("Jon says:"))

        // Part B: Double detour -> Note appended, no AgentSaid containing tool_call, no bench mutation.
        val fake2 = FakeBenchController()
        val tools2 = AgentTools(fake2)
        val hermes2 = ScriptedHermesGateway(
            listOf(
                ChatResult(
                    ok = true,
                    content = "My available tools are tool_search, tool_describe, and cronjob_manage via tool_call."
                ),
                ChatResult(
                    ok = true,
                    content = "Sorry, I only have tool_call and browser_vault available."
                )
            )
        )
        val loop2 = AgentLoop(hermes2, tools2, fake2)
        val entries2 = loop2.sendUserMessage("Add a red LED", testConfig)

        assertTrue(fake2.project.parts.isEmpty())
        assertEquals(2, hermes2.recordedRequests.size)
        assertTrue(entries2.none { it is TranscriptEntry.AgentSaid && it.text.contains("tool_call", ignoreCase = true) })
        assertTrue(entries2.none { it is TranscriptEntry.AgentSaid })
        val note = entries2.filterIsInstance<TranscriptEntry.Note>().single()
        assertEquals(AgentLoop.DETOUR_NO_CHANGE_NOTE, note.text)
    }

    @Test
    fun `run-lock yields ok=false AgentDid when bench is running`() = runBlocking {
        val fake = FakeBenchController(DemoProject.create())
        fake.runState = RunState.RUNNING
        val frozenProject = fake.project
        val tools = AgentTools(fake)
        val hermes = ScriptedHermesGateway(
            listOf(
                ChatResult(
                    ok = true,
                    content = "PLACE led-green 520 320"
                ),
                ChatResult(
                    ok = true,
                    content = "DONE"
                ),
                ChatResult(
                    ok = true,
                    content = "The bench is locked while code is running — stop the code first and I'll place the green LED."
                )
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        val entries = loop.sendUserMessage("Add a green LED", testConfig)

        assertEquals(frozenProject, fake.project)
        val did = entries.filterIsInstance<TranscriptEntry.AgentDid>().single()
        assertFalse(did.ok)
        assertEquals(AgentTools.LOCKED_MESSAGE, did.announcement)
        val round2Prompt = hermes.recordedRequests[1].single().content
        assertTrue(round2Prompt.contains("Already done by earlier scripts in this turn:"))
        assertTrue(round2Prompt.contains(AgentTools.LOCKED_MESSAGE))
        val said = entries.filterIsInstance<TranscriptEntry.AgentSaid>().single()
        assertTrue(said.text.contains("stop the code first", ignoreCase = true))
    }

    @Test
    fun `SETCODE consumes following fenced block and omits fence from AgentSaid while preserving display fences`() = runBlocking {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        val blinkCode = """
            from machine import Pin
            import time

            led = Pin(32, Pin.OUT)
            while True:
                led.value(1)
                time.sleep(0.5)
                led.value(0)
                time.sleep(0.5)
        """.trimIndent()
        val hermes = ScriptedHermesGateway(
            listOf(
                ChatResult(
                    ok = true,
                    content = "I'll put a simple blink script in your MicroPython editor.\n" +
                        "SETCODE micropython\n" +
                        "```python\n" +
                        "$blinkCode\n" +
                        "```\n" +
                        "For reference, GPIO32 maps to:\n" +
                        "```text\n" +
                        "GPIO32 -> 220R -> LED -> GND\n" +
                        "```"
                ),
                ChatResult(
                    ok = true,
                    content = "DONE"
                ),
                ChatResult(
                    ok = true,
                    content = "MicroPython blink code is now loaded."
                )
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        val entries = loop.sendUserMessage("Write a blink script", testConfig)

        assertEquals(blinkCode, fake.code(CodeLanguage.MICROPYTHON))
        val did = entries.filterIsInstance<TranscriptEntry.AgentDid>().single()
        assertTrue(did.ok)
        assertTrue(did.announcement.contains("MicroPython"))

        val saids = entries.filterIsInstance<TranscriptEntry.AgentSaid>()
        val combinedSaid = saids.joinToString("\n") { it.text }
        assertFalse("SETCODE line must not appear in AgentSaid", combinedSaid.contains("SETCODE"))
        assertFalse("SETCODE code fence must be absent from AgentSaid", combinedSaid.contains("Pin(32, Pin.OUT)"))
        assertTrue("Non-SETCODE display fence should remain in AgentSaid", combinedSaid.contains("GPIO32 -> 220R -> LED -> GND"))
        assertTrue(combinedSaid.contains("MicroPython blink code is now loaded."))
    }

    @Test
    fun `PLACE tolerates existing instanceId as no-op and strips trailing index suffix for catalogue parts`() = runBlocking {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        val hermes = ScriptedHermesGateway(
            listOf(
                ChatResult(
                    ok = true,
                    content = """
                        PLACE led-red-1 500 300
                        PLACE led-red-1
                    """.trimIndent()
                ),
                ChatResult(
                    ok = true,
                    content = "DONE"
                ),
                ChatResult(
                    ok = true,
                    content = "Your red LED (led-red-1) is ready."
                )
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        val entries = loop.sendUserMessage("Place a red LED", testConfig)

        // First PLACE led-red-1 stripped "-1" -> placed led-red as led-red-1.
        // Second PLACE led-red-1 matched existing instanceId -> no-op success, still only 1 part.
        assertEquals(1, fake.project.parts.size)
        assertEquals("led-red", fake.project.parts.single().partId)
        assertEquals("led-red-1", fake.project.parts.single().instanceId)

        val dids = entries.filterIsInstance<TranscriptEntry.AgentDid>()
        assertEquals(2, dids.size)
        assertTrue(dids[0].ok)
        assertTrue(dids[0].announcement.contains("led-red-1"))
        assertTrue(dids[1].ok)
        assertEquals("led-red-1 is already on the bench", dids[1].announcement)
    }

    @Test
    fun `UNWIRE resolves snapshot W-number and rolling session summary carries into next turn`() = runBlocking {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        val hermes = ScriptedHermesGateway(
            listOf(
                // Turn 1, round 1: place & wire
                ChatResult(
                    ok = true,
                    content = """
                        PLACE led-red 500 300
                        WIRE board.GPIO32 -> led-red-1.A
                    """.trimIndent()
                ),
                // Turn 1, round 2: DONE
                ChatResult(ok = true, content = "DONE"),
                // Turn 1, summary
                ChatResult(ok = true, content = "Placed led-red-1 and wired GPIO32 to its anode."),
                // Turn 2, round 1: unwire W1
                ChatResult(ok = true, content = "UNWIRE W1"),
                // Turn 2, round 2: DONE
                ChatResult(ok = true, content = "DONE"),
                // Turn 2, summary
                ChatResult(ok = true, content = "Removed wire W1.")
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        loop.sendUserMessage("Add an LED on GPIO32", testConfig)
        assertEquals(1, fake.project.wires.size)

        val turn2Entries = loop.sendUserMessage("Remove that wire", testConfig)
        assertEquals(0, fake.project.wires.size)
        assertTrue(turn2Entries.any { it is TranscriptEntry.AgentDid && it.ok && it.announcement.contains("Removed wire") })

        // Turn 2 round 1 prompt (index 3 after Turn 1's 3 calls) must still be a single user message AND include "Earlier in this session:".
        val turn2Round1Req = hermes.recordedRequests[3]
        assertEquals(1, turn2Round1Req.size)
        assertEquals("user", turn2Round1Req.single().role)
        assertTrue(turn2Round1Req.single().content.contains("Earlier in this session:"))
        assertTrue(turn2Round1Req.single().content.contains("Add an LED on GPIO32"))
        assertTrue(turn2Round1Req.single().content.contains("W1: board.GPIO32 -> led-red-1.A"))
    }

    @Test
    fun `invalid script line yields ok=false AgentDid and detour after partial work emits partial-work Note`() = runBlocking {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        val hermes = ScriptedHermesGateway(
            listOf(
                // Round 1: one valid PLACE + one invalid MOVE line
                ChatResult(
                    ok = true,
                    content = """
                        PLACE led-red 400 250
                        MOVE led-red-1 TO bad coords
                    """.trimIndent()
                ),
                // Round 2: detour + detour retry -> partial work note, never leaks tool_call
                ChatResult(
                    ok = true,
                    content = "Use tool_call with tool_search to check this."
                ),
                ChatResult(
                    ok = true,
                    content = "Still talking about tool_describe and cronjob_manage."
                )
            )
        )
        val loop = AgentLoop(hermes, tools, fake)

        val entries = loop.sendUserMessage("Place and move an LED", testConfig)

        assertEquals(1, fake.project.parts.size)
        val dids = entries.filterIsInstance<TranscriptEntry.AgentDid>()
        assertEquals(2, dids.size)
        assertTrue(dids[0].ok)
        assertFalse(dids[1].ok)
        assertTrue(dids[1].announcement.startsWith("Could not use script line: 'MOVE led-red-1 TO bad coords'"))

        // Round 2 prompt received the invalid line failure in Already done.
        val round2Prompt = hermes.recordedRequests[1].single().content
        assertTrue(round2Prompt.contains("Could not use script line: 'MOVE led-red-1 TO bad coords'"))

        // Partial work detour Note emitted, no detour prose leaked.
        val note = entries.filterIsInstance<TranscriptEntry.Note>().single()
        assertEquals(AgentLoop.DETOUR_PARTIAL_WORK_NOTE, note.text)
        assertTrue(entries.none { it is TranscriptEntry.AgentSaid && it.text.contains("tool_", ignoreCase = true) })
    }

    @Test
    fun `HermesSettings persists safely and redacts secrets in toString`() {
        val dir = Files.createTempDirectory("hermes-settings-test").toFile()
        try {
            val settings = HermesSettings(dir)
            val initial = settings.load()
            assertEquals(DEFAULT_HUB_URL, initial.hubUrl)
            assertEquals("", initial.hubToken)
            assertEquals(DEFAULT_HERMES_MODEL, initial.hermesModel)

            val saved = HermesConfig(
                hubUrl = "http://100.65.202.81:8765",
                hubToken = "super-secret-hub-token",
                hermesUrl = "http://100.67.98.121:8642/v1",
                hermesKey = "super-secret-hermes-key",
                hermesModel = "hermes-agent"
            )
            settings.save(saved)
            val loaded = settings.load()
            assertEquals(saved, loaded)
            assertFalse(loaded.toString().contains("super-secret-hub-token"))
            assertFalse(loaded.toString().contains("super-secret-hermes-key"))

            // Changing hub token clears cached Hermes credentials so next refresh re-provisions.
            val updated = settings.saveHubToken("new-token")
            assertEquals("new-token", updated.hubToken)
            assertEquals("", updated.hermesKey)
            assertEquals("", updated.hermesUrl)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `HermesClient provision, reachability, 240s chat timeout, and chat never send tools parameter`() = runBlocking {
        val dir = Files.createTempDirectory("hermes-client-test").toFile()
        try {
            // Verify default chat client timeout is 240 s.
            assertEquals(240_000, HermesClient.defaultHermesHttpClient().readTimeoutMillis)

            val settings = HermesSettings(dir)

            // 1. Blank token -> NOT_CONFIGURED without hitting network.
            val unconfiguredClient = HermesClient()
            val blankRes = unconfiguredClient.provision(settings)
            assertEquals(HermesStatus.NOT_CONFIGURED, blankRes.status)

            // 2. HTTP 401 -> BAD_TOKEN ("the hub rejected the token").
            settings.saveHubToken("bad-token")
            val badTokenOkHttp = OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body("""{"detail":"invalid token"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()
            val badRes = HermesClient(badTokenOkHttp).provision(settings)
            assertEquals(HermesStatus.BAD_TOKEN, badRes.status)
            assertEquals("the hub rejected the token", badRes.detail)

            // 3. HTTP 200 provision -> saves config -> READY; checkReachable -> READY; chat -> no `tools` field.
            var capturedChatBody: String? = null
            var capturedAuthHeader: String? = null
            val okClient = OkHttpClient.Builder().addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                capturedAuthHeader = req.header("Authorization")
                val bodyJson = when {
                    path.endsWith("/atlas/hermes-config") ->
                        """{"url":"http://100.67.98.121:8642/v1","key":"prov-key-123","model":"hermes-agent"}"""
                    path.endsWith("/models") ->
                        """{"data":[{"id":"hermes-agent"}]}"""
                    path.endsWith("/chat/completions") -> {
                        val buf = Buffer()
                        req.body?.writeTo(buf)
                        capturedChatBody = buf.readUtf8()
                        """{"choices":[{"message":{"role":"assistant","content":"HERMES OK"}}]}"""
                    }
                    else -> """{}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()

            val client = HermesClient(okClient)
            settings.saveHubToken("good-token")
            val prov = client.provision(settings)
            assertEquals(HermesStatus.READY, prov.status)
            assertEquals("Bearer good-token", capturedAuthHeader)
            val stored = settings.load()
            assertEquals("http://100.67.98.121:8642/v1", stored.hermesUrl)
            assertEquals("prov-key-123", stored.hermesKey)
            assertEquals("hermes-agent", stored.hermesModel)

            val reach = client.checkReachable(settings)
            assertEquals(HermesStatus.READY, reach.status)
            assertEquals("Bearer prov-key-123", capturedAuthHeader)

            val chat = client.chat(settings, listOf(ChatMessage("user", "ping")))
            assertTrue(chat.ok)
            assertEquals("HERMES OK", chat.content)
            assertNotNull(capturedChatBody)
            val parsedReq = Json.parseToJsonElement(capturedChatBody!!).jsonObject
            assertFalse("Hermes chat payload MUST NOT include a 'tools' field", parsedReq.containsKey("tools"))
            assertEquals("hermes-agent", parsedReq["model"]?.toString()?.trim('"'))
            assertEquals("1500", parsedReq["max_tokens"]?.toString())
        } finally {
            dir.deleteRecursively()
        }
    }
}
