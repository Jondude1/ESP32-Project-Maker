package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.agent.AgentTools
import com.jondude.esp32projectmaker.agent.CodeLanguage
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.domain.Severity
import com.jondude.esp32projectmaker.domain.Validator
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.runtime.RunEngine
import com.jondude.esp32projectmaker.runtime.RunState
import com.jondude.esp32projectmaker.teach.Lesson
import com.jondude.esp32projectmaker.teach.LessonStep
import com.jondude.esp32projectmaker.teach.PinSpec
import com.jondude.esp32projectmaker.teach.SenseTheRoom
import com.jondude.esp32projectmaker.teach.TeachEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeachTest {

    @Test
    fun `PLACE_PART verifies false until target part is placed and auto-advances engine`() {
        val step = LessonStep.PlacePart(
            id = "p1",
            title = "Place DHT22",
            instruction = "Add a DHT22 sensor.",
            partId = "dht22"
        )
        val lesson = Lesson("t", "Test", "Test", SenseTheRoom.BOARD_ID, listOf(step))
        val engine = TeachEngine(lesson)
        val fake = FakeBenchController()

        assertFalse(step.verify(fake.project))
        assertFalse(engine.onProjectChanged(fake.project))
        assertFalse(engine.finished)

        // Placing a different part does NOT satisfy the step.
        fake.placePart("led-red")
        assertFalse(step.verify(fake.project))
        assertFalse(engine.onProjectChanged(fake.project))

        // Placing dht22 satisfies and auto-advances.
        fake.placePart("dht22")
        assertTrue(step.verify(fake.project))
        assertTrue(engine.onProjectChanged(fake.project))
        assertTrue(engine.finished)
    }

    @Test
    fun `WIRE verifies false then true in either direction and for any matching board GND pin`() {
        val dataWireStep = LessonStep.Wire(
            id = "w-data",
            title = "Wire DHT22 DATA",
            instruction = "Wire DHT22 DATA to GPIO4.",
            fromSpec = PinSpec("dht22", "DATA"),
            toSpec = PinSpec(BOARD_INSTANCE, "GPIO4")
        )
        val gndWireStep = LessonStep.Wire(
            id = "w-gnd",
            title = "Wire DHT22 GND",
            instruction = "Wire DHT22 GND to board GND.",
            fromSpec = PinSpec("dht22", "GND"),
            toSpec = PinSpec(BOARD_INSTANCE, "GND")
        )

        // Forward direction
        val fake1 = FakeBenchController()
        val dht1 = fake1.placePart("dht22")!!
        assertFalse(dataWireStep.verify(fake1.project))
        fake1.addWire(PinRef(dht1.instanceId, "DATA"), PinRef(BOARD_INSTANCE, "GPIO4"))
        assertTrue(dataWireStep.verify(fake1.project))

        // Reversed direction
        val fake2 = FakeBenchController()
        val dht2 = fake2.placePart("dht22")!!
        assertFalse(dataWireStep.verify(fake2.project))
        fake2.addWire(PinRef(BOARD_INSTANCE, "GPIO4"), PinRef(dht2.instanceId, "DATA"))
        assertTrue(dataWireStep.verify(fake2.project))

        // Board GND on right side (GND@R1) also verifies for PinSpec(BOARD_INSTANCE, "GND")
        assertFalse(gndWireStep.verify(fake2.project))
        fake2.addWire(PinRef(dht2.instanceId, "GND"), PinRef(BOARD_INSTANCE, "GND@R1"))
        assertTrue(gndWireStep.verify(fake2.project))
    }

    @Test
    fun `SET_CODE verifies when editor contains the block`() {
        val block = "led = Pin(32, Pin.OUT)\nled.value(1)"
        val step = LessonStep.SetCode(
            id = "c1",
            title = "Add LED setup",
            instruction = "Set up GPIO32.",
            language = CodeLanguage.MICROPYTHON,
            code = block,
            explainBefore = "Creates an output pin for the LED.",
            explainAfter = "LED output pin is ready."
        )
        val fake = FakeBenchController()
        assertFalse(step.verify(fake.project))

        fake.setCode(CodeLanguage.MICROPYTHON, "from machine import Pin\n$block\n")
        assertTrue(step.verify(fake.project))
    }

    @Test
    fun `RUN verifies via RUNNING state for matching language and via ran latch after completion`() {
        val runStep = LessonStep.Run(
            id = "r1",
            title = "Run MicroPython",
            instruction = "Press Run.",
            language = CodeLanguage.MICROPYTHON
        )
        val lesson = Lesson("t-run", "Run test", "Test", SenseTheRoom.BOARD_ID, listOf(runStep))
        val fake = FakeBenchController()

        // Path 1: live RunState.RUNNING on matching engine (wrong engine must NOT satisfy).
        val engine1 = TeachEngine(lesson)
        assertFalse(engine1.onRunStateChanged(fake.project, RunState.RUNNING, RunEngine.ARDUINO))
        assertFalse(engine1.finished)
        assertTrue(engine1.onRunStateChanged(fake.project, RunState.RUNNING, RunEngine.MICROPYTHON))
        assertTrue(engine1.finished)

        // Path 2: ran latch satisfies even if run already transitioned to FINISHED / IDLE.
        val engine2 = TeachEngine(lesson)
        assertFalse(engine2.recordRun(CodeLanguage.ARDUINO, fake.project, RunState.FINISHED, RunEngine.ARDUINO))
        assertFalse(engine2.finished)
        assertTrue(engine2.recordRun(CodeLanguage.MICROPYTHON, fake.project, RunState.FINISHED, RunEngine.MICROPYTHON))
        assertTrue(engine2.finished)
    }

    @Test
    fun `SAY step only advances on explicit next tap`() {
        val say = LessonStep.Say("s1", "Welcome", "Read this first.")
        val place = LessonStep.PlacePart("p1", "Place LED", "Place led-red.", "led-red")
        val lesson = Lesson("t-say", "Say test", "Test", SenseTheRoom.BOARD_ID, listOf(say, place))
        val engine = TeachEngine(lesson)
        val fake = FakeBenchController()

        assertEquals("Step 1 of 2", engine.progressLabel)
        assertFalse(engine.onProjectChanged(fake.project))
        assertEquals(0, engine.stepIndex)

        assertTrue(engine.next(fake.project))
        assertEquals(1, engine.stepIndex)
        assertEquals("Step 2 of 2", engine.progressLabel)
    }

    @Test
    fun `Sense the room lesson verifies every step in order via AgentTools and validates error-free`() {
        val lesson = SenseTheRoom.lesson
        val board = boardById(lesson.requiredBoardId)
        assertEquals("esp32-devkitc-v4", board.id)

        // Verify every referenced part and pin exists in the real catalogue / board definition.
        for (step in lesson.steps) {
            if (step is LessonStep.PlacePart) {
                assertNotNull("Part ${step.partId} must exist in ALL_PARTS", partById(step.partId))
            }
        }

        val fake = FakeBenchController(
            Project(id = "teach-test", name = "Sense the room", boardId = lesson.requiredBoardId)
        )
        val tools = AgentTools(fake)
        val engine = TeachEngine(lesson)

        var stepsVisited = 0
        while (!engine.finished) {
            val step = engine.currentStep!!
            val beforeIdx = engine.stepIndex
            stepsVisited++

            when (step) {
                is LessonStep.Say -> {
                    assertTrue("SAY step '${step.id}' should advance on next()",
                        engine.next(fake.project, fake.runState, fake.activeEngine))
                }
                else -> {
                    assertFalse("Step '${step.id}' should not be verified before applying its actions",
                        engine.isCurrentStepVerified(fake.project, fake.runState, fake.activeEngine))
                    val calls = step.agentActions(fake.project)
                    assertTrue("Step '${step.id}' must produce at least one agent action", calls.isNotEmpty())
                    for (call in calls) {
                        val outcome = tools.execute(call.tool, call.args)
                        assertTrue("Step '${step.id}' tool '${call.tool}' failed: ${outcome.announcement}", outcome.ok)
                    }
                    if (step is LessonStep.Run) {
                        engine.onRunStateChanged(fake.project, fake.runState, fake.activeEngine)
                    } else {
                        engine.onProjectChanged(fake.project, fake.runState, fake.activeEngine)
                    }
                    assertTrue(
                        "Step '${step.id}' did not advance after applying agentActions",
                        engine.finished || engine.stepIndex > beforeIdx
                    )
                }
            }
        }

        assertEquals(lesson.steps.size, stepsVisited)
        assertTrue(engine.finished)

        // Validate completed project end-state with domain/Validator: ZERO ERRORs (and ZERO WARNINGs).
        val findings = Validator.validate(fake.project)
        val errors = findings.filter { it.severity == Severity.ERROR }
        val warnings = findings.filter { it.severity == Severity.WARNING }
        assertTrue("Expected zero ERROR findings, got: $errors", errors.isEmpty())
        assertTrue("Expected zero WARNING findings, got: $warnings", warnings.isEmpty())

        // Final assembled code is non-blank and matches the lesson's exact pins.
        val code = fake.project.microPythonCode
        assertTrue("Final MicroPython code must be non-blank", code.isNotBlank())
        assertEquals(SenseTheRoom.FULL_EXPECTED_CODE, code)
        assertTrue(code.contains("Pin(32, Pin.OUT)"))
        assertTrue(code.contains("dht.DHT22(Pin(4))"))
        assertTrue(code.contains("scl=Pin(22), sda=Pin(21)"))
        assertTrue(code.contains("temp >= 25.0"))
    }
}
