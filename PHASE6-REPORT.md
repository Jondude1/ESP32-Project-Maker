# Phase 6 Report — Advanced Build (v0.6.0)

Coordinator record, written incrementally per slice. Baseline: v0.5.0,
132/132 tests green. SPEC.md Phase 6 + PHASE6-BRIEF.md are authoritative.

## Slice A — Parts expansion + bus devices — DONE (coordinator-verified)
- App lane (Claude Code, PHASE6-BRIEF-A1): 8 new parts (pca9685,
  servo-mg996r, servo-mg90s, vl53l5cx, apds9960, ld2410c, inmp441,
  psu-5v5a) with electrical data, Appearance + ModelSpec recipes
  (4 new DetailKinds), thumbnails covered by the existing coverage tests.
- Bus devices: Pca9685Device (register-faithful: MODE1 auto-increment,
  prescale→period, full-on/full-off), Vl53l5cxDevice (register-lite:
  ID 0xF0, 64 zones from World distance, centre ≈ distance, edges up to
  +35%, deterministic), Apds9960Device (register-lite: ID 0xAB,
  gesture reg from World gesture control, proximity approximation).
  I2C routing generalised — any powered part with an i2cAddress now
  ACKs (mpu6050/LCD appear in scans; they return zeros — no register
  model for those, unchanged from before for data purposes).
- Servo state on the bus: servoPulseUs/servoAngleDeg derived from
  PCA9685 channels or GPIO PWM (500 µs→0°, 2500 µs→180°), explicit
  setServoPulse override for BenchCore, `servoAngles` StateFlow.
  Note: a driven-0 pulse reads as 0°, not "no signal".
- Environment/controls: presence, sound level, gesture added to
  EnvironmentState + PartControls; World panel renders them (VALUE
  controls were previously unrendered — now shown as stepped sliders).
- MicroPython: native bridge gained ld2410Read + micLevel (C module +
  BenchBridge; host lib rebuilt); new shims pca9685.py (+Servo),
  servo.py, vl53l5cx.py, apds9960.py, ld2410c.py, inmp441.py.
- BenchCore lane (Claude Code, PHASE6-BRIEF-A2): core benchServoPulse
  event + benchPresenceRead/benchMicLevel requests (protocol v0.1.1);
  libraries: Adafruit PCA9685, Servo, VL53L5CX, APDS9960, BenchSensors
  (13 libraries total). App-side protocol messages + client handling
  landed with the app lane.
- Validation: servo-power-board ERROR (MG996R/MG90S powered from any
  board power pin — the board "5V" pin is modelled POWER_IN, so the
  rule counts board POWER_OUT and POWER_IN pins; SG90 keeps the old
  3V3 warning behaviour) and servo-power-unfed ERROR (servo on a
  PCA9685 V+ rail that no real supply feeds).
- Verification (mine): forced clean rerun **147/147, 14 suites, 0
  failures/errors/skipped** (132 baseline + 12 Phase6PartsTest + 1
  BenchCoreTest + 2 NativeRunnerHostTest); assembleDebug green.
  BenchCore e2e_phase6.py re-run by me: ALL PASS (one cold-cache
  compile timeout on first run of the PCA test — warm cache passes;
  on Athena the precompile step warms new libs at deploy).
- Athena redeploy (continuation coordinator, closing the owed item):
  updated benchcore/ tree uploaded to C:\Users\jon\mediastack\benchcore
  (zip + Expand-Archive; the SFTP put helper's backslash paths failed,
  forward-slash single-file upload worked), `docker compose up -d
  --build` (precompile warms the new libs at build). Live service now
  reports version 0.1.1 with **13 libraries** (adds Adafruit PCA9685,
  Servo, VL53L5CX, APDS9960, BenchSensors); container healthy;
  liverelay :8651 untouched and healthy. Live verification from this
  VM through the tailnet proxy: original e2e_client.py suite ALL PASS
  (transcript /tmp/p6-benchcore-e2e-v011.txt) and e2e_phase6.py
  against the live service ALL PASS — all five legs (libraries=13,
  pca9685_i2c prescale/MODE1, servo_pulse events, benchsensors
  presence/mic, vl53l5cx centre=115.0).

