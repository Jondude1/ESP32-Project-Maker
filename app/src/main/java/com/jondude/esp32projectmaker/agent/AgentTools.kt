package com.jondude.esp32projectmaker.agent

import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.domain.PinInfo
import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.Project
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** Result of executing one agent tool call. */
data class ToolOutcome(
    val ok: Boolean,
    val announcement: String,
    val data: JsonElement? = null
)

/**
 * Typed, host-testable dispatcher for all bench agent tools.
 *
 * Rules enforced here:
 * - Every mutating tool snapshots the pre-mutation [Project] onto a bounded undo stack (cap 50)
 *   only when the mutation actually succeeds.
 * - RunLock: mutating tools are refused while code is running; `stop` is always allowed.
 * - Args are validated before mutating; every outcome carries a plain-language bench announcement.
 */
class AgentTools(private val controller: BenchController) {

    private data class UndoEntry(val project: Project, val label: String)

    private val undoStack = ArrayDeque<UndoEntry>()

    private val json = Json { encodeDefaults = true }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val undoDepth: Int get() = undoStack.size

    fun clearUndoHistory() {
        undoStack.clear()
    }

    fun execute(toolName: String, args: JsonObject = JsonObject(emptyMap())): ToolOutcome {
        return when (toolName.trim()) {
            "read_bench" -> readBench()
            "count_parts" -> countParts()
            "place_part" -> placePart(args)
            "move_part" -> movePart(args)
            "remove_part" -> removePart(args)
            "add_wire" -> addWire(args)
            "remove_wire" -> removeWire(args)
            "highlight_part" -> highlightPart(args)
            "highlight_pin" -> highlightPin(args)
            "highlight_wire" -> highlightWire(args)
            "clear_highlight" -> clearHighlight()
            "set_code" -> setCode(args)
            "read_code" -> readCode(args)
            "run" -> runCode(args)
            "stop" -> stopCode()
            "read_console" -> readConsole(args)
            "read_checks" -> readChecks()
            "undo" -> undo()
            else -> ToolOutcome(false, "Unknown tool '$toolName'.")
        }
    }

    fun undo(): ToolOutcome {
        if (!controller.canEdit()) return ToolOutcome(false, LOCKED_MESSAGE)
        val entry = undoStack.removeLastOrNull()
            ?: return ToolOutcome(false, "Nothing to undo.")
        controller.restoreProject(entry.project.deepCopy())
        controller.setHighlight(null)
        return ToolOutcome(true, "Undid: ${entry.label}")
    }

    // ------------------------------------------------------------ read tools

    private fun readBench(): ToolOutcome {
        val snap = controller.snapshot()
        val data = json.encodeToJsonElement(BenchSnapshot.serializer(), snap)
        val partWord = if (snap.parts.size == 1) "part" else "parts"
        val wireWord = if (snap.wires.size == 1) "wire" else "wires"
        return ToolOutcome(
            ok = true,
            announcement = "Read bench '${snap.name}' (${snap.boardName}, ${snap.parts.size} $partWord, ${snap.wires.size} $wireWord)" +
                if (snap.benches.size >= 2) "; ${snap.benches.size} boards in the project, active: ${snap.benches.firstOrNull { it.benchId == snap.activeBenchId }?.name ?: snap.activeBenchId}" else "",
            data = data
        )
    }

    private fun countParts(): ToolOutcome {
        val snap = controller.snapshot()
        val countsByPartId = LinkedHashMap<String, Int>()
        val displayByPartId = LinkedHashMap<String, String>()
        for (p in snap.parts) {
            countsByPartId[p.partId] = (countsByPartId[p.partId] ?: 0) + 1
            displayByPartId.putIfAbsent(p.partId, p.displayName)
        }
        val data = buildJsonObject {
            put("total", snap.parts.size)
            put("byPartId", buildJsonObject {
                for ((partId, count) in countsByPartId) {
                    put(partId, count)
                }
            })
            put("instances", buildJsonArray {
                for (p in snap.parts) {
                    add(buildJsonObject {
                        put("instanceId", p.instanceId)
                        put("partId", p.partId)
                        put("displayName", p.displayName)
                    })
                }
            })
        }
        val announcement = if (snap.parts.isEmpty()) {
            "0 parts on the bench"
        } else {
            val summary = countsByPartId.entries.joinToString(", ") { (id, count) ->
                "${count}x ${displayByPartId[id] ?: id}"
            }
            val partWord = if (snap.parts.size == 1) "part" else "parts"
            "${snap.parts.size} $partWord on the bench: $summary"
        }
        val multiNote = if (snap.benches.size >= 2) {
            val active = snap.benches.firstOrNull { it.benchId == snap.activeBenchId }?.name ?: snap.activeBenchId
            " (on the active board ($active); the project has ${snap.benches.size} boards)"
        } else ""
        return ToolOutcome(true, announcement + multiNote, data)
    }

