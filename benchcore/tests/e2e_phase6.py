#!/usr/bin/env python3
"""Phase 6 end-to-end scenario for BenchCore (servo / sensor support). Runs without the Android app: this client
plays the app's role and answers requests from canned state. Reuses the transport helpers from e2e_client.py.

By default it starts a local server (python3 server/benchcore_server.py on a free port) and tears it down after;
pass --no-spawn --host/--port to test an already running server."""
import argparse
import os
import socket
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from e2e_client import SimpleWSClient, http_get_json  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
SERVER = os.path.join(HERE, "..", "server", "benchcore_server.py")

PCA_SKETCH = r'''
#include <Wire.h>
#include <Adafruit_PWMServoDriver.h>
Adafruit_PWMServoDriver pwm(0x40);
void setup() {
  Serial.begin(115200);
  Wire.begin();
  pwm.begin();
  pwm.setPWMFreq(50);
  pwm.setPWM(0, 0, 307);
  Serial.println("pca done");
}
void loop() { delay(20); }
'''

SERVO_SKETCH = r'''
#include <Servo.h>
Servo s;
void setup() {
  Serial.begin(115200);
  s.attach(13);
  s.write(90);
  Serial.println("servo done");
}
void loop() { delay(20); }
'''

SENSORS_SKETCH = r'''
#include <BenchSensors.h>
void setup() {
  Serial.begin(115200);
  float d = -2;
  bool p = ld2410Presence(17, 18, d);
  Serial.print("present="); Serial.print(p ? 1 : 0);
  Serial.print(" dist="); Serial.println((int)d);
  Serial.print("mic="); Serial.println(inmp441Level(16));
  // unanswered-style failure path is covered by the error leg below
  float d2 = 0;
  bool p2 = ld2410Presence(1, 2, d2);
  Serial.print("err present="); Serial.print(p2 ? 1 : 0);
  Serial.print(" dist="); Serial.println((int)d2);
  Serial.print("err mic="); Serial.println(inmp441Level(3));
}
void loop() { delay(20); }
'''

VL_SKETCH = r'''
#include <Wire.h>
#include <vl53l5cx.h>
VL53L5CX tof;
void setup() {
  Serial.begin(115200);
  Wire.begin();
  Serial.println(tof.begin(Wire, 0x29) ? "tof ok" : "tof fail");
  Serial.print("centre="); Serial.println(tof.getCentreDistanceCm(), 1);
}
void loop() { delay(20); }
'''


def run_scenario(host, port, sketch, libs, handler, done, timeout=45.0):
    """Run a sketch; handler(msg, ws, state) answers requests; done(state) -> True once assertions can be made."""
    state = {"msgs": [], "serial": ""}
    ws = SimpleWSClient(host, port, "/session", None)
    try:
        ws.send_json({"type": "run", "sketch": sketch, "libraries": libs})
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            msg = ws.recv_json(timeout=10.0)
            if msg is None:
                break
            state["msgs"].append(msg)
            t = msg.get("type")
            if t in ("compile_error", "protocol_error", "process_error"):
                state["error"] = msg
                break
            if t == "serial":
                state["serial"] += msg.get("data", "")
            handler(msg, ws, state)
            if done(state):
                break
        ws.send_json({"type": "stop"})
    finally:
        ws.close()
    return state


def noop(msg, ws, state):
    pass


def decode_pca(msgs):
    """Replay i2cWrite traffic to 0x40 (=64) into a register file; return (regs, prescale writes)."""
    regs = {}
    for m in msgs:
        if m.get("type") == "i2cWrite" and m.get("addr") == 0x40:
            d = m["data"]
            for i, b in enumerate(d[1:]):  # first byte = register pointer, auto-increment afterwards
                regs[d[0] + i] = b
    return regs


def leg_pca(host, port):
    st = run_scenario(host, port, PCA_SKETCH, ["Adafruit PCA9685"], noop, lambda s: "pca done" in s["serial"])
    regs = decode_pca(st["msgs"])
    writes = [m["data"] for m in st["msgs"] if m.get("type") == "i2cWrite" and m.get("addr") == 0x40]
    prescale = regs.get(0xFE)
    off = regs.get(0x08, 0) | (regs.get(0x09, 0) << 8)
    on = regs.get(0x06, 0) | (regs.get(0x07, 0) << 8)
    mode1_first = writes[0][:2] if writes else None
    ok = "error" not in st and prescale is not None and abs(prescale - 121) <= 1 and off == 307 and on == 0 and bool(writes)
    return ok, f"prescale={prescale} ch0 on={on} off={off} i2c_writes={len(writes)} first={mode1_first} auto-inc MODE1=0x{regs.get(0, 0):02x}"


