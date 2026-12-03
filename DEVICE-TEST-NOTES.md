# Device test notes

## 2026-12-03 — Jon, Galaxy Tab, Phase 1 v0.1.0 APK
Verdict: "It's all disproportioned" (photo in ESP32 Project Maker chat).
- Tablet 3-column layout squeezes Board list + Parts bin; bench scale wrong.
- Checks panel floats over the bench, covering placed parts.
- Demo parts (DHT22, OLED, resistor, LED) cluster/overlap top-right of bench.
- DevKitC board renders as a tall narrow slab; pin labels cramped/overlapping.
- No zoom-to-fit on first load.
Fix direction: bench dominant on tablet, side panels narrower/scrollable,
Checks/Code/Guide as a proper pane or dismissible sheet (never covering parts),
initial view fits whole demo bench, parts spaced without overlap, legible pin labels.
Status: passed to the Phase 2 builder 2026-12-03; follow-on if not addressed there.

## 2026-12-03 — Jon feature request: images in the selector
Jon: "I want images of each product in the selector so that I can see what each part is."
Every parts-bin entry (and board selector where sensible) needs a visual thumbnail
of the part next to its name — text-only cards aren't recognizable enough.
Functional route: render thumbnails from data/Appearance.kt (same drawing as the bench),
realistic models remain the Antigravity pass. Passed to the Phase 2 builder 2026-12-03.

## 2026-12-03 — Jon standing order: commit every iteration to GitHub
Jon: "commit each new iteration to github so that it updates in the app."
Release workflow is tag-triggered (.github/workflows/release.yml, v* -> CI builds
debug APK -> GitHub Release). GAP found 2026-12-03: the app has NO in-app updater
in source — nothing polls GitHub releases. Phase 2 builder instructed to: push +
tag v0.2.0, verify Actions + release asset, add a minimal in-app updater
(poll Jondude1/ESP32-Project-Maker releases, banner -> download -> installer),
and write the rule into SPEC.md.

## 2026-12-03 — Jon principle: AI writes the code, learning stays available
Jon: he'll use Helios/Claude/Gemini to write code — he doesn't have to.
But he wants to be ABLE to learn how, if he wants to.
=> Default: AI writes code for him. Opt-in: teach mode for code (not just wiring) —
generated code must be clean, readable, plain-language commented (what + why, in
bench terms); Phase 4 agent adds line-by-line explanation / "write it myself"
walkthroughs. Passed to Phase 2 builder to write into SPEC.md.

## 2026-12-03 — Jon order (main chat): first-boot demo becomes "our Mosaico"
Fresh install loads a modular ESP32-S3 "Mosaico" system instead of the
DevKitC + DHT22 + OLED + LED bench (old bench stays as a loadable sample).
Core tile (S3 + touch display) + snap-on modules: interaction module
(PIR + LDR + WS2812), camera module, battery/power tile. New parts added
with appearance data (thumbnails + bench rendering). Fully wired, documented
S3 pin map, must pass validation clean. Demo MicroPython: status/home view
on screen, PIR motion lights WS2812s + flags motion on screen, light sensor
drives LED color/brightness; simple commented code. Folded into Phase 2 as
ship requirement or immediate next iteration; per-iteration GitHub rule applies.

## 2026-12-03 — Jon device test v0.2.0, Galaxy Tab: runtime WORKS, geometry still wrong
WIN: MicroPython runs on device — console streaming "MOSAICO light=49%
motion=no leds=soft", run-lock banner live, Mosaico is the first-boot demo,
selector thumbnails render.
FAIL (Jon): "still very cramped, pins don't reach the whole board, nothing
is proportional, can't move the parts stacked on one another."
- Board renders as a huge tall slab; parts render tiny — no shared scale
  (board widened to 230dp in Pass 2 while part sizes stayed small).
- Pin rows occupy only the upper portion of the S3 board body; board height
  is not derived from pin count/spacing.
- Mosaico parts stack at board top-right (PIR/resistor/NeoPixel/camera);
  battery tile half-hidden behind board — despite the bbox no-overlap test.
- "Can't move" is partly the run lock (by design, code was running), but
  shipped layouts must not stack, and drag on overlapped parts when stopped
  must be verified.
=> v0.2.1 iteration briefed to the builder: one real-world scale for board +
parts, board height from pin rows, Mosaico re-spaced, geometry tests at
rendered sizes.

## 2026-12-03 — Jon: "Then move on to phase 3"
Sequence locked: v0.2.0 delivery -> v0.2.1 geometry fix -> Phase 3 (v0.3.0).
Phase 3 = BenchCore on Athena (real C++ compile+run vs simulated Arduino core,
WebSocket pin/Serial streaming both ways) + Arduino editor/monitor in app +
libraries-by-name with an honest supported list + both demos ported to sketches.
Athena rules restated to builder: SSH/full access granted, NEVER restart the
machine, elevation needs = blocker for Jon, service auto-starts in his user context.

## 2026-12-03 — Jon device test v0.2.1, Galaxy Tab: "Much better" — ACCEPTED
Mosaico spread out, pins span the full S3 board, touch display renders the
live status view (Light 20% / Motion no / LEDs warm), NeoPixel strip lit,
Checks as a proper right pane. Geometry iteration closed; Phase 3 proceeds.
Also proven: the in-app updater path (v0.2.0 -> v0.2.1 arrived in-app).

## 2026-12-03 — Jon roadmap addition: polish iteration after functional phases
"And then iteration, making it look and feel better" — a dedicated look & feel
stage (Phase 5) owned by Antigravity (UI/UX + visual models of boards/parts),
presentation-only, functional tests stay green. Sequenced after Phase 3
(BenchCore) and Phase 4 (AI teacher). Builder told to record it in SPEC.md.

## 2026-12-03 — Jon roadmap addition: Phase 6 "Advanced Build" section (after Phase 5)
Jon: an advanced build section with MORE parts where the AI builds out real
projects (Fletcher robot arm as the reference), fully wired + working, rendered
on screen, AI writes the code and runs it — a real-time simulation of the
finished project he can test. For ALL his projects. Heavy work offloaded to
Athena/Nexus; everything comes back to THIS app to verify before wiring
anything physically. Recorded into SPEC via the builder: parts expansion
(PCA9685, MG996R/MG90S, VL53L5CX, APDS-9960, LD2410C, INMP441, multi-board),
project render (arm articulates from running code's servo angles), real
runtimes only, Fletcher ships as a loadable Advanced Build project.

## 2026-12-03 — Jon: the ADVANCED WORKFLOW (Phase 6 extension)
Talk to Helios/Claude and brainstorm the project -> Claude builds the parts
in SolidCraft -> see it come to life in this app -> in-app AI helps the whole
way through. Pipeline recorded into SPEC Phase 6: brainstorm brief imports
into the app; SolidCraft models (STEP/STL + joint/pivot metadata) are the
same geometry the app's project view renders; AI wires + codes + runs it on
the real runtimes; Phase 4 agent stays present in Advanced Build (the
brainstorm continues in-app, adjustments by conversation); verify in app,
THEN print parts and wire real hardware.
