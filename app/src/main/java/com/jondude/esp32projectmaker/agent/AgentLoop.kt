package com.jondude.esp32projectmaker.agent

import com.jondude.esp32projectmaker.benchcore.DEFAULT_BENCHCORE_LIBRARIES
import com.jondude.esp32projectmaker.benchcore.LibraryEntry

/**
 * Entries displayed in the Guide tab transcript.
 * Distinguishes what the user asked, what the guide said, what the app ACTUALLY executed
 * against the bench ([AgentDid]), and system/connectivity notes ([Note]).
 */
sealed interface TranscriptEntry {
    data class User(val text: String) : TranscriptEntry
    data class AgentSaid(val text: String) : TranscriptEntry
    data class AgentDid(val announcement: String, val ok: Boolean) : TranscriptEntry
    data class Note(val text: String) : TranscriptEntry
}

/** App-side turn classification so every Hermes prompt uses a direct writing assignment. */
enum class TurnMode {
    SCRIPT,
    QUESTION
}

private val BENCH_ACTION_VERB_REGEX = Regex(
    "\\b(add|place|wire|connect|remove|move|run|stop|set|make|build|blink|light|highlight|delete|change|swap|attach|plug|turn|show|help\\s+me\\s+build)\\b",
    RegexOption.IGNORE_CASE
)

/**
 * Classifies a user turn as [TurnMode.SCRIPT] when it contains any bench-action verb as a word
 * (case-insensitive), or [TurnMode.QUESTION] otherwise.
 */
fun classifyTurn(message: String): TurnMode =
    if (BENCH_ACTION_VERB_REGEX.containsMatchIn(message)) TurnMode.SCRIPT else TurnMode.QUESTION

/**
 * Multi-round orchestration loop over [HermesChatGateway] and [AgentTools] using the
 * empirically validated direct-assignment bench-script protocol:
 * - Every model call is a fresh single-user-message call (NO system message, NO history).
 * - App-side classification routes questions to shape 4 ([TurnMode.QUESTION]) with a
 *   `NEEDS BENCH SCRIPT` escape hatch, and bench requests to shape 1/2 ([TurnMode.SCRIPT])
 *   followed by a shape-3 summary round on `DONE` or after commands complete.
 * - Replies are parsed line by line into prose + bench-script commands executed in order
 *   through [AgentTools] (preserving RunLock, undo, and plain-language announcements).
 * - Home-stack detour replies are caught, retried once with a minimal prompt in the same
 *   direct framing, and never shown as [TranscriptEntry.AgentSaid].
 * - A bounded rolling session summary replaces conversation history on round 1.
 */
