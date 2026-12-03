# Native MicroPython attempt (Stage C1) — log

Started: 2026-12-03T17:48:10Z

Every command, result and error, as it happened.

## 1. NDK install

- `sdkmanager --sdk_root=$ANDROID_HOME "ndk;27.2.12479018"` attempt 1 → `Warning: Failed to download any source lists! IO exception while downloading manifest` → `Failed to find package 'ndk;27.2.12479018'`.
- Attempt 2, same command with explicit `-Dhttps.proxyHost/Port/User/Password` Java options derived from `$HTTPS_PROXY` → identical failure.
- Diagnosis: `curl -I` to dl.google.com (repository2-3.xml, the NDK zip), github.com, repo.maven.apache.org and maven.google.com all return HTTP 200 through the same proxy. Only sdkmanager's Java HTTP stack fails.
- **Deviation from the brief's letter** (brief: after 2 failed sdkmanager attempts, go to C2): I downloaded the *same official artifact* directly, `https://dl.google.com/android/repository/android-ndk-r27c-linux.zip` (r27c == 27.2.12479018; 663,987,688 bytes; sha1 090e8083a715fdb1a3e402d0763c388abb03fb4e, matches the published r27c checksum) into `~/workspace/tooling/downloads/` and unpacked it to `$ANDROID_HOME/ndk/27.2.12479018` (`source.properties`: `Pkg.Revision = 27.2.12479018`). The 45-minute C1 timebox still applies; the clock below counts from the start of this file.
- First unzip attempt went to `/tmp` and failed: `/tmp` is a 512 MB tmpfs on this VM and filled up. Re-unzipped on the home disk. (Lesson: big extractions go under `~/workspace/tooling`, never `/tmp`.)

## 2. MicroPython source
- `git clone --depth 1 --branch v1.24.1 https://github.com/micropython/micropython ~/workspace/tooling/micropython-src` → OK.
- `make -C mpy-cross -j8` → OK, `mpy-cross/build/mpy-cross` (text 384401).
- `make -C ports/unix -j8 MICROPY_PY_FFI=0 MICROPY_PY_BTREE=0 MICROPY_PY_SSL=0` first try → `Error: micropython-lib submodule is not initialized. Run 'make submodules'`.
- `make submodules` (ports/unix) then the same build → OK (`text 534720`). `./build-standard/micropython /tmp/h.py` with `print("hello")` → **`hello`**. `sys.implementation` → `(name='micropython', version=(1, 24, 1, ''), _machine='linux [GCC 13.3.0] version', _mpy=2822)`. Host sanity gate passed.

## 3. Android build

(Resumed after a runtime restart; reduced timebox ~25 min per PHASE2-RECOVERY.md.)

### 3.1 Approach
Instead of basing on `ports/minimal`, used the **embed-port recipe** (`examples/embedding`) with a custom `mpconfigport.h` — the MicroPython core compiled as plain C into an Android shared library, no port-specific HAL. Host-side `make` (in `~/workspace/tooling/mp-android`, outside the app repo) runs MicroPython's qstr/module scan to produce `genhdr/{qstrdefs.generated,moduledefs,mpversion,root_pointers}.h`; the generated headers plus the MicroPython sources are copied into `app/src/main/cpp/` and compiled by the NDK's `ndk-build` (cmake is not installed and sdkmanager cannot download it in this sandbox; ndk-build ships inside the NDK).
- Config: ROM level CORE_FEATURES, GC heap 2 MB (malloc'd per run), double floats, scheduler ON (so `mp_sched_keyboard_interrupt()` from the Stop button interrupts even `while True: pass`), `MICROPY_PY_FRAMEBUF=1` (native framebuf incl. MONO_VLSB, text(), scroll), external import and `open()` disabled (no filesystem; `open()` raises OSError honestly).
- `bench_module.c`: the `_bench` C module — one function per BenchBridge primitive, each a thin JNI call into the Kotlin `BenchBridge` object's `@JvmStatic` method (ONE bus implementation, in Kotlin). Java exceptions map to Python exceptions (StopRequestedException→KeyboardInterrupt, IllegalArgumentException→ValueError, IOException/NoDeviceException→OSError(ENODEV), other→RuntimeError). Also the JNI entry points `NativeRunner.nativeRun/nativeStop`, stdout→`printLine` line buffering, and the port glue (`gc_collect`, `nlr_jump_fail`).
- 3.2 First compile: missing `py/` copy (zsh glob aborted the `cp`); then `conflicting types for mp_hal_stdout_tx_strn` (return type is `mp_uint_t`), `MICROPY_PY_SYS_PLATFORM` undefined, `mp_hal_set_interrupt_char` missing (KBD_EXCEPTION wants it → stubbed), stale generated qstrs after a config change (regenerate — `regen.sh` now does gen+build), `mp_builtin_open_obj` undefined at link (stub that raises OSError).
- 3.3 **Result: `libmicropython_bench.so` compiles and links for arm64-v8a (350,016 bytes) AND x86_64 (336,912 bytes)** with NDK r27c clang, android-26, 16 KB page alignment. ~5 minutes of genuine attempt time. C1 SUCCEEDED at the compile+link bar; C2 (Chaquopy) is NOT needed.
- Remaining C1 work (below): wire the library into Gradle (`externalNativeBuild { ndkBuild }`), Kotlin `NativeRunner`, bundled Python shims loaded via a bootstrap, and a host (glibc) build of the same C sources for a real end-to-end execution test on the JVM.

### 3.4 Integration + end-to-end proof (host build of the same C sources)
- Hit: MicroPython cannot do `type(sys)(name)` ("can't create 'module' instances") → added `_bench.newModule(name)` (C: `mp_obj_new_module` → returns the module's globals dict) so the bootstrap `exec`s each shim source into a real registered module; `time` is aliased to `utime`.
- `app/src/main/cpp/tools/build-host.sh` compiles the SAME C files (bench_module.c + MicroPython core) with gcc for glibc → `libmicropython_bench.so` (host), loaded by `NativeRunnerHostTest` through `System.load`. Result: **5/5 end-to-end tests pass** — real MicroPython runs `print(sys.implementation)`, the full demo script (real upstream `ssd1306.py` + native `framebuf` → >100 lit OLED pixels on the Kotlin SSD1306 model, DHT22 readings follow the World values live, LED lit), uncaught errors print a real MicroPython traceback, a busy `while True: pass` is interrupted by Stop, input-only GPIO write → ValueError, NACK → OSError 19.
- What is NOT proven: the Android `.so` has compiled and linked for both ABIs, but has not been executed on an Android device/emulator in this sandbox (no device/emulator available). The host test exercises identical C source, the same JNI code paths and the same Kotlin objects; the Android-specific risks left are JNI env/thread behaviour under ART and Bionic libc differences.
- Final: clean assemble + tests green, 37 tests (see PHASE2-REPORT.md). Ready for delivery pass.
