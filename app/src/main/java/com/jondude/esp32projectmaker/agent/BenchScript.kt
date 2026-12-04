package com.jondude.esp32projectmaker.agent

import com.jondude.esp32projectmaker.benchcore.DEFAULT_BENCHCORE_LIBRARIES
import com.jondude.esp32projectmaker.benchcore.LibraryEntry
import com.jondude.esp32projectmaker.data.partById
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Parsed bench-script command mapped onto [AgentTools]. */
sealed interface BenchCommand {
    data class Place(val partArg: String, val x: Float? = null, val y: Float? = null) : BenchCommand
    data class Wire(val fromPin: String, val toPin: String) : BenchCommand
    data class Unwire(val wireRef: String) : BenchCommand
    data class Move(val instanceId: String, val x: Float, val y: Float) : BenchCommand
    data class Remove(val instanceId: String) : BenchCommand
    data class Highlight(val target: String) : BenchCommand
    data object Unhighlight : BenchCommand
    data class SetCode(val language: CodeLanguage, val code: String) : BenchCommand
    data class Run(val language: CodeLanguage) : BenchCommand
    data object Stop : BenchCommand
    data class ReadConsole(val lines: Int? = null) : BenchCommand
    data object ReadChecks : BenchCommand
}

/** Ordered pieces of a model reply so prose and executed commands stay in reply order. */
sealed interface ReplySegment {
    data class Prose(val text: String) : ReplySegment
    data class Command(val rawLine: String, val command: BenchCommand) : ReplySegment
    data class InvalidCommand(val rawLine: String, val reason: String) : ReplySegment
}

data class ParsedBenchScriptReply(
    val segments: List<ReplySegment>
) {
    val validCommandCount: Int get() = segments.count { it is ReplySegment.Command }
    val invalidCommandCount: Int get() = segments.count { it is ReplySegment.InvalidCommand }
    val totalCommandAttempts: Int get() = validCommandCount + invalidCommandCount
}

/** Compact text rendering of a [BenchSnapshot] plus the W1..Wn wire number lookup table. */
data class FormattedBenchSnapshot(
    val text: String,
    val oneLiner: String,
    val wireNumbers: Map<String, String>
)

/** Result of executing one [BenchCommand] against [AgentTools] + [BenchController]. */
data class ScriptExecutionResult(
    val outcome: ToolOutcome,
    val narrativeLine: String,
    val ranCode: Boolean = false,
    val readConsole: Boolean = false,
    val readChecks: Boolean = false
)

/** Case-insensitive signatures indicating Hermes's home-stack side answered instead of the bench guide. */
private val DETOUR_SIGNATURES = listOf(
    "tool_call",
    "tool_describe",
    "tool_search",
    "browser_vault",
    "cronjob_manage"
)

/** Returns true if [reply] contains a known Hermes home-stack detour signature. */
fun hasDetourSignature(reply: String): Boolean {
    val lower = reply.lowercase()
    return DETOUR_SIGNATURES.any { lower.contains(it) }
}

/** Returns true if [reply] contains a known Hermes home-stack detour signature and parsed zero commands. */
fun isDetourReply(reply: String, parsed: ParsedBenchScriptReply): Boolean {
    if (parsed.validCommandCount > 0) return false
    return hasDetourSignature(reply)
}

const val NEEDS_BENCH_SCRIPT_MARKER = "NEEDS BENCH SCRIPT"

private val NEEDS_BENCH_SCRIPT_LINE_REGEX = Regex("^NEEDS\\s+BENCH\\s+SCRIPT\\.?$", RegexOption.IGNORE_CASE)
private val NEEDS_BENCH_SCRIPT_SUFFIX_REGEX = Regex("(?i)\\s*NEEDS\\s+BENCH\\s+SCRIPT\\.?\\s*$")

/** Parsed result of a QUESTION-mode reply, separating clean prose from the escape marker. */
data class QuestionReplyParse(
    val prose: String,
    val needsBenchScript: Boolean
)

