package com.jondude.esp32projectmaker.teach

import com.jondude.esp32projectmaker.agent.CodeLanguage
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.runtime.RunEngine
import com.jondude.esp32projectmaker.runtime.RunState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A single tool invocation executed via [com.jondude.esp32projectmaker.agent.AgentTools]. */
data class ToolCall(
    val tool: String,
    val args: JsonObject = JsonObject(emptyMap())
)

/**
 * Symbolic pin reference for a lesson step:
 * [instanceSelector] is either [BOARD_INSTANCE] (`"board"`) or a catalogue `partId`
 * (which resolves against the first placed instance of that part in the live [Project]).
 */
data class PinSpec(
    val instanceSelector: String,
    val pinId: String
) {
    /**
     * Resolves all matching concrete [PinRef]s in [project].
     * For board rail labels like `"GND"` or `"3V3"`, matches EVERY rail pin on the board with
     * that id or label (so wiring to either GND pin on a DevKitC verifies cleanly).
     */
    fun resolveAll(project: Project): Set<PinRef> {
        if (instanceSelector == BOARD_INSTANCE) {
            val board = boardById(project.boardId)
            val exact = board.pins.filter { it.id.equals(pinId, ignoreCase = true) }
            if (exact.isNotEmpty()) return exact.map { PinRef(BOARD_INSTANCE, it.id) }.toSet()
            return board.pins
                .filter { it.label.equals(pinId, ignoreCase = true) }
                .map { PinRef(BOARD_INSTANCE, it.id) }
                .toSet()
        }
        val placed = project.parts.firstOrNull { it.partId == instanceSelector } ?: return emptySet()
        val def = partById(placed.partId) ?: return emptySet()
        val pinDef = def.pins.firstOrNull { it.id.equals(pinId, ignoreCase = true) }
            ?: def.pins.firstOrNull { it.label.equals(pinId, ignoreCase = true) }
            ?: return emptySet()
        return setOf(PinRef(placed.instanceId, pinDef.id))
    }

    /** Primary concrete [PinRef] used when the agent performs a wire step ("Do it for me"). */
    fun resolvePrimary(project: Project): PinRef? {
        if (instanceSelector == BOARD_INSTANCE) {
            val board = boardById(project.boardId)
            val match = board.pins.firstOrNull { it.id.equals(pinId, ignoreCase = true) }
                ?: board.pins.firstOrNull { it.label.equals(pinId, ignoreCase = true) }
                ?: return null
            return PinRef(BOARD_INSTANCE, match.id)
        }
        return resolveAll(project).firstOrNull()
    }
}

fun RunEngine.toCodeLanguage(): CodeLanguage = when (this) {
    RunEngine.MICROPYTHON -> CodeLanguage.MICROPYTHON
    RunEngine.ARDUINO -> CodeLanguage.ARDUINO
}

sealed interface LessonStep {
    val id: String
    val title: String
    val instruction: String

    /** Pure verification against the live [Project]. */
    fun verify(project: Project): Boolean

    /** Tool calls that perform this step via [com.jondude.esp32projectmaker.agent.AgentTools]. */
    fun agentActions(project: Project): List<ToolCall>

    /** Pure explanation step; advances only when the user taps "Next". */
    data class Say(
        override val id: String,
        override val title: String,
        val text: String
    ) : LessonStep {
        override val instruction: String get() = text
        override fun verify(project: Project): Boolean = false
        override fun agentActions(project: Project): List<ToolCall> = emptyList()
    }

    /**
     * Points at the first placed instance of [partId] on the bench (highlighted while the step is current) and
     * explains it in [text]. Advances on "Next", like [Say]. Optional [say] is a short spoken-style aside.
     */
    data class HighlightPart(
        override val id: String,
        override val title: String,
        val partId: String,
        val text: String,
        val say: String? = null
    ) : LessonStep {
        override val instruction: String get() = text
        override fun verify(project: Project): Boolean = false  // advances on Next, like Say
        override fun agentActions(project: Project): List<ToolCall> = emptyList()
        fun targetInstance(project: Project): String? =
            project.parts.firstOrNull { it.partId == partId }?.instanceId
    }

    /** Place a part of catalogue type [partId] on the bench. */
    data class PlacePart(
        override val id: String,
        override val title: String,
        override val instruction: String,
        val partId: String,
        val x: Float? = null,
        val y: Float? = null
    ) : LessonStep {
        override fun verify(project: Project): Boolean =
            project.parts.any { it.partId == partId }

        override fun agentActions(project: Project): List<ToolCall> = listOf(
            ToolCall(
                tool = "place_part",
                args = buildJsonObject {
                    put("part_type", partId)
                    if (x != null) put("x", x)
                    if (y != null) put("y", y)
                }
            )
        )
    }