    private fun readCode(args: JsonObject): ToolOutcome {
        val lang = parseLanguage(args)
            ?: return ToolOutcome(false, "Missing or invalid 'language' (use 'micropython' or 'arduino').")
        val text = controller.code(lang)
        val lines = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1
        return ToolOutcome(
            ok = true,
            announcement = "Read ${languageLabel(lang)} code ($lines line${if (lines == 1) "" else "s"})",
            data = buildJsonObject {
                put("language", lang.name.lowercase())
                put("text", text)
            }
        )
    }

    private fun readConsole(args: JsonObject): ToolOutcome {
        val requested = args.int("lines", "limit")?.coerceIn(1, 30) ?: 30
        val tail = controller.snapshot().consoleTail.takeLast(requested)
        return ToolOutcome(
            ok = true,
            announcement = "Read ${tail.size} console line${if (tail.size == 1) "" else "s"}",
            data = buildJsonObject {
                put("lines", buildJsonArray {
                    for (line in tail) add(JsonPrimitive(line))
                })
            }
        )
    }

    private fun readChecks(): ToolOutcome {
        val findings = controller.snapshot().findings
        val errors = findings.count { it.severity == "ERROR" }
        val warnings = findings.count { it.severity == "WARNING" }
        val data = buildJsonObject {
            put("errors", errors)
            put("warnings", warnings)
            put("findings", buildJsonArray {
                for (f in findings) {
                    add(json.encodeToJsonElement(SnapshotFinding.serializer(), f))
                }
            })
        }
        val announcement = if (findings.isEmpty()) {
            "All checks pass — no findings"
        } else {
            "${findings.size} check finding${if (findings.size == 1) "" else "s"} ($errors error${if (errors == 1) "" else "s"}, $warnings warning${if (warnings == 1) "" else "s"})"
        }
        return ToolOutcome(true, announcement, data)
    }

    // ------------------------------------------------------------ mutating tools

    private fun placePart(args: JsonObject): ToolOutcome {
        if (!controller.canEdit()) return ToolOutcome(false, LOCKED_MESSAGE)
        val partId = args.str("part_type", "partId", "part_id")
            ?: return ToolOutcome(false, "Missing required argument 'part_type'.")
        val def = partById(partId)
            ?: return ToolOutcome(false, "Unknown part type '$partId' — check the parts bin catalogue.")
        val x = args.flt("x")
        val y = args.flt("y")

        val before = controller.currentProject().deepCopy()
        val placed = controller.placePart(def.id, x, y)
            ?: return ToolOutcome(false, "Could not place '${def.name}'.")

        val announcement = "Placed ${def.name} '${placed.instanceId}' on the bench"
        pushUndo(before, announcement)
        val data = buildJsonObject {
            put("instanceId", placed.instanceId)
            put("partId", placed.partId)
            put("displayName", def.name)
            put("x", placed.x)
            put("y", placed.y)
        }
        return ToolOutcome(true, announcement, data)
    }

    private fun movePart(args: JsonObject): ToolOutcome {
        if (!controller.canEdit()) return ToolOutcome(false, LOCKED_MESSAGE)
        val instanceId = args.str("instance", "instanceId", "instance_id")
            ?: return ToolOutcome(false, "Missing required argument 'instance'.")
        val x = args.flt("x") ?: return ToolOutcome(false, "Missing required numeric argument 'x'.")
        val y = args.flt("y") ?: return ToolOutcome(false, "Missing required numeric argument 'y'.")

        val project = controller.currentProject()
        val target = project.parts.firstOrNull { it.instanceId == instanceId }
            ?: return ToolOutcome(false, "No part named '$instanceId' is on the bench.")
        val displayName = partById(target.partId)?.name ?: target.partId

        val before = project.deepCopy()
        if (!controller.movePart(instanceId, x, y)) {
            return ToolOutcome(false, "Could not move $displayName '$instanceId'.")
        }
        val announcement = "Moved $displayName '$instanceId' to (${x.toInt()}, ${y.toInt()})"
        pushUndo(before, announcement)
        return ToolOutcome(
            ok = true,
            announcement = announcement,
            data = buildJsonObject {
                put("instanceId", instanceId)
                put("x", x)
                put("y", y)
            }
        )
    }