/** Detects and strips the `NEEDS BENCH SCRIPT` escape marker from a QUESTION-mode reply. */
fun parseQuestionReply(reply: String): QuestionReplyParse {
    val kept = mutableListOf<String>()
    var found = false
    for (line in reply.lines()) {
        if (NEEDS_BENCH_SCRIPT_LINE_REGEX.matches(line.trim())) {
            found = true
        } else {
            kept += line
        }
    }
    var prose = kept.joinToString("\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
    if (!found && NEEDS_BENCH_SCRIPT_SUFFIX_REGEX.containsMatchIn(prose)) {
        found = true
        prose = NEEDS_BENCH_SCRIPT_SUFFIX_REGEX.replace(prose, "").trim()
    }
    return QuestionReplyParse(prose = prose, needsBenchScript = found)
}

/** Returns true if [reply] is exactly the protocol word `DONE` (ignoring whitespace, case, and a trailing period). */
fun isDoneReply(reply: String): Boolean {
    val normalized = reply.trim().removeSuffix(".").trim()
    return normalized.equals("DONE", ignoreCase = true)
}

private val OUTPUT_QUERY_REGEX = Regex(
    "\\b(console|output|serial|print|printed|printing|log|logs|traceback|error|errors|crash|crashed|monitor|stdout|stderr)\\b",
    RegexOption.IGNORE_CASE
)

fun userAsksAboutOutput(userText: String): Boolean = OUTPUT_QUERY_REGEX.containsMatchIn(userText)

/** Formats a [BenchSnapshot] as compact plain text (never JSON) for the bench-script prompt. */
fun formatBenchSnapshot(
    snapshot: BenchSnapshot,
    includeConsole: Boolean = false,
    includeAllChecks: Boolean = false
): FormattedBenchSnapshot {
    val wireNumbers = LinkedHashMap<String, String>()
    snapshot.wires.forEachIndexed { idx, w ->
        wireNumbers["W${idx + 1}"] = w.id
    }

    val mpLines = countCodeLines(snapshot.microPythonCode)
    val ardLines = countCodeLines(snapshot.arduinoCode)
    val mpLabel = if (mpLines == 0) "empty" else "$mpLines line${if (mpLines == 1) "" else "s"}"
    val ardLabel = if (ardLines == 0) "empty" else "$ardLines line${if (ardLines == 1) "" else "s"}"

    val runLabel = if (snapshot.runState.state.equals("IDLE", ignoreCase = true)) {
        "idle"
    } else {
        "${snapshot.runState.state} (${snapshot.runState.engine})"
    }

    val text = buildString {
        appendLine("The bench right now:")
        if (snapshot.benches.size >= 2) {
            appendLine("This project has ${snapshot.benches.size} boards. Edits and run target the ACTIVE board (marked *):")
            for (b in snapshot.benches) {
                val mark = if (b.benchId == snapshot.activeBenchId) "*" else "-"
                appendLine("$mark ${b.benchId}: ${b.name} (${b.boardId}), ${b.partCount} parts, ${b.wireCount} wires")
                if (b.benchId != snapshot.activeBenchId) {
                    b.parts.forEach { appendLine("    part ${it.partId} as ${it.instanceId}") }
                    b.wires.forEach { appendLine("    wire ${it.from} -> ${it.to}") }
                }
            }
            appendLine("Active board details:")
        }
        appendLine("Board: ${snapshot.boardId} (${snapshot.boardName})")
        if (snapshot.parts.isEmpty()) {
            appendLine("Parts: none")
        } else {
            appendLine("Parts:")
            for (p in snapshot.parts) {
                appendLine("- ${p.partId} as ${p.instanceId} at (${p.x.toInt()}, ${p.y.toInt()})")
            }
        }
        if (snapshot.wires.isEmpty()) {
            appendLine("Wires: none")
        } else {
            appendLine("Wires:")
            snapshot.wires.forEachIndexed { idx, w ->
                appendLine("- W${idx + 1}: ${w.from} -> ${w.to}")
            }
        }
        appendLine("MicroPython code: $mpLabel")
        appendLine("Arduino code: $ardLabel")
        appendLine("Running: $runLabel")

        val relevantFindings = if (includeAllChecks) {
            snapshot.findings
        } else {
            snapshot.findings.filter { it.severity == "ERROR" || it.severity == "WARNING" }.takeLast(5)
        }
        if (relevantFindings.isNotEmpty()) {
            appendLine("Checks:")
            for (f in relevantFindings) {
                val fixPart = f.fix?.takeIf { it.isNotBlank() }?.let { " (fix: $it)" }.orEmpty()
                appendLine("- [${f.severity}] ${f.message}$fixPart")
            }
        } else if (includeAllChecks) {
            appendLine("Checks: none (all clear)")
        }

        if (includeConsole) {
            val tail = snapshot.consoleTail.takeLast(12)
            if (tail.isEmpty()) {
                appendLine("Console: empty")
            } else {
                appendLine("Console tail:")
                for (line in tail) {
                    appendLine("  $line")
                }
            }
        }
    }.trimEnd()

    val oneLiner = buildString {
        append("board ${snapshot.boardId}; ")
        if (snapshot.parts.isEmpty()) {
            append("parts: none; ")
        } else {
            append("parts: ")
            append(snapshot.parts.joinToString(", ") { "${it.partId} as ${it.instanceId}" })
            append("; ")
        }
        if (snapshot.wires.isEmpty()) {
            append("wires: none; ")
        } else {
            append("wires: ")
            append(
                snapshot.wires.mapIndexed { idx, w -> "W${idx + 1}: ${w.from} -> ${w.to}" }
                    .joinToString(", ")
            )
            append("; ")
        }
        append("MicroPython code: $mpLabel; Arduino code: $ardLabel; running: $runLabel")
    }

    return FormattedBenchSnapshot(text = text, oneLiner = oneLiner, wireNumbers = wireNumbers)
}

/**
 * Builds the single-user-message prompt in the empirically validated direct-assignment shapes:
 * - [TurnMode.QUESTION] (shape 4): snapshot + optional session summary + `Jon asks` + plain-language answer with `NEEDS BENCH SCRIPT` escape marker.
 * - [TurnMode.SCRIPT], round 1 (shape 1): full card + snapshot + optional session summary + direct bench-script assignment.
 * - [TurnMode.SCRIPT], round >= 2 (shape 2): full card + results narrative + fresh snapshot + direct delta script assignment ending with `DONE`.
 */
fun buildBenchScriptPrompt(
    mode: TurnMode,
    round: Int,
    userMessage: String,
    formattedSnapshot: FormattedBenchSnapshot,
    alreadyDone: List<String>,
    sessionSummary: List<String>,
    supportedLibraries: List<LibraryEntry> = DEFAULT_BENCHCORE_LIBRARIES
): String {
    if (mode == TurnMode.QUESTION) {
        return buildString {
            appendLine(formattedSnapshot.text)
            appendLine()
            val recent = sessionSummary.takeLast(MAX_RECENT_SUMMARY)
            if (recent.isNotEmpty()) {
                appendLine("Earlier in this session:")
                for (item in recent) {
                    appendLine("- $item")
                }
                appendLine()
            }
            appendLine("Jon asks: \"$userMessage\"")
            append(
                "Answer Jon's question in plain language in a few sentences, grounded in the bench above. " +
                    "Do not write script lines; nothing needs to change on the bench. " +
                    "If Jon is actually asking for the bench to be changed, answer briefly and end with the single line:\n" +
                    NEEDS_BENCH_SCRIPT_MARKER
            )
        }
    }

    val libsSummary = supportedLibraries.joinToString(", ") { lib ->
        if (lib.type == "core") lib.name else "${lib.name} (${lib.version.ifBlank { "lib" }})"
    }

    return buildString {
        appendLine("My simulator app understands a tiny bench scripting language. A script is just lines of text. Grammar:")
        appendLine("PLACE <part-id> [x y]        (catalogue id; app assigns instance names)")
        appendLine("WIRE <pin> -> <pin>          (also accepts \" TO \")")
        appendLine("UNWIRE <wire-number>         (W1, W2... as numbered in the snapshot)")
        appendLine("MOVE <instance> TO <x> <y>")
        appendLine("REMOVE <instance>")
        appendLine("HIGHLIGHT <instance-or-pin>")
        appendLine("UNHIGHLIGHT")
        appendLine("SETCODE micropython|arduino  (the fenced code block right after this line becomes that language's code)")
        appendLine("RUN micropython|arduino")
        appendLine("STOP")
        appendLine("READ CONSOLE | READ CHECKS   (results come back in the next round)")
        appendLine()
        appendLine("Common parts & pin ids:")
        appendLine("- LEDs: led-red, led-green, led-blue, led-yellow (pins: A, K)")
        appendLine("- Resistors: resistor-220, resistor-1k, resistor-4k7, resistor-10k (pins: A, B)")
        appendLine("- Sensors: dht22, dht11 (VCC, GND, DATA); bme280 (VCC, GND, SDA, SCL); pir-hcsr501 (VCC, GND, OUT); hc-sr04 (VCC, GND, TRIG, ECHO); ldr (A, B); pot-10k (VCC, WIPER, GND)")
        appendLine("- Displays: oled-ssd1306 (VCC, GND, SDA, SCL); neopixel-strip (VCC, GND, DIN); tft-st7735 (VCC, GND, SCK, MOSI, CS, DC, RST)")
        appendLine("- Input/Actuators/Bench: pushbutton (A, B); servo-sg90 (VCC, GND, SIG); buzzer-active, buzzer-passive (POS, NEG); breadboard-830, breadboard-400")
        appendLine("Pins: board pins are board.GPIO32, board.3V3, board.GND; part pins are <instance>.<pin> (e.g. led-red-1.A, resistor-220-1.A).")
        appendLine("Arduino libraries on BenchCore (other #includes fail to compile): $libsSummary")
        appendLine("Rules: Explain in plain bench terms grounded in this bench; write clean, plain-language-commented code when code is needed; never claim a bench change without writing its script line (use STOP first if code is running).")
        appendLine()
        if (round <= 1) {
            appendLine(formattedSnapshot.text)
            appendLine()
            val recent = sessionSummary.takeLast(MAX_RECENT_SUMMARY)
            if (recent.isNotEmpty()) {
                appendLine("Earlier in this session:")
                for (item in recent) {
                    appendLine("- $item")
                }
                appendLine()
            }
            appendLine("Jon describes what he wants in his own words: \"$userMessage\"")
            append(
                "Write a bench script that does exactly what Jon describes, using the exact catalogue ids " +
                    "from the parts list above. Reply with the script lines only, no explanation."
            )
        } else {
            if (alreadyDone.isNotEmpty()) {
                appendLine("Already done by earlier scripts in this turn:")
                for (line in alreadyDone) {
                    appendLine("- $line")
                }
                appendLine()
            }
            appendLine(formattedSnapshot.text)
            appendLine()
            appendLine("Jon describes what he wants in his own words: \"$userMessage\"")
            append(
                "Write a bench script that does everything Jon describes that is not already true on the bench above. " +
                    "Reply with the script lines (and the code block, if code is needed) only, no explanation. " +
                    "If everything Jon describes is already true on the bench, reply with the single word: DONE"
            )
        }
    }
}

/** Builds the shape-3 summary prompt asking for a short plain-language summary of what was done. */
fun buildSummaryPrompt(
    userMessage: String,
    formattedSnapshot: FormattedBenchSnapshot,
    alreadyDone: List<String>
): String = buildString {
    appendLine(formattedSnapshot.text)
    appendLine()
    if (alreadyDone.isNotEmpty()) {
        appendLine("Already done by earlier scripts in this turn:")
        for (line in alreadyDone) {
            appendLine("- $line")
        }
        appendLine()
    } else {
        appendLine("No bench changes were needed; everything requested was already true on the bench.")
        appendLine()
    }
    appendLine("Jon's request was: \"$userMessage\"")
    append("Write the reply for Jon: a short plain-language summary of what was done and what to try next. No script lines.")
}

/** Builds the stripped-down retry message used once after a home-stack detour reply, keeping the same direct framing. */
fun buildMinimalDetourRetryPrompt(
    mode: TurnMode,
    round: Int,
    userMessage: String,
    formattedSnapshot: FormattedBenchSnapshot,
    alreadyDone: List<String>
): String = buildString {
    if (mode == TurnMode.QUESTION) {
        appendLine("The bench right now: ${formattedSnapshot.oneLiner}.")
        appendLine("Jon asks: \"$userMessage\"")
        append(
            "Answer Jon's question in plain language in a few sentences, grounded in the bench above. " +
                "Do not write script lines; nothing needs to change on the bench. " +
                "If Jon is actually asking for the bench to be changed, answer briefly and end with the single line:\n" +
                NEEDS_BENCH_SCRIPT_MARKER
        )
        return@buildString
    }

    appendLine("My simulator app understands a tiny bench scripting language. A script is just lines of text. Grammar:")
    appendLine("PLACE <part-id> [x y]")
    appendLine("WIRE <pin> -> <pin>")
    appendLine("UNWIRE <wire-number>")
    appendLine("MOVE <instance> TO <x> <y>")
    appendLine("REMOVE <instance>")
    appendLine("HIGHLIGHT <instance-or-pin>")
    appendLine("UNHIGHLIGHT")
    appendLine("SETCODE micropython|arduino (followed by fenced code block)")
    appendLine("RUN micropython|arduino")
    appendLine("STOP")
    appendLine("READ CONSOLE | READ CHECKS")
    appendLine()
    if (round >= 2 && alreadyDone.isNotEmpty()) {
        appendLine("Already done: ${alreadyDone.joinToString("; ")}.")
    }
    appendLine("The bench right now: ${formattedSnapshot.oneLiner}.")
    appendLine("Jon describes what he wants in his own words: \"$userMessage\"")
    if (round <= 1) {
        append(
            "Write a bench script that does exactly what Jon describes, using exact catalogue ids " +
                "(e.g. led-red, resistor-220, dht22, oled-ssd1306). Reply with the script lines only, no explanation."
        )
    } else {
        append(
            "Write a bench script that does everything Jon describes that is not already true on the bench above. " +
                "Reply with the script lines (and the code block, if code is needed) only, no explanation. " +
                "If everything Jon describes is already true on the bench, reply with the single word: DONE"
        )
    }
}

/** Builds a minimal retry prompt for the summary round if it ever detours. */
fun buildMinimalSummaryRetryPrompt(
    userMessage: String,
    formattedSnapshot: FormattedBenchSnapshot,
    alreadyDone: List<String>
): String = buildString {
    appendLine("The bench right now: ${formattedSnapshot.oneLiner}.")
    if (alreadyDone.isNotEmpty()) {
        appendLine("Done: ${alreadyDone.joinToString("; ")}.")
    }
    appendLine("Jon's request was: \"$userMessage\"")
    append("Write the reply for Jon: a short plain-language summary of what was done and what to try next. No script lines.")
}

// ------------------------------------------------------------ Line-by-line parser

private val CLOSING_FENCE_REGEX = Regex("^`{3,}\\s*$")
private val TRAILING_COMMENT_REGEX = Regex("\\s+(#|//).*$")
private val TRAILING_INDEX_SUFFIX_REGEX = Regex("-\\d+$")
private val IDENTIFIER_TOKEN_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]*$")
private val PART_OR_INSTANCE_TOKEN_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9_-]*$")
private val WIRE_ARROW_REGEX = Regex("(?i)^(\\S+)(?:\\s*(?:->|→)\\s*|\\s+TO\\s+)(\\S+)$")