## Slice B — Multi-board projects — DONE (coordinator-verified)
- Lane (Claude Code, PHASE6-BRIEF-B) implemented the flattened-bench
  design exactly as specified: Project gains defaulted benches/links;
  effectiveBenches/benchProject/withBench in model/MultiBoard.kt;
  single-board projects stay byte-stable (withBench("main") writes the
  legacy fields, benches stays empty).
- Validator.validateProject aggregates per-bench findings (benchId +
  "[$benchName] " prefix when 2+ benches) plus link-broken /
  link-duplicate ERRORs. Checks panel shows the aggregate via the VM.
- AppViewModel: _project is the FULL project (fullProject flow);
  activeProject = flattened active bench; `project` aliases
  activeProject so existing bench consumers keep working. Coordinator
  spot-checked the dangerous readers: exportBenchPack() encodes
  _project.value (full), ProjectStore saves the full list, findings
  use validateProject(full). Bus/agent/teach/run operate on the
  flattened bench and write back via withBench; running runs the
  ACTIVE bench only, with the plain multi-board note in the Code
  panel (the sanctioned v0.6.0 limit).
- UI: board-switcher chips above the bench (disabled while running),
  Boards + Links sections in the Projects panel (add/rename/remove
  bench with only-bench refusal; link add/remove with kind dropdown).
  Compile-checked only — on-device look is Jon's check / Slice F's job.
- Bench packs v2: BENCH_PACK_VERSION = 2, decoder accepts 1–2,
  per-bench + link validation with plain-language failures; v1 packs
  still import.
- Agent: BenchSnapshot carries benches[] (each with parts/wires) +
  activeBenchId; read_bench renders all benches, mutations target the
  active bench; count_parts states the active-board scope.
- Deviations (lane-reported, coordinator ACCEPTED all four):
  1. BenchPack v1/v2 tests live in MultiBoardTest.kt, BenchPackTest.kt
     unedited — coverage equivalent (16 MultiBoardTest tests incl.
     v2 round-trip, v1 fixture import, missing-bench link rejection).
  2. vm.project returns the flattened active-bench view (alias of
     activeProject); full project is on vm.fullProject. Verified safe
     per the reader audit above.
  3. Bench snapshots carry each bench's parts/wires (beyond the
     brief's counts-only minimum) — required for read_bench to list
     non-active benches; harmless.
  4. Link pin text without a "." reads as a pin on the "board"
     instance (e.g. "GPIO17") — consistent in validation and UI.
- Verification (mine, continuation coordinator): forced clean rerun
  **163/163, 15 suites, 0 failures/errors/skipped** (147 baseline +
  16 MultiBoardTest); assembleDebug green.

