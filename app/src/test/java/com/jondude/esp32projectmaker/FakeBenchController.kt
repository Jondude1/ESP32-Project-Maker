package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.agent.BenchController
import com.jondude.esp32projectmaker.agent.BenchHighlight
import com.jondude.esp32projectmaker.agent.BenchSnapshot
import com.jondude.esp32projectmaker.agent.CodeLanguage
import com.jondude.esp32projectmaker.agent.buildBenchSnapshot
import com.jondude.esp32projectmaker.agent.nextSequentialInstanceId
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.defaultWireColor
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.domain.Validator
import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import com.jondude.esp32projectmaker.runtime.RunEngine
import com.jondude.esp32projectmaker.runtime.RunLock
import com.jondude.esp32projectmaker.runtime.RunState

/**
 * Pure-JVM fake [BenchController] backed by a plain [Project], [Validator.validate],
 * a mutable console buffer, and a settable [RunState]. Reusable across agent, teach, and live-session tests.
 */
class FakeBenchController(
    initialProject: Project = Project(
        id = "test-project",
        name = "Test Bench",
        boardId = "esp32-devkitc-v4"
    )
) : BenchController {

    var project: Project = initialProject
    /** Optional full multi-board project for snapshot() (null = single-board). */
    var fullProject: Project? = null
    var activeBenchId: String = "main"
    val console: MutableList<String> = mutableListOf()
    var runState: RunState = RunState.IDLE
    var activeEngine: RunEngine = RunEngine.MICROPYTHON
    var highlight: BenchHighlight? = null
        private set

    private var wireCounter = 0

    override fun currentProject(): Project = project

    override fun snapshot(): BenchSnapshot = buildBenchSnapshot(
        project = project,
        findings = Validator.validate(project),
        console = console.toList(),
        runState = runState,
        activeEngine = activeEngine,
        full = fullProject ?: project,
        activeBenchId = activeBenchId
    )

    override fun placePart(partId: String, x: Float?, y: Float?): PlacedPart? {
        if (!canEdit()) return null
        val def = partById(partId) ?: return null
        val n = project.parts.size
        val placed = PlacedPart(
            instanceId = nextSequentialInstanceId(project, def.id),
            partId = def.id,
            x = x ?: (420f + (n % 4) * 30f),
            y = y ?: (420f + (n % 3) * 30f)
        )
        project = project.copy(parts = project.parts + placed)
        highlight = null
        return placed
    }

    override fun movePart(instanceId: String, x: Float, y: Float): Boolean {
        if (!canEdit()) return false
        if (project.parts.none { it.instanceId == instanceId }) return false
        project = project.copy(
            parts = project.parts.map { if (it.instanceId == instanceId) it.copy(x = x, y = y) else it }
        )
        highlight = null
        return true
    }

    override fun removePart(instanceId: String): Boolean {
        if (!canEdit()) return false
        if (project.parts.none { it.instanceId == instanceId }) return false
        project = project.copy(
            parts = project.parts.filterNot { it.instanceId == instanceId },
            wires = project.wires.filterNot { it.from.instanceId == instanceId || it.to.instanceId == instanceId }
        )
        highlight = null
        return true
    }

    override fun addWire(from: PinRef, to: PinRef): Wire? {
        if (!canEdit()) return null
        if (from == to) return null
        val exists = project.wires.any {
            (it.from == from && it.to == to) || (it.from == to && it.to == from)
        }
        if (exists) return null
        val board = boardById(project.boardId)
        val resolved = resolvePins(project, board)
        val infoFrom = resolved[from] ?: return null
        if (resolved[to] == null) return null
        val color = defaultWireColor(infoFrom.role.name to infoFrom.volts)
        val wire = Wire("w-${++wireCounter}", from, to, color)
        project = project.copy(wires = project.wires + wire)
        highlight = null
        return wire
    }

    override fun removeWire(wireId: String): Boolean {
        if (!canEdit()) return false
        if (project.wires.none { it.id == wireId }) return false
        project = project.copy(wires = project.wires.filterNot { it.id == wireId })
        highlight = null
        return true
    }

    override fun setCode(language: CodeLanguage, text: String) {
        if (!canEdit()) return
        project = when (language) {
            CodeLanguage.MICROPYTHON -> project.copy(microPythonCode = text)
            CodeLanguage.ARDUINO -> project.copy(arduinoCode = text)
        }
    }

    override fun code(language: CodeLanguage): String = when (language) {
        CodeLanguage.MICROPYTHON -> project.microPythonCode
        CodeLanguage.ARDUINO -> project.arduinoCode
    }

    override fun run(language: CodeLanguage): Boolean {
        if (!canEdit()) return false
        activeEngine = when (language) {
            CodeLanguage.MICROPYTHON -> RunEngine.MICROPYTHON
            CodeLanguage.ARDUINO -> RunEngine.ARDUINO
        }
        runState = RunState.RUNNING
        return true
    }

    override fun stop() {
        if (runState == RunState.RUNNING) {
            runState = RunState.IDLE
        }
    }

    override fun setHighlight(highlight: BenchHighlight?) {
        this.highlight = highlight?.takeUnless { it.isEmpty }
    }

    override fun canEdit(): Boolean = RunLock.canEdit(runState)

    override fun restoreProject(project: Project) {
        if (!canEdit()) return
        this.project = project
        highlight = null
    }
}
