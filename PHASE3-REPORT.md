# Phase 3 report — BenchCore (Arduino C++ on Athena) + app integration

# Run A — BenchCore service (DONE, verified end-to-end 2026-12-03)

## Service
- **Where:** Docker container `benchcore` on Athena (Jon's Windows
  desktop, tailnet 100.67.98.121), source deployed at
  `C:\Users\jon\mediastack\benchcore\` (copy of this repo's
  `benchcore/`), `docker compose` service `benchcore`,
  `restart: unless-stopped` (auto-starts with Docker Desktop, which
  runs Jon's whole stack). Athena was never restarted; no other
  container was touched.
- **Port/protocol:** HTTP + WebSocket on **8650**. `GET /health`,
  `GET /libraries`, `WS /session` (one sketch run per connection).
  Full contract: `benchcore/PROTOCOL.md`.
- **Compiler:** g++ (Debian 12.2.0) inside a `python:3.11-slim-bookworm`
  image (base chosen because it was already cached on Athena — pulls
  of uncached images fail through Docker Desktop's credential helper
  over SSH). The server is Python 3.11 (stdlib HTTP/WS handling in
  `benchcore_server.py`); sketches compile with a per-session temp
  dir, core + library objects precompiled/cached.
- **Health (verified by Helios after deploy):** container
  `Up (healthy)`, `0.0.0.0:8650->8650/tcp`; `/health` from Athena
  localhost AND from this VM via the tailnet proxy both returned
  `{"ok": true, "service": "benchcore", "version": "0.1.0",
  "compiler": "g++ (Debian 12.2.0-14+deb12u1) 12.2.0"}`.

## Supported libraries (from live `GET /libraries`, 8 entries)
Core: **Serial** (print/println/printf/write/available/read/peek/
readString/readStringUntil/parseInt; input via serialIn), **Wire**
(I2C master; endTransmission always reports ACK 0 — documented
simplification), **SPI** (master, write-only; reads return 0; DC/CS
are plain GPIOs). Libraries (BenchCore 1.0.0-benchcore subsets):
**Adafruit GFX** (5×7 text, lines/rects/circles/bitmaps),
**Adafruit SSD1306** (I2C 128×64/128×32, real SSD1306 traffic over
Wire), **Adafruit ST7735** (160×128, CASET/RASET/RAMWR over SPI;
ST7789 NOT included), **DHT** (via the `dhtRead` device call),
**Adafruit NeoPixel** (via the `neoPixel` device call). Any other
`#include` is rejected BEFORE compiling with a plain message naming
the library and stating nothing is stubbed (verified with WiFi.h).

## End-to-end proof (Helios ran `benchcore/tests/e2e_client.py` from
this VM against the deployed service — transcript:
`benchcore/tests/e2e-transcript.txt`, ALL PASS)
- health: HTTP 200, version 0.1.0, g++ 12.2.0 ✓
- libraries: 8 entries ✓
- unsupported library (WiFi.h) → compile_error stage=libraries with
  the plain-language message ✓
- GPIO32 blink: pinMode out + digitalWrite [1,0,1,0,1] streamed ✓
- DHT22 on GPIO33: two `dhtRead` requests answered {26.5, 41.0} →
  Serial frame `DHT temp=26.5C hum=41.0%` ✓
- PIR on GPIO4: digitalRead answered 0 → "no motion"; flipped to 1 →
  "motion detected" ✓ (input streamed IN changes sketch behaviour)
- SSD1306: 32 command transactions + 64 data packets = 1024 GDDRAM
  bytes (109 nonzero) at address 0x3C through the GFX/SSD1306 shims ✓
- stop → `{"type":"stopped","reason":"stop"}` ✓

## Build history / honest notes
- The C++ core + shims + server were written by Claude Code (Run A
  first attempt), which then hit its session limit; Antigravity
  finished PROTOCOL/Docker/compose/e2e client and the deploy
  attempts; two VM runtime restarts interrupted sessions along the
  way. Helios finished the deploy directly: fixed a Dockerfile
  precompile bug (`asyncio.run(asyncio.gather(...))` → moved to
  `server/precompile.py`), re-uploaded, built, verified, and ran the
  e2e proof.
- Deploy friction worth remembering: Athena's Docker image pulls of
  uncached images fail over SSH (docker-credential-desktop), and apt
  inside builds runs ~280 kB/s (g++ ≈ 4–5 min). The Dockerfile uses
  `Acquire::ForceIPv4=true` + the cached bookworm base.