    /** Connect [fromSpec] and [toSpec] with a wire (either direction verifies). */
    data class Wire(
        override val id: String,
        override val title: String,
        override val instruction: String,
        val fromSpec: PinSpec,
        val toSpec: PinSpec
    ) : LessonStep {
        override fun verify(project: Project): Boolean {
            val fromRefs = fromSpec.resolveAll(project)
            val toRefs = toSpec.resolveAll(project)
            if (fromRefs.isEmpty() || toRefs.isEmpty()) return false
            return project.wires.any { w ->
                (w.from in fromRefs && w.to in toRefs) || (w.from in toRefs && w.to in fromRefs)
            }
        }

        override fun agentActions(project: Project): List<ToolCall> {
            val fromRef = fromSpec.resolvePrimary(project) ?: return emptyList()
            val toRef = toSpec.resolvePrimary(project) ?: return emptyList()
            return listOf(
                ToolCall(
                    tool = "add_wire",
                    args = buildJsonObject {
                        put("from", fromRef.toString())
                        put("to", toRef.toString())
                    }
                )
            )
        }

        fun targetPins(project: Project): Set<PinRef> =
            setOfNotNull(fromSpec.resolvePrimary(project), toSpec.resolvePrimary(project))
    }

    /**
     * Insert or append a teaching block of code in [language].
     * Carries plain-language [explainBefore] and [explainAfter] notes in bench terms.
     */
    data class SetCode(
        override val id: String,
        override val title: String,
        override val instruction: String,
        val language: CodeLanguage,
        val code: String,
        val explainBefore: String,
        val explainAfter: String,
        val append: Boolean = false,
        val separator: String = "\n\n"
    ) : LessonStep {
        override fun verify(project: Project): Boolean {
            val target = normalizeNewlines(code).trimEnd()
            if (target.isBlank()) return false
            val editor = normalizeNewlines(editorText(project))
            return editor.contains(target)
        }

        override fun agentActions(project: Project): List<ToolCall> {
            val existing = editorText(project)
            val nextText = if (!append || existing.isBlank()) {
                code
            } else if (normalizeNewlines(existing).contains(normalizeNewlines(code).trimEnd())) {
                existing
            } else {
                existing.trimEnd() + separator + code
            }
            return listOf(
                ToolCall(
                    tool = "set_code",
                    args = buildJsonObject {
                        put("language", language.name.lowercase())
                        put("text", nextText)
                    }
                )
            )
        }

        private fun editorText(project: Project): String = when (language) {
            CodeLanguage.MICROPYTHON -> project.microPythonCode
            CodeLanguage.ARDUINO -> project.arduinoCode
        }
    }

    /** Run the project's code in [language]. Verified via live [RunState] + engine latch. */
    data class Run(
        override val id: String,
        override val title: String,
        override val instruction: String,
        val language: CodeLanguage
    ) : LessonStep {
        override fun verify(project: Project): Boolean = false

        fun verifyRun(
            runState: RunState,
            activeEngine: RunEngine,
            ranLanguages: Set<CodeLanguage>
        ): Boolean {
            if (language in ranLanguages) return true
            return runState == RunState.RUNNING && activeEngine.toCodeLanguage() == language
        }

        override fun agentActions(project: Project): List<ToolCall> = listOf(
            ToolCall(
                tool = "run",
                args = buildJsonObject { put("language", language.name.lowercase()) }
            )
        )
    }
}

private fun normalizeNewlines(s: String): String = s.replace("\r\n", "\n")

data class Lesson(
    val id: String,
    val title: String,
    val summary: String,
    val requiredBoardId: String,
    val steps: List<LessonStep>,
    /** Set for lessons that need a specific shipped project (not a fresh blank bench), e.g. "fletcher-arm". */
    val requiredProjectId: String? = null
)

/** Immutable snapshot of [TeachEngine] state exposed to Compose UI via `StateFlow`. */
data class TeachState(
    val lesson: Lesson,
    val stepIndex: Int,
    val totalSteps: Int,
    val currentStep: LessonStep?,
    val finished: Boolean,
    val progressLabel: String,
    val canTapNext: Boolean,
    val canDoForMe: Boolean,
    val lastExplainAfter: String?
)

/**
 * Pure, host-testable state machine driving a [Lesson].
 * Auto-advances whenever the live bench [Project] (or [RunState] + ran latch for [LessonStep.Run])
 * satisfies the current non-SAY step.
 */