/** Fence languages that indicate display code rather than a bench script wrapper. */
private val DISPLAY_CODE_FENCE_LANGS = setOf(
    "python", "py", "micropython", "cpp", "c++", "c", "arduino", "ino",
    "json", "yaml", "yml", "xml", "html", "css", "js", "javascript", "ts", "typescript",
    "kotlin", "java", "bash", "sh", "shell", "sql", "diff"
)

/** Common English words that indicate prose when a non-all-caps verb starts a sentence. */
private val PROSE_STOPWORDS = setOf(
    "a", "an", "the", "this", "that", "these", "those", "it", "them", "they",
    "your", "my", "our", "his", "her", "its", "their", "some", "any", "all",
    "each", "every", "one", "two", "both", "more", "most", "here", "there",
    "in", "on", "at", "to", "for", "of", "with", "from", "by", "into", "onto",
    "up", "down", "out", "off", "back", "now", "first", "then", "next", "before", "after"
)

/**
 * Parses a model reply line by line into an ordered list of [ReplySegment]s.
 *
 * Rules:
 * - Fenced blocks immediately following `SETCODE <lang>` are consumed as that command's code
 *   and omitted from prose.
 * - Other fenced blocks are treated as prose/code-for-display and left intact, EXCEPT bare or
 *   `bench`/`script`/`text` fences that contain bench commands (those commands are parsed and
 *   their wrapper fences omitted).
 * - Lines starting with a known verb (case-insensitive) with plausible arguments become commands;
 *   clear command attempts with bad arguments become [ReplySegment.InvalidCommand].
 */
