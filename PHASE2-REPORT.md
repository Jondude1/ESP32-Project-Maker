# Phase 2 report — MicroPython runtime (v0.2.0, versionCode 2)

## Interpreter route: C1 native MicroPython — SUCCEEDED (Chaquopy fallback not used)
- **Real MicroPython v1.24.1**, cross-compiled with NDK r27c (clang, android-26) into `libmicropython_bench.so`
  for **arm64-v8a (≈350 KB) and x86_64**, built inside the normal Gradle build (`externalNativeBuild { ndkBuild }`,
  `ndkVersion = "27.2.12479018"`; cmake is not available in this sandbox, ndk-build ships in the NDK).
- Why not Chaquopy: it was only the fallback if the native build walled. It didn't: after the NDK/host setup
  (done in the first run) the Android compile+link took ~5 minutes of the reduced 25-minute timebox. The UI therefore
  says plainly: *"Real MicroPython 1.24.1 (native, running on this device) with a simulated machine module"*.
- Full log of every command and error (NDK install deviation, embed-port approach, each compile/link error, the
  `type(sys)(name)` problem): `docs/NATIVE-ATTEMPT.md`.
- Shape: embed-port recipe (not `ports/minimal`) + custom `mpconfigport.h`; a C module `_bench` whose functions are thin
  JNI calls into Kotlin `BenchBridge` (one bus implementation); JNI entry points `NativeRunner.nativeRun/nativeStop`.
  Shims (machine/utime/dht/ssd1306) are Python source in assets, `exec`ed into real modules by a bootstrap before the
  user code in the same interpreter. `framebuf` is MicroPython's native module (real `text()`/MONO_VLSB — no shim).

## Build + test results (final run, `clean :app:assembleDebug :app:testDebugUnitTest`)
- **`BUILD SUCCESSFUL in 1m 53s`, 48 actionable tasks** — includes `buildNdkBuildDebug[arm64-v8a]` and `[x86_64]`.
- APK: `app-debug.apk` 17.6 MB, contains `lib/arm64-v8a/libmicropython_bench.so`, `lib/x86_64/…`, `assets/pyshims/*`;
  `aapt2 dump badging`: `versionCode='2' versionName='0.2.0'`, `native-code: 'arm64-v8a' 'x86_64'`.
- **Tests: 37 run, 0 failed, 0 skipped** = DataIntegrityTest 5 + ValidationTest 11 (the original 16, untouched) +
  RuntimeBusTest 16 (new: LED/GPIO32, wire-net read, pull-up/input-only, button net-join, ADC LDR/pot, PIR live, HC-SR04
  echo, DHT bridge + no-sensor throw, SSD1306 horizontal/page addressing + display-off keeps buffer, I2C scan incl. BME280
  only-when-powered + NACK, BME280 registers track temperature, RC522 version reg, PWM round trip, cooperative sleep stop,
  old-format project JSON) + NativeRunnerHostTest 5 (new, end-to-end, below).
- **End-to-end proof:** `NativeRunnerHostTest` builds the *same C sources* for the host (`cpp/tools/build-host.sh`) and runs
  real MicroPython in the JVM against the real bus: `sys.implementation` = micropython 1.24.1; the **full demo script** runs
  (upstream `ssd1306.py` + native framebuf → >100 lit pixels in the Kotlin SSD1306 model; DHT22 readings follow the World
  values live; LED lit; I2C scan prints `['0x3c']`); uncaught error → real MicroPython traceback + ERROR state; Stop
  interrupts `while True: pass`; input-only GPIO write → `ValueError`; unknown I2C address → `OSError 19`; UTF-8 output.
  The test is *skipped, not failed*, if the host library isn't built (it was built for the verified run).
- **Not verified:** the Android `.so` has compiled, linked and been packaged for both ABIs but **has not been executed on a
  device or emulator** (none available here). Remaining Android-only risk: ART JNI/thread behaviour and bionic differences
  in code that is otherwise identical to the host-tested path. First thing to do on a phone: Code tab → Load demo → Run.

## Files added / changed
- New `runtime/`: `EnvironmentState`, `HardwareBus`, `BenchBridge`, `Exceptions`, `MicroPythonRunner`, `NativeRunner`
  (+ `UnavailableRunner`), `devices/Ssd1306Device`, `devices/Bme280Device`.
- New native: `app/src/main/cpp/` (`Android.mk`, `Application.mk`, `bench_module.c`, `mpconfigport.h`, `port/`,
  `mp/` = MicroPython 1.24.1 sources + generated headers, `tools/` scripts).
