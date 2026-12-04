# BenchCore Protocol (v0.1.1)

This document defines the HTTP and WebSocket contract implemented by `server/benchcore_server.py` and the BenchCore Arduino core (`server/core/`). The Android app (Phase 3 Run B) and test clients implement against this contract.

Default port: **8650** (`BENCHCORE_PORT` env var).

---

## 1. HTTP Endpoints

All HTTP responses include `Access-Control-Allow-Origin: *` and `Connection: close`. Unknown routes return `404 Not Found` with `{"ok": false, "error": "not found", "routes": ["GET /health", "GET /libraries", "WS /session"]}`.

### `GET /health`

Returns `200 OK`:

```json
{
  "ok": true,
  "service": "benchcore",
  "version": "0.1.1",
  "compiler": "g++ (Debian ...) ..."
}
```

### `GET /libraries`

Returns `200 OK` with the single-source-of-truth catalog from `server/libraries.json`:

```json
{
  "libraries": [
    {
      "name": "Adafruit SSD1306",
      "version": "1.0.0-benchcore",
      "note": "I2C 128x64 / 128x32 OLED; emits real SSD1306 I2C traffic through Wire.",
      "type": "library",
      "headers": ["Adafruit_SSD1306.h"]
    }
  ]
}
```

`type` is `"core"` (built into the core; no separate link step) or `"library"` (linked when declared or pulled in as a dependency).

---

## 2. WebSocket Session: `WS /session`

Upgrade via standard RFC 6455 WebSocket handshake (`GET /session`, `Upgrade: websocket`, `Sec-WebSocket-Key`). If all concurrent session slots are busy (`MAX_SESSIONS = 4`), the server replies `503 Service Unavailable` with JSON before upgrading.

All WebSocket messages are **UTF-8 JSON text frames** representing a single JSON object with a string `"type"` field. Timestamps are not required.

### Session Lifecycle

1. **One run per WebSocket connection.** After upgrading, the client has **30 seconds** to send a `run` message; otherwise the server sends `protocol_error` and closes the socket.
2. **Library validation & `#include` pre-scan.**
   - Every name in `"libraries"` is matched (case/punctuation-insensitive) against `libraries.json` names and aliases. Unknown names fail immediately.
   - Every `#include <...>` / `#include "..."` in `"sketch"` is checked against `core_headers`, `std_headers`, and the headers of declared libraries (plus their transitive dependencies, e.g. `Adafruit SSD1306` pulls in `Adafruit GFX Library`).
   - An unsupported or undeclared include fails with `compile_error` (`stage: "libraries"`) naming the library and listing all supported libraries. **Nothing is stubbed silently.**
   - Single-file sketches only; local project headers are rejected.
3. **Sketch wrapping & compilation.**
   - The server prepends `#include <Arduino.h>` and `#line 1 "sketch.ino"`.
   - Top-level function definitions using simple return types (`void`, `bool`, `boolean`, `char`, `byte`, `int`, `long`, `short`, `float`, `double`, `String`, fixed-width `u?int(8|16|32)_t`, `size_t`, `unsigned ...`, optional `static`/`inline`, pointer/reference qualifiers, without default parameter values and not already declared) are auto-prototyped before the first such definition, with `#line` restored so compiler errors report original sketch line numbers.
   - Compiled with `g++ -std=c++17 -O1 ... -pthread` against cached core/library `.o` files in an isolated temp directory (`COMPILE_TIMEOUT = 120` s).
   - Compile failure sends `compile_error` (`stage: "compile"`) and closes the connection.
4. **Execution & relay.**
   - The compiled binary runs in its own process group (`os.setsid()`). The sketch's `stdout` is duplicated to an internal protocol fd while fd 1 is redirected to `stderr`, so stray `printf`/`std::cout` never corrupts the JSON-lines pipe.
   - The server sends `{"type": "started", "maxRunSeconds": 600}` and begins relaying JSON-lines messages bidirectionally between the sketch pipe and the WebSocket client.
   - The sketch runs `setup()` once, then loops `loop()` with a short `bc::yieldPoint()` (flushes buffered Serial/SPI, drains stdin, sleeps 100 µs) between iterations so an empty `loop()` does not spin a CPU core.
