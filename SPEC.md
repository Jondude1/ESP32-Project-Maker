# ESP32 Project Maker — SPEC

## North star (Jon, 2026-12-03)

Jon's own framing of what this app IS: **his full DIY electronics
teacher and simulation workbench.** While he is learning, it teaches
(Phase 7's learning engine). As he advances, the teaching recedes and
it stands as a fully fledged workbench where he tries out different
ideas and sees how they work in real life BEFORE ever touching a part
in real life. Two consequences govern all future work:
1. **The success metric is "the sim told the truth."** Fidelity —
   electrical, behavioural, timing — outranks feature count. The
   sim-vs-real logbook (Phase 7) exists to calibrate that trust, and
   any place the sim knowingly diverges from real hardware is stated,
   never hidden.
2. **The teacher must be able to leave.** Curriculum and guidance are
   scaffolding: the end state is Jon working open-endedly — his own
   ideas, his own designs — with the bench, instruments, agent and
   build/flash pipeline as tools, not tutors. Features that only make
   sense while a teacher watches are built to fade into tools.

Jon's brief (2026-12-03): an Android app that is a simulated ESP32 development
environment. Every ESP32 device selectable; a workbench with all the wires,
cables, sensors, connectors, modules and small parts needed to make projects;
an AI agent that guides him in making things. As close to real life as
possible — used to mock up projects before building them in real life.

Jon's locked answers (2026-12-03):
1. Simulation depth: **B — code actually runs in the sim.**
2. Screens: **both phone and Galaxy Tab** (adaptive layouts).
3. AI brain: **home stack** (Hermes/Claude on Athena/Nexus, Atlas-style
   provisioning — Hermes address hardwired as default, key never in source,
   provisioned via the hub token flow Jon already uses).
4. Code: **both Arduino C++ and MicroPython.**
5. Code principle (Jon, 2026-12-03): **the AI writes the code by default.**
   Jon is not expected to type code to use the simulator; learning to write
   it himself is opt-in and always available (see "Code teaching" in the AI
   agent section).

Repo: Jondude1/ESP32-Project-Maker (created by Jon, public, starts empty).

**Reference product (Jon, 2026-12-03): "an Android version of Wokwi."**
Wokwi is the experience target: pick a board, drag parts onto the bench,
wire them, write code, press run, and poke the parts while the code runs.
This project is that, native to Android (phone + Tab), ESP32-focused, with
Jon's own AI guide in the room. Two honest deltas from Wokwi itself, by
design: (1) no silicon-level chip emulation — MicroPython runs in the real
interpreter and Arduino C++ runs as real compiled code, both driving a
virtual hardware bus, so behavior matches at the pin/part level rather than
the register/timing level; (2) Wokwi is a closed web platform — none of it
is reusable, this is an independent implementation of the same idea.
Interactive parts (tap a button part, slide a sensor's value while code is
running) are part of the target experience, landing with the runtimes in
Phase 2.

## Division of labor (Jon, 2026-12-03)

**Google Antigravity owns UI/UX and modeling** for this project — the app's
look & feel, interaction polish, and the visual models of boards and parts
(how everything renders on the bench). The Claude-side builder owns the
functional core: data, wiring mechanics, validation, runtimes. Same split as
Jon's Holodeck rule (Google does UI/UX better). Builders keep visuals
functional and keep appearance definitions separate from electrical data so
the Antigravity pass can reskin without touching logic.

## The one architecture that makes "code runs" honest

One **virtual hardware bus** owns the truth: every pin on the selected board
has a live state (mode, level, PWM duty/freq, ADC value), every wire is a net
joining pins, every part reacts to its nets. Two real runtimes drive the bus:

- **MicroPython — runs on-device.** A real embedded MicroPython interpreter
  (native lib) with a virtual `machine` module (Pin, ADC, PWM, I2C, SPI,
  UART, Timer) bound to the bus, plus virtual I2C/SPI devices behind it
  (SSD1306 framebuffer renders onto the OLED part on the bench; BME280/DHT
  read the simulated environment). `print()` goes to the app console. The
  user's actual Python executes — loops, functions, classes, exceptions and
  all.
- **Arduino C++ — runs on the home stack (built, Phase 3).** No phone can
  emulate an ESP32 chip or host a full Arduino core, so sketches compile on
  Athena (`100.67.98.121:8650`, Docker service `benchcore`) against
  **BenchCore**, a simulated Arduino API (Arduino.h core: pinMode,
  digital/analog I/O, delay/millis, Serial; Wire/SPI; plus 5 Adafruit/DHT
  library shims — 8 catalog entries total from `GET /libraries`). The user's
  actual C++ compiles with `g++` and executes as a sandboxed process; pin
  states, I2C/SPI/NeoPixel traffic, sensor reads, and Serial I/O stream both
  ways over WebSocket (`WS /session`) to the app's `HardwareBus`. The
  language is 100% real; the *library surface* is the exact subset BenchCore
  implements. Every sketch declares its libraries by name (one per line);
  any undeclared or unsupported library fails loudly BEFORE compiling, naming
  the library and listing what is supported — nothing is stubbed silently.

Both runtimes see the same bench: flip an environment slider (temperature,
distance, light, motion) and running code reacts; code drives an output pin
and the LED/servo/relay part on the bench responds.

## Boards (pin-accurate data, not pictures)

Chips: ESP32, ESP32-S2, ESP32-S3, ESP32-C2, ESP32-C3, ESP32-C5, ESP32-C6,
ESP32-H2, ESP32-P4.
Boards at launch: ESP32 DevKitC V4 (WROOM-32), NodeMCU-32S, ESP32-WROVER-KIT,
ESP32-S3-DevKitC-1, ESP32-S2-Saola-1, ESP32-C3-DevKitM-1, ESP32-C6-DevKitC-1,
ESP32-H2-DevKitM-1, Seeed XIAO ESP32C3, Seeed XIAO ESP32S3.
Each board: real pin map (GPIO numbers, ADC/DAC/touch/UART/I2C/SPI defaults),
input-only pins, strapping pins, flash/PSRAM variants, 3.3 V logic, current
limits. Board view renders pins in their physical positions so wiring a
mockup teaches the real board.

## Parts bin (v1 set, data-driven so it grows)

- Bench: 830- and 400-point breadboards, jumper wires (M-M/M-F/F-F, colors),
  Dupont leads, alligator clips, USB cable, microSD module.
- Power: MB102 breadboard supply, 9 V battery, 18650 cell + holder, buck
  converter, bench 5 V/3.3 V rails.
- Passives & small parts: resistors (220 Ω, 1 kΩ, 4.7 kΩ, 10 kΩ), capacitors,
  10 kΩ potentiometer, LDR, diodes, transistors (2N2222), logic-level shifter,
  screw terminals, headers.
- Input: pushbuttons, toggle switch, rotary encoder, 4×4 keypad, joystick,
  reed switch.
- Sensors: DHT11, DHT22, BME280, DS18B20, PIR HC-SR501, HC-SR04 ultrasonic,
  MQ-2 gas, capacitive soil moisture, IR receiver, RFID RC522, MPU6050.
- Displays & indicators: LEDs (red/green/blue/yellow, RGB, NeoPixel strip),
  SSD1306 OLED 128×64, ST7735 TFT, 16×2 LCD with I2C backpack, MAX7219 8×8
  matrix, 4-digit 7-segment, active/passive buzzers.
- Actuators: SG90 servo, 28BYJ-48 stepper + ULN2003, DC motor + L298N,
  relay modules (1/2/4 channel), solenoid + flyback diode.

Every part carries: pins with electrical roles, voltage domain(s), current
draw estimate, and a behaviour model (what it does when its nets change).

## Validation — where real life bites (rule engine, runs live)

- 5 V into a 3.3 V-only pin → error; 3.3 V logic into a 5 V-only input →
  warning where the datasheet says so.
- Two outputs wired together → error. Output pin driving a part input that
  exceeds its rating → error.
- Input-only GPIOs (ESP32 GPIO 34–39) used as outputs → error; their lack of
  internal pull-ups noted.
- Strapping pins (GPIO 0/2/12/15 on ESP32, per-chip equivalents) → boot-risk
  warnings explaining what happens at reset.
- Power budget: estimated draw per rail vs what the board regulator / MB102
  can supply; servo or motor hung off the 3.3 V rail → warning with the fix
  (separate supply, common ground reminder).
- Missing power/ground on a placed part → warning. I2C address conflicts.
  UART0 pins used → "you'll lose Serial debugging" note. ADC2 pins while
  Wi-Fi is in the design → note.
- Floating inputs on buttons (no pull-up/down configured) → hint.

## Workbench UX

- Canvas: pan/zoom bench; board sits on a breadboard or free; parts drag
  from the bin; wires are drawn pin-to-pin, sag slightly, carry real colors,
  and can be re-routed; tap a net to highlight everything it touches.
- Phone layout: bench fills the screen, bin/code/agent are bottom sheets.
  Tablet layout: the bench dominates. One narrow left column (~260 dp,
  Parts / Boards switch), bench in the middle, a right pane (~320 dp:
  Checks / Code / World / Guide). Panes sit beside the bench — they never
  float over it. Mid-width screens get the bench plus one inline pane.
  One project, both form factors. The bench zooms to fit on open.
- Selector thumbnails: every part and board row shows a small image drawn
  from the same appearance data as the bench (colour, shape, pin dots), so
  the selector matches what lands on the bench.
- **Run-state editing rule (adopted from Wokwi):** while the code is
  running the bench is locked — no adding, removing or moving parts, no
  board changes or moves, no wire edits. Part controls, the World panel and
  the console stay live. Stop the code to edit. The toolbar says so.
- Environment panel: sliders/toggles for the simulated world (temperature,
  humidity, distance to the HC-SR04, light level, motion, button presses are
  by tapping the part itself). They drive the part controls below.
- **Part controls:** every interactive part exposes named, settable controls
  (instance, name, label, kind slider/toggle/value, range, unit) on the
  hardware bus — `controls()`, `setControl(instance, name, value)`,
  `getControl(instance, name)`. Today: DHT11/DHT22/BME280 `temperature` +
  `humidity`, pushbutton `pressed`, PIR `motion`, HC-SR04 `distance`, LDR
  `light`, potentiometer `value`. The same surface serves the World panel,
  the on-bench part popup, the Phase 4 agent tools and future automated
  test scenarios; the global environment stays the backing store.
- **Console:** always visible, Serial-Monitor style (print output and
  tracebacks), never hidden until first print. The project's code is
  `main.py`, run at "boot". A live MicroPython REPL after Stop / program end
  and an optional serial plotter are named follow-ons, not yet built.
- **Starter-project gallery:** a small set of known-good starter benches
  (blink, sensor + display, Mosaico…) is a named future deliverable — the
  learning entry point and the known-good benches teach mode builds from.
- **Net model:** wires are the nets — the validated model, matching the
  reference product. Electrical validation (voltages, currents, strapping
  pins) is our deliberate differentiator: Wokwi models digital levels, not
  voltages.
- Projects: save/load locally, autosave; export a bench pack (wiring diagram
  PNG, parts list, code files, project JSON) to take to the real bench;
  import a pack back.

## AI agent (home stack) — it drives the bench and teaches (Jon, 2026-12-03)

The agent is not a chatbot bolted onto the bench; it has hands and eyes on
the bench and leads the experience so it can *teach*:

- **Eyes / counting:** the agent reads the live project graph (board, parts,
  wires, validation results, current code) and can count and inventory
  what's actually in place — "you have 3 of the 5 parts placed; the DHT22
  and the pull-up resistor are still in the bin." Every answer is about
  *this* circuit, not circuits in general.
- **Hands:** the agent can act on the bench through tools — place a part,
  connect or remove a wire, set a pin, run/stop the code, set an
  environment value. Jon can say "wire it up for me" and watch it happen.
- **Highlighting:** the agent can highlight exact pins/nets on the bench —
  "this wire goes from GPIO 21 to the OLED's SDA" — pulsing the two pins and
  tracing a ghost of the wire to add, so Jon can follow along or place it
  himself.
- **Teach mode (the default way it drives):** the agent leads a build step
  by step — explains what the next step is and *why*, highlights where the
  wire/part goes, then either lets Jon do it (and verifies against the live
  bench state before moving on) or does it for him when asked. It checks
  understanding as it goes, answers questions mid-step, and uses the
  validation engine's findings as teaching moments.
- **Code teaching (Phase 4):** agent-produced code is teachable — clean,
  readable and commented in plain bench language (what each block does and
  why), like the demo scripts. Teach mode for code (line-by-line explanation,
  "show me how you'd write this myself" walkthroughs) starts when Jon asks to
  learn; the default stays do-it-for-me.
- **Nothing is silent:** every agent action on the bench is animated,
  announced in plain language ("Connected GPIO 21 → OLED SDA"), and
  undoable. It acts openly, never behind Jon's back — that's what makes it
  a teacher instead of a magic trick.
- Hermes-backed (home stack); code help: explain, debug from
  console/Serial output, and generate Arduino or MicroPython code targeting
  the exact parts on the bench.
- **Live Helios session (Jon, 2026-12-03):** a live-session bridge
  so Jon can iterate with HELIOS — his main assistant, from his
  normal chat — inside the app itself, in real time. When Jon has a
  project open, the app can hold a live link (via the Nexus hub,
  token-gated like the other hub routes) that lets Helios join the
  open project. Over the link Helios gets the SAME tool surface as
  the in-app agent: read the current project exactly as it sits on
  Jon's screen, place/move/remove parts, add/remove wires, edit the
  code, press Run, read back console output, pin states, and
  validation results. Every change lands LIVE on Jon's screen as a
  visible, announced, undoable agent action (the Phase 4 rules above
  apply unchanged — no silent edits). The conversation stays where
  Jon already talks to Helios (chat/voice); the app is the shared
  workbench both are looking at: Jon describes the problem ("the LED
  never lights", "this part is in the way"), Helios fixes it in the
  open project in real time, Jon watches it change and runs it.
  - Session rules: explicit and visible — Jon opens/approves the
    live link from inside the app, an indicator shows while Helios
    is connected, Jon can end it anytime; no background access
    outside a live session. Project edits go through the app's own
    state/autosave (single source of truth — the app on Jon's
    device), so nothing forks.
  - Scope honesty: this iterates PROJECTS in real time (parts,
    wiring, code, runs). Fixes to the APP's own code still travel
    the normal build → release → in-app-update loop (minutes, not
    seconds) — but the live session also surfaces app bugs (Helios
    sees the project + console state while Jon reproduces a
    problem), which makes those fix cycles much shorter. It is not
    hot-patching the APK.
  - Synergy: the in-app agent (Hermes) and Helios share the same
    project tool surface, so a fix started in chat can be continued
    in-app and vice versa; Advanced Build (Phase 6) inherits the
    live session — brainstorm/build/fix all happen on the same live
    project.

## Iteration delivery (Jon's standing order, 2026-12-03)

Every iteration is committed and pushed to Jondude1/ESP32-Project-Maker and
version-tagged `v<versionName>`. The tag triggers the release workflow, which
builds the APK and publishes it as a GitHub Release asset. The in-app updater
(launch check + "Check for updates" in Projects) finds that release, shows an
update banner, downloads the APK and opens the Android installer — Jon never
installs by hand. Every release is signed with the same committed key, or
Android would refuse the update; bump `versionCode` and `versionName` each time.

## Physical project templates

### In-wall Zigbee switch, ZBMINIL2-style (Jon, 2026-12-03)
Replicate the SONOFF ZBMINIL2 in the sim: a no-neutral Zigbee in-wall relay
(L In / L Out / S1 / S2), wall switch on the S1–S2 input, built on the
**ESP32-C6** in Zigbee mode (Jon's call — joins his ZHA/ConBee house as a
sleepy end device). The design's defining trick is the one the sim must
model honestly:
- **No-neutral power:** with no N wire, the device powers itself by leaking
  a small current through the load while off. The sim models leakage
  current vs. the bulb's glow/flicker threshold and minimum load, so the
  design shows *why* small LED loads ghost or flicker and when a bypass
  capacitor across the load is the fix.
- **Latching relay:** the real unit spends power only at the moment of
  switching (bistable relay), which is how it survives on leakage power.
  The sim's relay part gets a latching variant with that behaviour.
- **The C6 is hungrier than Sonoff's purpose-built low-power Zigbee chip** —
  the template states this plainly: with a neutral available the same build
  is easy (isolated PSU part); the no-neutral C6 version is the advanced
  variant, and the sim's power model shows where the wall is instead of
  pretending it isn't there.
- New parts this template needs in the bin: AC mains source (L/N), bulb
  load (with wattage + LED/incandescent behaviour), latching relay,
  no-neutral leakage PSU, isolated AC-DC PSU (HLK-PM01 class), and mains
  validation rules (logic nets must never touch mains nets except through
  the isolated PSU/relay contacts; unpowered-when-off states shown).
- **End goal (Jon, 2026-12-03): a REAL in-wall build, and a lot of them.**
  So this template doubles as the design record for a physical product-
  grade build, staged: (1) sim design + power model, (2) low-voltage bench
  prototype proving logic and the Zigbee join into his ZHA, (3) custom PCB
  built to product rules — fused input, creepage/clearance on the mains
  side, relay rated for LED-driver inrush, flame-retardant enclosure, no
  perfboard or loose modules in a wall box, (4) mains bench soak test on a
  GFCI-protected bench supply, (5) one monitored in-wall install, then the
  batch. Known hard problem, stated up front: the C6 is far hungrier than
  Sonoff's low-power Zigbee chip, so the no-neutral leakage supply is the
  critical design work — a bypass capacitor at the fixture is the standard
  legitimate technique when the budget doesn't close. Where a box HAS a
  neutral, the same design on the isolated PSU is straightforward.

## Phases

- **Phase 1 (built):** app scaffold (Kotlin/Compose, phone+tablet),
  board library with pin-accurate data + board rendering, parts bin v1 set,
  workbench (place/drag/wire), live validation engine, project save/load.
- **Phase 2 (built):** MicroPython on-device runtime (native MicroPython
  1.24.1) + environment panel + console + named part controls + run lock +
  in-app updater + mm-scale bench geometry.
- **Phase 3 (built, v0.3.0):** BenchCore service live on Athena
  (`100.67.98.121:8650`, Docker container `benchcore`, `GET /health`,
  `GET /libraries`, `WS /session`) + Arduino C++ editor (`sketch.ino`),
  per-project `arduinoLibraries` declaration (one per line), shared console /
  Serial monitor with live `serialIn` input, editable persisted BenchCore
  address + reachability indicator, and both shipped Arduino demo sketches
  (DevKitC Demo + Mosaico). Libraries-honesty rule enforced end-to-end:
  the app shows BenchCore's live `/libraries` list (with built-in 8-entry
  fallback) and any unsupported or undeclared `#include` fails loudly before
  compiling — nothing is stubbed silently.
- **Phase 4:** AI agent dock (Hermes) with project-graph context, guide
  mode, propose-and-apply; bench pack export/import.
- **Phase 5 — Polish iteration (Jon, 2026-12-03):** a dedicated
  look-&-feel pass AFTER the functional core is complete (Phases 3–4).
  Owner: **Google Antigravity** (per the division of labor — UI/UX and
  the visual models of boards and parts). Scope: realistic/nice visual
  models for all boards and parts (replacing the functional shapes),
  bench look & feel (surfaces, wires that look like wires, shadows/
  depth), interaction feel (drag physics, snapping, animations,
  transitions, sounds/haptics where tasteful), typography/spacing/
  colour system across panels, selector + thumbnails upgraded to the
  new models, phone + tablet both. **Hard constraint: presentation
  only** — no behaviour, pin data, validation, bus, or runtime
  changes; the functional tests must stay green unchanged. The
  appearance/electrical separation (`data/Appearance.kt`,
  ThumbnailSpec) is what makes this a reskin rather than a rewrite —
  keep that separation intact through Phases 3–4. Do not pull this
  phase forward unless Jon says so.
- **Phase 6 — Advanced Build section (Jon, 2026-12-03):** after
  Phase 5, an Advanced Build section where the AI builds out REAL
  projects end-to-end in the app: it takes more parts, assembles a
  whole project (places + wires every part, fully working), writes
  the code AND runs it, and the finished project RENDERS on screen
  behaving in real time — so Jon can test everything and verify it
  all works in this app BEFORE wiring anything up physically. This
  applies to all his projects, Fletcher first. Heavy work may
  offload to the home stack (Athena/Nexus, the BenchCore pattern);
  everything comes back to this app as the single verification
  surface.
  - This is the Phase 4 agent at project scale: whole-project
    assembly (parts + wiring + code in either language + run), not
    just single-bench guidance.
  - Parts expansion for real projects (Fletcher arm is the reference
    build): PCA9685 servo driver, MG996R + MG90S servos, VL53L5CX
    ToF, APDS-9960 gesture, LD2410C mmWave, INMP441 mic, XIAO
    ESP32-S3 Sense as a second board — **multi-board projects**
    (Fletcher is two ESP32s: ESP32-S3 body + XIAO Sense eye),
    dedicated servo power supplies/rails. Fletcher v1 arm: 5-DOF
    (MG996R base/shoulder/elbow, MG90S wrist pitch + tool roll),
    PCA9685 channels 0–4.
  - Rendering beyond the bench: a project VIEW that renders the
    finished project (e.g. the arm articulated — servo angles from
    the running code drive a 2.5D/3D render in real time;
    kinematics for articulated assemblies from PWM/servo channels),
    so "does it work" is visible, not just pin states.
  - The simulation loop is the REAL runtimes (Phase 2 MicroPython /
    Phase 3 BenchCore) driving the render — no canned animations.
  - Workflow (the point of the whole app, at project scale):
    describe project → AI builds + wires + codes it in the app →
    run the simulation, poke the sensors, watch the finished project
    behave → fix in sim → only then build it physically. Jon's real
    project library (Fletcher arm first) ships as loadable Advanced
    Build projects/templates.
  - Parked open questions for when Phase 6 is scoped: render
    fidelity (2.5D vs full 3D), multi-board bus/sync model, how
    physical accuracy (servo torque/load, power) is validated — the
    electrical validation engine extends to project scale.
  - **The advanced workflow (Jon, 2026-12-03)** — the end-to-end
    pipeline Phase 6 exists to serve:
    1. **Brainstorm** (outside/around the app): Jon talks with
       Helios or Claude (chat/voice, home stack) to design the
       project — what it does, parts, structure. Output: a project
       brief/design handed into the app (bench-pack-style import is
       the natural carrier — Phase 4's export/import grows into
       project-brief import).
    2. **Physical parts in SolidCraft:** Claude builds the project's
       physical parts (enclosures, arm links, mounts, brackets) in
       SolidCraft per Jon's standing SolidCraft-first rule (Claude
       Code + SolidCraft MCP; printability gates unchanged — Kobra
       S1, watertight/manifold, coupons). Those models are the SAME
       models the app's Advanced Build project view renders → the
       app needs a **model-import path** (STEP/STL from the
       SolidCraft job folder / project repo) so the rendered project
       is the actual designed geometry, with joint/pivot metadata
       for articulated assemblies (Fletcher arm links pivot where
       the real ones do).
    3. **Come to life in the app:** the Advanced Build project
       assembles electronics + the SolidCraft-modelled physical
       parts in one project: AI wires everything, writes the code,
       runs it on the real runtimes (heavy work offloaded to
       Athena/Nexus), and the rendered project animates from the
       running code — Jon tests the finished thing in simulation.
    4. **The in-app AI stays throughout:** the Phase 4 agent is
       present in Advanced Build the whole way — brainstorming
       continues in-app; it explains what it built and why, teaches,
       and adjusts the build on request ("move the sensor head
       higher", "make it wave when it sees me") by changing
       parts/wiring/code and re-running. The brainstorm doesn't end
       when the build starts; the same conversation continues across
       chat (Helios/Claude) and the in-app agent (Hermes), with the
       project as the shared object.
    5. Only after it verifies in the app does Jon print the
       SolidCraft parts and wire the real electronics.
    Continuity requirement: ONE project, shared across the brainstorm
    chat, the SolidCraft job, and the app; the app is where it comes
    to life and is verified. Phase 6 inherits the **Live Helios
    session** (see the Phase 4 agent section): brainstorm/build/fix
    all happen on the same live project, with Helios able to join
    the open project in real time.
  - **Phase 6, final stage — Export & Flash via the Pi (Jon,
    2026-12-03):** the app exports and flashes the code onto the real
    boards THROUGH THE RASPBERRY PI — and it must be the EXACT code
    that ran in the simulation in the app.
    - **Exact-code guarantee:** the export package is generated from
      the project's saved code as-simulated (MicroPython .py files
      as-is; Arduino sketch + libraries declaration as-is), stamped
      with the project version + a content hash, so the app can state
      and verify "what's on the board is what you ran in the sim"
      (hash recorded at flash time, shown in the project). No silent
      edits between sim and flash — if a real-target compile needs a
      change, it surfaces as a visible diff for Jon's approval, never
      an invisible one.
    - **Compile honesty:** Arduino sketches compile for the REAL
      target on the home stack (Athena/Nexus, real Arduino
      core/toolchain) from the exact same source — BenchCore's job
      (Phase 3) is API compatibility so the same sketch builds both
      places. MicroPython path: flash MicroPython firmware if needed,
      then copy the exact .py files (main.py etc.) to the board.
    - **Flash through the Pi:** the Raspberry Pi (Jon's bench Pi,
      atlas-pi) is the flash station — boards plug into the Pi over
      USB; the Pi runs the flasher (espflash/esptool; this route is
      already PROVEN in Jon's house: 2026-12-02, Nexus compiled an
      ESPHome firmware and the Pi flashed an ESP32 over
      /dev/ttyUSB0 at 460800 baud, board came alive). App flow:
      "Flash to board" in the app → package goes to the home stack →
      Pi identifies the connected board (chip type, MAC, port) → app
      shows WHAT board was found and asks Jon to confirm it's the
      right one → flash → verify → the real board's Serial/boot
      output streams back into the app, so the loop closes in the
      same place the sim ran (sim behaviour vs real behaviour, side
      by side in the project history).
    - **Multi-board projects** (Fletcher: S3 body + XIAO eye) flash
      board-by-board, the app tracking which board got which code —
      Phase 6 projects need per-board code assignment in the project
      model.
    - **Safety:** never auto-flash an unidentified board; a flash is
      a deliberate, confirmed action in the app (Jon taps Flash,
      confirms the target board shown by name/MAC).
    The full Phase 6 workflow, closed: brainstorm → SolidCraft parts
    → come to life in the app → verify → export & flash via the Pi →
    the real project runs the exact simulated code.