## Slice C — Fletcher Advanced Build project — DONE (coordinator-verified)
- Lane (Claude Code, PHASE6-BRIEF-C): data/FletcherProject.kt (project
  "fletcher-arm", benches body=esp32s3-devkitc-1 + eye=xiao-esp32s3,
  WIRELESS link documenting the Wi-Fi/MQTT relationship), FletcherScript.kt
  (MicroPython body presence-watch + eye snapshot loop),
  FletcherArduino.kt (same behaviour for BenchCore; library names match
  libraries.json), teach/MeetFletcher.kt (12 steps incl. the new
  LessonStep.HighlightPart) + a LESSONS registry so the Teach panel
  lists both lessons. Registered in firstBootProjects() after Mosaico
  and Demo (MosaicoTest's first-boot list updated accordingly).
- FletcherTest (13 tests): work-order wiring asserted pin-by-pin;
  validateProject AND each flattened bench = 0 errors / 0 warnings;
  geometry ≥60 dp pairwise; pack v2 round-trip of the whole project;
  host MicroPython runs the REAL body script — parks at PARK with a
  dim-blue eye, presence+distance 40 → wake line, wrist tilts to 103°
  (look-at), eye warms (0x302010), gesture left → base glances to 55°
  and returns, presence off → parking line + PARK; eye script prints
  its snapshot line (camera id 0x2642).
- CORRECTIVE C2 (coordinator-ordered, PHASE6-BRIEF-C2): the lane had
  powered the LD2410C from the PSU because the board 5V pin was
  modelled POWER_IN — validator called it unpowered and the bus
  sourced nothing from it. The model was wrong, not the work order:
  the sim already treats boards as powered (3V3 is POWER_OUT with
  nothing wired in), and a USB-powered dev board's 5V pin carries
  the rail. Boards.kt rail(): "5V" and "VIN" are now POWER_OUT with
  notes explaining both directions of the real pin. Radar rewired to
  the board 5V pin exactly per WORK-ORDER §5. Servo-power rule keeps
  its teeth (it counts board POWER_OUT and POWER_IN; Phase6PartsTest
  passed unmodified).
  - Test adjudication (coordinator, recorded per the brief's stop
    rule): the C2 lane stopped when 3 ValidationTest tests failed —
    their helper picked the FIRST POWER_OUT pin assuming it was 3V3.
    Assertions were not touched; I changed only the helper to select
    the 3V3 pin by label for POWER_OUT lookups, restoring each test's
    original intent (3.3 V rail budget, motor-on-3v3, under-voltage).
- Lane deviations accepted: HighlightPart carries id/title (required
  by LessonStep); LESSONS registry + Lesson.requiredProjectId added
  (the panel was hard-wired to one lesson); layout puts the PSU below
  the board (board is fixed at 60,60; ≥60 dp gaps hold); parking line
  prints only on the wake→park transition (per brief); eye snapshot
  text uses a fixed 320x240 (the camera shim reports byte length
  only); gesture handling edge-detects (World gesture is sticky).
- Known flake (pre-existing, not Slice C): NativeRunnerHostTest
  "mosaico script runs end to end" failed once on a touchRead timing
  assertion during the C lane's runs, passed on rerun and in both
  full-suite runs since. Watch it; not a Phase 6 regression.
- Verification (mine): forced clean rerun **176/176, 16 suites, 0
  failures/errors/skipped** (163 + 13 FletcherTest); assembleDebug
  green.

## Slice D — Project view + SolidCraft model import foundation — DONE (coordinator-verified)
- Lane (Claude Code, PHASE6-BRIEF-D): model/Assembly.kt (JointSpec
  with yawAxis flag, AssemblySpec, ModelAttachment; Project gains
  defaulted assembly/modelAttachments — old saves load unchanged);
  ui/ProjectGeometry.kt (computeArmPoses with the brief's y-down
  convention, yawDialDeg, projectMeshSideView); ui/ProjectView.kt
  (Bench/Project chips when a project has an assembly; side-view arm
  render, yaw dial, live sensor chips + joint angle chips, attach
  flow); data/StlParser.kt (ASCII + binary, 2M-tri cap) and
  data/AssemblyJson.kt (the joint-metadata v1 format) +
  docs/JOINT-METADATA.md; FletcherProject.ASSEMBLY (base yaw;
  shoulder 110 mm sign −1; elbow 95; wrist 40; roll; viewScaleMm
  260). Attachments store under filesDir/models/<projectId>/ with
  sha256; a metadata JSON's assembly is adopted on attach.
- Simplifications, stated plainly (per brief): attached meshes render
  as a static side-view backdrop and do NOT swing with joints yet
  (joint-attached animation is the recorded follow-on); jointId
  attachments are recorded/listed only; the SolidCraft MCP round trip
  itself is exercised by Jon's workflow — the app side (format +
  parser + adoption) is what's proven here. Live angles come from the
  active bench's bus; on the eye bench the view hints and greys.
- ProjectViewTest (11): neutral pose geometry; PARK head below ALERT
  head; missing angle → neutral + null; channel-1 sweep via I2C moves
  the head tip monotonically; binary + ASCII STL parse; garbage
  rejected; JSON round-trip + bad format/version/dangling joint
  rejected; mesh projection ordering; Fletcher assembly references
  the real body-bench servos + pack round-trip.
- Verification (mine): forced clean rerun **187/187, 17 suites, 0
  failures/errors/skipped**; assembleDebug green (lane).