    private fun removePart(args: JsonObject): ToolOutcome {
        if (!controller.canEdit()) return ToolOutcome(false, LOCKED_MESSAGE)
        val instanceId = args.str("instance", "instanceId", "instance_id")
            ?: return ToolOutcome(false, "Missing required argument 'instance'.")

        val project = controller.currentProject()
        val target = project.parts.firstOrNull { it.instanceId == instanceId }
            ?: return ToolOutcome(false, "No part named '$instanceId' is on the bench.")
        val displayName = partById(target.partId)?.name ?: target.partId
        val attachedWires = project.wires.count {
            it.from.instanceId == instanceId || it.to.instanceId == instanceId
        }

        val before = project.deepCopy()
        if (!controller.removePart(instanceId)) {
            return ToolOutcome(false, "Could not remove $displayName '$instanceId'.")
        }
        val wireNote = if (attachedWires > 0) {
            " and $attachedWires connected wire${if (attachedWires == 1) "" else "s"}"
        } else {
            ""
        }
        val announcement = "Removed $displayName '$instanceId'$wireNote from the bench"
        pushUndo(before, announcement)
        return ToolOutcome(
            ok = true,
            announcement = announcement,
            data = buildJsonObject {
                put("instanceId", instanceId)
                put("removedWires", attachedWires)
            }
        )
    }

    private fun addWire(args: JsonObject): ToolOutcome {
        if (!controller.canEdit()) return ToolOutcome(false, LOCKED_MESSAGE)
        val rawFrom = parsePinRef(args["from"])
            ?: return ToolOutcome(false, "Missing or invalid 'from' pin (expected 'instance.pinId').")
        val rawTo = parsePinRef(args["to"])
            ?: return ToolOutcome(false, "Missing or invalid 'to' pin (expected 'instance.pinId').")

        val project = controller.currentProject()
        val board = boardById(project.boardId)
        val resolved = resolvePins(project, board)

        val fromInfo = resolvePin(project, resolved, rawFrom)
            ?: return ToolOutcome(false, describePinError(project, rawFrom))
        val toInfo = resolvePin(project, resolved, rawTo)
            ?: return ToolOutcome(false, describePinError(project, rawTo))

        if (fromInfo.ref == toInfo.ref) {
            return ToolOutcome(false, "Cannot wire pin ${fromInfo.ref} to itself.")
        }
        val duplicate = project.wires.any {
            (it.from == fromInfo.ref && it.to == toInfo.ref) ||
                (it.from == toInfo.ref && it.to == fromInfo.ref)
        }
        if (duplicate) {
            return ToolOutcome(false, "A wire already connects ${formatPin(fromInfo)} and ${formatPin(toInfo)}.")
        }

        val before = project.deepCopy()
        val wire = controller.addWire(fromInfo.ref, toInfo.ref)
            ?: return ToolOutcome(false, "Could not add wire between ${formatPin(fromInfo)} and ${formatPin(toInfo)}.")

        val announcement = "Wired ${formatPin(fromInfo)} -> ${formatPin(toInfo)}"
        pushUndo(before, announcement)
        return ToolOutcome(
            ok = true,
            announcement = announcement,
            data = buildJsonObject {
                put("id", wire.id)
                put("from", wire.from.toString())
                put("to", wire.to.toString())
                put("color", wire.color)
            }
        )
    }

    private fun removeWire(args: JsonObject): ToolOutcome {
        if (!controller.canEdit()) return ToolOutcome(false, LOCKED_MESSAGE)
        val wireId = args.str("wire_id", "wireId", "id")
            ?: return ToolOutcome(false, "Missing required argument 'wire_id'.")

        val project = controller.currentProject()
        val wire = project.wires.firstOrNull { it.id == wireId }
            ?: return ToolOutcome(false, "No wire with id '$wireId' exists on the bench.")

        val before = project.deepCopy()
        if (!controller.removeWire(wireId)) {
            return ToolOutcome(false, "Could not remove wire '$wireId'.")
        }
        val announcement = "Removed wire '${wire.id}' (${wire.from} -> ${wire.to})"
        pushUndo(before, announcement)
        return ToolOutcome(
            ok = true,
            announcement = announcement,
            data = buildJsonObject { put("wireId", wireId) }
        )
    }

