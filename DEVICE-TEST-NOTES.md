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

## 2026-12-03 — Jon: last piece — export & flash through the Pi, exact code
The app must export and flash the code onto real boards THROUGH the Raspberry
Pi (bench Pi as flash station — route already proven 2026-12-02 with the
ESPHome satellite: Nexus compiled, Pi flashed over USB/espflash, board alive).
It must be the EXACT code that ran in the simulation: export stamped with
project version + content hash; Arduino source compiles for the real target
on Athena/Nexus (BenchCore = API-compatible sim core); MicroPython files copy
as-is. Pi identifies the board (chip/MAC), Jon confirms the target in the app,
flash + verify, real board's Serial streams back into the app next to the sim
record. Multi-board projects flash per-board. Recorded into SPEC Phase 6 as
the final stage of the advanced workflow.

## 2026-12-03 — Jon: Live Helios session inside the app
"Wire a way for you to iterate inside the app itself — I have a conversation
with you and you fix the thing in the app itself in real time." Recorded in
SPEC Phase 4 as "Live Helios session": app holds a live link via the Nexus
hub (token-gated); Helios joins the OPEN project from chat with the same tool
surface as the in-app agent (read project, move parts, rewire, edit code,
run, read console) — changes land live on Jon's screen, visible + undoable,
session explicit/approved in-app with an indicator. App's own code fixes
still go build -> release -> in-app update (minutes), but the live session
lets Helios see/reproduce app problems with full project state.

## 2026-12-03 — Phase 3 COMPLETE: v0.3.0 shipped (BenchCore + Arduino)
Builder handoff verified independently by Helios: GitHub releases/latest =
v0.3.0 (APK 18,316,787 B); BenchCore health on Athena :8650 answered live via
tailnet proxy (ok, g++ 12.2.0) and /libraries responds. E2E transcript in
benchcore/tests/e2e-transcript.txt (blink, DHT answer-back, PIR flip, SSD1306
GDDRAM, clean stop — all pass); 88/88 tests green on Helios-side rerun by the
coordinator. BenchCore = Docker container on Athena (port 8650, restart
unless-stopped), 8 libraries (Serial/Wire/SPI core + GFX/SSD1306/ST7735/DHT/
NeoPixel), unsupported includes rejected pre-compile in plain language.
App default BenchCore address ws://100.67.98.121:8650/session (editable).
UNTESTED LINK: Tab -> Athena over the tailnet (JVM live check used the VM
proxy) — Jon's v0.3.0 device test settles it. SPEC now also records Phase 5
(polish), Phase 6 (Advanced Build + workflow + Pi flash), Live Helios session.
NEXT: Phase 4 (AI agent dock + teach mode + live session + bench packs).

## 2026-12-03 — Jon device test: v0.3.0 Arduino RUNNING on the Tab (photo)
Photo shows the Mosaico bench with the Arduino sketch running: Code tab with
libraries listed (GFX/ST7735/NeoPixel), "Running — bench locked" banner, Stop
active, and the touch display live-rendering "MOSAICO (Arduino) / Light: 49% /
Motion: no / LEDs: soft". The sketch was compiled by BenchCore on Athena and
is driving the bench — THE TAB -> ATHENA LINK IS PROVEN on device. Phase 3 is
now verified end to end on Jon's real hardware. Try-next suggested: World tab
motion toggle should flip the display to MOTION! and turn the NeoPixels red
under the Arduino sketch too.