fun parseBenchScriptReply(reply: String): ParsedBenchScriptReply {
    val lines = reply.lines()
    val segments = mutableListOf<ReplySegment>()
    val proseBuffer = mutableListOf<String>()

    fun flushProse() {
        if (proseBuffer.isEmpty()) return
        val cleaned = proseBuffer.joinToString("\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        proseBuffer.clear()
        if (cleaned.isNotEmpty()) {
            segments += ReplySegment.Prose(cleaned)
        }
    }

    var i = 0
    while (i < lines.size) {
        val rawLine = lines[i]
        val trimmed = rawLine.trim()

        // 1. Check SETCODE first because it consumes the following fenced (or unfenced) code block.
        if (startsWithVerb(trimmed, "SETCODE")) {
            val setCodeResult = parseSetCode(lines, i, allowFence = true)
            flushProse()
            segments += setCodeResult.segment
            i = setCodeResult.nextIndex
            continue
        }

        // 2. Check standalone fenced blocks (not preceded by SETCODE).
        if (trimmed.startsWith("```")) {
            val closeIdx = findClosingFence(lines, i + 1)
            if (closeIdx != null) {
                val langTag = trimmed.dropWhile { it == '`' }.trim().lowercase()
                if (langTag in DISPLAY_CODE_FENCE_LANGS) {
                    for (k in i..closeIdx) proseBuffer += lines[k]
                } else {
                    val innerLines = lines.subList(i + 1, closeIdx)
                    val innerParsed = parseNonFenceLines(innerLines)
                    if (innerParsed.totalCommandAttempts > 0) {
                        for (seg in innerParsed.segments) {
                            when (seg) {
                                is ReplySegment.Prose -> proseBuffer += seg.text
                                is ReplySegment.Command, is ReplySegment.InvalidCommand -> {
                                    flushProse()
                                    segments += seg
                                }
                            }
                        }
                    } else {
                        for (k in i..closeIdx) proseBuffer += lines[k]
                    }
                }
                i = closeIdx + 1
                continue
            }
        }

        // 3. Single-line command check.
        when (val parsedLine = parseSingleCommandLine(trimmed)) {
            null -> proseBuffer += rawLine
            else -> {
                flushProse()
                segments += parsedLine
            }
        }
        i++
    }

    flushProse()
    return ParsedBenchScriptReply(segments)
}

private fun parseNonFenceLines(lines: List<String>): ParsedBenchScriptReply {
    val segments = mutableListOf<ReplySegment>()
    val proseBuffer = mutableListOf<String>()

    fun flushProse() {
        if (proseBuffer.isEmpty()) return
        val cleaned = proseBuffer.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim()
        proseBuffer.clear()
        if (cleaned.isNotEmpty()) segments += ReplySegment.Prose(cleaned)
    }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        if (startsWithVerb(trimmed, "SETCODE")) {
            val res = parseSetCode(lines, i, allowFence = false)
            flushProse()
            segments += res.segment
            i = res.nextIndex
            continue
        }
        val parsed = parseSingleCommandLine(trimmed)
        if (parsed == null) {
            proseBuffer += line
        } else {
            flushProse()
            segments += parsed
        }
        i++
    }
    flushProse()
    return ParsedBenchScriptReply(segments)
}