- Known simplifications (from the service's own docs): Wire
  endTransmission always ACKs; SPI reads return 0; Serial/String are
  subsets; one run per WS session; 600 s max run; function-prototype
  auto-declaration is a simple pass (documented in PROTOCOL.md).
- Athena SSH from this VM: use
  `~/workspace/tooling/ssh-venv/bin/python
  ~/workspace/ha-slicer-ai/deploy/athena_jon.py` (paramiko lives in
  that venv; system python3 lost it after a runtime restart).

## Roadmap note
Phase 5 (Polish iteration, Antigravity) is recorded in SPEC.md after
Phase 4 — presentation only, functional core unchanged. Not started.
Phase 6 (Advanced Build section — AI builds whole real projects like
the Fletcher arm, renders them running, verified in-app before any
physical build) is recorded in SPEC.md after Phase 5, including "the
advanced workflow": brainstorm with Helios/Claude → physical parts
built in SolidCraft (same models imported into the app's project
view, with joint/pivot metadata) → project comes to life in the app
(AI wires/codes/runs it) → the in-app Phase 4 agent stays throughout
→ only then print + wire for real → final stage: export & flash the
EXACT simulated code (hash-stamped package) onto the real boards
through the Raspberry Pi flash station, with board identification +
Jon's confirmation before any flash. Also recorded: "Live Helios
session" in SPEC's Phase 4 agent section — Helios joins Jon's open
project live via the Nexus hub (same tool surface as the in-app
agent, visible/announced/undoable, session explicitly opened and
ended by Jon) so they can iterate on a project in real time from
Jon's normal chat; Phase 6 inherits it. Not started.

# Run B — app side (v0.3.0, versionCode 4)

## What was built
- **Project model (`model/Model.kt`):** added `arduinoCode: String = ""` and `arduinoLibraries: List<String> = emptyList()` with kotlinx.serialization defaults so all older saved projects still load cleanly.
- **BenchCore client & runner (`benchcore/` package):**
  - `BenchCoreProtocol.kt`: typed `@Serializable` kotlinx.serialization models for every message in `benchcore/PROTOCOL.md` (v0.1.0) discriminated on `"type"` (`run`, `stop`, `value`, `error`, `serialIn`, `started`, `compile_error`, `protocol_error`, `process_error`, `stopped`, `pinMode`, `digitalWrite`, `analogWrite`, `serial`, `i2cWrite`, `spiWrite`, `neoPixel`, `digitalRead`, `analogRead`, `i2cRead`, `dhtRead`), HTTP response models (`HealthResponse`, `LibraryEntry`, `LibrariesResponse`), built-in 8-entry fallback catalog matching `benchcore/server/libraries.json`, strict `BenchCodec` (rejects malformed/unknown JSON without throwing out of the client), and WS/HTTP URL helpers.
  - `BenchTransport.kt`: `BenchTransport` + `BenchTransportListener` abstraction with `OkHttpBenchTransport` backed by `com.squareup.okhttp3:okhttp:4.12.0` (`readTimeout = 0` for long-lived WebSockets, 20 s ping interval). JVM tests inject a fake transport.
  - `BenchCoreClient.kt`: sends `run` (sketch + trimmed libraries) on open; routes hardware events (`pinMode`, `digitalWrite`, `analogWrite` scaled 0..255 → 10-bit PWM, line-buffered `serial` → console sink, `i2cWrite`, `spiWrite`, `neoPixel`) to the CURRENT `HardwareBus` through `BenchBridge` (the same bridge MicroPython uses); answers synchronous read requests (`digitalRead`, `analogRead`, `i2cRead`, `dhtRead`) with matching `id` (`ValueResponse`) or `ErrorResponse` when the bus throws (e.g. unwired DHT / I2C NACK); formats `compile_error` with exact headings (`"BenchCore could not build this sketch:"` for `stage=libraries`, `"Compiler said:"` for `stage=compile`, verbatim service text); handles `started`, `protocol_error`, `process_error`, `stopped`, and `sendSerial()` (`serialIn`).
  - `BenchCoreRunner.kt`: matches `MicroPythonRunner` shape (`state` / `console` StateFlows, `start`, `stop`, `clearConsole`, plus `sendSerial`), guarded by a session sequence token so stale socket callbacks cannot touch a subsequent run.
  - `BenchCoreApi.kt`: non-blocking `GET /health` and `GET /libraries` checks against the HTTP form of the configured address; never crashes or throws to UI callers.
  - `BenchCoreSettings.kt`: persists the BenchCore address in `benchcore_settings.json` next to `projects.json` in `filesDir` (plain `java.io.File` JSON store, JVM-testable; default `ws://100.67.98.121:8650/session`).
  - `AndroidManifest.xml`: enabled `android:usesCleartextTraffic="true"` so Android 9+ allows `ws://` and `http://` to Athena's Tailscale IP.
- **Shared console & combined RunLock (`runtime/RunLock.kt`, `runtime/NativeRunner.kt`, `ui/AppViewModel.kt`):**
  - `AppViewModel` shares one `MutableStateFlow<List<String>>` console across `NativeRunner` and `BenchCoreRunner`, and exposes ONE combined `runState` via `RunLock.combinedState(mpState, arduinoState, activeEngine)`. Starting either engine stops the other first; bench edits are locked during Arduino runs via the exact same `RunLock` path as MicroPython.
- **Code panel & Projects panel (`ui/Panels.kt`, `MainActivity.kt`):**
  - Replaced the disabled Phase 3 Arduino placeholder with the real **Arduino C++ (BenchCore)** section: `sketch.ino` monospace editor bound to `project.arduinoCode`, `"Libraries (one per line)"` editor bound to `project.arduinoLibraries`, `"Load Arduino demo"`, always-enabled `"Compile & run on BenchCore"`, `"Stop"`, quiet `"BenchCore: reachable / not checked / unreachable"` indicator (pings `GET /health` when Code opens and when the address changes), and `"Supported on BenchCore"` list (fetched from `/libraries` when reachable, fallback to the built-in 8 entries).
  - Shared console sublabel identifies it as both MicroPython `print()` and Arduino Serial monitor; while an Arduino run is active, a Serial input row (text field + Send) emits `serialIn`.
  - Projects panel adds the persisted `"BenchCore address"` field + `"Save & check"` action and status line. MicroPython section unchanged.
- **Demo sketches (`data/ArduinoDemos.kt`):**
  - `DEMO` (DevKitC sample bench): LED blink on GPIO32, DHT22 on GPIO33 printed to Serial, SSD1306 128×64 OLED on I2C SDA 21 / SCL 22 (`0x3C`). Libraries: `Adafruit GFX Library`, `Adafruit SSD1306`, `DHT sensor library`.
  - `MOSAICO` (ESP32-S3 Mosaico bench): PIR on GPIO4 → bright red NeoPixel alert on GPIO48 + red `MOTION!` banner; LDR `analogRead` on GPIO1 → NeoPixel colour/brightness + ST7735 160×128 status view (SCK 12, MOSI 11, CS 10, DC 9, RST 14; touch CS 15 & camera CS 17 held HIGH). Libraries: `Adafruit GFX Library`, `Adafruit ST7735 and ST7789 Library`, `Adafruit NeoPixel`.
  - Both carry plain-language teaching comments on every block and use only supported BenchCore libraries.
- **SPEC & version:** `SPEC.md` updated to mark Phase 3 built (Athena `100.67.98.121:8650`, libraries-honesty rule); `app/build.gradle.kts` bumped to `versionCode = 4`, `versionName = "0.3.0"`.

## Build & test results (`:app:assembleDebug :app:testDebugUnitTest --rerun-tasks`)
- **`BUILD SUCCESSFUL in 1m 37s`** (47 actionable tasks executed).
- APK `app/build/outputs/apk/debug/app-debug.apk` (18 MB): `aapt2 dump badging` confirms `versionCode='4' versionName='0.3.0'`, `native-code: 'arm64-v8a' 'x86_64'`; `apksigner verify` confirms permanent signing key `CN=ESP32 Project Maker, O=Jondude1` (SHA-256 `f532c22a...`).
- **Tests: 88 run, 0 failed, 0 errors, 0 skipped** (all 74 existing tests untouched and green + 14 new `BenchCoreTest` tests):
  - `DataIntegrityTest`: 5
  - `ValidationTest`: 11
  - `RuntimeBusTest`: 16 (old-format project JSON test extended to assert default `arduinoCode`/`arduinoLibraries`)
  - `NativeRunnerHostTest`: 7 (real MicroPython host end-to-end, still green)
  - `MosaicoTest`: 8
  - `Pass2Test`: 15
  - `GeometryTest`: 12
  - `BenchCoreTest`: 14 (new: all 21 protocol message types round-trip, malformed/unknown JSON rejection without crashing client, URL normalization, `digitalWrite`/`analogWrite` → demo LED, `digitalRead`/`analogRead` on live Mosaico PIR/LDR, `dhtRead` success + unwired GPIO `error` reply, `i2cWrite`/`i2cRead`/`spiWrite`/`neoPixel` through `BenchBridge`, `compile_error` headings for `libraries` and `compile`, `serial` buffering + `sendSerial` (`serialIn`) + `stop`, `process_error` & connection failure → `ERROR`, `BenchCoreRunner` shared console + `RunLock.combinedState`, `BenchCoreSettings` persistence/fallback, old/new project JSON round-trip, demo sketches pin/library checks).

## Live check against Athena BenchCore (manual JVM harness — NOT a unit test)
- **What ran where:** ran `BenchCoreLiveHarness` (in `app/src/test/.../BenchCoreLiveHarness.kt`, plain `main()`, zero JUnit `@Test` methods) on this sandbox VM's JVM using the **real Kotlin app code path** (`BenchCoreApi`, `OkHttpBenchTransport`, `BenchCoreClient`, `BenchBridge`, `HardwareBus`, `DemoProject`, `MosaicoProject`, `ArduinoDemos.DEMO`, `ArduinoDemos.MOSAICO`) against live BenchCore on Athena (`ws://100.67.98.121:8650/session`).
- **Proxy note:** from this sandbox VM, Athena is reachable only through the tailnet HTTP `CONNECT` proxy (`hatch-egress-proxy:3130`). `BenchCoreLiveHarness` wraps OkHttp's `SocketFactory` with an HTTP `CONNECT` tunnel for the VM check; production app code (`defaultBenchOkHttpClient()`) connects directly over Tailscale with no proxy (for Jon's Galaxy Tab).
- **Observed transcript (2026-12-03, ALL LIVE CHECKS PASSED):**
  - `[1/4] GET /health` → `status=REACHABLE, HealthResponse(ok=true, service=benchcore, version=0.1.0, compiler=g++ (Debian 12.2.0-14+deb12u1) 12.2.0)`
  - `[2/4] GET /libraries` → 8 entries: `Serial`, `Wire`, `SPI`, `Adafruit GFX Library`, `Adafruit SSD1306`, `Adafruit ST7735 and ST7789 Library`, `DHT sensor library`, `Adafruit NeoPixel`
  - `[3/4] ArduinoDemos.DEMO` on real `HardwareBus(DemoProject)` (`temp=26.5, hum=41.0`):
    - Compiled on Athena and streamed `Demo sketch ready (LED GPIO32, DHT22 GPIO33, OLED 0x3C).` + `#1  temperature=26.5 C  humidity=41.0 %`
    - `led1` transitioned `false → true` via GPIO32 `digitalWrite`; `oled1` SSD1306 framebuffer received **247 lit pixels** over I2C `0x3C`
    - `client.stop()` → `Stopped.`, final state `FINISHED`
  - `[4/4] ArduinoDemos.MOSAICO` on real `HardwareBus(MosaicoProject)` (`lightPct=20`, `motion=false → true`):
    - Calm phase: Serial `MOSAICO light=20% motion=no leds=warm`, all 8 NeoPixels `0xFF7814`, ST7735 `tftNonBlack=545`
    - Live bus flip `motion=true`: Serial `MOSAICO light=20% motion=YES leds=ALERT`, all 8 NeoPixels flipped to `0xFF0000`, ST7735 `tftNonBlack=6353` (red `MOTION!` banner drawn over SPI)
    - `client.stop()` → `Stopped.`, final state `FINISHED`