- New assets: `app/src/main/assets/pyshims/{machine,utime,dht,ssd1306}.py` + `NOTICE.md` (ssd1306.py is upstream, unmodified).
- New `data/DemoScript.kt`; new tests `RuntimeBusTest.kt`, `NativeRunnerHostTest.kt`; `docs/NATIVE-ATTEMPT.md`.
- Changed: `model/Model.kt` (`Project.microPythonCode`, default `""`), `ui/AppViewModel.kt` (bus ownership, runner, env, buttons,
  code), `ui/Panels.kt` (`CodePanel(vm)`, `EnvironmentPanel`), `ui/Workbench.kt` (LED glow, OLED framebuffer, button tap),
  `MainActivity.kt` (World sheet/tab, "Phase 2 bench"), `app/build.gradle.kts` (version, NDK, host-lib test property), `README.md`.
- Untouched: Arduino section text/disabled button, `AgentPanel`, `.github/`, `Appearance.kt`. No commit/push (no .git).

## machine-module API surface (real MicroPython, simulated hardware)
`Pin` (IN/OUT/OPEN_DRAIN, PULL_UP/PULL_DOWN, value/on/off/toggle/mode/pull/init; `irq` → NotImplementedError),
`ADC` (read, read_u16, read_uv, atten, width), `PWM` (freq, duty, duty_u16, init, deinit), `I2C`/`SoftI2C` (scan, writeto,
writevto, readfrom, readfrom_into, writeto_mem, readfrom_mem(_into)), `SPI`/`SoftSPI` (write, read, readinto, write_readinto),
`UART` (write, read, readline, any — loopback), `Timer` (ONE_SHOT/PERIODIC, software), `freq`, `unique_id`, `idle`,
`disable_irq/enable_irq`, `time_pulse_us`, `reset` (prints, ends run), `lightsleep`. `utime`/`time`: sleep, sleep_ms, sleep_us,
ticks_ms/us/cpu/diff/add, time. `dht`: DHT11/DHT22 (measure/temperature/humidity). `ssd1306`: upstream driver. `framebuf`: native.

## Stop behaviour
Stop sets the bus `stopRequested` flag (every bridge call and every sleep checks it, sleeps wake every ≤10 ms →
`StopRequestedException` → Python `KeyboardInterrupt`) **and** calls `mp_sched_keyboard_interrupt()`, so even a pure-Python busy
loop is interrupted (tested). Console shows `Stopped.` and the state is FINISHED. A user `except:`/`except KeyboardInterrupt`
that swallows it can keep running (same as real MicroPython Ctrl-C); a long native call can't be preempted. Editing the bench
while running also stops the run (the bus is rebuilt).

## Simplifications and gaps (honest list)
- Resistors merge nets (zero-ohm); conflicts resolve "0 V wins". No analog divider math: ADC is rule-based (pot wiper → potPct,
  LDR leg → lightPct, MQ-2 AOUT fixed 1200, else rail high/low = 4095/0). Pot ends/LDR resistance not modelled.
- I2C routes by address among *powered* devices (VCC/GND on power/ground nets); the pins given to `I2C(…, scl, sda)` are not
  cross-checked against the wiring. BME280 is only at 0x76; compensation is inverted from Bosch formulas with fixed calibration
  (temp ≈0.01 °C, humidity ≈1 %RH, pressure fixed ≈1013 hPa — the world has no pressure slider); measurement modes ignored.
  SSD1306 ignores contrast/flip/scroll commands and shows GDDRAM as-is.
- SPI: only the RC522 register file (version 0x37 → 0x92) plus accept-and-ignore for TFT; no real card reads. UART is loopback only.
- HC-SR04 is pin-level (falling TRIG edge → ECHO high for distance×58 µs, real time); `measureDistanceCm` also exists. µs-timing from
  Python depends on JNI call latency (fine for ms-scale pulses).
- DHT errors surface as `OSError(19)` (not "DHT timeout"); the Kotlin exception text is dropped for OSError. No `Pin.irq`, RTC, touch,
  DAC, I2S, deepsleep. `Timer` callbacks only fire inside `utime` sleeps/ticks (no interrupts; a loop that never sleeps never fires them).
- `open()` always raises OSError (no filesystem); `import` only finds the bundled shim modules + MicroPython built-ins (no `time`
  other than the alias to `utime`, no `os`, `json`, `random`, `network`). 2 MB GC heap per run. One run at a time.
- LED model: lit = anode HIGH (PWM duty>0 counts) and cathode on a ground net; no brightness, no current limiting, RGB = any channel.
  Direct writes to `bus.environment.value` update reads live but only `updateEnvironment` also refreshes LED state.
- 16 KB-page alignment is set for the .so; release/R8 hasn't been exercised (minify is off; `BenchBridge`/`NativeRunner` JNI names
  would need keep rules if that changes). Generated MicroPython headers are checked in; regenerate with `cpp/tools/regen-and-build.sh`.
- Not exercised on a device: see above. No UI screenshots were taken (no emulator).

