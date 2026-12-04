# BenchCore

BenchCore is the Arduino C++ compile-and-run sidecar service for **ESP32 Project Maker** (Phase 3). It compiles single-file Arduino sketches with `g++` against a BenchCore Arduino core and hardware-protocol-faithful library shims, runs the compiled binary in an isolated process group, and relays hardware I/O and Serial traffic to the Android app over a WebSocket JSON protocol.

## Architecture & Protocol

- **Port:** `8650` (configurable via `BENCHCORE_PORT`)
- **Endpoints:**
  - `GET /health` — liveness, service version, and compiler string
  - `GET /libraries` — supported library catalog (single source of truth: `server/libraries.json`)
  - `WS /session` — one sketch compile + run per WebSocket connection
- **Protocol specification:** see [`PROTOCOL.md`](PROTOCOL.md) for every message type, field, limit, and error shape.
- **No pip dependencies:** `server/benchcore_server.py` uses Python 3.12 standard library only (built-in minimal HTTP + RFC 6455 WebSocket server).

## Supported Libraries

From `server/libraries.json` (queried live at `GET /libraries`):

| Library | Type | Headers | Notes |
|---|---|---|---|
| `Serial` | core | *(built-in)* | `begin`, `print`/`println`, `printf`, `write`, `available`, `read`, `peek`, `readString`, `readStringUntil`, `parseInt`; input via `serialIn`. |
| `Wire` | core | `Wire.h` | I2C master: `beginTransmission`/`write`/`endTransmission` (max 32 B), `requestFrom`/`available`/`read` (max 256 B). `endTransmission` always returns `0` (ACK). |
| `SPI` | core | `SPI.h` | Write-only SPI master (`transfer`/`transfer16`/`writeBytes`); reads return `0`. DC/CS are plain GPIOs. |
| `Adafruit GFX Library` | library | `Adafruit_GFX.h` | Classic 5×7 font (ASCII 32–126), lines, rects, circles, 1bpp bitmaps; subset of `Adafruit_GFX` 1.11. |
| `Adafruit SSD1306` | library | `Adafruit_SSD1306.h` | I2C 128×64 and 128×32 OLED; emits real SSD1306 I2C traffic through `Wire` (`0x00` commands, `0x40` 16-byte data chunks). Depends on `Adafruit GFX Library`. |
| `Adafruit ST7735 and ST7789 Library` | library | `Adafruit_ST7735.h` | ST7735 160×128 landscape TFT over hardware SPI (`CASET`/`RASET`/`RAMWR`, DC via `digitalWrite`). Depends on `Adafruit GFX Library`. ST7789 is **not** included. |
| `DHT sensor library` | library | `DHT.h` | DHT11/DHT12/DHT21/DHT22 temperature & humidity via synchronous `dhtRead` device call. |
| `Adafruit NeoPixel` | library | `Adafruit_NeoPixel.h` | WS2812 strips up to 1024 LEDs; `show()` sends brightness-scaled `[R, G, B]` array via `neoPixel` event. |
| `Adafruit PCA9685` | library | `Adafruit_PWMServoDriver.h` | PCA9685 over real I2C register traffic; `setPWMFreq`, `setPWM`, `setPin`, `getPWM`, `writeMicroseconds`. |
| `Servo` | library | `Servo.h` | ESP32Servo-style subset; pulses via `servoPulse` event. |
| `VL53L5CX` | library | `vl53l5cx.h` | Register-lite 8x8 ToF sim (not the ST ULD protocol). |
| `APDS9960` | library | `apds9960.h` | Register-lite gesture/proximity sim. |
| `BenchSensors` | library | `BenchSensors.h` | Sim helpers `ld2410Presence`, `inmp441Level` (via `presenceRead` / `micRead`). |

Unsupported or undeclared `#include`s fail loudly at pre-scan (`compile_error`, `stage: "libraries"`) naming the library and listing what is supported. Nothing is silently stubbed.

## Deployment (Athena)

Deployed on Athena (`100.67.98.121` on the tailnet) as a standalone Docker Compose stack:

- **Host path:** `C:\Users\jon\mediastack\benchcore`
- **Container name:** `benchcore`
- **Port mapping:** `8650:8650`
- **Auto-start:** Docker Desktop starts with Windows; compose sets `restart: unless-stopped`.

Deploy / redeploy from this repo using the Athena helper:

```bash
python3 ~/workspace/ha-slicer-ai/deploy/athena_jon.py put benchcore C:\Users\jon\mediastack\benchcore
python3 ~/workspace/ha-slicer-ai/deploy/athena_jon.py ps "Set-Location C:\Users\jon\mediastack\benchcore; docker compose up -d --build"
```

Verify health:

```bash
# On Athena
curl http://localhost:8650/health

# From the dev VM (via fresh tailnet proxy)
ALL_PROXY="${HTTPS_PROXY%:*}:3130" curl -sS http://100.67.98.121:8650/health
```

## Running Locally & E2E Testing

Run locally (requires Python 3.12+ and `g++`):

```bash
python3 benchcore/server/benchcore_server.py
```

Run the end-to-end test client (stdlib only):

```bash
# Against local server
python3 benchcore/tests/e2e_client.py --host 127.0.0.1 --port 8650 --no-proxy

# Against Athena (uses fresh tailnet proxy automatically when HTTPS_PROXY is set)
python3 benchcore/tests/e2e_client.py --host 100.67.98.121 --port 8650 --transcript benchcore/tests/e2e-transcript.txt
```

## Honest Limits

- **Host execution, not silicon emulation:** Sketches compile as native Linux C++17 binaries inside the container, not Xtensa/RISC-V ESP32 firmware. Timing is wall-clock host time (`delay()`/`millis()`/`micros()`), not cycle-accurate.
- **Single-file sketches only:** Local `#include "foo.h"` project headers are not supported.
- **No ESP32-specific SDKs or networking:** `WiFi.h`, `BLE`, `ESPAsyncWebServer`, `FreeRTOS`, `driver/*`, `EEPROM`, `Preferences`, `ledc*`, hardware timers, and `attachInterrupt` are not implemented (and fail loudly at pre-scan or compile).
- **Bus approximations:** `Wire.endTransmission()` always returns `0` (ACK); `SPI` is write-only (`transfer()` always returns `0`); `analogWrite()` uses 8-bit `0..255` duty rather than ESP32 LEDC channels.
- **Display/shim subsets:** `Adafruit_ST7735` models a fixed 160×128 landscape panel (`setRotation()` stores the value without transforming coordinates) and does not include ST7789; `Adafruit_GFX` provides the classic 5×7 ASCII 32–126 font only (no custom `GFXfont`); `Adafruit_NeoPixel` ignores RGBW white channel and applies brightness at `show()`.
- **Session & resource guardrails:** Max 4 concurrent sessions, 256 KiB sketch size, 120 s compile timeout, 600 s max run time (`BENCHCORE_MAX_RUN_SECONDS`), 5 s synchronous read timeout, and per-process `rlimit` caps (`RLIMIT_AS` 1 GiB, `RLIMIT_NPROC` 64, `RLIMIT_FSIZE` 16 MiB).