private data class SetCodeParseResult(val segment: ReplySegment, val nextIndex: Int)

private fun parseSetCode(
    lines: List<String>,
    startIdx: Int,
    allowFence: Boolean
): SetCodeParseResult {
    val rawLine = lines[startIdx].trim()
    val withoutComment = stripTrailingComment(rawLine)
    val parts = withoutComment.split(Regex("\\s+")).filter { it.isNotEmpty() }
    val langArg = parts.getOrNull(1)
    val parsedLang = langArg?.let { parseCodeLanguage(it) }

    // Look ahead past blank lines for an opening ``` fence (primary) or unfenced code lines (fallback).
    var j = startIdx + 1
    while (j < lines.size && lines[j].isBlank()) j++

    if (allowFence && j < lines.size && lines[j].trim().startsWith("```")) {
        val closeIdx = findClosingFence(lines, j + 1)
        if (closeIdx == null) {
            return SetCodeParseResult(
                ReplySegment.InvalidCommand(rawLine, "unclosed fenced code block after SETCODE"),
                lines.size
            )
        }

        if (parsedLang == null) {
            val reason = if (langArg == null) {
                "missing language (use micropython or arduino)"
            } else {
                "unsupported language '$langArg' (use micropython or arduino)"
            }
            return SetCodeParseResult(ReplySegment.InvalidCommand(rawLine, reason), closeIdx + 1)
        }

        val codeText = lines.subList(j + 1, closeIdx).joinToString("\n")
        return SetCodeParseResult(
            ReplySegment.Command(rawLine, BenchCommand.SetCode(parsedLang, codeText)),
            closeIdx + 1
        )
    }

    // Fallback: unfenced SETCODE — consume following raw lines until a recognised command at line start or end of reply.
    if (parsedLang == null) {
        val reason = if (langArg == null) {
            "expected SETCODE micropython|arduino followed by a code block"
        } else {
            "unsupported language '$langArg' (use micropython or arduino)"
        }
        return SetCodeParseResult(ReplySegment.InvalidCommand(rawLine, reason), startIdx + 1)
    }

    if (j >= lines.size) {
        return SetCodeParseResult(
            ReplySegment.InvalidCommand(rawLine, "missing code block after SETCODE"),
            startIdx + 1
        )
    }

    var k = j
    while (k < lines.size && !isRecognisedCommandLine(lines[k])) {
        k++
    }

    val codeLines = lines.subList(j, k).dropLastWhile { it.isBlank() }
    if (codeLines.isEmpty()) {
        return SetCodeParseResult(
            ReplySegment.InvalidCommand(rawLine, "missing code block after SETCODE"),
            j
        )
    }

    return SetCodeParseResult(
        ReplySegment.Command(rawLine, BenchCommand.SetCode(parsedLang, codeLines.joinToString("\n"))),
        k
    )
}

private fun isRecognisedCommandLine(rawLine: String): Boolean {
    if (rawLine.isEmpty() || rawLine[0].isWhitespace()) return false
    val trimmed = rawLine.trim()
    if (trimmed.isEmpty()) return false
    if (startsWithVerb(trimmed, "SETCODE")) return true
    return parseSingleCommandLine(trimmed) is ReplySegment.Command
}

private fun findClosingFence(lines: List<String>, fromIndex: Int): Int? {
    for (k in fromIndex until lines.size) {
        if (CLOSING_FENCE_REGEX.matches(lines[k].trim())) return k
    }
    return null
}

private fun startsWithVerb(trimmed: String, verb: String): Boolean {
    if (trimmed.length < verb.length) return false
    if (!trimmed.regionMatches(0, verb, 0, verb.length, ignoreCase = true)) return false
    return trimmed.length == verb.length || trimmed[verb.length].isWhitespace()
}

private fun stripTrailingComment(line: String): String =
    TRAILING_COMMENT_REGEX.replace(line, "").trim()