class TeachEngine(val lesson: Lesson) {

    var stepIndex: Int = 0
        private set

    var finished: Boolean = lesson.steps.isEmpty()
        private set

    /** Plain-language `explainAfter` note from the most recently completed [LessonStep.SetCode] step. */
    var lastExplainAfter: String? = null
        private set

    private val ranLatch = mutableSetOf<CodeLanguage>()

    val currentStep: LessonStep?
        get() = if (finished) null else lesson.steps.getOrNull(stepIndex)

    val totalSteps: Int
        get() = lesson.steps.size

    val progressLabel: String
        get() = if (finished) {
            "Finished (${lesson.steps.size} of ${lesson.steps.size})"
        } else {
            "Step ${stepIndex + 1} of ${lesson.steps.size}"
        }

    fun isCurrentStepVerified(
        project: Project,
        runState: RunState = RunState.IDLE,
        activeEngine: RunEngine = RunEngine.MICROPYTHON
    ): Boolean {
        val step = currentStep ?: return false
        return when (step) {
            is LessonStep.Run -> step.verifyRun(runState, activeEngine, ranLatch)
            else -> step.verify(project)
        }
    }

    /**
     * Evaluates the current project (and optional run state) and auto-advances across every
     * consecutive satisfied non-SAY step. Returns true if the step index or finished flag changed.
     */
    fun onProjectChanged(
        project: Project,
        runState: RunState = RunState.IDLE,
        activeEngine: RunEngine = RunEngine.MICROPYTHON
    ): Boolean {
        var changed = false
        while (!finished) {
            val step = currentStep ?: break
            if (step is LessonStep.Say || step is LessonStep.HighlightPart) break
            if (!isCurrentStepVerified(project, runState, activeEngine)) break
            advanceOne()
            changed = true
        }
        return changed
    }

    /** Observes a runtime state change, latching a matching [RunState.RUNNING] engine. */
    fun onRunStateChanged(
        project: Project,
        runState: RunState,
        activeEngine: RunEngine
    ): Boolean {
        val step = currentStep
        if (step is LessonStep.Run && runState == RunState.RUNNING && activeEngine.toCodeLanguage() == step.language) {
            ranLatch += step.language
        }
        return onProjectChanged(project, runState, activeEngine)
    }

    /**
     * Records that a run of [language] was triggered (and may have already completed before the
     * UI observed [RunState.RUNNING]), satisfying a matching [LessonStep.Run] step via the latch.
     */
    fun recordRun(
        language: CodeLanguage,
        project: Project,
        runState: RunState = RunState.IDLE,
        activeEngine: RunEngine = RunEngine.MICROPYTHON
    ): Boolean {
        val step = currentStep
        if (step is LessonStep.Run && step.language == language) {
            ranLatch += language
        }
        return onProjectChanged(project, runState, activeEngine)
    }

    /**
     * Advances a [LessonStep.Say] step (or a verified action step) on user "Next" tap.
     * Returns true if the engine advanced.
     */
    fun next(
        project: Project? = null,
        runState: RunState = RunState.IDLE,
        activeEngine: RunEngine = RunEngine.MICROPYTHON
    ): Boolean {
        val step = currentStep ?: return false
        val allowed = step is LessonStep.Say || step is LessonStep.HighlightPart ||
            (project != null && isCurrentStepVerified(project, runState, activeEngine))
        if (!allowed) return false
        advanceOne()
        if (project != null) {
            onProjectChanged(project, runState, activeEngine)
        }
        return true
    }

    fun snapshot(
        project: Project,
        runState: RunState = RunState.IDLE,
        activeEngine: RunEngine = RunEngine.MICROPYTHON
    ): TeachState {
        val step = currentStep
        val verified = step != null && isCurrentStepVerified(project, runState, activeEngine)
        return TeachState(
            lesson = lesson,
            stepIndex = stepIndex,
            totalSteps = totalSteps,
            currentStep = step,
            finished = finished,
            progressLabel = progressLabel,
            canTapNext = step is LessonStep.Say || step is LessonStep.HighlightPart || verified,
            canDoForMe = step != null && step !is LessonStep.Say && step !is LessonStep.HighlightPart && !finished,
            lastExplainAfter = lastExplainAfter
        )
    }

    private fun advanceOne() {
        val completing = currentStep
        lastExplainAfter = (completing as? LessonStep.SetCode)?.explainAfter
        ranLatch.clear()
        if (stepIndex + 1 >= lesson.steps.size) {
            finished = true
        } else {
            stepIndex++
        }
    }
}