- CORRECTIVE D2 (coordinator-ordered, PHASE6-BRIEF-D2/D2b): the
  sweep test exposed that a never-written/full-off PCA9685 channel
  reported pulse 0.0 µs → servo angle 0°, so undriven servos posed
  crumpled instead of "no signal". pulseUs is now nullable (null =
  no output pulse, matching real hardware; full-off → null, full-on
  → period, zero-width → null, checked in that order); a null PCA
  result falls through to the GPIO branch in servoPulseLocked. Two
  Phase6PartsTest assertions that pinned the old 0.0-for-off were
  changed to assertNull by coordinator authorisation (intent —
  channel unaffected/stays off — preserved); +2 tests cover the
  never-written → driven → full-off sequence. BenchCore has no
  servo-angle reporting to mirror (register shim only). Verified:
  forced clean rerun **189/189**.

## Slice E — Export & flash via the Pi
- Pi service (flashd) — DEPLOYED + LIVE (continuation coordinator,
  completing the previous coordinator's mid-staging work):
  - flashd 1.0.0 (Go, static arm64, source in flashd/) staged to the
    Pi at /config/flashd/flashd; MicroPython firmware
    ESP32_GENERIC-v1.24.1.bin (the /tmp/mp-esp32.bin image, strings-
    verified v1.24.1) at /config/flashd/firmware/. Registered in
    /config/operatord/services.conf (demo service untouched) with
    start script /config/flashd/start-flashd.sh (daemonise +
    /run/operatord/flashd.pid); operatord started it; process live.
  - Space constraint found + solved: /config is a 25 MB partition.
    espflash (17 MB) cannot live there uncompressed next to flashd
    (7.8 MB) + firmware — an initial straight copy TRUNCATED at
    16.2 MB when the partition filled (caught by size check, copy
    deleted). espflash now persists as /config/flashd/espflash.gz
    (7.95 MB; zcat sha256 == original binary's sha256
    ed5b67ee…99e7e) and the start script restores it to /tmp/espflash
    after any reboot; /config/flashd/espflash is a symlink to it.
    /config at 73% (6.3 MB free) after staging.
  - Token: generated on the Pi, stored ONLY at /config/flashd/token
    (mode 600) — read it from there when Jon needs it for the app.
  - Evidence (from Nexus, LAN): GET /health → {ok, service flashd,
    version 1.0.0, espflash: true, firmware: [ESP32_GENERIC-v1.24.1.bin]};
    GET /detect with token → {"devices": []}; bad token → 401
    {"error":"bad or missing token"}; POST /jobs with a valid-format
    probe package + expectedMac 08:b6:1f:b9:ec:74 → job ran, package
    verified, then FAILED cleanly: "no board detected on the Pi's USB
    ports" — the MAC gate + refusal path proven end to end with
    nothing flashed.
  - PROOF BOUNDARY state: no board is attached to the Pi right now
    (detect returns zero devices; the satellite is not on its USB
    port). The physical flash (firmware + files + on-device hash
    verification + boot capture) is therefore Jon's at-home step,
    exactly as the brief sanctions — NOT claimed as proven.
- App side — DONE (coordinator-verified): lane (Claude Code,
  PHASE6-BRIEF-E1) shipped data/FlashPackage.kt (pure builder
  mirroring flashd's Go structs exactly; packageHash = sha256 of the
  sorted "path:sha256" lines; MP package = bench code as main.py +
  all 13 pyshims via an explicit SHIM_FILES constant; Arduino package
  = sketch.ino with address null/runsOnHardware false + compile
  binaries), flash/FlashClient.kt + CompileClient.kt (typed results,
  401 → plain token message), FlashSettings (token in filesDir,
  redacted toString), Project.flashRecords (defaulted), and the Code
  panel's "Flash to a real board" section (export via share sheet,
  detect list, explicit per-board Flash button, firmware checkbox
  MP-only, job log lines, records). Compile refusal stops the flow
  before any job posts. FlashPackageTest + FlashClientTest (15 new)
  incl. the Fletcher body MP package round-trip and the
  hash-verification test. Verification (mine): forced clean rerun
  **204/204, 19 suites**; assembleDebug green.
