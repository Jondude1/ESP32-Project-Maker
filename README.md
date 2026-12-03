# ESP32 Project Maker

An Android app (phone + tablet) that simulates an ESP32 development bench:
pick any ESP32 board, drag parts onto the workbench, wire them pin-to-pin,
and get live, plain-language wiring checks — so you can mock up a project
here before building it on the real bench.

**Phase 1** (this code) is the functional core. Visual polish and realistic
part/board artwork are a separate later pass (Antigravity); the Phase 1
renderer is deliberately simple shapes and labels.

## What's in Phase 1

- **Board library** — all 10 launch boards from the spec with pin-accurate
  data (GPIO numbers, ADC1/ADC2, DAC, touch, UART/I2C/SPI defaults,
  input-only pins, strapping pins, reserved flash/PSRAM pins):
  ESP32 DevKitC V4, NodeMCU-32S, ESP32-WROVER-KIT, ESP32-S3-DevKitC-1,
  ESP32-S2-Saola-1, ESP32-C3-DevKitM-1, ESP32-C6-DevKitC-1,
  ESP32-H2-DevKitM-1, Seeed XIAO ESP32C3, Seeed XIAO ESP32S3.
  The board view renders pins in their physical positions.
- **Parts bin** — 50+ parts (breadboards, supplies, passives, inputs,
  sensors, displays, actuators, modules), each with pins carrying an
  electrical role and voltage limits, plus a current-draw estimate.
- **Workbench** — pan/zoom canvas; place the board and parts, drag them,
  tap a pin then another pin to wire them (wire colour auto-follows bench
  convention — black = ground, red = 5 V, orange = 3.3 V, yellow = signal —
  or pick from the palette). Wires sag like real jumpers. Tap a wire to
  highlight its whole net; delete it from the toolbar. Tap a part to remove
  it. **Note:** breadboards are layout surfaces in Phase 1 — hole-level
  breadboard net simulation is *not* modelled; wires are the nets.
- **Validation engine** — live rules over the project graph: over-voltage
  (e.g. HC-SR04 ECHO's 5 V into a 3.3 V GPIO), under-voltage, output wired
  to output, input-only GPIO misuse (ESP32 GPIO 34–39), strapping-pin
  boot-risk warnings, reserved flash/PSRAM pins, unpowered / ungrounded
  parts, I2C address conflicts, UART0 and ADC2-vs-Wi-Fi notes, per-rail
  power budgets (with the classic servo-on-3.3 V warning), floating-button
  and LED-without-resistor hints. Every finding explains the problem and
  the fix.
- **Projects** — save/load on-device (JSON files), autosave as you work,
  multiple named projects, and a preloaded demo (DevKitC + DHT22 + OLED +
  LED) that validates clean.
- **Code / Guide tabs** — present but honest: they state plainly that the
  MicroPython runtime lands in Phase 2, the Arduino BenchCore runtime in
  Phase 3, and the Hermes AI guide in Phase 4. No fake Run buttons.

## Architecture

- `model/` — pure data: boards, parts, pins (electrical roles + voltage
  limits), projects, wires.
- `data/Boards.kt`, `data/Parts.kt` — the libraries. **Electrical data
  only.**
- `data/Appearance.kt` — colours/crude shapes. The reskin layer: replacing
  this file (and the renderer that reads it) changes how everything looks
  without touching data or logic.
- `domain/` — net building (union-find over wires) and the validation
  engine. Pure Kotlin, unit-tested on the JVM.
- `ui/` — Compose workbench (phone: bottom sheets; tablet: side panels via
  window size classes), panels, view model.

## Build (this sandbox)

```sh
export JAVA_HOME=~/workspace/tooling/jdk-17.0.20.1+1
export ANDROID_HOME=~/workspace/tooling/android-sdk
export GRADLE_USER_HOME=~/.gradle
export GRADLE_OPTS="-Djava.net.preferIPv4Stack=true"
export JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true"
./gradlew -Djava.net.preferIPv4Stack=true :app:assembleDebug
./gradlew -Djava.net.preferIPv4Stack=true :app:testDebugUnitTest
```

Plugin markers 404 in this environment, so `settings.gradle.kts` maps
plugin ids to their real modules via `resolutionStrategy`.

## Roadmap (from SPEC.md)

- **Phase 2:** MicroPython on-device runtime + environment panel + console.
- **Phase 3:** BenchCore service on Athena (compile + run Arduino C++
  against a simulated core, pin/Serial streaming) + in-app editor/monitor.
- **Phase 4:** Hermes AI guide with live project-graph context,
  propose-and-apply changes, bench-pack export/import.
