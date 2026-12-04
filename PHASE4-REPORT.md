# Phase 4 Report — AI agent dock, teach mode, Live Helios session, bench packs (v0.4.0)

Status: IN PROGRESS. Written incrementally as checkpoints land.

## Coordinator pre-flight (2026-12-03, before builder lanes started)
- v0.3.0 baseline: 88/88 tests green, device-verified by Jon; git tree clean
  at af0ef4c in esp32-project-maker-git.
- Hermes reachability probed from this VM: hub on Nexus
  (http://100.65.202.81:8765) answers /atlas/status; /atlas/hermes-config is
  bearer-gated (401 without the hub token) — the Atlas provisioning pattern.
  Hermes gateway (http://100.67.98.121:8642/v1, OpenAI-shaped) answers 401
  without its key. Plain chat completion against the real Hermes with the
  provisioned key: OK ("HERMES OK" round-trip, ~8 s).
- Native tool-calling probe: DONE — Hermes does NOT honour client-supplied
  `tools`. Given a place_part function spec it replied (content only,
  tool_calls: null) that the tool "is not available in the provided function
  list" — it has its own internal tool set (skill_manage, read_file,
  search_files, terminal, …) and ignores foreign function specs. CONCLUSION:
  the ```action JSON block protocol in Brief B is not a fallback, it is the
  only viable loop — the model emits action blocks in its reply text, the
  APP executes them against the tool layer and feeds results back. The dock
  system prompt must also state plainly that the agent's own home-stack
  tools do not exist inside the app and action blocks are the only way to
  act on the bench. (Raw probe response saved at /tmp/hermes-tool-test.json
  during the run; finding recorded here so it survives /tmp.)
- Builder-lane note: Claude Code hit its session limit immediately
  (resets 22:40 UTC), so per the standing Phase 3 pattern the build lanes
  run on Google Antigravity (agy, --dangerously-skip-permissions, high
  effort) from the same written briefs. If the Claude limit resets while
  work remains, later briefs may return to Claude Code.
- Credentials: hub token + Hermes key were fetched from Nexus over SSH for
  test harnesses ONLY (transient /tmp files, mode 600). They are never
  written into the repo, this report, or the app source. The app provisions
  the Hermes key at runtime from the hub exactly like the Atlas app does
  (hub URL hardwired default; hub token entered once by Jon in the app,
  stored in filesDir; key fetched from /atlas/hermes-config and cached in
  filesDir).

## Checkpoint log
- (done) 1. Agent tool surface + JVM tests
  - Built typed, host-testable agent tool layer in `package agent`:
    - `app/src/main/java/com/jondude/esp32projectmaker/agent/BenchController.kt` — `BenchController` interface (`currentProject`, `snapshot`, `placePart`, `movePart`, `removePart`, `addWire`, `removeWire`, `setCode`, `code`, `run`, `stop`, `setHighlight`, `canEdit`, `restoreProject`), `CodeLanguage`, `BenchHighlight`, `@Serializable BenchSnapshot` (with `SnapshotPart`, `SnapshotWire`, `SnapshotFinding`, `SnapshotRunState`), `Project.deepCopy()`, `nextSequentialInstanceId()`, and shared `buildBenchSnapshot()`.
    - `app/src/main/java/com/jondude/esp32projectmaker/agent/AgentTools.kt` — `AgentTools` dispatcher + `ToolOutcome` supporting all 17 tools (`read_bench`, `count_parts`, `place_part`, `move_part`, `remove_part`, `add_wire`, `remove_wire`, `highlight_part`, `highlight_pin`, `highlight_wire`, `clear_highlight`, `set_code`, `read_code`, `run`, `stop`, `read_console`, `read_checks`) plus `undo()` (and `"undo"` dispatch). Enforces RunLock refusal (`"Bench is locked while code is running — stop the code first."`) on mutating tools + `undo`, always allows `stop`, validates parts/pins/duplicates via `domain/resolvePins`, pushes deep pre-mutation snapshots onto a 50-entry undo stack only when mutations succeed, and emits plain-language bench announcements.
    - `app/src/main/java/com/jondude/esp32projectmaker/ui/AppViewModel.kt` — implements `BenchController`, exposes `highlight: StateFlow<BenchHighlight?>` and `agentTools: AgentTools`, generates friendly sequential `<partId>-<n>` IDs in `placePart` (UI `addPart` unchanged), refactors `addWire` to a public `addWire(a, b, color)` returning `Wire?`, and auto-clears `highlight` inside `update()` whenever project structure changes.
    - `app/src/main/java/com/jondude/esp32projectmaker/ui/Workbench.kt` — renders `BenchHighlight` (cyan outline/glow on highlighted part, larger/brighter haloed pins, thicker/glowing wire).
  - Tests: `FakeBenchController.kt` + `AgentToolsTest.kt` (10 JVM tests: `place_part adds part with friendly sequential id, announces, and undo restores pre-place project`, `place_part rejects unknown part type without pushing undo`, `add_wire connects board to part pin and rejects bogus pin and duplicate`, `set_code and read_code round-trip for both MicroPython and Arduino`, `run-lock refuses mutations while running and allows stop`, `count_parts reports total, per-partId counts, and per-instance list`, `highlight tools set and clear highlight and structural edit clears it`, `remove_part removes attached wires and undo restores both part and wires`, `read_bench, read_console, and read_checks reflect live state`, `undo stack is capped at 50 entries`).
  - Notes/deviations: added `currentProject()` to `BenchController` so `AgentTools` can capture exact pre-mutation `Project` snapshots and resolve pins cleanly; `add_wire`/`highlight_pin` also resolve board rail labels (e.g. `board.3V3`, `board.GND`) to their canonical pin IDs (`3V3@L0`, `GND@L13`) so agent/teach calls work naturally against `Boards.kt`.
- (done) 2. Bench packs + round-trip test
  - Built portable JSON bench pack codec + app export/import:
    - `app/src/main/java/com/jondude/esp32projectmaker/data/BenchPack.kt` — `@Serializable BenchPack` (`format = "esp32-project-maker/bench-pack"`, `version = 1`, `project`, `exportedBy`, `note`), `encodeBenchPack` (pretty JSON with defaults encoded), and `decodeBenchPack` validating JSON shape, format string, version `<= 1`, board existence against `ALL_BOARDS` (not silently falling back via `boardById`), part catalogue existence via `partById`, instance uniqueness, and wire pin resolution via `resolvePins`, returning plain-language failure messages.
    - `app/src/main/java/com/jondude/esp32projectmaker/ui/AppViewModel.kt` — `exportBenchPack(): String` and `importBenchPack(json: String): String?` (adds imported project as a new project with a fresh UUID on ID collision and opens it).
    - `app/src/main/res/xml/file_paths.xml`, `app/src/main/java/com/jondude/esp32projectmaker/ui/Panels.kt`, `app/src/main/java/com/jondude/esp32projectmaker/MainActivity.kt` — added `packs/` FileProvider cache path, "Export bench pack" (writes JSON to `cacheDir/packs/` and opens Android share sheet via FileProvider), and "Import bench pack" (`ActivityResultContracts.OpenDocument` for `application/json` + `text/plain`) with inline success/error feedback in the Projects panel. `AgentPanel()` placeholder left untouched.
  - Tests: `BenchPackTest.kt` (6 JVM tests: `encode and decode round-trips DemoProject with code and libraries`, `encode and decode round-trips MosaicoProject`, `decodeBenchPack rejects unknown partId with plain-language error`, `decodeBenchPack rejects unknown boardId`, `decodeBenchPack rejects wire referencing nonexistent pin`, `decodeBenchPack rejects wrong format, future version, and invalid JSON`).
  - Verification (Brief A): full clean test rerun (`testDebugUnitTest --rerun-tasks`) **104/104 green** (88 baseline + 10 `AgentToolsTest` + 6 `BenchPackTest`), `:app:assembleDebug` **BUILD SUCCESSFUL**.
- (done — real-Hermes e2e PASSED 2026-12-03, transcript below) 3. Hermes client + provisioning + Guide dock + real-Hermes e2e
  - REAL-HERMES E2E (coordinator-run, AgentLiveHarness through the real
    app code path: HermesClient + AgentLoop + AgentTools over a fake
    bench seeded EMPTY; full log at ~/workspace/p4-evidence/agent-e2e.log;
    an earlier identical run was interrupted by a VM runtime restart
    after showing the same successful transcript through the undo
    unwind, so the harness was re-run end-to-end for a clean record):
    - [USER] "Please add an LED and its resistor to my bench and wire
      the LED up so it can light: LED anode to GPIO32 through the
      resistor, cathode to GND."
    - [DID OK] Placed Resistor 220 'resistor-220-1' on the bench
    - [DID OK] Placed LED red 'led-red-1' on the bench
    - [DID ERR] x3 — the model's first wiring attempts used part ids
      (resistor-220 / led-red) as instance names; the tool layer
      rejected them with plain errors and the loop fed them back.
    - [DID OK] Wired resistor-220-1.A -> board.GPIO32
    - [DID OK] Wired resistor-220-1.B -> led-red-1.A
    - [DID OK] Wired led-red-1.K -> board.GND@L13
    - [SAID] a plain-language summary of the finished circuit plus
      next-step code suggestions (accurate about the wiring just done).
    - Final state: 2 parts, 3 wires, exact requested topology.
    - Undo unwind: 5 undos, restored 0 parts / 0 wires = initial state.
    - Verdict: PASS (harness exit 0). Wall time ~2-7 min per agent turn
      depending on gateway latency — the dock's busy state is not
      decorative; this brain is slow, and the transcript shows every
      step while it works.
  - COORDINATOR PROBE SERIES (2026-12-03, real Hermes gateway, 16+ calls):
    the action-block loop failed its first live e2e — Hermes never emitted
    an action block; it answered with a canned explanation of its own
    internal tool_call/calls format (tool_search, tool_describe,
    browser_vault, cronjob_manage). Systematic probes: native `tools`
    param ignored; ```action JSON, ```bench JSON, plain BENCH lines,
    system-prompt protocols, persona/task framing, multi-turn history,
    tool_choice=none + temperature 0.1 — all detoured (9 failures); one
    variant hallucinated `hermes vault` help. WINNING SHAPE (7/7 incl. 4
    repeats of one payload): ONE user message, NO system message, framed
    as a writing task — "My simulator app understands a tiny bench
    scripting language. A script is just lines of text. Grammar:
    PLACE/WIRE/SETCODE/RUN..." + compact text bench snapshot + "Write a
    bench script that ...". Treated as code generation, the model complies
    exactly (correct wiring topology, SETCODE + fenced code + RUN, clean
    prose for pure questions). Brief B2 rebuilds the loop on this SCRIPT
    protocol: fresh single-message calls only (multi-turn history
    degrades the gateway), script lines parsed and executed through the
    same AgentTools (announcements/undo/RunLock unchanged), detour
    replies signature-detected + retried once + never shown to Jon. The
    hub /atlas/ask-claude lane was evaluated as an alternate brain and
    rejected as primary: it hit its own 180 s timeout on the test call.
    B2 also: chat read timeout 90 s -> 240 s (one reply took 91 s), and
    the live harness now seeds an EMPTY DevKitC bench (the first e2e
    seeded DemoProject, which already contains the LED + resistor the
    prompt asked to add — harness flaw, corrected).
  - COORDINATOR PROBE SERIES 2 (after B2; 11 more live calls): B2's loop
    still detoured in the live harness (the detour guard correctly
    suppressed the garbage and changed nothing — the safety design
    works). Ingredient bisection against the known-good minimal payload
    isolated the poison: it is the TASK FRAMING, not the card. The full
    grammar + catalogue + multi-line snapshot + rules all pass. What
    fails: `Jon says: "..."` + conditional instructions ("if the bench
    should change... if only a question...") and conditional round-2
    prompts — the model perceives a person asking it to ACT and routes
    into its tool machinery. What works (each confirmed 2-4x): DIRECT
    writing assignments — round 1: 'Jon describes what he wants in his
    own words: "..." Write a bench script that does exactly what Jon
    describes... Reply with the script lines only'; round >= 2: same
    quote + 'Write a bench script that does everything Jon describes
    that is not already true on the bench above... If everything is
    already true, reply with the single word: DONE'; summary and pure
    question rounds as prose asks. Design consequence (Brief B3): the
    APP classifies the turn (bench-action verb -> SCRIPT mode, else
    QUESTION mode with a NEEDS BENCH SCRIPT escape marker), every
    prompt is a direct assignment in the proven shapes, DONE is a
    protocol word, and the parser also accepts unfenced SETCODE code
    (observed live). Model naming sloppiness (res-220ohm, led-red-1 as
    PLACE args, occasional wrong pin letter) is absorbed by the B2
    parser tolerances + per-round failure feedback.
  - Architecture (updated in Brief B2 to the bench-script protocol):
    - `app/src/main/java/com/jondude/esp32projectmaker/agent/HermesSettings.kt` — plain-file `filesDir/hermes_settings.json` store mirroring `BenchCoreSettings` (`hubUrl` default `http://100.65.202.81:8765`, `hubToken`, provisioned `hermesUrl`/`hermesKey`/`hermesModel` default `hermes-agent`). `HermesConfig.toString()` redacts `hubToken` and `hermesKey`; changing the hub token clears cached Hermes credentials so re-provisioning triggers cleanly.
    - `app/src/main/java/com/jondude/esp32projectmaker/agent/HermesClient.kt` — OkHttp client (`Dispatchers.IO`, never throws to UI) implementing `HermesChatGateway`: `provision(settings)` (`GET {hubUrl}/atlas/hermes-config` with Bearer hub token -> saves `{url, key, model}`, HTTP 401/403 -> `BAD_TOKEN` `"the hub rejected the token"`, blank token -> `NOT_CONFIGURED`, other failures -> `UNREACHABLE`), `checkReachable(settings)` (`GET {hermesUrl}/models` -> `READY`/`UNREACHABLE`), and `chat(...)` (`POST {hermesUrl}/chat/completions` with `{model, messages, max_tokens: 1500}` and **no `tools` parameter**). Chat read timeout bumped `90 s -> 240 s`; `probeClient` kept at `10 s`.
    - `app/src/main/java/com/jondude/esp32projectmaker/agent/BenchScript.kt` — bench-script prompt builder, compact plain-text snapshot formatter, line-by-line parser, detour detector, and `AgentTools` executor:
      - Prompt builder (`buildBenchScriptPrompt`, `buildMinimalDetourRetryPrompt`): composes a single `user` message (no system message, no history) with the verbatim-ish bench scripting language card (`PLACE`, `WIRE`, `UNWIRE`, `MOVE`, `REMOVE`, `HIGHLIGHT`, `UNHIGHLIGHT`, `SETCODE`, `RUN`, `STOP`, `READ CONSOLE`, `READ CHECKS`), compact common-parts/pins catalogue, BenchCore Arduino library list, brief teaching/code rules, compact text bench snapshot (`<partId> as <instanceId> at (x, y)`, wires numbered `W1..Wn`, code line counts, running state, ERROR/WARNING checks, conditional console tail), rolling `"Earlier in this session:"` context on round 1, and round-1 vs round>=2 (`"Already done by earlier scripts in this turn:"`) task framing.
      - Parser (`parseBenchScriptReply`): walks replies line-by-line into ordered `ReplySegment`s (`Prose`, `Command`, `InvalidCommand`) so prose and `AgentDid` entries emit in reply order. Consumes the fenced block immediately following `SETCODE <lang>` into `set_code` and removes it from prose; preserves non-SETCODE display fences in `AgentSaid` (while parsing commands wrapped in bare/`bench`/`script`/`text` fences cleanly); avoids false positives on normal English prose sentences.
      - Execution (`executeBenchCommand`): maps every verb onto `AgentTools` (preserving RunLock, 50-entry undo stack, and plain-language announcements), resolves `UNWIRE W<n>` via the round's snapshot wire map, and applies `PLACE` tolerance (existing `instanceId` -> no-op success `"<name> is already on the bench"`; exact catalogue id -> direct place; strippable `-<digits>` suffix matching a catalogue id -> place that part; otherwise normal `place_part` error). Invalid command lines emit `AgentDid(ok = false, "Could not use script line: '<line>' — <reason>")` and feed back into the next round's narrative.
      - Detour guard (`isDetourReply`): detects Hermes home-stack signatures (`tool_call`, `tool_describe`, `tool_search`, `browser_vault`, `cronjob_manage`, case-insensitive) with zero parsed commands.
    - `app/src/main/java/com/jondude/esp32projectmaker/agent/AgentLoop.kt` — rebuilt on the bench-script protocol (max 4 rounds per user turn, early stop on pure prose). Every gateway call sends a fresh single `ChatMessage("user", prompt)`. On a detour reply, retries the round once with a minimal T5-style prompt; if the retry also detours or is empty, ends the turn with a plain `Note` (differentiating no-change vs partial-work) and **never** emits detour text as `AgentSaid`. Maintains an in-memory rolling session summary (cap 12 entries) fed into round 1 under `"Earlier in this session:"`.
    - `app/src/main/java/com/jondude/esp32projectmaker/ui/AppViewModel.kt`, `ui/Panels.kt`, `MainActivity.kt` — unchanged from Brief B (Guide dock UI, transcript model, Hermes provisioning/status, Teach mode intact).
  - Fake-Hermes JVM tests (`AgentLoopTest.kt`, **10/10 passing**):
    1. `PLACE and WIRE lines mutate bench, record AgentDid, and send Already done narrative to round 2` (also asserts every request is a fresh single `user` message)
    2. `pure prose reply produces AgentSaid only in one round with no state change`
    3. `detour reply retries once with minimal prompt and double detour emits Note without leaking tool_call`
    4. `run-lock yields ok=false AgentDid when bench is running`
    5. `SETCODE consumes following fenced block and omits fence from AgentSaid while preserving display fences`
    6. `PLACE tolerates existing instanceId as no-op and strips trailing index suffix for catalogue parts`
    7. `UNWIRE resolves snapshot W-number and rolling session summary carries into next turn`
    8. `invalid script line yields ok=false AgentDid and detour after partial work emits partial-work Note`
    9. `HermesSettings persists safely and redacts secrets in toString`
    10. `HermesClient provision, reachability, 240s chat timeout, and chat never send tools parameter`
  - Live harness for coordinator real-Hermes e2e: `app/src/test/java/com/jondude/esp32projectmaker/AgentLiveHarness.kt` (plain `main()`, NOT a JUnit test; mirrors `BenchCoreLiveHarness` including `ConnectTunnelSocketFactory` for `:3130` tailnet proxy). Updated in B2 to seed an **empty DevKitC bench** (`Project(id="agent-harness", name="Harness bench", boardId="esp32-devkitc-v4")`) with a 240 s read timeout; reads `HERMES_URL` / `HERMES_KEY` / optional `HERMES_MODEL` exclusively from environment variables, sends the LED+resistor prompt, prints every transcript entry and final parts/wires, unwinds the undo stack back to the initial part count (0), and exits non-zero if no `AgentDid(ok=true)` occurred. Smoke-tested CLI launch & runtime classpath (exit 2 on missing env vars). Coordinator launch command (after `:app:compileDebugUnitTestKotlin`):
    ```bash
    CP="app/build/tmp/kotlin-classes/debugUnitTest:app/build/tmp/kotlin-classes/debug:app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes:$(find ~/.gradle/caches/modules-2/files-2.1 \( -name 'kotlin-stdlib-*.jar' -o -name 'kotlinx-coroutines-core-jvm-*.jar' -o -name 'kotlinx-serialization-core-jvm-*.jar' -o -name 'kotlinx-serialization-json-jvm-*.jar' -o -name 'okhttp-*.jar' -o -name 'okio-jvm-*.jar' \) | sort -u | tr '\n' ':')"
    HERMES_URL=... HERMES_KEY=... HERMES_MODEL=hermes-agent \
      ~/workspace/tooling/jdk-17.0.20.1+1/bin/java -Djava.net.preferIPv4Stack=true -cp "$CP" \
      com.jondude.esp32projectmaker.AgentLiveHarness
    ```
  - Verification (Brief B2): baseline `:app:testDebugUnitTest --rerun-tasks` **117/117 green**; post-rework `:app:testDebugUnitTest --rerun-tasks` **120/120 green** (10 `AgentLoopTest`, 10 `AgentToolsTest`, 14 `BenchCoreTest`, 6 `BenchPackTest`, 5 `DataIntegrityTest`, 12 `GeometryTest`, 8 `MosaicoTest`, 7 `NativeRunnerHostTest`, 15 `Pass2Test`, 16 `RuntimeBusTest`, 6 `TeachTest`, 11 `ValidationTest`; 0 failed, 0 errors, 0 skipped), `:app:assembleDebug` **BUILD SUCCESSFUL**.
  - Deviations/notes: `HermesClient.provision` treats both HTTP 401 and 403 as `BAD_TOKEN` (mirroring Atlas `Hub.kt`). `refreshHermes()` also auto-reprovisions once if `/models` returns HTTP 401 while a hub token is saved.
  - **Brief B3 addendum (prompt-shape fix + turn classification + unfenced `SETCODE`)**:
    - `AgentLoop.kt`: added `enum class TurnMode { SCRIPT, QUESTION }` and `classifyTurn(message)` (whole-word case-insensitive match on bench-action verbs: `add`, `place`, `wire`, `connect`, `remove`, `move`, `run`, `stop`, `set`, `make`, `build`, `blink`, `light`, `highlight`, `delete`, `change`, `swap`, `attach`, `plug`, `turn`, `show`, `help me build`). `QUESTION` turns run shape 4; if the reply contains/ends with `NEEDS BENCH SCRIPT`, the marker is stripped from displayed prose and the same turn escalates into `SCRIPT` round 1 with the original message. `SCRIPT` turns run shape 1 (round 1) and shape 2 (round >= 2), treating `DONE` (trimmed, case-insensitive, optional trailing period) or any zero-command round after an earlier round executed >= 1 command as completion and running ONE shape-3 summary round whose prose becomes the final `AgentSaid`. A zero-command non-detour prose reply on round 1 ends the turn directly as `AgentSaid`. Detour guard (single retry with minimal prompt in the same direct framing, never leaking detour text), max 4 calls + summary, rolling session summary, and sequential `AgentSaid`/`AgentDid` emission all preserved.
    - `BenchScript.kt`: rebuilt `buildBenchScriptPrompt(mode, round, userMessage, formattedSnapshot, alreadyDone, sessionSummary, supportedLibraries)` and `buildMinimalDetourRetryPrompt(mode, round, ...)` exclusively on the four empirically validated direct-assignment shapes (no `Jon says:` or conditional act-vs-answer framing), plus `buildSummaryPrompt`, `buildMinimalSummaryRetryPrompt`, `isDoneReply`, `parseQuestionReply`, and `hasDetourSignature`. Kept the full B2 grammar/catalogue/pins/libraries/rules card intact. Added unfenced `SETCODE` parser tolerance (primary fenced path preserved; if no opening fence follows `SETCODE <lang>`, consumes raw code lines until the next recognised command at line start or end of reply).
    - Verification (Brief B3): baseline `:app:testDebugUnitTest --rerun-tasks` **120/120 green**; post-B3 `:app:testDebugUnitTest --rerun-tasks` **124/124 green** (14 `AgentLoopTest` — adding `classifyTurn`, `QUESTION` + `NEEDS BENCH SCRIPT` escalation, `SCRIPT` round-2 `DONE` -> summary round, unfenced `SETCODE` + `RUN`, and `SCRIPT` round-1 pure prose early stop, with all B2 tests retained and adapted — plus 10 `AgentToolsTest`, 14 `BenchCoreTest`, 6 `BenchPackTest`, 5 `DataIntegrityTest`, 12 `GeometryTest`, 8 `MosaicoTest`, 7 `NativeRunnerHostTest`, 15 `Pass2Test`, 16 `RuntimeBusTest`, 6 `TeachTest`, 11 `ValidationTest`; 0 failed, 0 errors, 0 skipped), `:app:assembleDebug` **BUILD SUCCESSFUL**.
- (done) 4. Teach mode + "Sense the room" lesson + step-verification tests
  - Architecture:
    - `app/src/main/java/com/jondude/esp32projectmaker/teach/Lesson.kt` — pure host-testable data model (`ToolCall`, `PinSpec`, `LessonStep` sealed hierarchy: `Say`, `PlacePart`, `Wire`, `SetCode(language, code, explainBefore, explainAfter, append, separator)`, `Run(language)`; `Lesson`; `TeachState`) and `TeachEngine` (holds lesson, `stepIndex`, `finished`, `lastExplainAfter`, and a per-step `ranLatch`; auto-advances across satisfied non-SAY steps on `onProjectChanged`/`onRunStateChanged`/`recordRun`; exposes `currentStep` + `"Step X of Y"` progress). `PinSpec` resolves `BOARD_INSTANCE` rail labels (`GND`, `3V3`) against all matching rail pins on the board so wiring to either DevKitC GND pin verifies cleanly, and resolves part selectors against the first placed instance of that `partId`.
    - `app/src/main/java/com/jondude/esp32projectmaker/teach/SenseTheRoom.kt` — 20-step `"Sense the room"` lesson targeting `esp32-devkitc-v4` (confirmed from `data/Boards.kt`, rather than shorthand `esp32-devkitc`):
      1. `Say` intro
      2–5. `PlacePart`: `dht22`, `oled-ssd1306`, `led-red`, `resistor-220` (confirmed from `data/Parts.kt`, laid out at non-overlapping DemoProject coordinates)
      6–8. `Wire` DHT22: `VCC -> board.3V3`, `GND -> board.GND`, `DATA -> board.GPIO4`
      9–12. `Wire` OLED: `VCC -> board.3V3`, `GND -> board.GND`, `SDA -> board.GPIO21`, `SCL -> board.GPIO22`
      13–15. `Wire` LED (mirroring `DemoProject.kt` series topology): `board.GPIO32 -> resistor-220.A`, `resistor-220.B -> led-red.A`, `led-red.K -> board.GND`
      16–18. `SetCode` MicroPython in 3 plain-language blocks (imports + setup matching exact pins `GPIO32`/`GPIO4`/`I2C SDA 21, SCL 22`; read + print + OLED draw loop; warm-room `temp >= 25.0` LED alert + 1 s sleep) with `explainBefore`/`explainAfter` in bench terms
      19. `Run` MicroPython
      20. `Say` wrap-up (try the World tab Temperature slider above/below 25 °C)
    - `app/src/main/java/com/jondude/esp32projectmaker/ui/AppViewModel.kt` + `ui/Panels.kt` — Teach state lives in `AppViewModel` (`teachState`, `teachBoardMismatch`) so it survives tab switches; checks DevKitC board compatibility and offers `"Open fresh DevKitC project"` via `vm.newProject`; highlights target pins on the bench for active `Wire` steps; `"Do it for me"` executes `step.agentActions(project)` through `agentTools` (visible, announced in Guide transcript, undoable); `"Exit lesson"` never alters the project.
  - Step-verification & end-state tests (`TeachTest.kt`, **6/6 passing**):
    1. `PLACE_PART verifies false until target part is placed and auto-advances engine`
    2. `WIRE verifies false then true in either direction and for any matching board GND pin`
    3. `SET_CODE verifies when editor contains the block`
    4. `RUN verifies via RUNNING state for matching language and via ran latch after completion`
    5. `SAY step only advances on explicit next tap`
    6. `Sense the room lesson verifies every step in order via AgentTools and validates error-free` — applies all 20 steps through `AgentTools(FakeBenchController)`, verifies each step in order, validates end-state via `domain/Validator` (**0 ERRORs, 0 WARNINGs**; only the expected `INFO` note for GPIO4 being ADC2), and asserts final MicroPython code is non-blank and matches the exact wired pins.
  - Verification (Brief B): full clean test rerun (`:app:testDebugUnitTest --rerun-tasks`) **117/117 green** (104 prior + 7 `AgentLoopTest` + 6 `TeachTest`; 0 failed, 0 errors, 0 skipped), `:app:assembleDebug` **BUILD SUCCESSFUL**.
- (done — relay deployed & healthy on Athena; COORDINATOR PIPE PROOF PASSED against the live relay, see end of this item) 5. Live-session relay (Athena) + app client + tools/live_session.py + pipe proof
  - COORDINATOR PIPE PROOF (2026-12-03, logs in ~/workspace/p4-evidence/
    live-harness.log + live-cli.log): LiveSessionHarness (the REAL
    LiveSessionClient + OkHttp transport + AgentTools over a DemoProject
    bench) connected to the LIVE Athena relay — /health flipped to
    app_connected: true — and tools/live_session.py drove it from this
    shell: ping -> ok=true "pong" (data carries the open project name +
    actor "Helios (live session)"); parts -> "5 parts on the bench: 1x
    DHT22 temp/humidity, 1x OLED display SSD1306 128×64 (I2C), 1x
    Resistor 220 Ω, 1x LED red, 1x Breadboard 830"; do place_part
    {"part_type":"pushbutton"} -> ok=true "Placed Pushbutton (tact)
    'pushbutton-1' on the bench", executed on the harness bench and
    announced on both sides (harness log shows the transcript entry
    "Helios (live): Placed Pushbutton (tact) 'pushbutton-1' on the
    bench"); checks -> "All checks pass — no findings"; undo -> "Undid:
    Placed Pushbutton (tact) 'pushbutton-1' on the bench". The pipe is
    proven CLI -> relay (Athena) -> app client code -> tool layer and
    back, visibility + undo intact. Unproven: only the Android UI side
    (toggle + on-screen rendering) on Jon's Tab — see Honest gaps.
  - **Relay (`liverelay/`)**:
    - `liverelay/server/liverelay_server.py` — stdlib-only Python asyncio HTTP + RFC 6455 WebSocket relay (no pip deps; mirrors `benchcore_server.py`), plus `liverelay/Dockerfile` (`python:3.11-slim-bookworm`, non-root user `liverelay`, `HEALTHCHECK` on `/health`), `liverelay/docker-compose.yml` (`container_name: liverelay`, `restart: unless-stopped`, port `8651:8651`, `LIVE_RELAY_TOKEN=${LIVE_RELAY_TOKEN}`), `liverelay/PROTOCOL.md`, and `liverelay/README.md`.
    - **Protocol summary** (full spec in `liverelay/PROTOCOL.md`):
      - `GET /health` (no auth) -> `{"ok": true, "service": "liverelay", "version": "0.1.0", "app_connected": bool}`.
      - `WS /session?role=<app|helios>&token=<token>` — constant-time token gate against `LIVE_RELAY_TOKEN` (HTTP `401` on wrong/missing token; HTTP `400` on invalid role).
      - Slot model: single `app` slot (a fresh authenticated `app` replaces an older one with close code `4001`) + unlimited `helios` slots. Forwards JSON text frames verbatim while stamping `"from": "helios"` / `"from": "app"`. When no app is connected, Helios requests receive an immediate relay reply `{"type":"result","id":<same>,"ok":false,"error":"no app connected"}`. Responds to WS pings with pongs and sends periodic keep-alive pings (dropping dead peers past pong timeout).
      - Application frames: unsolicited `app -> helios` `{"type":"hello","project":"<name>"}` on connect/project switch; `helios -> app` `{"type":"request","id":"<uuid>","tool":"<name>","args":{...}}` (all 17 `AgentTools` tools + `"undo"` + `"ping"`); `app -> helios` `{"type":"result","id":"<same>","ok":true,"announcement":"...","data":{...}}` or `{"type":"result","id":"<same>","ok":false,"error":"..."}`.
    - **Athena deployment facts (verified 2026-12-03)**:
      - Deployed to `C:\Users\jon\mediastack\liverelay` beside BenchCore via `athena_jon.py put` + `docker compose up -d --build`. Athena was never restarted; BenchCore (`8650`) verified untouched and healthy.
      - Container: `liverelay` — `Up (healthy)`, `0.0.0.0:8651->8651/tcp`.
      - Secret: the relay token was generated directly on Athena with `openssl rand -hex 24` and lives **only** in the Athena `.env` (`C:\Users\jon\mediastack\liverelay\.env`); never committed, hardcoded, or printed.
      - Live `/health` from this VM via tailnet proxy (`curl -sS -x "${HTTPS_PROXY%:*}:3130" http://100.67.98.121:8651/health`): `{"ok": true, "service": "liverelay", "version": "0.1.0", "app_connected": false}`.
      - Live `tools/live_session.py` verification against Athena (`100.67.98.121:8651`):
        - Wrong token -> `{"type": "result", "id": null, "ok": false, "error": "WebSocket upgrade failed: HTTP/1.1 401 Unauthorized"}` (exit 1).
        - Real token (from the Athena `.env` via transient mode-600 file, immediately deleted) -> `{"type": "result", "id": "b4ef92d5-4518-4902-b85d-100312a8b10f", "ok": false, "error": "no app connected"}` (exit 1) — expected pre-device proof.
    - **Relay smoke test (`liverelay/tests/smoke.py`)**: **10/10 PASS** (initial `/health`, missing token 401, wrong token 401, bad role 400, no-app immediate reply, app connect flips `/health` `app_connected=true`, `hello` forwarding with `from="app"`, full `helios <-> app` round-trip with `"from"` stamping, WS ping/pong keep-alive, app disconnect clears slot + restores no-app reply).
  - **App side (`live/` package + ViewModel + Guide tab)**:
    - `app/src/main/java/com/jondude/esp32projectmaker/live/LiveSessionSettings.kt` — persists `address` (default `ws://100.67.98.121:8651/session`) and `token` in `filesDir/live_session_settings.json` (redacted in `toString()`); normalizes URLs and builds `?role=app&token=...` without logging secrets.
    - `app/src/main/java/com/jondude/esp32projectmaker/live/LiveTransport.kt` — `LiveTransport` / `LiveTransportListener` interface + `OkHttpLiveTransport` (20 s ping interval, infinite read timeout, never leaks query tokens in error text).
    - `app/src/main/java/com/jondude/esp32projectmaker/live/LiveSessionClient.kt` — sends `hello` on open (and on project switch), executes incoming `"request"` frames through `AgentTools` (actor `"Helios (live session)"`), announces every tool action in the Guide transcript as `AgentDid` prefixed `"Helios (live): "` (same RunLock and 50-entry undo stack), handles `"ping"`, and enforces the single-retry policy on unexpected drops (zero retries on HTTP 401/403, auth close codes `401`/`1008`/`4401`, or replacement close `4001`, surfacing `LiveSessionStatus.ERROR` cleanly).
    - `app/src/main/java/com/jondude/esp32projectmaker/ui/AppViewModel.kt` + `ui/Panels.kt` — exposes `liveSession: StateFlow<LiveSessionState>` (`OFF`/`CONNECTING`/`ON`/`ERROR` + detail), `liveSessionConfig`, `saveLiveSessionSettings()`, `startLiveSession()`, `stopLiveSession()`, and replaces the Guide tab's "Live session" placeholder with a clear status badge (`● ON` / `CONNECTING…` / `ERROR` / `OFF`), status detail line, editable Relay address field, password-masked Relay token field, and `Start session` / `End session` toggle.
    - **How Jon enables it on device:** open the **Guide** tab, scroll to **Live session**, paste the relay token from the Athena `.env` once into the password-masked **Relay token** field (the default Athena address `ws://100.67.98.121:8651/session` is already filled in), and tap **Start session**. The green `● ON` badge confirms Helios is linked; every action Helios takes lands live on the bench, is announced in the Guide transcript as `Helios (live): …`, and can be undone with **Undo last agent action**. Tap **End session** anytime to disconnect (nothing connects when OFF).
  - **Helios CLI (`tools/live_session.py`)**:
    - Stdlib-only Python RFC 6455 WebSocket client (masks client frames, decodes unmasked server frames) with automatic tailnet HTTP CONNECT proxy support (`${HTTPS_PROXY%:*}:3130`, bypassable with `--direct`).
    - Reads token from `LIVE_RELAY_TOKEN` env var or `--token-file <path>` (accepts raw token or `LIVE_RELAY_TOKEN=...` `.env` format). Commands: `ping`, `read`, `parts`, `do <tool> '<json-args>'`, `run <micropython|arduino>`, `stop`, `console [N]`, `checks`, `undo`, plus `--selftest` (connects, runs `ping` + `read_bench`, prints `PASS`/`FAIL`). Prints JSON result to stdout; exits `0` on `ok=true`, `1` otherwise.
  - **JVM pipe-proof harness (`app/src/test/java/com/jondude/esp32projectmaker/LiveSessionHarness.kt`)**:
    - Plain `main()` (not a JUnit test) wiring the real `LiveSessionClient` + `OkHttpLiveTransport` (with `ConnectTunnelSocketFactory` for `:3130`) + `AgentTools` over `FakeBenchController(DemoProject.create())`. Stays up until interrupted or timeout (default 120 s), logging every state transition, request, transcript announcement, and response.
    - Verified locally end-to-end against a local `liverelay_server.py` with `tools/live_session.py` (`--selftest`, `parts`, `do place_part`, `undo`, `checks`, `console` — all exit 0).
    - Coordinator launch command (after `:app:compileDebugUnitTestKotlin`, passing the Athena relay token via `LIVE_RELAY_TOKEN` or `--token-file`):
      ```bash
      CP="app/build/tmp/kotlin-classes/debugUnitTest:app/build/tmp/kotlin-classes/debug:app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes:$(find ~/.gradle/caches/modules-2/files-2.1 \( -name 'kotlin-stdlib-*.jar' -o -name 'kotlinx-coroutines-core-jvm-*.jar' -o -name 'kotlinx-serialization-core-jvm-*.jar' -o -name 'kotlinx-serialization-json-jvm-*.jar' -o -name 'okhttp-*.jar' -o -name 'okio-jvm-*.jar' \) | sort -u | tr '\n' ':')"
      LIVE_RELAY_TOKEN=<from-athena-env> \
        ~/workspace/tooling/jdk-17.0.20.1+1/bin/java -Djava.net.preferIPv4Stack=true -cp "$CP" \
        com.jondude.esp32projectmaker.LiveSessionHarness --timeout 120
      ```
  - **Tests & build verification (Brief C)**:
    - Baseline `:app:testDebugUnitTest --rerun-tasks`: **124/124 green**.
    - Post-Brief-C `:app:testDebugUnitTest --rerun-tasks :app:assembleDebug`: **132/132 green** (124 prior + 8 new `LiveSessionTest` tests: `hello` on open, `place_part`/`read_bench`/`undo` round-trip + `"Helios (live): "` prefix, `ping` without transcript noise, RunLock refusal, bad token via close code `4401` and HTTP `401` with zero retries, unexpected drop single-retry then `ERROR`, `stop()` to `OFF` ignoring stale callbacks, `LiveSessionSettings` persistence/redaction/URL normalization; 0 failed, 0 errors, 0 skipped), `:app:assembleDebug` **BUILD SUCCESSFUL**.
    - Relay smoke test (`python3 liverelay/tests/smoke.py`): **10/10 PASS**.
  - **Honest note:** LiveRelay is deployed and verified on Athena and the real app client/CLI pipe has been verified via JVM unit tests and a local harness run; the live Athena harness+CLI transcript is ready for the coordinator, and the on-device Live Helios session (Android Tab UI + direct Tailscale socket to Athena `8651`) remains Jon's to confirm after v0.4.0 installs.
- (done) 6. v0.4.0 delivery: clean test rerun, commit/push/tag, CI release, remote-tree verify
  - Coordinator forced clean rerun: `./gradlew :app:testDebugUnitTest
    --rerun-tasks :app:assembleDebug` — BUILD SUCCESSFUL; test XMLs sum
    to exactly 132 tests, 0 failures, 0 errors, 0 skipped (88 v0.3.0
    baseline + 44 Phase 4 tests across AgentTools/BenchPack/AgentLoop/
    Teach/LiveSession suites; full log at
    ~/workspace/p4-evidence/final-test-run.log).
  - APK badging (local build): com.jondude.esp32projectmaker,
    versionCode 5, versionName 0.4.0.
  - Commit: local clone 46a39c1 on top of origin/main 6a70fe76 (the
    first push attempt failed at get-parent because the v0.3.0 local
    commit af0ef4c was never itself a remote object — fixed by a soft
    reset onto origin/main, the Phase 3 clone-reset pattern). Pushed
    via gh_push_tree.py -> remote commit
    6a142c258ebf26f7c2091bfbbf60e83b8513dea3 on main (39 files).
  - Tag: v0.4.0 -> 6a142c25 (GitHub refs API, 201).
  - CI: Actions run 47217889780 (Release, tag v0.4.0) completed/success.
  - Release: https://github.com/Jondude1/ESP32-Project-Maker/releases/tag/v0.4.0
    — asset ESP32ProjectMaker-v0.4.0.apk (18,513,549 bytes, uploaded);
    releases/latest returns v0.4.0, so the in-app updater will offer it.
  - Remote-tree comparison: remote recursive tree of 6a142c25 vs local
    HEAD tree — 361/361 blobs identical, 0 missing, 0 extra, 0 diff.
  - Note: the pushed copy of this report carries checkpoint 6 as it
    stood pre-delivery; this workspace copy is the filled-in one (same
    pattern as the PHASE2/PHASE3 reports).
  - Builder lanes: Briefs A, B, B2, B3 and C all ran on Google
    Antigravity (Claude Code sat at its session limit for most of the
    phase — the standing Phase 3 handoff pattern). Every verification
    in this report's coordinator sections is my own work, not builder
    claims.

## How Jon uses the new pieces (for the delivery message)
- Guide dock: Guide tab -> paste the Atlas hub token once (the same
  one as the Atlas app's Settings -> "Hub token") -> Connect. The app
  fetches the Hermes key from the hub itself; no other setup. Then
  talk: "add a DHT22 and wire it up", "why isn't my LED lighting?".
  Answers take a while (Hermes ~15-95 s per round; a multi-step build
  can take minutes) — the transcript narrates each step as it lands.
- Teach mode: Guide tab -> Teach -> "Sense the room" (offers a fresh
  DevKitC project if the open board isn't the DevKitC).
- Bench packs: Projects panel -> Export bench pack (share sheet) /
  Import bench pack (file picker).
- Live Helios session: Guide tab -> Live session; relay address is
  prefilled (ws://100.67.98.121:8651); the relay token lives in the
  .env inside C:\Users\jon\mediastack\liverelay on Athena (paste once,
  or ask Helios). Helios drives it from the VM with
  tools/live_session.py (token via LIVE_RELAY_TOKEN env): commands
  ping / read / parts / do <tool> '<json>' / run / stop / console /
  checks / undo — documented in liverelay/PROTOCOL.md.

## Honest gaps
- On-device verification of the Live Helios session (Guide tab Live session UI + direct Tailscale WebSocket from Jon's Android device to Athena port `8651`) has not been run on a physical device from this VM and remains for Jon to confirm once v0.4.0 is installed.
- v0.4.0 as a whole has never run on Jon's Tab: the Guide dock UI,
  teach panel, live-session toggle, and bench-pack share/picker flows
  need his on-device confirmation. Everything beneath them is
  host-tested, and both network pipes (Hermes agent loop, live-session
  relay) are proven end-to-end from this VM through the real app code.
- The Hermes brain is slow and can still wander: despite the
  probe-hardened prompt shapes it detours occasionally — the guard
  retries once, then tells Jon plainly rather than showing the
  gateway's internal tool text. Its summary prose can be slightly
  off-context (the e2e summary twice suggested "uploading to your
  ESP32 board"); the bench actions themselves were exact.
- Agent undo is one snapshot stack (cap 50) shared by the in-app agent
  and live-session actions — deliberate: same bench, same undo.
- Teach mode ships exactly one lesson ("Sense the room"), as briefed;
  teach state survives tab switches but not app restarts.
- The relay serves ONE app slot at a time and is token-gated +
  tailnet-only, matching the house's other services.
- Bench packs carry the project JSON (the SPEC's fuller pack with a
  wiring PNG + parts list remains a later iteration, as in Phase 1).