- **Phase 7 — Learn it, measure it, build it for real (Jon, 2026-12-03):**
  ordered the same evening Phase 6 landed. Direction (Jon's words, in
  spirit): give himself the tools and the ability to learn as best he
  can, so he can start making his own projects. Phase 6 made the app a
  workshop; Phase 7 makes it a teacher and a bridge to physical builds.
  Full scope in PHASE7-BRIEF.md. The six Jon approved from Helios's
  proposal, plus the expansion set he asked for ("more along those
  lines"):
  1. **Guided project path** — a ladder of real projects (blink →
     button → sensor → motor → I2C bus → two boards talking → a
     mini-Fletcher), each teaching one new concept on the last.
  2. **Try-first mode** — teach mode with roles reversed: Jon places
     the wire / writes the line, the app checks against the goal and
     hints only when stuck. Demonstrated, not watched.
  3. **Live REPL + error tutor** — the deferred Phase 2 REPL lands;
     runtime/compile failures get a plain-language explanation of
     THIS error on THIS bench, then Jon fixes it.
  4. **Virtual instruments** — probe-any-pin multimeter, PWM/logic
     view with I2C decode, so invisible behaviour becomes visible.
  5. **The build packet** — one tap on a verified project: parts/buy
     list, step-by-step physical wiring checklist generated from the
     actual bench, and the code — the app walks the real build the
     way teach mode walks the virtual one.
  6. **Project view completion** — the recorded Phase 6 follow-ons:
     attached SolidCraft meshes swing with their joints, the eye
     board's camera view (what Fletcher sees), and concurrent
     multi-board runs where linked boards actually exchange messages.
  Expansion set (same lines, Jon-approved 2026-12-03):
  7. **Fault-finding drills** — the app injects a fault (swapped
     SDA/SCL, wrong resistor, unfed rail) into a working bench; Jon
     diagnoses with the instruments; the agent hints and scores.
  8. **Explain-anything** — tap any part, wire, or code line: what it
     is, why it's here, what breaks if it's removed — in context.
  9. **Annotated agent changes** — every agent edit to code/wiring
     gets a friendly "what I changed and why" review view.
  10. **Circuit pattern library** — stampable known-good sub-circuits
      (pull-up, divider, servo power, debounce…), each with a
      mini-lesson; Jon's own working sub-circuits save as patterns.
  11. **Parts-you-own inventory** — the app knows Jon's real shelf
      (Fletcher inventory is the seed); build packets subtract what
      he owns; the buy list is only what's missing.
  12. **Power budget view** — per-rail draw estimates, total current,
      battery runtime for portable builds; planning before buying.
  13. **Step-through debugging** — pause/step a run, watch variables
      and pin states line by line, in both runtimes where feasible.
  14. **Sim-vs-real logbook** — after a physical build, real
      measurements and photos live beside the sim predictions in the
      project journal; differences are learning material, not errors.
  15. **Skill map** — concepts Jon has DEMONSTRATED in try-first mode
      (not watched the agent do) tracked as a visible skill tree.
  16. **Schematic export** — a clean wiring diagram generated from the
      bench for the build packet and project documentation.
  Sequencing (Helios's recommendation, recorded): learning engine
  first (1, 2, 3, 8, 9), instruments with it (4, 12, 13), the
  real-build bridge next (5, 11, 14, 16), drills + skill map once
  try-first exists (7, 15), pattern library alongside (10), project
  view completion last (6) — delight after capability. Antigravity
  presentation pass over the new surfaces closes the phase, per the
  standing division of labor. Build starts only after v0.6.0 delivery,
  on Jon's "go".
- **Phase 8 — CANDIDATE POOL (Jon, 2026-12-03):** written down in full
  at Jon's order the night Phase 7 was scoped, with his explicit note
  that **some items may be parked** — this phase is a pool to draw
  from, not a committed build order. Nothing here starts without
  Jon's go, item by item or as a set; parking an item is a normal
  outcome, not a failure. Full detail in PHASE8-BRIEF.md. The pool:
  *Truth:* (1) hardware-in-the-loop calibration — after a Pi flash,
  the same test sequence runs on the real board over Serial and diffs
  against the sim run automatically; (2) fidelity badges per part
  (register-faithful / behavioural / approximate); (3) real-world
  messiness dial — contact bounce, ADC jitter, rail sag under load,
  servo twitch — so designs learn robustness, not just correctness.
  *Teaching that sticks:* (4) teach-back checks — Jon explains a
  concept in his own words, the agent listens for real understanding;
  (5) mistakes memory — drills built from Jon's own recurring errors;
  (6) spaced resurfacing of demonstrated concepts before they fade;
  (7) predict-first runs — state an expectation, then run and compare.
  *Independence:* (8) open design briefs — no steps, graded by
  behaviour against constraints (parts owned, messiness level);
  (9) behaviour tests for Jon's own designs — plain-language
  assertions the bench checks on demand ("prove it" button);
  (10) project pipeline shelf — idea → in sim → verified → built,
  Fletcher + Mosaico first; (11) "you can build this today" shelf —
  briefs filtered by skill map × real inventory.
  *Workbench depth:* (12) pin X-ray — every pin's function + live
  state on tap; (13) sizing wizards that show their math (LED
  resistor, divider, pull-up) and place the result; (14) time-travel
  debugging — recorded runs, scrub pin/code history to the moment of
  failure; (15) A/B benches — duplicate, change one variable, compare
  behaviour side by side; (16) component explorer — one-part sandbox,
  full-range drive, response curve vs datasheet; (17) two-language
  mirror — the same project in MicroPython and Arduino, aligned by
  function; (18) failure museum — Jon's drill faults + sim-vs-real
  mismatches collected with diagnoses and fixes.
  *Horizon:* (19) the analog frontier — transistors, MOSFETs, op-amps
  as simulated parts with lessons; named as bigger than a phase.
- **Parked (post-Phase-4, not a commitment):** a format for user-contributed
  custom parts and boards. Board variant attributes (e.g. PSRAM/flash size on
  the ESP32-S3 boards) as per-project overrides are a low-priority note.

## Sandbox build notes (for builders)

Android/Gradle on this VM: JAVA_HOME=~/workspace/tooling/jdk-17.0.20.1+1,
ANDROID_HOME=~/workspace/tooling/android-sdk, GRADLE_USER_HOME=~/.gradle,
and gradlew needs GRADLE_OPTS="-Djava.net.preferIPv4Stack=true" plus
-Djava.net.preferIPv4Stack=true on the command line, plus
JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true" for test JVMs. Plugin
marker artifacts 404 here — map plugin ids to real modules in
settings.gradle.kts resolutionStrategy (pattern used by Jon's other apps).