private fun parseSingleCommandLine(trimmed: String): ReplySegment? {
    if (trimmed.isEmpty()) return null
    val firstToken = trimmed.substringBefore(' ').substringBefore('\t')
    val verbUpper = firstToken.uppercase()
    val isAllCapsVerb = firstToken == verbUpper && firstToken.any { it.isLetter() }
    val cleaned = stripTrailingComment(trimmed)
    val rest = cleaned.drop(firstToken.length).trim()

    return when (verbUpper) {
        "PLACE" -> parsePlace(trimmed, rest, isAllCapsVerb)
        "WIRE" -> parseWire(trimmed, rest, isAllCapsVerb)
        "UNWIRE" -> parseUnwire(trimmed, rest, isAllCapsVerb)
        "MOVE" -> parseMove(trimmed, rest, isAllCapsVerb)
        "REMOVE" -> parseRemove(trimmed, rest, isAllCapsVerb)
        "HIGHLIGHT" -> parseHighlight(trimmed, rest, isAllCapsVerb)
        "UNHIGHLIGHT" -> parseUnhighlight(trimmed, rest, isAllCapsVerb)
        "RUN" -> parseRun(trimmed, rest, isAllCapsVerb)
        "STOP" -> parseStop(trimmed, rest, isAllCapsVerb)
        "READ" -> parseRead(trimmed, rest, isAllCapsVerb)
        else -> null
    }
}

private fun parsePlace(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) {
        return if (allCaps) ReplySegment.InvalidCommand(raw, "missing part id (expected PLACE <part-id> [x y])") else null
    }
    val tokens = tokenizeCoords(rest)
    if (tokens.isEmpty()) return null

    val partArg = tokens[0]
    val lowerArg = partArg.lowercase()

    // Non-all-caps prose guard: "Place the LED on the bench." or "Place it."
    if (!allCaps && (lowerArg in PROSE_STOPWORDS || !PART_OR_INSTANCE_TOKEN_REGEX.matches(partArg) || tokens.size > 4)) {
        return null
    }
    if (allCaps && looksLikeProseSentence(raw, tokens)) return null

    if (!PART_OR_INSTANCE_TOKEN_REGEX.matches(partArg)) {
        return if (allCaps) ReplySegment.InvalidCommand(raw, "invalid part id '$partArg'") else null
    }

    // Optional coordinates: "x y" or "AT x y"
    val coordTokens = if (tokens.size >= 2 && tokens[1].equals("AT", ignoreCase = true)) {
        tokens.drop(2)
    } else {
        tokens.drop(1)
    }

    return when (coordTokens.size) {
        0 -> ReplySegment.Command(raw, BenchCommand.Place(partArg, null, null))
        2 -> {
            val x = coordTokens[0].toFloatOrNull()
            val y = coordTokens[1].toFloatOrNull()
            if (x != null && y != null) {
                ReplySegment.Command(raw, BenchCommand.Place(partArg, x, y))
            } else if (allCaps) {
                ReplySegment.InvalidCommand(raw, "expected numeric x y coordinates")
            } else {
                null
            }
        }
        else -> {
            if (allCaps) ReplySegment.InvalidCommand(raw, "expected PLACE <part-id> [x y]") else null
        }
    }
}

private fun parseWire(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) {
        return if (allCaps) ReplySegment.InvalidCommand(raw, "expected WIRE <pin> -> <pin>") else null
    }
    val match = WIRE_ARROW_REGEX.matchEntire(rest)
    if (match != null) {
        val fromPin = match.groupValues[1].trim()
        val toPin = match.groupValues[2].trim()
        val bothLookLikePins = fromPin.contains('.') && toPin.contains('.')
        if (bothLookLikePins) {
            return ReplySegment.Command(raw, BenchCommand.Wire(fromPin, toPin))
        }
        if (allCaps) {
            return ReplySegment.InvalidCommand(raw, "pins must be in 'instance.pin' form (e.g. board.GPIO32 -> led-red-1.A)")
        }
        return null
    }
    if (allCaps && !looksLikeProseSentence(raw, rest.split(Regex("\\s+")))) {
        return ReplySegment.InvalidCommand(raw, "expected WIRE <pin> -> <pin> (or WIRE <pin> TO <pin>)")
    }
    return null
}

private fun parseUnwire(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) {
        return if (allCaps) ReplySegment.InvalidCommand(raw, "missing wire number (e.g. UNWIRE W1)") else null
    }
    val tokens = rest.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.size == 1 && IDENTIFIER_TOKEN_REGEX.matches(tokens[0])) {
        if (!allCaps && tokens[0].lowercase() in PROSE_STOPWORDS) return null
        return ReplySegment.Command(raw, BenchCommand.Unwire(tokens[0]))
    }
    return if (allCaps && !looksLikeProseSentence(raw, tokens)) {
        ReplySegment.InvalidCommand(raw, "expected UNWIRE <wire-number> (e.g. UNWIRE W1)")
    } else {
        null
    }
}

private fun parseMove(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) {
        return if (allCaps) ReplySegment.InvalidCommand(raw, "expected MOVE <instance> TO <x> <y>") else null
    }
    val tokens = tokenizeCoords(rest)
    if (tokens.isEmpty()) return null
    val instance = tokens[0]
    if (!allCaps && (instance.lowercase() in PROSE_STOPWORDS || !PART_OR_INSTANCE_TOKEN_REGEX.matches(instance))) {
        return null
    }
    val coordTokens = if (tokens.size >= 2 && tokens[1].equals("TO", ignoreCase = true)) {
        tokens.drop(2)
    } else {
        tokens.drop(1)
    }
    if (coordTokens.size == 2) {
        val x = coordTokens[0].toFloatOrNull()
        val y = coordTokens[1].toFloatOrNull()
        if (x != null && y != null && PART_OR_INSTANCE_TOKEN_REGEX.matches(instance)) {
            return ReplySegment.Command(raw, BenchCommand.Move(instance, x, y))
        }
    }
    return if (allCaps && !looksLikeProseSentence(raw, tokens)) {
        ReplySegment.InvalidCommand(raw, "expected MOVE <instance> TO <x> <y>")
    } else {
        null
    }
}