5. **Termination.**
   - Client sends `{"type": "stop"}` → server kills the sketch process group (`SIGKILL`), drains remaining output (up to 3 s), sends `{"type": "stopped", "reason": "stop", "code": -9}`, and closes.
   - Client closes WebSocket → server kills the process group and cleans up the temp dir (no `stopped` frame sent).
   - Runaway guard (`BENCHCORE_MAX_RUN_SECONDS`, default **600 s**) expires → server kills the process group and sends `{"type": "stopped", "reason": "timeout", "code": -9}`.
   - Process exits cleanly (exit code `0`) → `{"type": "stopped", "reason": "exit", "code": 0}`.
   - Process crashes (non-zero exit or signal) → server sends `process_error` (including captured `stderr` up to 16 KiB) followed by `{"type": "stopped", "reason": "crashed", "code": <int>}`.

---

## 3. Control Messages

### Client → Server

| `type` | Fields | Description |
|---|---|---|
| `run` | `sketch` (string, required), `libraries` (array of strings, optional, default `[]`) | Must be the first message. Compiles and starts the sketch. Sending `run` again during a session returns `protocol_error`. |
| `stop` | *(none)* | Immediately terminates the running sketch process group. Server replies with `stopped`. |

### Server → Client

| `type` | Fields | Description |
|---|---|---|
| `started` | `maxRunSeconds` (int) | Sketch compiled cleanly and process has started. |
| `compile_error` | `stage` (`"libraries"` \| `"compile"`), `message` (string) | Pre-scan, size check, or `g++` failure. Connection closes immediately after. |
| `protocol_error` | `message` (string) | Malformed JSON, wrong first message, 30 s start timeout, duplicate `run`, or unknown message type. Fatal before `started`; non-fatal during a run. |
| `process_error` | `message` (string), `code` (int, optional), `stderr` (string, optional) | Sketch crashed (`code` = exit code or negative signal number; `stderr` up to 16 KiB) or emitted an oversized protocol line (> 8 MiB). |
| `stopped` | `reason` (`"stop"` \| `"timeout"` \| `"exit"` \| `"crashed"`), `code` (int \| null) | Final message before the server closes the WebSocket. |

---

## 4. Sketch → Client Hardware Events (One-Way)

Relayed by the server from the sketch process to the client. No reply is expected.

### `pinMode`
```json
{"type": "pinMode", "gpio": 32, "mode": "out"}
```
- `gpio` (int): GPIO pin number (`0..255`).
- `mode` (string): `"in"`, `"out"`, `"in_pullup"`, or `"in_pulldown"`.

### `digitalWrite`
```json
{"type": "digitalWrite", "gpio": 32, "value": 1}
```
- `gpio` (int): GPIO pin number.
- `value` (int): `0` (`LOW`) or `1` (`HIGH`).

### `analogWrite`
```json
{"type": "analogWrite", "gpio": 32, "duty": 128}
```
- `gpio` (int): GPIO pin number.
- `duty` (int): PWM duty clamped to `0..255`.

### `serial`
```json
{"type": "serial", "data": "Temp: 26.50 C\r\n"}
```
- `data` (string): UTF-8 / JSON-escaped bytes written to `Serial`.
- Coalescing: bytes are buffered in the sketch process up to **256 bytes** or until `\n`, `Serial.flush()`, `delay()`, `yield()`, or any non-Serial hardware event.

### `i2cWrite`
```json
{"type": "i2cWrite", "addr": 60, "data": [0, 175]}
```
- `addr` (int): 7-bit I2C address (`0..127`, e.g. `60` = `0x3C`).
- `data` (array of ints, `0..255`): Bytes buffered between `Wire.beginTransmission(addr)` and `Wire.endTransmission()`, max **32 bytes** per transaction. Empty transmissions emit no event. `Wire.endTransmission()` always returns `0` (ACK).

### `spiWrite`
```json
{"type": "spiWrite", "data": [42, 0, 0, 0, 159]}
```
- `data` (array of ints, `0..255`): Coalesced SPI MOSI bytes, flushed in chunks of up to **1024 bytes** and automatically flushed before any `digitalWrite` / other event.
- DC and CS lines are ordinary GPIOs driven via `digitalWrite`; the app's hardware bus resolves routing using the current DC/CS pin state (matching Phase 2 `St7735Device`).
- SPI is write-only in BenchCore: `SPI.transfer()` returns `0`.

### `neoPixel`
```json
{"type": "neoPixel", "gpio": 48, "colors": [[255, 0, 0], [0, 255, 0]]}
```
- `gpio` (int): Strip data GPIO pin.
- `colors` (array of `[r, g, b]` int triples, `0..255`, max **1024 LEDs**): Always in **R, G, B** order with `setBrightness()` already applied by `Adafruit_NeoPixel::show()`.


