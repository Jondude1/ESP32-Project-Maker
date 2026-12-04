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

## 2026-12-03 — Phase 4 COMPLETE: v0.4.0 shipped (agent dock, teach, live session)
Helios verified: GitHub releases/latest = v0.4.0 (APK 18,513,549 B); live
relay healthy on Athena :8651 (app_connected=false, awaiting Jon); BenchCore
still healthy. Coordinator verification: 132/132 tests clean rerun; real-
Hermes e2e PASSED (empty bench -> agent placed LED+resistor, self-corrected
3 wire errors from fed-back results, exact topology, undo unwound to empty);
live pipe proven via real app client (JVM harness) + tools/live_session.py
CLI against the Athena relay (place_part executed with "Helios (live):"
announcements). Hermes protocol = single-message "bench scripting language"
framing (27-call probe series; native tools/JSON blocks all detoured).
HERMES IS SLOW: 15-95 s/call, multi-step turns can take minutes.
JON ON-DEVICE TODO: (1) update to v0.4.0; (2) Guide tab: paste Atlas hub
token once -> Connect (Hermes key auto-provisions); (3) live session: paste
relay token once (in Athena C:\Users\jon\mediastack\liverelay\.env — Helios
can read it out on request), start session in Guide tab, then talk to Helios
in chat; (4) try Teach "Sense the room" + a bench-pack export/import.
Nothing in v0.4.0 has run on the Tab yet — device confirmation is Jon's.
NEXT: Phase 5 (Antigravity polish) per roadmap, then Phase 6.

## 2026-12-03 — Phase 5 COMPLETE: v0.5.0 shipped (Antigravity polish)
Helios verified releases/latest = v0.5.0 (APK 18,562,701 B) and EYEBALLED the
evidence renders: contact sheet (10 boards + 60 parts) — parts genuinely
recognizable (banded resistors, DHT11 blue/DHT22 white, PIR dome, HC-SR04,
SG90, BME280 purple, breadboards, 9V); bench render — warm stone mat, black
S3 PCB with silver can + pin labels, bezeled touch display, camera lens,
curved jumper wires. Presentation-only proven: 132/132 tests with test tree
md5-identical to v0.4.0; diff confined to appearance/render/theme files;
Boards/Parts/domain/runtime/agent byte-identical. Rubber-band wire drawing
landed. NOT yet on Jon's Tab — look-and-feel verdict is his (host renders are
faithful to the model spec but are not app screenshots).
ROADMAP STATE: Phases 1-5 done. Remaining: Phase 6 (Advanced Build +
SolidCraft workflow + Pi flash). Jon's v0.4.0 on-device items (Guide connect,
teach, live session, packs) also still open on his side.

## 2026-12-03 — Jon: Antigravity does v6's UI/UX/visual overhaul too
Standing division of labor applies to Phase 6: after slices A-E are
functionally complete, a final Slice F — Antigravity UI/UX + visual overhaul
of ALL new v6 surfaces (Advanced Build section, board switcher, project
view/Fletcher render, new parts' models, flash flow UX) — presentation-only,
tests unmodified, Phase 5 visual language, fresh evidence renders. v0.6.0
delivery only after Slice F verifies. Sent to the Phase 6 coordinator.

## 2026-12-03 ~22:09 ET — Phase 7 ordered; monetization shelved
- Jon asked whether the app could be sold; after a market pass (Wokwi
  freemium €5.60–20/mo, Tinkercad free, AI newcomers ~€9.99/mo) and a
  bootstrap cost discussion, Jon SHELVED commercialization — the app
  stays personal infrastructure. Do not re-raise selling it.
- Jon ordered PHASE 7 with all six Helios proposals plus the expansion
  set: guided project path, try-first mode, REPL + error tutor,
  virtual instruments, build packet, project-view completion, PLUS
  fault-finding drills, explain-anything, annotated agent changes,
  circuit pattern library, parts-you-own inventory, power budget,
  step-through debugging, sim-vs-real logbook, skill map, schematic
  export. Direction: tools + learning so Jon can make his own
  projects. Recorded in SPEC.md (Phase 7) + PHASE7-BRIEF.md (slices
  G–M). Build starts after v0.6.0 delivery, on Jon's "go".

## 2026-12-03 ~22:10 ET — Jon's north star for the app
Jon: the app is to be his "full diy electronics teacher and simulation
workbench" — and when he is advanced enough, a fully fledged workbench
where he tries ideas and sees how they work in real life before ever
touching a real part. Recorded as the SPEC.md north star: (1) success
metric = "the sim told the truth" — fidelity over feature count,
divergences stated never hidden; (2) the teacher must be able to leave
— end state is Jon working open-endedly with the bench as tools, not
tutors.

## 2026-12-03 ~22:20 ET — Phase 8 candidate pool written
All 19 brainstorm items from the evening (truth: HW-in-the-loop
calibration, fidelity badges, messiness dial; teaching: teach-back,
mistakes memory, spaced resurfacing, predict-first; independence:
open briefs, behaviour tests, pipeline shelf, build-today shelf;
depth: pin X-ray, sizing wizards, time-travel debugging, A/B benches,
component explorer, two-language mirror, failure museum; horizon:
analog frontier) written into SPEC.md Phase 8 + PHASE8-BRIEF.md as a
CANDIDATE POOL — Jon: "we may park some things." Not a build order;
items graduate only on his go.

## 2026-12-04 — v0.6.0 DELIVERED (Phase 6, Advanced Build)
Release live on GitHub (tag v0.6.0, CI green, APK 18.8 MB); update via
the in-app updater. 204/204 tests. Fletcher (Projects list, flagged
"Advanced Build · 2 boards") runs its presence-watch on both benches;
Project view tracks live servo angles; Meet Fletcher is in Teach.
Services: BenchCore :8650 now serves 13 libraries; arduinobuild :8653
real-compiles Arduino for flashing (NeoPixel blink proven, 4 binaries);
flashd on the Pi answers health/detect.
Jon's at-home checks, in order:
1. Update to v0.6.0; open Fletcher, run the BODY bench (MicroPython):
   parks → wakes on presence → looks at a near object → glances on
   gesture → parks again. Run the EYE bench too. Open Project view
   while the body runs — the arm pose should track the servos.
2. Teach → "Meet Fletcher" (12 steps).
3. First real flash (closes the phase's last proof gap): plug the
   satellite (MAC 08:b6:1f:b9:ec:74) into the Pi's USB, Code panel →
   Flash section: paste the flashd token once (stored on the Pi at
   /config/flashd/token — ask Helios to read it out), Check Pi →
   Detect → flash something harmless first.
4. Optional: Project view → Attach model… with a SolidCraft STL +
   joint-metadata JSON.
Note: Fletcher's ARDUINO sketch runs in BenchCore (BenchSensors);
for real hardware the compile service refuses it by design — that's
expected, the MicroPython path is the one that flashes as-is.