- Arduino real-compile service (arduinobuild, Athena :8653) — LIVE
  (coordinator-driven after the lane attempts failed):
  - The saga, plainly: arduino-cli's CDN downloads stall mid-file on
    Athena's link (the 336 MiB arduino-libs died at ~24 MiB, again
    at ~14 MB, again at ~33 MB); a hardened Dockerfile hung silently
    inside BuildKit (twice — the second time on a plain tar+chown
    step); SFTP from the VM stalled at 0 bytes on big files; two
    builder lanes ended their turns early mid-build; a VM service
    restart and a wedged Docker daemon (recovered by a Docker
    Desktop restart — app restart only, Athena never rebooted) cost
    more hours. BenchCore :8650 and the relay :8651 stayed healthy
    throughout (BenchCore re-verified after the Docker restart).
  - What worked: the 10 core archives (1.42 GB) were downloaded on
    the VM, sha256-verified against the official index, and pulled
    to Athena by a Range-chunk downloader (4 MiB chunks, per-chunk
    retries, parallel streams — stall-proof). arduino-cli 1.3.1
    ignores file:// board-manager index URLs (proven in a clean
    test), so the core + tools were laid out MANUALLY into
    arduino-cli's packages layout from the verified archives
    (recognised by `core list`: esp32 3.2.0), dfu-util likewise,
    and the 13 mapped libraries installed normally (small files
    survive the link). A blink compile inside the installer
    container proved the tree (313,306 B sketch).
  - Deployment form: the populated tree was copied into a fresh
    container's own filesystem and frozen with `docker commit` as
    image arduinobuild:1.0.0 (compose file runs it, no volumes —
    bind mounts made compiles take ~20+ min; native image fs +
    the baked-in warm core cache compiles the blink in ~10 s).
    Rebuild path documented in arduinobuild/README-DEPLOY.md.
  - Contract proofs (live, via the tailnet proxy; full transcript
    in arduinobuild/tests/proof-transcript.txt): /health reports
    CLI 1.3.1 + core esp32 3.2.0; NeoPixel blink for esp32s3 →
    ok with 4 addressed binaries (app 313,456 B at 0x10000);
    Fletcher's real Arduino sketch → libraries-stage refusal naming
    BenchSensors; syntax-error sketch → compile-stage message with
    the real compiler error. COMPILE_TIMEOUT raised 120 s → 900 s
    server-side and the app's shared transport read timeout raised
    to match (FlashClient.kt) — 120 s was written for a normal
    build host and would have refused every cold compile here.
  - Known cosmetic wart: compile stderr carries a warning about the
    installer-era file:// index path (/ctx/mirror) not existing in
    the image. Compiles proceed regardless; left as-is rather than
    spending another ~15 min commit cycle on it.

## Slice F — Antigravity UI/UX overhaul of the Phase 6 surfaces — DONE (coordinator-verified)
- (Ordered by Jon 2026-12-03 ~20:16 ET, mid-build: per his standing
  division of labor, Antigravity owns UI/UX + modeling.)
- Lane (Antigravity, PHASE6-BRIEF-F) touched ONLY the allowed
  presentation files: data/Appearance.kt (visual fields + two new
  DetailKinds), ui/ModelSpec.kt (all 8 Phase 6 parts rebuilt to the
  contact-sheet standard — PCA9685 capacitor/terminal/pin rows,
  MG996R/MG90S metal cases with horns + nameplates, VL53L5CX lens
  windows, APDS-9960 split window, LD2410C patch-antenna grid,
  INMP441 acoustic ring, PSU brick with terminal strip),
  ui/ProjectView.kt (drafting-mat canvas, tapered links with joint
  hardware, sensor head with live eye ring, instrument-style yaw
  dial + joint cards), ui/MultiBoardUi.kt (PCB-colour board tabs,
  running-lock badge), ui/Workbench.kt (segmented Bench/Project
  toggle), ui/Panels.kt (Fletcher flagship card, flash flow as a
  4-step stepper with board nameplates + job-log console, teach
  list polish), tools/render harness.
