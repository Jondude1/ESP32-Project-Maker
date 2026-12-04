# Phase 5 Report — Polish iteration: look & feel (v0.5.0) — Antigravity-owned

Coordinator: Helios subagent. Builder lane: Google Antigravity (agy,
--dangerously-skip-permissions, repo-scoped) from written sub-briefs
PHASE5-BRIEF-A/B/C/D.md. Coordinator verifies everything independently and
owns all commits/pushes (builders never commit).

## Hard rule (from PHASE5-BRIEF.md)
PRESENTATION ONLY. No behaviour, pin data, geometry/electrical data,
validation, bus, runtime, BenchCore, agent/teach/live-session logic changes.
The v0.4.0 functional suite (132/132) must pass UNCHANGED — same test files,
same counts. Visual work stays inside: data/Appearance.kt, ui/ModelSpec.kt
(new), ui/ThumbnailSpec.kt, ui/Thumbnails.kt, ui/Workbench.kt,
ui/Panels.kt (chrome colours/typography only), MainActivity.kt (theme only),
app/build.gradle.kts (version bump only).

## Baseline (coordinator, before any change)
- Tree: ~/workspace/esp32-project-maker at v0.4.0 (versionCode 5).
- Test-tree baseline hashes: ~/workspace/p5-evidence/test-tree-baseline-v0.4.0.md5
  (17 files under app/src/test).
- Test-pinned appearance values (Pass2Test): partThumbSpec(led-red).fill =
  0xFFB71C1C, .accent = 0xFFFF5252; thumbnail coverage asserts dots count ==
  pin count, dots within 0..1, aspect > 0 for all 60 parts + 10 boards.
  => All existing appearance fill/accent values are KEPT; detail is added
  via new fields, never by changing pinned values.
- Catalogue: 60 parts, 10 boards.

## Checkpoint log
- (done) 0. Baseline snapshots taken; sub-briefs A–D written.
- (done) A. Appearance detail model + ModelSpec primitives + thumbnails.
  - Antigravity run (~9 min): Appearance.kt extended (DetailKind, 46 kinds;
    secondary/tertiary added; all 60 parts mapped; boards got realistic PCB
    colours — black S3/C6, red S2 Saola, white C3 w/ dark silkscreen),
    ui/ModelSpec.kt created (pure Kotlin, DrawPrim recipes per kind,
    boardModelSpec with module can/USB/buttons, no pins), ThumbnailSpec
    gained prims, Thumbnails renders prims via TextMeasurer, version bumped
    to 6 / "0.5.0".
  - Builder verification: 132/132 tests, assembleDebug OK, thumbnail
    coverage 60/60 + 10/10.
  - Coordinator audit: diff vs v0.4.0 tree = ONLY Appearance.kt,
    ModelSpec.kt (new), ThumbnailSpec.kt, Thumbnails.kt,
    app/build.gradle.kts (diff = version lines only). Test tree md5 vs
    baseline: all OK. ModelSpec imports: data/model only (host-safe).
    led-red pinned fill/accent intact.
- (done) B. Bench rendering: warm mat surface, PCB boards, part models,
  wire styling (shadow, Dupont ends), soft shadows, drag lift.
  - Antigravity run (~7 min): ui/ModelCanvas.kt created (shared Compose
    DrawPrim interpreter; Thumbnails switched to it); Workbench.kt —
    warm stone mat 0xFFC9C2B2 + 10mm/50mm grid canvas behind wires, light
    warm toolbar (dark amber run-lock text), BoardView = ModelBody PCB
    (TextP prims filtered; existing name/chip composables kept) + shadow +
    drag lift, PartView = ModelBody part models + luminance-aware labels +
    lit-LED halo overlay + preserved live overlays (NeoPixel/OLED/TFT),
    WireLayer = shadow pass, 4.5dp round-cap cores, tangent-aligned
    Dupont housings + metallic tips.
  - Builder verification: forced rerun 132/132, assembleDebug OK.
  - Coordinator audit: changed set = Appearance/ModelSpec/ModelCanvas/
    ThumbnailSpec/Thumbnails/Workbench + version-only gradle diff; test
    tree md5 all OK; wireControl/bezierPoint/nearestWire byte-identical
    to v0.4.0; Geometry.kt identical.