    private fun setCode(args: JsonObject): ToolOutcome {
        if (!controller.canEdit()) return ToolOutcome(false, LOCKED_MESSAGE)
        val lang = parseLanguage(args)
            ?: return ToolOutcome(false, "Missing or invalid 'language' (use 'micropython' or 'arduino').")
        val text = args.str("text", "code")
            ?: return ToolOutcome(false, "Missing required argument 'text'.")

        val before = controller.currentProject().deepCopy()
        controller.setCode(lang, text)

        val lines = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1
        val announcement = "Updated ${languageLabel(lang)} code ($lines line${if (lines == 1) "" else "s"})"
        pushUndo(before, announcement)
        return ToolOutcome(
            ok = true,
            announcement = announcement,
            data = buildJsonObject {
                put("language", lang.name.lowercase())
                put("lines", lines)
                put("length", text.length)
            }
        )
    }

    // ------------------------------------------------------------ highlight tools

    private fun highlightPart(args: JsonObject): ToolOutcome {
        val instanceId = args.str("instance", "instanceId", "instance_id")
            ?: return ToolOutcome(false, "Missing required argument 'instance'.")
        val project = controller.currentProject()
        val target = project.parts.firstOrNull { it.instanceId == instanceId }
            ?: return ToolOutcome(false, "No part named '$instanceId' is on the bench.")
        val displayName = partById(target.partId)?.name ?: target.partId
        controller.setHighlight(BenchHighlight(partInstanceId = instanceId))
        return ToolOutcome(
            ok = true,
            announcement = "Highlighted $displayName '$instanceId'",
            data = buildJsonObject { put("instanceId", instanceId) }
        )
    }

    private fun highlightPin(args: JsonObject): ToolOutcome {
        val rawPins = mutableListOf<PinRef>()
        val pinsArray = args["pins"] as? JsonArray
        if (pinsArray != null) {
            for (el in pinsArray) {
                val parsed = parsePinRef(el)
                    ?: return ToolOutcome(false, "Invalid pin entry in 'pins' (expected 'instance.pinId').")
                rawPins += parsed
            }
        } else {
            val single = parsePinRef(args["pin"])
                ?: return ToolOutcome(false, "Missing or invalid 'pin' (expected 'instance.pinId').")
            rawPins += single
        }
        if (rawPins.isEmpty()) {
            return ToolOutcome(false, "At least one pin is required.")
        }

        val project = controller.currentProject()
        val board = boardById(project.boardId)
        val resolved = resolvePins(project, board)
        val matched = mutableListOf<PinInfo>()
        for (raw in rawPins) {
            val info = resolvePin(project, resolved, raw)
                ?: return ToolOutcome(false, describePinError(project, raw))
            matched += info
        }
        controller.setHighlight(BenchHighlight(pins = matched.map { it.ref }.toSet()))
        val label = matched.joinToString(", ") { formatPin(it) }
        return ToolOutcome(
            ok = true,
            announcement = "Highlighted pin${if (matched.size == 1) "" else "s"} $label",
            data = buildJsonObject {
                put("pins", buildJsonArray {
                    for (info in matched) add(JsonPrimitive(info.ref.toString()))
                })
            }
        )
    }

    private fun highlightWire(args: JsonObject): ToolOutcome {
        val wireId = args.str("wire_id", "wireId", "id")
            ?: return ToolOutcome(false, "Missing required argument 'wire_id'.")
        val wire = controller.currentProject().wires.firstOrNull { it.id == wireId }
            ?: return ToolOutcome(false, "No wire with id '$wireId' exists on the bench.")
        controller.setHighlight(BenchHighlight(wireId = wireId))
        return ToolOutcome(
            ok = true,
            announcement = "Highlighted wire '${wire.id}' (${wire.from} -> ${wire.to})",
            data = buildJsonObject { put("wireId", wireId) }
        )
    }

    private fun clearHighlight(): ToolOutcome {
        controller.setHighlight(null)
        return ToolOutcome(true, "Cleared bench highlight")
    }

    // ------------------------------------------------------------ run / stop tools

    private fun runCode(args: JsonObject): ToolOutcome {
        val lang = parseLanguage(args)
            ?: return ToolOutcome(false, "Missing or invalid 'language' (use 'micropython' or 'arduino').")
        if (!controller.canEdit()) {
            return ToolOutcome(false, "Code is already running — stop it first before starting another run.")
        }
        if (!controller.run(lang)) {
            return ToolOutcome(false, "Code is already running — stop it first before starting another run.")
        }
        return ToolOutcome(
            ok = true,
            announcement = "Started ${languageLabel(lang)} on the bench",
            data = buildJsonObject {
                put("language", lang.name.lowercase())
                put("running", true)
            }
        )
    }