### `servoPulse`
```json
{"type": "servoPulse", "gpio": 13, "pulseUs": 1500}
```
- `gpio` (int): servo signal GPIO pin.
- `pulseUs` (int): servo pulse width in microseconds (typically 500..2500). Emitted by the `Servo` library's `write()` / `writeMicroseconds()` (angle mapped over `[minUs, maxUs]`, default 500/2500). This is the sim's precise servo channel; `analogWrite` (0..255 duty at a fixed 1 kHz) cannot express servo pulse widths.

---

## 5. Sketch ↔ Client Synchronous Requests

For hardware reads, the sketch emits a request with a monotonically increasing integer `id` (starting at `1`) and blocks up to **5000 ms** while pumping stdin (so `serialIn` and `stop` continue to be serviced).

### Requests (Sketch → Client)

| `type` | Fields | Expected `value` in reply | On error / 5 s timeout |
|---|---|---|---|
| `digitalRead` | `id` (int), `gpio` (int) | `0` \| `1` (or `bool`) | Returns `LOW` (`0`) |
| `analogRead` | `id` (int), `gpio` (int) | int `0..4095` (clamped by core) | Returns `0` |
| `i2cRead` | `id` (int), `addr` (int), `n` (int) | array of byte ints (`0..255`, up to `min(n, 256)`) | `Wire.requestFrom()` returns `0` |
| `dhtRead` | `id` (int), `gpio` (int) | `{"temp": <float °C>, "hum": <float %>}` | `readTemperature()` / `readHumidity()` return `NaN` |
| `presenceRead` | `id` (int), `tx` (int), `rx` (int) | `{"present": 0 \| 1, "distanceCm": <float>}` | `ld2410Presence()` returns `false`, distance `-1` |
| `micRead` | `id` (int), `gpio` (int) | int `0..100` (clamped by core) | `inmp441Level()` returns `-1` |

Examples:
```json
{"type": "digitalRead", "id": 1, "gpio": 4}
{"type": "analogRead", "id": 2, "gpio": 34}
{"type": "i2cRead", "id": 3, "addr": 60, "n": 2}
{"type": "dhtRead", "id": 4, "gpio": 33}
{"type": "presenceRead", "id": 5, "tx": 17, "rx": 18}
{"type": "micRead", "id": 6, "gpio": 16}
```

### Responses (Client → Sketch)

Success:
```json
{"type": "value", "id": 1, "value": 1}
{"type": "value", "id": 4, "value": {"temp": 26.5, "hum": 41.0}}
{"type": "value", "id": 5, "value": {"present": 1, "distanceCm": 132.0}}
{"type": "value", "id": 6, "value": 42}
```

Error (simulates sensor/bus failure or unattached device):
```json
{"type": "error", "id": 4, "message": "DHT not wired on GPIO 33"}
```

---

## 6. Client → Sketch Asynchronous Input

### `serialIn`
```json
{"type": "serialIn", "data": "hello\n"}
```
Appends `data` to the sketch's `Serial` receive buffer (`Serial.available()`, `read()`, `peek()`, `readString()`, `readStringUntil()`, `parseInt()`, `readBytes()`). Because `delay()` sleeps in ≤10 ms slices while polling stdin, incoming `serialIn` frames are received promptly even during delays.

---

## 7. Limits, Guardrails & Process Sandbox

| Guard | Value | Behavior |
|---|---|---|
| Max sketch size | 256 KiB (`262144` UTF-8 bytes) | Rejected with `compile_error` (`stage: "libraries"`). |
| Max WebSocket frame size | 1 MiB (`1048576` bytes) | Server closes socket with WebSocket status `1009`. |
| Max sketch protocol line | 8 MiB | Server sends `process_error` and kills process group. |
| Max `compile_error` output | 8000 characters | Truncated cleanly; temp paths rewritten to `sketch.ino`. |
| Max captured `stderr` on crash | 16 KiB | Included in `process_error.stderr`. |
| Compile timeout | 120 s | Compiler killed; returns `compile_error` (`stage: "compile"`). |
| Runaway run guard | 600 s (`BENCHCORE_MAX_RUN_SECONDS`) | Process group killed (`SIGKILL`); `stopped` with `reason: "timeout"`. |
| Concurrent sessions | 4 (`MAX_SESSIONS`) | Excess WS upgrades receive HTTP `503`. |
| Start handshake timeout | 30 s | Client must send `run` within 30 s of WS connect. |
| Synchronous read timeout | 5000 ms (in sketch core) | Unanswered read fails like hardware timeout (`LOW`/`0`/`NaN`). |
| Sketch process `rlimit`s | `RLIMIT_AS` 1 GiB, `RLIMIT_CPU` `MAX_RUN_SECONDS+60` s, `RLIMIT_NPROC` 64, `RLIMIT_FSIZE` 16 MiB | Applied in `preexec_fn` after `os.setsid()`. |

