# ESP32 Project Maker — SPEC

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
- **Arduino C++ — runs on the home stack.** No phone can emulate an ESP32
  chip or host a full Arduino core, so sketches compile on Athena against
  **BenchCore**, a simulated Arduino API (Arduino.h core: pinMode,
  digital/analog I/O, delay/millis, Serial; Wire/SPI; a growing set of
  library shims). The user's actual C++ compiles with a real compiler and
  executes as a process; pin states stream both ways over a WebSocket
  protocol to the app, and Serial streams to the in-app monitor. The
  language is 100% real; the *library surface* is the subset BenchCore
  implements, and the app lists exactly which libraries are supported —
  nothing is faked silently.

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
  Tablet layout: bin left, bench center, code/agent right — one project,
  both form factors.
- Environment panel: sliders/toggles for the simulated world (temperature,
  humidity, distance to the HC-SR04, light level, motion, button presses are
  by tapping the part itself).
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
- **Nothing is silent:** every agent action on the bench is animated,
  announced in plain language ("Connected GPIO 21 → OLED SDA"), and
  undoable. It acts openly, never behind Jon's back — that's what makes it
  a teacher instead of a magic trick.
- Hermes-backed (home stack); code help: explain, debug from
  console/Serial output, and generate Arduino or MicroPython code targeting
  the exact parts on the bench.

## Phases

- **Phase 1 (this build):** app scaffold (Kotlin/Compose, phone+tablet),
  board library with pin-accurate data + board rendering, parts bin v1 set,
  workbench (place/drag/wire), live validation engine, project save/load.
  Run buttons present but runtimes land in Phase 2 — the UI must say so
  plainly where a runtime is not yet wired.
- **Phase 2:** MicroPython on-device runtime + environment panel + console.
- **Phase 3:** BenchCore service on Athena (compile + run + Serial/pin
  streaming) + Arduino editor/monitor in app.
- **Phase 4:** AI agent dock (Hermes) with project-graph context, guide
  mode, propose-and-apply; bench pack export/import.

## Sandbox build notes (for builders)

Android/Gradle on this VM: JAVA_HOME=~/workspace/tooling/jdk-17.0.20.1+1,
ANDROID_HOME=~/workspace/tooling/android-sdk, GRADLE_USER_HOME=~/.gradle,
and gradlew needs GRADLE_OPTS="-Djava.net.preferIPv4Stack=true" plus
-Djava.net.preferIPv4Stack=true on the command line, plus
JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true" for test JVMs. Plugin
marker artifacts 404 here — map plugin ids to real modules in
settings.gradle.kts resolutionStrategy (pattern used by Jon's other apps).