- (done) C. Theme/type/spacing pass, transitions, rubber-band wire.
  - Antigravity run (~8 min): MainActivity.kt — WarmLightColorScheme
    (primary deep teal 0xFF00696D, warm paper background 0xFFFAF6EF,
    surface 0xFFFFFBF2, warm outline) + WarmTypography, AnimatedContent
    tab transitions (fade 150ms + slight slide), stale "Phase 3 bench"
    subtitle fixed; Panels.kt — chrome moved to theme tokens, grouping
    cards surfaceVariant/10dp/12dp, selector rows restyled (selected =
    primary 14% tint), editors + serial console warm charcoal 0xFF2E2A26
    with warm off-white text, semantic severity/status colours preserved;
    Workbench.kt — toolbar colour animates on run-lock (200ms), rubber-
    band wire LANDED as the primary variant: passive PointerEventPass.
    Initial observer (never consumes), world-coord conversion helper,
    dashed quadratic band in the exact would-be wire colour + end ring.
  - Builder verification: 132/132, assembleDebug OK.
  - Coordinator audit: changed set now exactly the 8 allowed files
    (MainActivity, Appearance, Panels, ThumbnailSpec, Thumbnails,
    Workbench + new ModelSpec, ModelCanvas) + version-only gradle diff.
    Test tree md5 all OK.
- (done) D. Host render harness -> evidence PNGs (contact sheet, bench
  renders of Mosaico + Demo).
  - Antigravity wrote ModelRenderHarness.kt but its session stalled on a
    user-confirmation card before running it; coordinator killed the
    session and finished the slice directly (harness file was complete).
  - DEVIATION (coordinator decision): the harness could not live in
    app/src/test — Android unit-test compilation uses android.jar, which
    has no java.awt, so it failed to compile there. It now lives at
    tools/render/ModelRenderHarness.kt, compiled by the coordinator with
    the Kotlin 2.1.0 embeddable compiler against the app's compiled debug
    classes and run on the host JDK (headless AWT). Bonus effect: the
    test tree stays byte-identical to v0.4.0 with ZERO additions.
  - Evidence produced (coordinator ran the harness + visually inspected
    all three PNGs): evidence/contact-sheet.png (568,726 B — all 10
    boards as PCBs with module cans/USB/pin dots, all 60 parts
    recognisable: banded resistors, white DHT22, PIR dome, HC-SR04 cans,
    SG90 with horn, relay blocks, camera lens...), evidence/bench-demo.png
    (213,640 B), evidence/bench-mosaico.png (520,563 B) — warm mat + grid,
    curved function-coloured wires, parts sitting on the surface.
  - Known harness-only artifacts (not app defects): board-name TextP from
    the spec sits low on tall boards in the AWT render (the app draws
    name/chip as top composables), and part name captions in bench
    renders can clip at part edges. The NeoPixel strip's static model
    shows its accent colour; in-app colours come live from the bus.
- (done) E. Coordinator verification (all personally run, not builder
  claims; log at ~/workspace/p5-evidence/final-test-run.log):
  - Forced clean rerun `./gradlew :app:testDebugUnitTest --rerun-tasks
    :app:assembleDebug`: BUILD SUCCESSFUL; test XMLs sum to exactly
    132 tests, 0 failures, 0 errors, 0 skipped.
  - Test tree vs v0.4.0 baseline: all 17 files md5-identical AND the file
    set is identical (no additions, no removals — the render harness
    lives in tools/render/, outside the test tree).
  - APK badging (local build): com.jondude.esp32projectmaker,
    versionCode 6, versionName 0.5.0.
  - DIFF AUDIT vs v0.4.0 — the complete change set:
    * app/build.gradle.kts — version lines only (justified: delivery).
    * data/Appearance.kt — appearance data (new detail fields; pinned
      values kept).
    * ui/ModelSpec.kt (new) — pure drawing-spec data/primitives.
    * ui/ModelCanvas.kt (new) — Compose interpreter for the spec.
    * ui/ThumbnailSpec.kt, ui/Thumbnails.kt — thumbnail rendering.
    * ui/Workbench.kt — bench rendering, wire styling, drag lift,
      rubber-band (presentation state only).
    * ui/Panels.kt — chrome colours/typography/spacing only.
    * MainActivity.kt — theme + content transition wrapper only.
    * tools/render/ModelRenderHarness.kt (new) — host evidence renderer
      (not part of the app; not a test).
    * evidence/*.png (new) — the visual evidence.
    Nothing else in app/ differs. Boards.kt, Parts.kt, Model.kt,
    domain/, runtime/, benchcore/, agent/, teach/, live/, update/,
    AppViewModel.kt, Geometry.kt: byte-identical to v0.4.0 (Geometry.kt
    verified explicitly; wireControl/bezierPoint/nearestWire in
    Workbench.kt verified byte-identical after Brief B).
- (in progress) F. v0.5.0 delivery: commit/push/tag, CI release,
  remote-tree verify.

## Before / after notes
- Before: flat single-colour rounded rectangles for every part (category
  colour + one crude accent shape), flat coloured board slabs with a title,
  thin straight-ish wires on a dark blue-grey (#37474F) bench, dark panels.
- After: (filled in as slices land)

## Honest gaps
- (none yet — the final look-and-feel verdict is Jon's on his Tab.)