## Acceptance checklist
- [x] assembleDebug green — `BUILD SUCCESSFUL in 1m 53s` (clean build, 48 tasks)
- [x] testDebugUnitTest green — 37 tests, 0 failures, 0 skipped (16 old + 21 new)
- [x] Interpreter route — native MicroPython 1.24.1 (C1), details in `docs/NATIVE-ATTEMPT.md`; Chaquopy not needed
- [x] Demo script — `data/DemoScript.kt`, exercised end-to-end by `NativeRunnerHostTest`
- [x] versionName 0.2.0 / versionCode 2 — confirmed with `aapt2 dump badging`
- [x] PHASE2-REPORT.md written, gaps listed
- [x] Arduino + agent placeholders untouched

---

# Mosaico demo pass (first-boot project)

A fresh install now opens **Mosaico** (modular ESP32-S3: battery tile, touch display, PIR + LDR + NeoPixels, camera) with its
MicroPython script prefilled; the old DevKitC + DHT22 + OLED + LED bench is the second project in the list. Existing installs are
untouched (`firstBootProjects()` is only used when no projects file exists).

## Parts added (`Parts.kt` + `Appearance.kt`)
- `battery-tile` (Power, 3×3): `5V` POWER_OUT 5.0 V, `3V3` POWER_OUT 3.3 V, `GND`.
- `camera-ov2640-spi` (Modules, 4×3): VCC 3.3 V, GND, SCK/MOSI/MISO/CS (SPI), SDA/SCL (SCCB, I2C address 0x30).
- `touch-display` (Displays, 5×3.5 — one unit wider than the brief's ~4 so the 7 pins don't collide): VCC, GND, SCK, MOSI, CS, DC, RST, `T_CS`, `T_IRQ`.
- Reused: `pir-hcsr501`, `ldr`, `neopixel-strip`, `resistor-10k`.

## Final pin map (as wired in `data/MosaicoProject.kt`, ESP32-S3-DevKitC-1)
| Signal | Pin |
|---|---|
| Battery 5V → board 5V, PIR VCC, NeoPixel VCC; battery GND → board GND + every part GND | — |
| Board 3V3 → display VCC, camera VCC, LDR leg A | — |
| PIR OUT | GPIO4 |
| LDR leg B (+ 10 kΩ GPIO1→GND divider leg) | GPIO1 (ADC1) |
| NeoPixel DIN | GPIO48 (board data has no oddity; real DevKitC-1 RGB pin) |
| Display SCK / MOSI / CS / DC / RST | GPIO12 / 11 / 10 / 9 / 14 |
| Touch T_CS / T_IRQ | GPIO15 / 16 |
| Camera SCK, MOSI (shared with display) / MISO / CS | GPIO12, 11 / 13 / 17 |
| Camera SDA / SCL | GPIO8 / 18 |

No strapping pins (0/3/45/46) are used. Validation: **0 errors, 0 warnings** (only the standing ADC2/Wi-Fi INFO notes on GPIO10–18).
Layout: board (200,40); display right of it; PIR/LDR/10k/NeoPixel cluster top-right; camera bottom-right; battery tile bottom-left.
Pairwise rectangle overlap (board + all 7 parts) is asserted in a test.

## Runtime additions and simplifications
- **NeoPixel**: `HardwareBus.neoPixelWrite(gpio, rgb)` finds the strip whose DIN shares a net with the GPIO and publishes
  `neoPixelColors: StateFlow<Map<String, List<Int>>>` (0xRRGGBB per LED). Bridge primitive `neoPixelWrite`; Python `neopixel.py`
  keeps a GRB wire-order buffer (real semantics: `fill`, `__setitem__`, `__getitem__`, `len`, IndexError, `write`) and sends RGB.
  Bench renders the strip's LEDs from the bus colours (accent dots when nothing has been written). No timing, no brightness model.
- **ST7735** (`St7735Device`): 160×128 RGB565 framebuffer; SWRESET/SLPOUT/COLMOD/DISPON accepted-ignored, CASET/RASET windows,
  RAMWR sequential write with window wrap, MADCTL stored but **only rotation 0 modelled** (no rotation/mirror/BGR). No pixel readback.
  SPI is routed by chip select (the display or camera whose CS net is driven low) and the bus reads the display's **DC net level** for
  command/data. With nothing selected, the RC522 path is unchanged. `st7735.py` is a `framebuf.FrameBuffer` (RGB565) subclass:
  `fill`, `text`, `rect`…, `show()` = CASET/RASET/RAMWR blit; `color565()` returns the byte-swapped value (framebuf is little-endian,
  the panel big-endian). The old `tft-st7735` part uses the same device. Bench draws the framebuffer as a bitmap in the part.
- **Touch (simulated)**: `bus.touch(x, y)` (UI) → `lastTouch`; bridge `touchRead()` returns `(x, y)` or None and **consumes** the tap
  (like a pending IRQ). Workbench: while a run is active, tapping the touch-display's screen area sets touch coordinates scaled to 160×128
  and does not select the part; otherwise it selects as usual. Python: `st7735.touch()`. T_CS/T_IRQ are wired but not electrically modelled.