## Honest notes / remaining device checks
- Not verified on a physical Android tablet/emulator (none available in this VM): Compose UI layout of the expanded CodePanel / Projects BenchCore address field and direct Tailscale socket connectivity from ART on Jon's Galaxy Tab remain to be eyeballed on device after the in-app update to v0.3.0.
- `android:usesCleartextTraffic="true"` is set so Android 9+ allows `ws://` and `http://` to Athena's tailnet IP.

## Delivery (v0.3.0)
- **Commit:** remote `6a70fe7690513d9083078bf354915b6f48f69bde` on `main` (parent = v0.2.1 remote commit `67440b7781ba32e6b46a7c8d2eaace73958f3a56`); local clone commit `af0ef4cf693c0114b66e15a969fb39ad96242e72`. 53 changed files pushed via `gh_push_tree.py` (clone reset to `origin/main` first; `benchcore/` and `PHASE3-REPORT.md` included; build dirs, `__pycache__`, logs, and working briefs excluded). Message: `"Phase 3: BenchCore Arduino C++ service + app integration (v0.3.0)"`.
- **Tag:** `v0.3.0` → `6a70fe7690513d9083078bf354915b6f48f69bde` (created via GitHub refs API).
- **Actions:** run **47195877635** (`Release` workflow, tag `v0.3.0`, https://github.com/Jondude1/ESP32-Project-Maker/actions/runs/47195877635) — **completed / success** (all steps green: Build debug APK + Name the APK + Publish GitHub Release).
- **Release:** https://github.com/Jondude1/ESP32-Project-Maker/releases/tag/v0.3.0 — asset `ESP32ProjectMaker-v0.3.0.apk` (18,316,787 bytes, `uploaded`), `draft=false`, `prerelease=false`; `releases/latest` returns `v0.3.0`.
- **Remote-tree comparison:** remote recursive tree of `6a70fe769` vs the 333-file pre-push snapshot by git blob SHA-1: **333/333 identical, 0 missing, 0 extra, 0 diff, not truncated.**
- Note: the pushed copy of this report shows the pre-push placeholder lines for this Delivery section; this workspace copy is the filled-in one (same pattern as `PHASE2-REPORT.md`).
