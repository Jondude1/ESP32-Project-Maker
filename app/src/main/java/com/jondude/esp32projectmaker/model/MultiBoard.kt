package com.jondude.esp32projectmaker.model

import com.jondude.esp32projectmaker.data.ALL_BOARDS

const val MAIN_BENCH_ID = "main"

/** The project's benches; a legacy single-board project yields one synthesized "main" bench. */
fun Project.effectiveBenches(): List<BoardBench> =
    benches.ifEmpty {
        listOf(
            BoardBench(
                benchId = MAIN_BENCH_ID,
                name = ALL_BOARDS.firstOrNull { it.id == boardId }?.name ?: "Main board",
                boardId = boardId, boardX = boardX, boardY = boardY,
                parts = parts, wires = wires,
                microPythonCode = microPythonCode, arduinoCode = arduinoCode,
                arduinoLibraries = arduinoLibraries, layoutVersion = layoutVersion
            )
        )
    }

/** Flattened single-board view: the legacy fields are replaced by [bench]'s. Id/name stay the project's. */
fun Project.benchProject(bench: BoardBench): Project = copy(
    boardId = bench.boardId, boardX = bench.boardX, boardY = bench.boardY,
    parts = bench.parts, wires = bench.wires,
    microPythonCode = bench.microPythonCode, arduinoCode = bench.arduinoCode,
    arduinoLibraries = bench.arduinoLibraries, layoutVersion = bench.layoutVersion
)

fun Project.activeBenchProject(benchId: String): Project {
    val all = effectiveBenches()
    return benchProject(all.firstOrNull { it.benchId == benchId } ?: all.first())
}

/** Reads the legacy fields of a flattened project back into a bench. */
fun Project.toBench(benchId: String, name: String): BoardBench = BoardBench(
    benchId = benchId, name = name, boardId = boardId, boardX = boardX, boardY = boardY,
    parts = parts, wires = wires, microPythonCode = microPythonCode, arduinoCode = arduinoCode,
    arduinoLibraries = arduinoLibraries, layoutVersion = layoutVersion
)

/**
 * Writes [bench] back. A single-board project (no benches) edited as "main" stays single-board:
 * only the legacy fields change. Otherwise benches are materialised with [bench] replaced (or appended),
 * AND the replaced bench is mirrored into the legacy fields so stale readers (bench-pack v1 export,
 * firstBoot migration) see the bench that was last edited.
 */
fun Project.withBench(bench: BoardBench): Project {
    if (benches.isEmpty() && bench.benchId == MAIN_BENCH_ID) return benchProject(bench)
    val all = effectiveBenches()
    val next = if (all.any { it.benchId == bench.benchId }) all.map { if (it.benchId == bench.benchId) bench else it } else all + bench
    return benchProject(bench).copy(benches = next)
}