- **Camera** (`CameraDevice`, **synthetic**): ArduCAM-style SPI registers (test, FIFO control capture/clear, version 0x73, status done bit,
  FIFO length) + SCCB product id (0x26 0x42) at I2C 0x30 (appears in `i2c.scan()` only when powered). A capture reports
  `2000 + lightPct×400` bytes of flat grey scaled by light. `camera.py`: `OV2640(spi, cs, i2c).probe()` → 0x2642, `.capture()` → length.
  The demo script does not use it; it is wired, powered and probe-able.
- **Pre-existing shim bug fixed**: this MicroPython build has no bytearray slice assignment, so `SPI.readinto/write_readinto` and
  `I2C.readfrom_into/readfrom_mem_into` (`buf[:] = …`) raised TypeError. They now copy element-wise (found by the camera shim test).
- **Native**: two new `_bench` functions (`neoPixelWrite`, `touchRead`) → qstr headers regenerated (`regen-and-build.sh`), both ABIs and the host lib rebuilt.

## Script behaviour (`data/MosaicoScript.kt`, prefilled; "Load demo example" loads it on the Mosaico project)
Loop every 200 ms: LDR ADC → light %; PIR → motion; LEDs: motion → all 8 LEDs red alert (255,0,0); else light <35 % warm (255,120,20),
<70 % soft (90,90,60), otherwise dim blue (0,10,50). Display home view: "MOSAICO", Light %, Motion yes/no, LED state, last tap, and a red
"MOTION!" banner while motion lasts (redraw on change, at least every second). One `MOSAICO light=… motion=… leds=…` console line per second.
Uses only Pin/ADC/SPI, utime, `neopixel`, `st7735`. Light and Motion are driven from the existing World sliders.

## Tests (all JVM)
New `MosaicoTest` (8): validates with no errors/warnings; every wire/part references real pins/parts; no overlapping rectangles;
first-boot project list (Mosaico, then old demo) + Mosaico id/name/board/code; NeoPixel GPIO48 write → bus colours (+ no-strip error);
ST7735 CS/DC/CASET/RASET/RAMWR via the bridge SPI path incl. window wrap and CS-high ignore; touch consume/clamp/no-display; camera SCCB probe,
SPI capture, size follows light.
New in `NativeRunnerHostTest` (2): the **real Mosaico script on real MicroPython** with motion=true, light=20 %: status line
`MOSAICO light=20% motion=YES leds=ALERT`, display lit (>4000 non-black pixels), all 8 NeoPixels 0xFF0000; then motion off → warm 0xFF7814 +
`leds=warm` line, light 90 % → dim blue 0x000A32, a bench touch changes the screen and is consumed; clean Stop. Plus neopixel/camera shim semantics.
Nothing was dropped. (The host test is skipped, not failed, when the host lib is absent; it was built and run for the numbers below.)

## Final verification — `clean :app:assembleDebug :app:testDebugUnitTest`
- **`BUILD SUCCESSFUL in 1m 21s`**; APK `app-debug.apk` 17.6 MB with `lib/{arm64-v8a,x86_64}/libmicropython_bench.so` and `assets/pyshims/{camera,neopixel,st7735,…}.py`.
- **Tests: 47 run, 0 failed, 0 skipped** = DataIntegrityTest 5 + ValidationTest 11 + RuntimeBusTest 16 + NativeRunnerHostTest 7 (5 + 2 new) + MosaicoTest 8 (new). All 37 earlier tests unchanged and green.
- **Not verified**: still no device/emulator — the Workbench rendering (framebuffer bitmap, NeoPixel LEDs, tap-to-touch hit-testing) compiles
  but has not been seen on a screen; no screenshots. The Android `.so` has not been executed on a device (same caveat as pass 1).

---

# Pass 2 — layout fixes, selector thumbnails, in-app updater, part controls, run lock (v0.2.0)

## Layout fixes (Jon's device test: "It's all disproportioned")
- **Tablet (Expanded ≥ 840 dp):** Boards + Parts are now ONE ~260 dp left column with a Parts / Boards tab switch; the right pane
  (Checks / Code / World / Guide) is ~320 dp; the bench takes all remaining width. Both are real panes in the row — no overlay on tablet.
  Mid-width screens (Medium, 600–840 dp, e.g. split screen) get the bench + one inline 300 dp pane with every tab (scrollable tab row), so
  nothing floats over the bench there either. Phone keeps bottom sheets.
- **Zoom-to-fit:** `fitView()` (Geometry.kt, pure + tested) computes scale/offset from the board + parts bounding box, the measured
  bench viewport and screen density (24 dp margin, scale capped 0.15–1.5). Applied once per (project id, part count); manual pan/zoom is
  not fought afterwards. Min pinch zoom lowered to 0.15 so large benches can still be zoomed out.
- **Demo bench:** positions only (wires unchanged): DHT22 (380,40), OLED (560,40), resistor (380,300), LED (560,300), breadboard
  (330,480). A test asserts board + all parts are pairwise non-overlapping (same for Mosaico after the board got wider).
