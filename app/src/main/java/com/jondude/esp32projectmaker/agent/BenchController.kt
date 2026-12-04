package com.jondude.esp32projectmaker.agent

import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.domain.Finding
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import com.jondude.esp32projectmaker.model.effectiveBenches
import com.jondude.esp32projectmaker.model.toBench
import com.jondude.esp32projectmaker.runtime.RunEngine
import com.jondude.esp32projectmaker.runtime.RunState
import kotlinx.serialization.Serializable

/** Which code editor / runtime language an agent tool targets. */
enum class CodeLanguage { MICROPYTHON, ARDUINO }

/**
 * Visual highlight requested by the agent or guide.
 * Rendered on the bench (glowing outline / bigger brighter pins / thicker brighter wire)
 * and auto-cleared when the project structure changes.
 */
@Serializable
data class BenchHighlight(
    val partInstanceId: String? = null,
    val pins: Set<PinRef> = emptySet(),
    val wireId: String? = null
) {
    val isEmpty: Boolean get() = partInstanceId == null && pins.isEmpty() && wireId == null
}

@Serializable
data class SnapshotPart(
    val instanceId: String,
    val partId: String,
    val displayName: String,
    val x: Float,
    val y: Float
)

@Serializable
data class SnapshotWire(
    val id: String,
    val from: PinRef,
    val to: PinRef,
    val color: String = ""
)

@Serializable
data class SnapshotFinding(
    val severity: String,
    val rule: String = "",
    val message: String,
    val fix: String? = null
)

@Serializable
data class SnapshotBench(
    val benchId: String,
    val name: String,
    val boardId: String,
    val partCount: Int,
    val wireCount: Int,
    val parts: List<SnapshotPart> = emptyList(),
    val wires: List<SnapshotWire> = emptyList()
)

@Serializable
data class SnapshotRunState(
    val state: String,
    val engine: String
)

/**
 * Language-agnostic live view of the entire bench — what the agent sees via `read_bench`.
 */
@Serializable
data class BenchSnapshot(
    val id: String,
    val name: String,
    val boardId: String,
    val boardName: String,
    val parts: List<SnapshotPart>,
    val wires: List<SnapshotWire>,
    val microPythonCode: String,
    val arduinoCode: String,
    val arduinoLibraries: List<String>,
    val findings: List<SnapshotFinding>,
    val consoleTail: List<String>,
    val runState: SnapshotRunState,
    val benches: List<SnapshotBench> = emptyList(),
    val activeBenchId: String = "main"
)

/**
 * Abstraction over the bench state that [AgentTools] drives.
 * Implemented by [com.jondude.esp32projectmaker.ui.AppViewModel] in the app and by
 * fake controllers in host JVM tests.
 */
interface BenchController {
    fun currentProject(): Project
    fun snapshot(): BenchSnapshot
    fun placePart(partId: String, x: Float? = null, y: Float? = null): PlacedPart?
    fun movePart(instanceId: String, x: Float, y: Float): Boolean
    fun removePart(instanceId: String): Boolean
    fun addWire(from: PinRef, to: PinRef): Wire?
    fun removeWire(wireId: String): Boolean
    fun setCode(language: CodeLanguage, text: String)
    fun code(language: CodeLanguage): String
    fun run(language: CodeLanguage): Boolean
    fun stop()
    fun setHighlight(highlight: BenchHighlight?)
    fun canEdit(): Boolean
    fun restoreProject(project: Project)
}

/** Deep-copy a [Project] so undo snapshots are isolated from any caller list references. */
fun Project.deepCopy(): Project = copy(
    parts = parts.map { it.copy() },
    wires = wires.map { it.copy(from = it.from.copy(), to = it.to.copy()) },
    arduinoLibraries = arduinoLibraries.toList()
)

/** Generates a friendly sequential instance id `<partId>-<n>` using the smallest free n >= 1. */
fun nextSequentialInstanceId(project: Project, partId: String): String {
    val existing = project.parts.map { it.instanceId }.toSet()
    var n = 1
    while ("$partId-$n" in existing) n++
    return "$partId-$n"
}

/** Shared builder so [AppViewModel] and test fakes produce identical [BenchSnapshot] payloads. */
fun buildBenchSnapshot(
    project: Project,
    findings: List<Finding>,
    console: List<String>,
    runState: RunState,
    activeEngine: RunEngine,
    full: Project = project,
    activeBenchId: String = "main"
): BenchSnapshot {
    val board = boardById(project.boardId)
    fun snapParts(parts: List<PlacedPart>) = parts.map { pp ->
        SnapshotPart(pp.instanceId, pp.partId, partById(pp.partId)?.name ?: pp.partId, pp.x, pp.y)
    }
    fun snapWires(wires: List<Wire>) = wires.map { w -> SnapshotWire(id = w.id, from = w.from, to = w.to, color = w.color) }
    val benches = full.effectiveBenches().map { b ->
        // The active bench is rendered from the live flattened project so it is never stale.
        val src = if (b.benchId == activeBenchId) project.toBench(b.benchId, b.name) else b
        SnapshotBench(b.benchId, b.name, src.boardId, src.parts.size, src.wires.size, snapParts(src.parts), snapWires(src.wires))
    }
    return BenchSnapshot(
        id = project.id,
        name = project.name,
        boardId = project.boardId,
        boardName = board.name,
        parts = project.parts.map { pp ->
            SnapshotPart(
                instanceId = pp.instanceId,
                partId = pp.partId,
                displayName = partById(pp.partId)?.name ?: pp.partId,
                x = pp.x,
                y = pp.y
            )
        },
        wires = project.wires.map { w ->
            SnapshotWire(id = w.id, from = w.from, to = w.to, color = w.color)
        },
        microPythonCode = project.microPythonCode,
        arduinoCode = project.arduinoCode,
        arduinoLibraries = project.arduinoLibraries.toList(),
        findings = findings.map { f ->
            SnapshotFinding(
                severity = f.severity.name,
                rule = f.rule,
                message = f.message,
                fix = f.fix
            )
        },
        consoleTail = console.takeLast(30),
        runState = SnapshotRunState(state = runState.name, engine = activeEngine.name),
        benches = benches,
        activeBenchId = activeBenchId
    )
}