---

## 8. Arduino Core & Library Subset Summary

- **Core (`Arduino.h`, `HardwareSerial.h`, `Wire.h`, `SPI.h`):**
  - Constants/macros: `HIGH`, `LOW`, `INPUT`, `OUTPUT`, `INPUT_PULLUP`, `INPUT_PULLDOWN`, `LED_BUILTIN` (`2`), `LSBFIRST`, `MSBFIRST`, `DEC`/`HEX`/`OCT`/`BIN`, `PI`/`HALF_PI`/`TWO_PI`/`DEG_TO_RAD`/`RAD_TO_DEG`, `PROGMEM`/`F()`/`PSTR()`/`pgm_read_byte`/`pgm_read_word`, bit helpers (`_BV`, `bitRead`, `bitSet`, `bitClear`, `bitWrite`, `lowByte`, `highByte`), `sq`, `radians`, `degrees`, `interrupts`/`noInterrupts` (no-ops).
  - Types & math: `byte`, `boolean`, `word`, `min`, `max`, `constrain`, `map`, `random`, `randomSeed`.
  - Timing & I/O: `pinMode`, `digitalWrite`, `digitalRead`, `analogRead`, `analogWrite`, `benchServoPulse` (sim servo channel), `delay`, `delayMicroseconds`, `millis`, `micros`, `yield`.
  - `String`: constructors (char/int/uint/long/ulong/float/double/const char*), `length`, `c_str`, `charAt`, `[]`, `substring`, `indexOf`, `lastIndexOf`, `concat`/`+`/`+=`, `toInt`, `toFloat`, `toDouble`, `equals`, `equalsIgnoreCase`, `startsWith`, `endsWith`, `isEmpty`, `toUpperCase`, `toLowerCase`, `trim`, `replace`, `remove`, `reserve`, comparisons.
  - `Serial`: `begin`, `end`, `write`, `print`/`println` (string/int/uint/long/ulong/float/double/char + bases/digits), `printf`, `flush`, `available`, `read`, `peek`, `setTimeout`, `readString`, `readStringUntil`, `parseInt`, `readBytes`.
  - `Wire`: `begin` (0 or 3 args), `setClock`, `beginTransmission`, `write`, `endTransmission` (max 32 B tx), `requestFrom` (max 256 B rx), `available`, `read`, `peek`.
  - `SPI`: `begin`, `end`, `beginTransaction`/`endTransaction`/`SPISettings` (stubs), `transfer`, `transfer16`, `transfer(buf, n)`, `write`, `write16`, `writeBytes`.
- **Libraries (`server/libs/`):** See each library's `README.md` and `GET /libraries` for exact API coverage.
  - `Adafruit GFX Library` (`Adafruit_GFX.h`)
  - `Adafruit SSD1306` (`Adafruit_SSD1306.h`, depends on GFX)
  - `Adafruit ST7735 and ST7789 Library` (`Adafruit_ST7735.h`, depends on GFX; ST7735 only)
  - `DHT sensor library` (`DHT.h`)
  - `Adafruit NeoPixel` (`Adafruit_NeoPixel.h`)
  - `Adafruit PCA9685` (`Adafruit_PWMServoDriver.h`): real PCA9685 register traffic (MODE1/PRESCALE/LEDn) over `Wire`; `begin`, `setPWMFreq`, `setPWM`, `setPin`, `getPWM`, `writeMicroseconds`.
  - `Servo` (`Servo.h`, ESP32Servo-style subset): `attach`, `detach`, `attached`, `write`, `writeMicroseconds`, `read`, `readMicroseconds`; emits `servoPulse`.
  - `VL53L5CX` (`vl53l5cx.h`): register-lite sim (ID reg `0x00`=`0xF0`, 64 zones at reg `0x10`), not the ST ULD protocol.
  - `APDS9960` (`apds9960.h`): register-lite sim (ID `0x92`=`0xAB`, gesture reg `0xAF`, proximity reg `0x9C`).
  - `BenchSensors` (`BenchSensors.h`): sim helpers `ld2410Presence` (`presenceRead`) and `inmp441Level` (`micRead`) for UART/I2S parts not modelled wire-by-wire.