    private fun stopCode(): ToolOutcome {
        controller.stop()
        return ToolOutcome(
            ok = true,
            announcement = "Stopped running code",
            data = buildJsonObject { put("running", false) }
        )
    }

    // ------------------------------------------------------------ helpers

    private fun pushUndo(snapshot: Project, label: String) {
        if (undoStack.size >= UNDO_CAP) {
            undoStack.removeFirst()
        }
        undoStack.addLast(UndoEntry(snapshot, label))
    }

    private fun resolvePin(
        project: Project,
        resolved: Map<PinRef, PinInfo>,
        raw: PinRef
    ): PinInfo? {
        resolved[raw]?.let { return it }
        val instanceExists = raw.instanceId == BOARD_INSTANCE ||
            project.parts.any { it.instanceId == raw.instanceId }
        if (!instanceExists) return null

        val onInstance = resolved.values.filter { it.ref.instanceId == raw.instanceId }
        onInstance.firstOrNull { it.ref.pinId.equals(raw.pinId, ignoreCase = true) }?.let { return it }
        onInstance.firstOrNull { it.label.equals(raw.pinId, ignoreCase = true) }?.let { return it }
        return null
    }

    private fun describePinError(project: Project, raw: PinRef): String {
        val instanceExists = raw.instanceId == BOARD_INSTANCE ||
            project.parts.any { it.instanceId == raw.instanceId }
        return if (!instanceExists) {
            "Unknown part or board instance '${raw.instanceId}'."
        } else {
            "Pin '${raw.pinId}' does not exist on '${raw.instanceId}'."
        }
    }

    private fun formatPin(info: PinInfo): String {
        val base = "${info.ref.instanceId}.${info.ref.pinId}"
        return if (info.label.equals(info.ref.pinId, ignoreCase = true)) {
            base
        } else {
            "$base (${info.label})"
        }
    }

    private fun parsePinRef(el: JsonElement?): PinRef? {
        if (el == null || el is JsonNull) return null
        if (el is JsonPrimitive) {
            val s = el.contentOrNull?.trim() ?: return null
            val dot = s.indexOf('.')
            if (dot <= 0 || dot >= s.lastIndex) return null
            val inst = s.substring(0, dot).trim()
            val pin = s.substring(dot + 1).trim()
            if (inst.isEmpty() || pin.isEmpty()) return null
            return PinRef(inst, pin)
        }
        if (el is JsonObject) {
            val inst = el.str("instanceId", "instance", "instance_id") ?: return null
            val pin = el.str("pinId", "pin", "pin_id") ?: return null
            if (inst.isBlank() || pin.isBlank()) return null
            return PinRef(inst.trim(), pin.trim())
        }
        return null
    }

    private fun parseLanguage(args: JsonObject): CodeLanguage? {
        val raw = args.str("language", "lang")?.trim()?.lowercase() ?: return null
        return when (raw) {
            "micropython", "python", "py" -> CodeLanguage.MICROPYTHON
            "arduino", "cpp", "c++", "ino" -> CodeLanguage.ARDUINO
            else -> null
        }
    }

    private fun languageLabel(language: CodeLanguage): String = when (language) {
        CodeLanguage.MICROPYTHON -> "MicroPython (main.py)"
        CodeLanguage.ARDUINO -> "Arduino (sketch.ino)"
    }

    private fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val el = this[k] ?: continue
            if (el is JsonNull) continue
            if (el is JsonPrimitive) {
                val c = el.contentOrNull
                if (c != null) return c
            }
        }
        return null
    }

    private fun JsonObject.flt(vararg keys: String): Float? {
        for (k in keys) {
            val el = this[k] ?: continue
            if (el is JsonPrimitive && el !is JsonNull) {
                el.floatOrNull?.let { return it }
                el.doubleOrNull?.toFloat()?.let { return it }
            }
        }
        return null
    }

    private fun JsonObject.int(vararg keys: String): Int? {
        for (k in keys) {
            val el = this[k] ?: continue
            if (el is JsonPrimitive && el !is JsonNull) {
                el.intOrNull?.let { return it }
            }
        }
        return null
    }

    companion object {
        const val UNDO_CAP = 50
        const val LOCKED_MESSAGE = "Bench is locked while code is running — stop the code first."
    }
}