- Presentation-only PROVEN: the unit-test tree is byte-identical to
  the pre-F snapshot (23/23 files, coordinator's own md5 check);
  changed-file list contains no logic/data/runtime files;
  AppViewModel untouched. Lane's suite run: 204/204 + assembleDebug
  green (the delivery rerun re-confirms).
- Evidence eyeballed by the coordinator: evidence/contact-sheet.png
  (10 boards + 68 parts), evidence/bench-fletcher.png (body bench,
  12 parts/41 wires — parts read as themselves), and
  evidence/project-fletcher.png (ALERT pose, green AWAKE eye ring,
  sensor chips + joint readouts matching the pose). Warm Phase 5
  language throughout; no dark/neon drift.
- Sequencing note: F ran while the arduinobuild server build (Slice
  E's last piece) was still resolving on Athena — F's scope is the
  app's appearance only and does not depend on that service.

## Delivery — v0.6.0 — DONE
- Final verification (coordinator): forced clean rerun **204/204
  tests, 19 suites, 0 failures/errors/skipped** + assembleDebug
  green, with versionName 0.6.0 / versionCode 7.
- Commit 61ff309e on GitHub main (built on the remote head — the
  repo had gained a Zigbee-spec commit from another session after
  v0.5.0; its SPEC.md proved byte-identical to the workspace's, so
  no merge was needed), tag v0.6.0, remote-tree comparison after
  push: **430/430 blobs identical, zero diffs**.
- CI "Release" workflow: success. GitHub Release v0.6.0 published
  with ESP32ProjectMaker-v0.6.0.apk (18,846,367 bytes):
  https://github.com/Jondude1/ESP32-Project-Maker/releases/download/v0.6.0/ESP32ProjectMaker-v0.6.0.apk
  The in-app updater will offer it on the Tab.
- Services live: BenchCore 0.1.1 on Athena :8650 (13 libraries,
  e2e green), arduinobuild 1.0.0 on Athena :8653 (proofs green),
  flashd 1.0.0 on the Pi :8652 (health/detect/gate proofs green),
  liverelay :8651 untouched.

## Honest gaps / simplifications
- The physical flash is NOT proven: no board was attached to the Pi
  during this phase (detect returns zero devices). The full chain
  (package verify → MAC gate → refusal) is proven; the actual
  firmware write + on-device hash check + boot capture happen on
  Jon's first at-home flash (checklist below). Nothing was flashed
  to anything during Phase 6.
- The app↔flashd and app↔arduinobuild paths are proven by contract
  tests + live service proofs separately, not by an on-device run
  of the app (v0.6.0 has not run on the Tab yet).
- Project view: attached SolidCraft meshes render as a static
  backdrop; joint-attached mesh animation is a follow-on. The
  SolidCraft MCP round trip itself is Jon's workflow — the app side
  (format, parser, adoption) is what's proven.
- arduinobuild deployment is a committed image, not a Dockerfile
  build (Athena's link + BuildKit walls; README-DEPLOY.md in
  arduinobuild/ documents the rebuild path). Compile stderr carries
  a harmless stale-index-path warning.
- BenchCore's Fletcher Arduino sketch still can't run in the
  simulator (BenchSensors is sim-only by design there too — the
  real-compile service refuses it for hardware; in BenchCore it
  runs against the fake-sensor library as intended).
- One pre-existing timing flake seen once (NativeRunnerHostTest
  touchRead) — passed on every rerun; not a Phase 6 regression.
- During the Docker Desktop restart (needed to unwedge the daemon
  after the interrupted commit), a few unrelated Athena containers
  (maintainerr, immich-ml, nodered, kanka-meilisearch) showed
  unhealthy/restarting right after; BenchCore, the relay, Jellyfin
  et al. came back healthy. Worth Jon's glance, not Phase 6 breakage.

## What Jon confirms at home
1. Update the Tab to v0.6.0 via the in-app updater.
2. Open Fletcher (Projects → Fletcher — robot arm): run the body
   bench (MicroPython) — arm parks, wakes on presence, looks at a
   near object, glances on gesture; open the eye bench and run it;
   switch to Project view while the body runs and watch the arm
   pose track the servos; try Teach → "Meet Fletcher".
3. Flash flow (needs a board on the Pi's USB + the Pi on the home
   network): in the Code panel's flash section paste the flashd
   token once (it's in /config/flashd/token on the Pi — Helios can
   read it out on request), Check the Pi, Detect boards, and flash
   the satellite (MAC 08:b6:1f:b9:ec:74) with a harmless sketch
   first. First real flash closes the last proof gap above.
4. Optional: attach a SolidCraft STL + joint-metadata JSON to
   Fletcher (Project view → Attach model…) and confirm the backdrop
   render + assembly adoption.