def leg_servo(host, port):
    st = run_scenario(host, port, SERVO_SKETCH, ["Servo"], noop, lambda s: "servo done" in s["serial"])
    pulses = [m for m in st["msgs"] if m.get("type") == "servoPulse"]
    ok = "error" not in st and any(p.get("gpio") == 13 and p.get("pulseUs") == 1500 for p in pulses)
    return ok, f"servoPulse events={pulses}"


def leg_sensors(host, port):
    reqs = []

    def handler(msg, ws, state):
        t = msg.get("type")
        if t == "presenceRead":
            reqs.append(msg)
            if msg["tx"] == 17 and msg["rx"] == 18:
                ws.send_json({"type": "value", "id": msg["id"], "value": {"present": 1, "distanceCm": 132.0}})
            else:
                ws.send_json({"type": "error", "id": msg["id"], "message": "LD2410 not wired"})
        elif t == "micRead":
            reqs.append(msg)
            if msg["gpio"] == 16:
                ws.send_json({"type": "value", "id": msg["id"], "value": 42})
            else:
                ws.send_json({"type": "error", "id": msg["id"], "message": "no mic"})

    st = run_scenario(host, port, SENSORS_SKETCH, ["BenchSensors"], handler, lambda s: s["serial"].count("\n") >= 4)
    s = st["serial"]
    ok = ("error" not in st and "present=1 dist=132" in s and "mic=42" in s
          and "err present=0 dist=-1" in s and "err mic=-1" in s)
    return ok, f"requests={[(r['type']) for r in reqs]} serial={s.strip()!r}"


def leg_vl53(host, port):
    img = bytearray(256)
    img[0x00] = 0xF0
    zones = [3000] * 64
    zones[27], zones[28], zones[35], zones[36] = 1000, 1200, 1100, 5000  # median(1100,1200)=1150 mm -> 115.0 cm
    for i, z in enumerate(zones):
        img[0x10 + 2 * i] = z & 0xFF
        img[0x10 + 2 * i + 1] = z >> 8
    ptr = {"reg": 0}

    def handler(msg, ws, state):
        t = msg.get("type")
        if t == "i2cWrite" and msg.get("addr") == 0x29 and msg["data"]:
            ptr["reg"] = msg["data"][0]
        elif t == "i2cRead" and msg.get("addr") == 0x29:
            r, n = ptr["reg"], msg["n"]
            ws.send_json({"type": "value", "id": msg["id"], "value": list(img[r:r + n])})

    st = run_scenario(host, port, VL_SKETCH, ["VL53L5CX"], handler, lambda s: "centre=" in s["serial"] and s["serial"].endswith("\n"))
    s = st["serial"]
    ok = "error" not in st and "tof ok" in s and "centre=115.0" in s
    return ok, f"serial={s.strip()!r}"


def libs_leg(host, port):
    code, resp = http_get_json(host, port, "/libraries", None)
    names = [l["name"] for l in resp.get("libraries", [])]
    need = ["Adafruit PCA9685", "Servo", "VL53L5CX", "APDS9960", "BenchSensors"]
    return code == 200 and all(n in names for n in need), f"{len(names)} entries, missing={[n for n in need if n not in names]}"


def free_port():
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    p = s.getsockname()[1]
    s.close()
    return p


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=0)
    ap.add_argument("--no-spawn", action="store_true")
    args = ap.parse_args()
    proc = None
    port = args.port
    if not args.no_spawn:
        port = port or free_port()
        env = dict(os.environ, BENCHCORE_PORT=str(port))
        proc = subprocess.Popen([sys.executable, SERVER], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT)
        for _ in range(100):
            try:
                http_get_json(args.host, port, "/health", None, timeout=2)
                break
            except Exception:
                time.sleep(0.1)
    try:
        legs = {}
        for name, fn in [("libraries", libs_leg), ("pca9685_i2c", leg_pca), ("servo_pulse", leg_servo),
                         ("benchsensors", leg_sensors), ("vl53l5cx_centre", leg_vl53)]:
            try:
                legs[name] = fn(args.host, port)
            except Exception as e:  # noqa: BLE001
                legs[name] = (False, repr(e))
        print("=== Phase 6 E2E ===")
        all_ok = True
        for name, (ok, detail) in legs.items():
            all_ok &= ok
            print(f"  [{'PASS' if ok else 'FAIL'}] {name}: {detail}")
        print(f"\nOverall: {'ALL PASS' if all_ok else 'FAILED'}")
        return 0 if all_ok else 1
    finally:
        if proc:
            proc.terminate()
            proc.wait(timeout=5)


if __name__ == "__main__":
    sys.exit(main())
