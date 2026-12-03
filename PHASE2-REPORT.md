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
(filled in after verification — see below)