private fun parseRemove(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) {
        return if (allCaps) ReplySegment.InvalidCommand(raw, "missing instance name (expected REMOVE <instance>)") else null
    }
    val tokens = rest.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.size == 1 && PART_OR_INSTANCE_TOKEN_REGEX.matches(tokens[0])) {
        if (!allCaps && tokens[0].lowercase() in PROSE_STOPWORDS) return null
        return ReplySegment.Command(raw, BenchCommand.Remove(tokens[0]))
    }
    return if (allCaps && !looksLikeProseSentence(raw, tokens)) {
        ReplySegment.InvalidCommand(raw, "expected REMOVE <instance>")
    } else {
        null
    }
}

private fun parseHighlight(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) {
        return if (allCaps) ReplySegment.InvalidCommand(raw, "missing target (expected HIGHLIGHT <instance-or-pin>)") else null
    }
    val tokens = rest.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.size == 1 && IDENTIFIER_TOKEN_REGEX.matches(tokens[0])) {
        if (!allCaps && tokens[0].lowercase() in PROSE_STOPWORDS) return null
        return ReplySegment.Command(raw, BenchCommand.Highlight(tokens[0]))
    }
    return if (allCaps && !looksLikeProseSentence(raw, tokens)) {
        ReplySegment.InvalidCommand(raw, "expected HIGHLIGHT <instance-or-pin>")
    } else {
        null
    }
}

private fun parseUnhighlight(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) return ReplySegment.Command(raw, BenchCommand.Unhighlight)
    return if (allCaps && rest.split(Regex("\\s+")).size <= 2) {
        ReplySegment.InvalidCommand(raw, "UNHIGHLIGHT takes no arguments")
    } else {
        null
    }
}

private fun parseRun(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) {
        return if (allCaps) ReplySegment.InvalidCommand(raw, "missing language (expected RUN micropython|arduino)") else null
    }
    val tokens = rest.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.size == 1) {
        val lang = parseCodeLanguage(tokens[0])
        if (lang != null) {
            return ReplySegment.Command(raw, BenchCommand.Run(lang))
        }
        return if (allCaps && tokens[0].lowercase() !in PROSE_STOPWORDS) {
            ReplySegment.InvalidCommand(raw, "unsupported language '${tokens[0]}' (use micropython or arduino)")
        } else {
            null
        }
    }
    return if (allCaps && !looksLikeProseSentence(raw, tokens)) {
        ReplySegment.InvalidCommand(raw, "expected RUN micropython|arduino")
    } else {
        null
    }
}

private fun parseStop(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) return ReplySegment.Command(raw, BenchCommand.Stop)
    return null
}

private fun parseRead(raw: String, rest: String, allCaps: Boolean): ReplySegment? {
    if (rest.isEmpty()) return null
    val tokens = rest.split(Regex("\\s+")).filter { it.isNotEmpty() }
    val target = tokens[0].uppercase()
    if (target == "CONSOLE") {
        if (tokens.size == 1) return ReplySegment.Command(raw, BenchCommand.ReadConsole(null))
        if (tokens.size == 2) {
            val n = tokens[1].toIntOrNull()
            if (n != null) return ReplySegment.Command(raw, BenchCommand.ReadConsole(n))
        }
        return if (allCaps) ReplySegment.InvalidCommand(raw, "expected READ CONSOLE [lines]") else null
    }
    if (target == "CHECKS") {
        if (tokens.size == 1) return ReplySegment.Command(raw, BenchCommand.ReadChecks)
        return if (allCaps) ReplySegment.InvalidCommand(raw, "expected READ CHECKS") else null
    }
    return if (allCaps && tokens.size == 1 && !tokens[0].endsWith(".") && !tokens[0].endsWith(":")) {
        ReplySegment.InvalidCommand(raw, "expected READ CONSOLE or READ CHECKS")
    } else {
        null
    }
}

private fun parseCodeLanguage(token: String): CodeLanguage? = when (token.trim().lowercase()) {
    "micropython", "python", "py" -> CodeLanguage.MICROPYTHON
    "arduino", "cpp", "c++", "ino" -> CodeLanguage.ARDUINO
    else -> null
}

/** Splits argument tokens while tolerating optional parentheses and commas around x, y coordinates. */
private fun tokenizeCoords(rest: String): List<String> =
    rest.replace("(", " ")
        .replace(")", " ")
        .replace(",", " ")
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }

/** Heuristic to avoid flagging an all-caps prose sentence as a malformed script command. */
private fun looksLikeProseSentence(raw: String, argTokens: List<String>): Boolean {
    if (argTokens.size >= 5) return true
    if (raw.endsWith(".") || raw.endsWith("?") || raw.endsWith("!")) {
        val proseHits = argTokens.count { it.lowercase() in PROSE_STOPWORDS }
        if (proseHits >= 1 && argTokens.size >= 2) return true
    }
    return false
}

// ------------------------------------------------------------ Execution against AgentTools

/**
 * Executes a single [BenchCommand] through [AgentTools], preserving RunLock, undo,
 * and plain-language announcements.
 */