class AgentLoop(
    private val hermes: HermesChatGateway,
    private val tools: AgentTools,
    private val controller: BenchController,
    private val maxRounds: Int = DEFAULT_MAX_ROUNDS
) {
    private val sessionSummary = ArrayDeque<String>()

    /** Clears the rolling in-memory session summary. */
    fun clearHistory() {
        sessionSummary.clear()
    }

    /** Current rolling session summary entries (newest last). */
    fun sessionSummarySnapshot(): List<String> = sessionSummary.toList()

    /**
     * Runs one user turn (up to [maxRounds] model calls plus one summary round when scripts ran).
     * Emits each [TranscriptEntry] via [onEntry] as it happens so the UI stays live,
     * and returns all entries produced during the turn.
     */
    suspend fun sendUserMessage(
        userText: String,
        config: HermesConfig,
        supportedLibraries: List<LibraryEntry> = DEFAULT_BENCHCORE_LIBRARIES,
        onEntry: (TranscriptEntry) -> Unit = {}
    ): List<TranscriptEntry> {
        val produced = mutableListOf<TranscriptEntry>()
        fun emit(entry: TranscriptEntry) {
            produced += entry
            onEntry(entry)
        }

        val cleanedUser = userText.trim()
        if (cleanedUser.isEmpty()) return produced

        emit(TranscriptEntry.User(cleanedUser))

        val alreadyDone = mutableListOf<String>()
        val turnAnnouncements = mutableListOf<String>()
        var anyCommandExecuted = false
        var anyCommandAttempted = false
        var anyAgentSaid = false
        var includeConsoleNextRound = userAsksAboutOutput(cleanedUser)
        var includeAllChecksNextRound = false
        var roundsUsed = 0

        val initialMode = classifyTurn(cleanedUser)

        // Phase 1: QUESTION mode (shape 4) with NEEDS BENCH SCRIPT escape into SCRIPT mode.
        if (initialMode == TurnMode.QUESTION) {
            val formattedSnapshot = formatBenchSnapshot(
                snapshot = controller.snapshot(),
                includeConsole = includeConsoleNextRound,
                includeAllChecks = includeAllChecksNextRound
            )
            val prompt = buildBenchScriptPrompt(
                mode = TurnMode.QUESTION,
                round = 1,
                userMessage = cleanedUser,
                formattedSnapshot = formattedSnapshot,
                alreadyDone = emptyList(),
                sessionSummary = sessionSummary.toList(),
                supportedLibraries = supportedLibraries
            )

            val firstResponse = hermes.chat(config, listOf(ChatMessage("user", prompt)))
            if (!firstResponse.ok || firstResponse.content == null) {
                emit(TranscriptEntry.Note("Hermes error: ${firstResponse.error ?: "unreachable"}"))
                recordSessionSummary(cleanedUser, turnAnnouncements, anyAgentSaid)
                return produced
            }

            var reply = firstResponse.content
            if (hasDetourSignature(reply)) {
                val minimalPrompt = buildMinimalDetourRetryPrompt(
                    mode = TurnMode.QUESTION,
                    round = 1,
                    userMessage = cleanedUser,
                    formattedSnapshot = formattedSnapshot,
                    alreadyDone = emptyList()
                )
                val retryResponse = hermes.chat(config, listOf(ChatMessage("user", minimalPrompt)))
                if (!retryResponse.ok || retryResponse.content == null) {
                    emitDetourStoppedNote(anyCommandExecuted, ::emit)
                    recordSessionSummary(cleanedUser, turnAnnouncements, anyAgentSaid)
                    return produced
                }
                val retryReply = retryResponse.content
                if (retryReply.isBlank() || hasDetourSignature(retryReply)) {
                    emitDetourStoppedNote(anyCommandExecuted, ::emit)
                    recordSessionSummary(cleanedUser, turnAnnouncements, anyAgentSaid)
                    return produced
                }
                reply = retryReply
            }

            if (reply.isBlank()) {
                emit(TranscriptEntry.Note("The guide returned an empty reply. Please try again."))
                recordSessionSummary(cleanedUser, turnAnnouncements, anyAgentSaid)
                return produced
            }

            val qParsed = parseQuestionReply(reply)
            if (qParsed.prose.isNotBlank()) {
                emit(TranscriptEntry.AgentSaid(qParsed.prose))
                anyAgentSaid = true
            }
            if (!qParsed.needsBenchScript) {
                recordSessionSummary(cleanedUser, turnAnnouncements, anyAgentSaid)
                return produced
            }
            roundsUsed = 1
        }

        // Phase 2: SCRIPT mode (round 1 = shape 1, round >= 2 = shape 2).
        val maxScriptRounds = (maxRounds - roundsUsed).coerceAtLeast(1)
        var runSummary = false
        var aborted = false

        for (scriptRound in 1..maxScriptRounds) {
            val formattedSnapshot = formatBenchSnapshot(
                snapshot = controller.snapshot(),
                includeConsole = includeConsoleNextRound,
                includeAllChecks = includeAllChecksNextRound
            )
            val prompt = buildBenchScriptPrompt(
                mode = TurnMode.SCRIPT,
                round = scriptRound,
                userMessage = cleanedUser,
                formattedSnapshot = formattedSnapshot,
                alreadyDone = alreadyDone,
                sessionSummary = sessionSummary.toList(),
                supportedLibraries = supportedLibraries
            )

            // Fresh single-user-message call every time: NO system message, NO history.
            val firstResponse = hermes.chat(config, listOf(ChatMessage("user", prompt)))
            if (!firstResponse.ok || firstResponse.content == null) {
                emit(TranscriptEntry.Note("Hermes error: ${firstResponse.error ?: "unreachable"}"))
                aborted = true
                break
            }

            var reply = firstResponse.content
            var parsed = parseBenchScriptReply(reply)

            // Detour guard: retry the round ONCE with a minimal prompt in the same direct framing.
            if (!isDoneReply(reply) && isDetourReply(reply, parsed)) {
                val minimalPrompt = buildMinimalDetourRetryPrompt(
                    mode = TurnMode.SCRIPT,
                    round = scriptRound,
                    userMessage = cleanedUser,
                    formattedSnapshot = formattedSnapshot,
                    alreadyDone = alreadyDone
                )
                val retryResponse = hermes.chat(config, listOf(ChatMessage("user", minimalPrompt)))
                if (!retryResponse.ok || retryResponse.content == null) {
                    emitDetourStoppedNote(anyCommandExecuted, ::emit)
                    aborted = true
                    break
                }
                val retryReply = retryResponse.content
                val retryParsed = parseBenchScriptReply(retryReply)
                if (retryReply.isBlank() || (!isDoneReply(retryReply) && isDetourReply(retryReply, retryParsed))) {
                    emitDetourStoppedNote(anyCommandExecuted, ::emit)
                    aborted = true
                    break
                }
                reply = retryReply
                parsed = retryParsed
            }

            // Protocol word DONE -> proceed to one summary round (shape 3); never emit DONE as prose.
            if (isDoneReply(reply)) {
                runSummary = true
                break
            }

            if (reply.isBlank()) {
                if (anyCommandAttempted) {
                    runSummary = true
                } else if (!anyAgentSaid) {
                    emit(TranscriptEntry.Note("The guide returned an empty reply. Please try again."))
                }
                break
            }

            // Zero commands in this round:
            // - If an earlier round already executed >= 1 command -> go to summary round (shape 3).
            // - If round 1 produced zero commands and prose (not a detour) -> treat as final answer.
            if (parsed.totalCommandAttempts == 0) {
                if (anyCommandAttempted) {
                    runSummary = true
                } else {
                    val proseText = parsed.segments
                        .filterIsInstance<ReplySegment.Prose>()
                        .joinToString("\n\n") { it.text }
                        .trim()
                        .ifBlank { reply.trim() }
                    if (proseText.isNotEmpty()) {
                        emit(TranscriptEntry.AgentSaid(proseText))
                        anyAgentSaid = true
                    }
                }
                break
            }

            // Walk segments in reply order: emit prose and execute commands sequentially.
            var roundRanCode = false
            var roundReadConsole = false
            var roundReadChecks = false

            for (segment in parsed.segments) {
                when (segment) {
                    is ReplySegment.Prose -> {
                        if (segment.text.isNotBlank()) {
                            emit(TranscriptEntry.AgentSaid(segment.text))
                            anyAgentSaid = true
                        }
                    }
                    is ReplySegment.Command -> {
                        val result = executeBenchCommand(
                            command = segment.command,
                            tools = tools,
                            controller = controller,
                            wireNumbers = formattedSnapshot.wireNumbers
                        )
                        emit(TranscriptEntry.AgentDid(result.outcome.announcement, result.outcome.ok))
                        alreadyDone += result.narrativeLine
                        turnAnnouncements += result.outcome.announcement
                        if (result.outcome.ok) anyCommandExecuted = true
                        if (result.ranCode) roundRanCode = true
                        if (result.readConsole) roundReadConsole = true
                        if (result.readChecks) roundReadChecks = true
                    }
                    is ReplySegment.InvalidCommand -> {
                        val msg = "Could not use script line: '${segment.rawLine}' — ${segment.reason}"
                        emit(TranscriptEntry.AgentDid(msg, ok = false))
                        alreadyDone += "Failed: $msg"
                        turnAnnouncements += msg
                    }
                }
            }

            anyCommandAttempted = true
            includeConsoleNextRound = roundRanCode || roundReadConsole || userAsksAboutOutput(cleanedUser)
            includeAllChecksNextRound = roundReadChecks

            if (scriptRound == maxScriptRounds) {
                runSummary = true
            }
        }

        // Phase 3: Summary round (shape 3) after DONE or script completion.
        if (runSummary && !aborted) {
            val summarySnapshot = formatBenchSnapshot(
                snapshot = controller.snapshot(),
                includeConsole = includeConsoleNextRound,
                includeAllChecks = includeAllChecksNextRound
            )
            val summaryPrompt = buildSummaryPrompt(
                userMessage = cleanedUser,
                formattedSnapshot = summarySnapshot,
                alreadyDone = alreadyDone
            )
            val summaryResponse = hermes.chat(config, listOf(ChatMessage("user", summaryPrompt)))
            if (!summaryResponse.ok || summaryResponse.content == null) {
                emit(TranscriptEntry.Note("Hermes error: ${summaryResponse.error ?: "unreachable"}"))
            } else {
                var summaryText = summaryResponse.content
                if (hasDetourSignature(summaryText)) {
                    val retryPrompt = buildMinimalSummaryRetryPrompt(
                        userMessage = cleanedUser,
                        formattedSnapshot = summarySnapshot,
                        alreadyDone = alreadyDone
                    )
                    val retryResponse = hermes.chat(config, listOf(ChatMessage("user", retryPrompt)))
                    if (!retryResponse.ok || retryResponse.content == null ||
                        retryResponse.content.isBlank() || hasDetourSignature(retryResponse.content)
                    ) {
                        emitDetourStoppedNote(anyCommandExecuted, ::emit)
                        summaryText = ""
                    } else {
                        summaryText = retryResponse.content
                    }
                }
                val cleanedSummary = summaryText.trim()
                if (cleanedSummary.isNotEmpty()) {
                    emit(TranscriptEntry.AgentSaid(cleanedSummary))
                    anyAgentSaid = true
                }
            }
        }

        recordSessionSummary(cleanedUser, turnAnnouncements, anyAgentSaid)
        return produced
    }

    private fun emitDetourStoppedNote(anyCommandExecuted: Boolean, emit: (TranscriptEntry) -> Unit) {
        val text = if (!anyCommandExecuted) {
            DETOUR_NO_CHANGE_NOTE
        } else {
            DETOUR_PARTIAL_WORK_NOTE
        }
        emit(TranscriptEntry.Note(text))
    }

    private fun recordSessionSummary(
        userText: String,
        announcements: List<String>,
        anyAgentSaid: Boolean
    ) {
        if (announcements.isEmpty() && !anyAgentSaid) return
        val reqPart = userText.replace(Regex("\\s+"), " ").take(MAX_SUMMARY_REQUEST_CHARS)
        val entry = if (announcements.isNotEmpty()) {
            val actions = announcements.joinToString("; ").take(MAX_SUMMARY_ACTIONS_CHARS)
            "Jon asked: \"$reqPart\" -> $actions"
        } else {
            "Jon asked: \"$reqPart\" -> answered in prose"
        }
        if (sessionSummary.size >= MAX_SESSION_SUMMARY) {
            sessionSummary.removeFirst()
        }
        sessionSummary.addLast(entry)
    }

    companion object {
        const val DEFAULT_MAX_ROUNDS = 4
        const val MAX_SESSION_SUMMARY = 12
        const val DETOUR_NO_CHANGE_NOTE =
            "The guide lost the thread — its home-stack side answered instead of the bench guide. " +
                "Nothing was changed by that reply. Please try again."
        const val DETOUR_PARTIAL_WORK_NOTE =
            "The work so far stands, but the guide lost the thread and stopped answering. " +
                "Please try again if you need more changes."
        private const val MAX_SUMMARY_REQUEST_CHARS = 100
        private const val MAX_SUMMARY_ACTIONS_CHARS = 220
    }
}