- **Board proportions/labels:** board width 180 → 230 dp, pin labels 9 → 10.5 sp in fixed 64 dp label boxes (left aligned / right aligned) inside
  the board edge, so nothing clips outside the board; chip subtitle 10.5 sp.

## Selector thumbnails
- `ui/ThumbnailSpec.kt` (pure, from `Appearance.kt` fill/accent/ShapeKind + the bench's own pin geometry) and `ui/Thumbnails.kt`
  (`PartThumbnail(def)`, `BoardThumbnail(def)`, 56 dp Canvas). Cards: thumbnail left, name bold, description max 2 lines, "+ Add" kept (greyed while locked).
- **Coverage (asserted by test): 60/60 parts, 10/10 boards** (the catalogue is 60 parts now, not 57 — the Mosaico pass added 3). Category-default
  parts render their category colour + accent block + real pin dots; nothing is blank. Not seen on a screen (no device/emulator).

## Part controls on the bus (Wokwi findings §7a)
`runtime/PartControls.kt`: `PartControl(instanceId, name, label, kind SLIDER/TOGGLE/VALUE, min, max, unit, step)`.
`HardwareBus.controls()`, `setControl(instance, name, value)` (clamps to range), `getControl(instance, name)` (unknown → IllegalArgumentException).
DHT11/DHT22/BME280 → `temperature`, `humidity`; pushbutton → `pressed` (drives the existing button/net mechanism); PIR → `motion`;
HC-SR04 → `distance`; LDR → `light`; pot → `value`. The global environment stays the backing store. The World panel sliders call
`vm.setWorld(name, …)`, which routes through `setControl` when a matching part is placed (falls back to the global environment otherwise);
the panel also lists the named controls present on the bench.

## Run-state bench lock (§7b)
`RunLock.canEdit(state)` (pure, tested). While RUNNING, `AppViewModel` makes add/remove/move part, move board, change board, add/delete wire
no-ops, and the Workbench toolbar shows "Running — bench locked. Stop the code to edit." Button taps, World/control changes, code text and
console stay live. (Opening/creating/deleting a project while running still just stops the run, as before.)

## Console / main.py / REPL (§7c)
Console stays always visible. The editor is labelled `main.py` ("project code = main.py, Run starts it like a boot").
**REPL: NOT built — named follow-on, not faked.** Assessment: pass 1's `nativeRun` creates the heap, `mp_init()`s, runs bootstrap + code, then
`mp_deinit()`s and frees the heap — nothing survives Stop/program end, so a post-run REPL is not an addition on top of the runner but needs
(1) a persistent interpreter session in `bench_module.c` (init once, keep globals/heap, separate `exec line` entry point using
`MP_PARSE_SINGLE_INPUT` with expression echo, multi-line/continuation handling, and the stack-top/JNI-env bookkeeping per calling thread),
(2) regenerated qstr headers if new names are used (`regen-and-build.sh`), rebuild of both ABIs + the host lib, (3) lifecycle rules against
the bus rebuild/Stop paths, and (4) a host end-to-end test. That is a native-engine change with no device to verify the ART/JNI side on, so it is
sized as its own iteration. A "No REPL yet" note is shown under the console. CPython `code.InteractiveConsole` is not an option (the engine is MicroPython).

## In-app updater (landed)
`update/Updater.kt`: on launch (fire-and-forget on IO, failures silent) and via "Check for updates (installed X)" in the Projects panel, GETs
`api.github.com/repos/Jondude1/ESP32-Project-Maker/releases/latest` with `HttpURLConnection` (manual redirect following), parses with
kotlinx.serialization, compares `tag_name` (strip "v") to `BuildConfig.VERSION_NAME` with the pure `isNewer()`. If newer, a banner at the top says
"Version X.Y.Z available — Update / Dismiss". Update downloads the `.apk` asset to `cacheDir/updates/`, then opens the installer via `ACTION_VIEW` + FileProvider
(`${applicationId}.fileprovider`, `res/xml/file_paths.xml`); if the app isn't yet allowed to install packages it opens the "install unknown apps" settings page
(`REQUEST_INSTALL_PACKAGES` + `INTERNET` declared). No background service, no silent install.
**Beyond the brief, deliberately:** a permanent signing key (`keystore/esp32projectmaker.jks`, committed per Jon's self-updating-app rule) now signs debug AND
release builds — CI debug keys change every run and Android refuses updates signed with a different key, so without this the updater could find v0.2.1 but never install it.
**Consequence for Jon:** the v0.1.0 on his Tab was signed with a throwaway CI key, so v0.2.0 will not install over it — uninstall once (wipes app data/projects), install v0.2.0;
every later release then updates in place. Not tried on a device.

## SPEC updates
New "Iteration delivery" section; Jon's code principle (locked answer 5); "Code teaching" bullet in the AI agent section; Part controls, run-state editing rule,
console (+REPL/plotter follow-ons), starter-project gallery, libraries-by-name note for Phase 3, board-variant-attrs note, custom parts/boards parked post-Phase-4,
"wires are the nets" validated model + electrical validation as differentiator; tablet layout/thumbnail text updated. Both demo scripts already carry plain-language
comments on every block (checked; no change needed).

## Tests
**62 run, 0 failed, 0 skipped** = the 47 previous (DataIntegrity 5, Validation 11, RuntimeBus 16, Mosaico 8, NativeRunnerHost 7) + new `Pass2Test` 15
(isNewer ×2, parseRelease, controls on demo/all sensor types/Mosaico, setControl → DHT reads / sonar / button / pot / light / motion, unknown control, RunLock,
demo + Mosaico no-overlap, fitView, thumbnails 60/60 + 10/10, appearance match). `:app:assembleDebug` green; APK versionCode 2 / versionName 0.2.0, arm64-v8a + x86_64,
signed with the permanent key (apksigner verify OK).

## Delivery
- **Commit:** remote `9287c0db182f87c76f0e866e2224d3bfd696f9e5` on `main` (parent = Phase 1 CI commit `b291506`). The local clone commit is `d1970f4` — the
  helper re-creates the commit through the Git Data API with the same tree, so the hashes differ. Message: "Phase 2: MicroPython runtime, environment panel, layout fixes,
  selector thumbnails, in-app updater (v0.2.0)". Pushed via `gh_push_tree.py` (277 changed files, ~11 min; the cpp tree is only 2.9 MB so no batching was needed).
- **Tag:** `v0.2.0` → remote commit `9287c0d` (created through the GitHub refs API with the same credential helper).
- **Actions:** run **47178556886** (Release workflow, tag v0.2.0) — **completed / success**; all steps green including Build debug APK (CI built the NDK .so) and Publish Release.
- **Release:** https://github.com/Jondude1/ESP32-Project-Maker/releases/tag/v0.2.0 — asset `ESP32ProjectMaker-v0.2.0.apk` (17,668,634 bytes, uploaded), not draft/prerelease; `releases/latest` returns it.
- **Remote-tree comparison:** remote `main` recursive tree vs the pre-push snapshot of the 291 pushed files, compared by git blob SHA-1 of file content: **291/291 identical, 0 missing, 0 extra, tree not truncated.**
  Excluded as instructed: `app/build/`, `.gradle/`, `.kotlin/`, the working briefs/notes, `.cc-*.log`. Caveat: the helper pushes every changed file as mode 100644, so the two
  `app/src/main/cpp/tools/*.sh` lose their executable bit remotely (not used by CI; `gradlew` was unchanged so keeps 755).
- Note: the pushed copy of this report still shows the placeholder for this Delivery section (it had to be written before the push); this workspace copy is the filled-in one.

---

# v0.2.1 — bench geometry fix

Jon's device verdict on v0.2.0: "very cramped, pins don't reach the whole board, nothing proportional, can't move the stacked parts."

## One scale: `DP_PER_MM = 10.5`
`BenchGeometry.DP_PER_MM = 10.5f` (brief allowed 10–11). Pin pitch = 2.54 mm × 10.5 = **26.67 dp** (≥ 26 dp; pin dots are 24 dp tap targets). Everything is now mm × DP_PER_MM:
- **Boards** — `BoardDef.widthMm` / `lengthMm` (new, required). Rendered width = widthMm × 10.5. Height is derived from the pins: rows × 2.54 mm + two end margins, where
  margin = (lengthMm − rows × 2.54)/2 clamped to 1–6 mm, so height ≈ lengthMm × 10.5 and pins span 0.86–0.88 of it (pin rows now run nearly end to end). `lengthMm` is the
  pin-bearing **bench body** — the antenna keep-out overhang of the real PCBs is not drawn (that overhang is why a real DevKitC's 38 mm of pins is only ~75% of its 54 mm PCB).
  Values: DevKitC V4 27.9×44, WROVER-KIT 27.9×44, NodeMCU-32S 25.5×55, S3-DevKitC-1 28.6×65, S2-Saola-1 28×59, C3-DevKitM-1 25.4×44, C6-DevKitC-1 28×53, H2-DevKitM-1 25.4×44, XIAO C3/S3 17.8×20.5.
- **Parts** — `PartDef.widthUnits/heightUnits` → `widthMm/heightMm` (PartDef is code data; saved projects store only `partId`, so no save-format impact). All 60 parts re-sized (table below).
- Consumers follow automatically (Workbench, `benchRects`, `fitView`, thumbnails); `WORLD_W/H` grown 1700×1150 → 2000×1650. XIAO boards (only ~187 dp wide) get a smaller title and no chip line so the title can't collide with the label columns.

## Rendered size vs real (S3 DevKitC-1 board 28.6×65 mm)
Zoom 1 = dp on the bench; "fit" = Mosaico's zoom-to-fit scale (0.55) in a 1280×800 dp viewport (printed by `GeometryTest`).

| item | real mm | zoom 1 (dp) | fit 0.55 (dp) | ratio to board length (real → rendered) |
|---|---|---|---|---|
| S3 board | 28.6 × 65 | 300 × 682 | 165 × 375 | 1.00 |
| PIR HC-SR501 | 32 × 24 | 336 × 252 | 184 × 138 | 0.49 → 0.49 (v0.2.0: ~0.15) |
| NeoPixel strip segment | 120 × 10 | 1260 × 105 | 692 × 57 | 4.2× board width → 4.2× |
| Battery tile | 30 × 30 | 315 × 315 | 173 × 173 | 0.46 → 0.46 |
| Touch display (1.8" module, landscape) | 60 × 45 | 630 × 472 | 346 × 259 | 0.92 → 0.92 |

Before: PIR was 102 dp wide next to a 230×~700 dp board (ratio ~0.15 vs real 0.49) and the fixed 230 dp board width ignored the real width entirely.

## Both benches re-laid out
Demo: board (40,40), DHT22 (420,40), OLED (680,40), resistor (420,420), LED (680,420), breadboard 830 (40,680) — closest pair ≈ 87 dp.
Mosaico (PHASE2-MOSAICO arrangement): NeoPixel strip top (500,40); PIR (500,215), LDR (900,215), 10k (900,380) above the board; **board centre (500,540)**; display right (880,540);
camera bottom right (900,1090); battery tile left (60,800); nothing behind the board; closest pair ≈ 60 dp. Wires unchanged.
**Upgrade-in-place:** `Project.layoutVersion` (new, default 0) + `migrateShippedLayout()` in `ProjectStore.load()` re-lay saved `mosaico`/`demo` benches (wires, code and user-added parts untouched) —
without it v0.2.1 installs would keep the old dp positions, which overlap the now-larger parts.

## Why pass 2's non-overlap test passed while the device showed stacking — ROOT CAUSE
**Mixed pixel / dp units in the renderer.** `Workbench` sized every board and part in dp (`.size(w.dp, h.dp)`) but *positioned* them with `Modifier.offset { IntOffset(x, y) }`, whose lambda is in
**pixels**. The same applied to every pin dot and pin label (placed inside the board/part by px offset), and to the wire canvas (drawn in px from dp positions). On the Galaxy Tab (density ≈ 2–2.5)
every position, pin dot and wire endpoint was therefore compressed to ~40–50% of the distance the dp sizes implied. That reproduces every symptom in Jon's notes:
- parts that are 100 dp apart on paper sit ~45 dp apart and stack at the board's top right; the battery tile at x=40 px landed half behind the board;
- the pin rows only filled the upper ~half of the tall board body ("pins don't reach the whole board") — the body was dp-tall, the pins were px-positioned;
- the geometry tests could not see it: they computed everything in one unit (dp) and asserted non-overlap of declared rects, never the px/dp conversion the renderer applied; and `fitView` assumed dp
  while the content was px, so fit-to-view framed the wrong area too.
**Fix:** all placement is now dp (`Modifier.offset(x.dp, y.dp)` for board, parts, pin dots, labels); the wire canvas scales dp→px once (`scale(density, density)`) and taps are converted back
(`tap / density`) so wire hit-testing matches. A regression test asserts `Workbench.kt` contains no pixel `IntOffset(` placement. (I verified by code reading + unit tests; I have no tablet here, so please eyeball it on the Tab.)

Contributing / secondary findings (also fixed):
1. **Saved benches keep old positions.** `firstBootProjects()` only runs with no `projects.json`; an in-place update keeps saved positions, which would now overlap the larger parts → `layoutVersion` migration above.
2. **No minimum-gap assertion** (and rendered pin dots / labels extend past rects): new tests assert pairwise distance ≥ 40 dp at rendered sizes (actual min: demo ≈ 87, Mosaico ≈ 60).
3. **Drag/z-order hardening.** Selecting never raised a part, and drag callbacks used a captured `placed.x + dx` inside a `pointerInput(instanceId)` block that never restarts (stale-closure risk).
   Drags now go through `vm.movePartBy/moveBoardBy` (read the current position) with `rememberUpdatedState`.

## Stacked-part dragging
- Draw order (`partDrawOrder`): breadboards, board, then all other parts, the **selected part last** (raised); a selected breadboard stays under the parts. Each `PartView` keeps its own drag gesture.
- **Long-press cycles** (`partsAt` + `nextInStack`): long-pressing a part selects the next part down the stack at that point (base z-order, wrapping), so a buried part can be selected, raised, then dragged.
  Compose only delivers touches to the topmost sibling, hence the long-press is handled by the visible top part and resolves the whole stack by point. Run lock still blocks moves while running (banner explains).
- Thumbnails bumped 56 → 64 dp (trivial, default parameter only).

## Tests
**74 run, 0 failed, 0 skipped** = 62 previous (none needed edits — they called the geometry functions rather than hard-coding sizes; the no-overlap tests still hold and gap tests were added alongside) + new `GeometryTest` 12:
pin spacing ≥ 26 dp; all 10 boards (height ≈ lengthMm × k ±10%, pins span ≥ 85%, pins inside body); label room; all 60 parts in 5–170 mm; PIR/board ratio 0.35–0.65 (0.49) and strip wider than the board (4.2×);
Demo + Mosaico pairwise distance ≥ 40 dp via `benchRects()`; Mosaico arrangement; rendered-size table; draw order; long-press cycling; saved-layout migration; dp-only placement guard. `:app:assembleDebug` green; versionCode 3 / versionName 0.2.1.

## Part sizes (mm, W × H bench footprint = module body incl. headers/leads as sensible)
Tiny parts get a footprint slightly larger than the bare body so their pin dots stay tappable (LED 8×12 not 6×9; resistor 15×5 incl. leads; servo 32×12 = SG90 body+ears; relay modules 17 mm/channel + 10, 36 tall).
| part id | W×H mm |
|---|---|
| breadboard-830 | 165 × 55 |
| breadboard-400 | 82 × 55 |
| jumper-wires | 40 × 15 |
| usb-cable | 35 × 12 |
| mb102 | 55 × 35 |
| battery-9v | 26 × 48 |
| cell-18650 | 18 × 65 |
| buck-converter | 43 × 21 |
| resistor-220 | 15 × 5 |
| resistor-1k | 15 × 5 |
| resistor-4k7 | 15 × 5 |
| resistor-10k | 15 × 5 |
| pot-10k | 16 × 16 |
| ldr | 8 × 10 |
| capacitor-100uf | 8 × 12 |
| diode-1n4007 | 12 × 5 |
| transistor-2n2222 | 10 × 8 |
| level-shifter-4ch | 15 × 18 |
| pushbutton | 12 × 12 |
| toggle-switch | 12 × 19 |
| rotary-encoder | 32 × 20 |
| keypad-4x4 | 69 × 77 |
| joystick | 26 × 34 |
| reed-switch | 20 × 6 |
| dht11 | 16 × 26 |
| dht22 | 16 × 26 |
| bme280 | 16 × 14 |
| ds18b20 | 10 × 14 |
| pir-hcsr501 | 32 × 24 |
| hc-sr04 | 45 × 20 |
| mq2 | 32 × 22 |
| soil-moisture | 23 × 98 |
| ir-receiver | 18 × 24 |
| rfid-rc522 | 60 × 40 |
| mpu6050 | 21 × 16 |
| led-red | 8 × 12 |
| led-green | 8 × 12 |
| led-blue | 8 × 12 |
| led-yellow | 8 × 12 |
| led-rgb | 10 × 14 |
| neopixel-strip | 120 × 10 |
| oled-ssd1306 | 27 × 27 |
| tft-st7735 | 35 × 55 |
| lcd-1602-i2c | 80 × 36 |
| max7219-matrix | 32 × 32 |
| 7seg-4digit | 42 × 24 |
| buzzer-active | 12 × 12 |
| buzzer-passive | 12 × 12 |
| servo-sg90 | 32 × 12 |
| stepper-28byj48 | 35 × 28 |
| dc-motor | 25 × 20 |
| l298n | 43 × 43 |
| relay-1ch | 27 × 36 |
| relay-2ch | 44 × 36 |
| relay-4ch | 78 × 36 |
| solenoid | 30 × 16 |
| microsd-module | 42 × 24 |
| battery-tile | 30 × 30 |
| camera-ov2640-spi | 34 × 34 |
| touch-display | 60 × 45 |

## Delivery (v0.2.1)
- **Commit:** remote `67440b7781ba32e6b46a7c8d2eaace73958f3a56` on `main` (parent = v0.2.0 remote commit `9287c0d`); local clone commit `4f53475`. 14 changed files pushed via `gh_push_tree.py`
  (the clone was reset to `origin/main` first, so the helper's HEAD~1 parent exists remotely). Message: "v0.2.1: bench geometry fix — one mm-based scale (DP_PER_MM 10.5), dp/px placement bug fixed, both benches re-laid, stacked-part dragging".
- **Tag:** `v0.2.1` → `67440b7` (created via the GitHub refs API with the same credential helper).
- **Actions:** run **47183137044** (Release workflow, tag v0.2.1) — **completed / success**.
- **Release:** https://github.com/Jondude1/ESP32-Project-Maker/releases/tag/v0.2.1 — asset `ESP32ProjectMaker-v0.2.1.apk` (17,685,018 bytes, uploaded), not draft/prerelease; `releases/latest` = v0.2.1.
- **Remote-tree comparison:** remote tree of `67440b7` vs the 292-file pre-push snapshot (git blob SHA-1): **292/292 identical, 0 missing, 0 extra, not truncated.** Same exclusions as v0.2.0
  (build dirs, working briefs incl. PHASE2-V021-BRIEF.md); the two `cpp/tools/*.sh` kept at 644 to match the remote.
- Note: the pushed copy of this report shows this placeholder text; this workspace copy is the filled-in one.