fun executeBenchCommand(
    command: BenchCommand,
    tools: AgentTools,
    controller: BenchController,
    wireNumbers: Map<String, String>
): ScriptExecutionResult {
    return when (command) {
        is BenchCommand.Place -> executePlace(command, tools, controller)
        is BenchCommand.Wire -> {
            val outcome = tools.execute(
                "add_wire",
                buildJsonObject {
                    put("from", command.fromPin)
                    put("to", command.toPin)
                }
            )
            ScriptExecutionResult(outcome, formatNarrative(outcome))
        }
        is BenchCommand.Unwire -> {
            val key = command.wireRef.trim().uppercase().let { k ->
                if (k.all { it.isDigit() }) "W$k" else k
            }
            val resolvedId = wireNumbers[key] ?: command.wireRef
            val outcome = tools.execute("remove_wire", buildJsonObject { put("wire_id", resolvedId) })
            ScriptExecutionResult(outcome, formatNarrative(outcome))
        }
        is BenchCommand.Move -> {
            val outcome = tools.execute(
                "move_part",
                buildJsonObject {
                    put("instance", command.instanceId)
                    put("x", command.x)
                    put("y", command.y)
                }
            )
            ScriptExecutionResult(outcome, formatNarrative(outcome))
        }
        is BenchCommand.Remove -> {
            val outcome = tools.execute("remove_part", buildJsonObject { put("instance", command.instanceId) })
            ScriptExecutionResult(outcome, formatNarrative(outcome))
        }
        is BenchCommand.Highlight -> {
            val target = command.target.trim()
            val wireKey = target.uppercase()
            val outcome = when {
                target.contains('.') -> tools.execute("highlight_pin", buildJsonObject { put("pin", target) })
                wireKey in wireNumbers -> tools.execute("highlight_wire", buildJsonObject { put("wire_id", wireNumbers[wireKey]!!) })
                else -> tools.execute("highlight_part", buildJsonObject { put("instance", target) })
            }
            ScriptExecutionResult(outcome, formatNarrative(outcome))
        }
        BenchCommand.Unhighlight -> {
            val outcome = tools.execute("clear_highlight")
            ScriptExecutionResult(outcome, formatNarrative(outcome))
        }
        is BenchCommand.SetCode -> {
            val outcome = tools.execute(
                "set_code",
                buildJsonObject {
                    put("language", command.language.name.lowercase())
                    put("text", command.code)
                }
            )
            ScriptExecutionResult(outcome, formatNarrative(outcome))
        }
        is BenchCommand.Run -> {
            val outcome = tools.execute(
                "run",
                buildJsonObject { put("language", command.language.name.lowercase()) }
            )
            ScriptExecutionResult(outcome, formatNarrative(outcome), ranCode = outcome.ok)
        }
        BenchCommand.Stop -> {
            val outcome = tools.execute("stop")
            ScriptExecutionResult(outcome, formatNarrative(outcome))
        }
        is BenchCommand.ReadConsole -> {
            val args = buildJsonObject {
                command.lines?.let { put("lines", it) }
            }
            val outcome = tools.execute("read_console", args)
            val lines = (outcome.data as? JsonObject)?.get("lines") as? JsonArray
            val preview = lines?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?.takeLast(10)
                ?.joinToString(" | ")
                ?.takeIf { it.isNotBlank() }
            val narrative = if (preview != null) {
                "${outcome.announcement}: $preview"
            } else {
                outcome.announcement
            }
            ScriptExecutionResult(outcome, narrative, readConsole = true)
        }
        BenchCommand.ReadChecks -> {
            val outcome = tools.execute("read_checks")
            val findings = controller.snapshot().findings
            val detail = if (findings.isEmpty()) {
                ""
            } else {
                ": " + findings.take(6).joinToString("; ") { "[${it.severity}] ${it.message}" }
            }
            ScriptExecutionResult(outcome, outcome.announcement + detail, readChecks = true)
        }
    }
}

/**
 * PLACE tolerance:
 * 1. If the arg matches an existing instanceId on the bench -> no-op success ("<name> is already on the bench").
 * 2. If exact catalogue id -> place directly via `place_part`.
 * 3. If stripping trailing "-<digits>" yields a catalogue id -> place that via `place_part`.
 * 4. Anything else -> pass through to `place_part` for its normal unknown-part / RunLock failure.
 */
private fun executePlace(
    command: BenchCommand.Place,
    tools: AgentTools,
    controller: BenchController
): ScriptExecutionResult {
    val rawArg = command.partArg.trim()
    val existing = controller.currentProject().parts.firstOrNull { it.instanceId == rawArg }
    if (existing != null) {
        val msg = "${existing.instanceId} is already on the bench"
        return ScriptExecutionResult(ToolOutcome(ok = true, announcement = msg), msg)
    }

    val resolvedPartId = when {
        partById(rawArg) != null -> rawArg
        else -> {
            val stripped = TRAILING_INDEX_SUFFIX_REGEX.replace(rawArg, "")
            if (stripped != rawArg && partById(stripped) != null) stripped else rawArg
        }
    }

    val args = buildJsonObject {
        put("part_type", resolvedPartId)
        command.x?.let { put("x", it) }
        command.y?.let { put("y", it) }
    }
    val outcome = tools.execute("place_part", args)
    val narrative = if (outcome.ok) {
        val dataObj = outcome.data as? JsonObject
        val display = (dataObj?.get("displayName") as? JsonPrimitive)?.contentOrNull
        val inst = (dataObj?.get("instanceId") as? JsonPrimitive)?.contentOrNull
        if (display != null && inst != null) "Placed $display as $inst" else outcome.announcement
    } else {
        "Failed: ${outcome.announcement}"
    }
    return ScriptExecutionResult(outcome, narrative)
}

private fun formatNarrative(outcome: ToolOutcome): String =
    if (outcome.ok) outcome.announcement else "Failed: ${outcome.announcement}"

private fun countCodeLines(code: String): Int =
    if (code.isBlank()) 0 else code.lines().size

private const val MAX_RECENT_SUMMARY = 5
