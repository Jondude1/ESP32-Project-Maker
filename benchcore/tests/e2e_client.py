#!/usr/bin/env python3
"""End-to-end test client for BenchCore (stdlib-only HTTP + RFC 6455 WebSocket client).

Plays the Android app's role against a live BenchCore server:
  1. Checks GET /health and GET /libraries
  2. Verifies unsupported-library rejection (#include <WiFi.h> -> compile_error stage=libraries)
  3. Compiles and runs an Arduino sketch exercising:
     - GPIO32 output blink (pinMode + digitalWrite toggling 1/0)
     - DHT22 on GPIO33 (answers dhtRead with {temp: 26.5, hum: 41.0}, verifies "26.5" in Serial)
     - PIR on GPIO4 (answers digitalRead with 0 first, flips to 1, verifies "motion" in Serial)
     - Adafruit_SSD1306 128x64 I2C OLED at 0x3C (verifies 0x3C command + GDDRAM data traffic)
     - Clean shutdown via {"type":"stop"} -> {"type":"stopped","reason":"stop"}
"""
import argparse
import base64
import hashlib
import json
import os
import secrets
import socket
import struct
import sys
import time
import urllib.parse

E2E_SKETCH = r'''
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <DHT.h>

#define LED_PIN 32
#define DHT_PIN 33
#define PIR_PIN 4

Adafruit_SSD1306 display(128, 64, &Wire, -1);
DHT dht(DHT_PIN, DHT22);
int cycle = 0;

void setup() {
  Serial.begin(115200);
  pinMode(LED_PIN, OUTPUT);
  pinMode(PIR_PIN, INPUT);
  dht.begin();

  if (display.begin(SSD1306_SWITCHCAPVCC, 0x3C)) {
    display.clearDisplay();
    display.setTextSize(1);
    display.setTextColor(SSD1306_WHITE);
    display.setCursor(0, 0);
    display.println("BenchCore E2E");
    display.println("ESP32 Maker");
    display.display();
  }
  Serial.println("boot ok");
}

void loop() {
  digitalWrite(LED_PIN, HIGH);
  delay(50);
  digitalWrite(LED_PIN, LOW);
  delay(50);

  if (cycle == 0) {
    float t = dht.readTemperature();
    float h = dht.readHumidity();
    Serial.print("DHT temp=");
    Serial.print(t, 1);
    Serial.print("C hum=");
    Serial.print(h, 1);
    Serial.println("%");
  }

  int pir = digitalRead(PIR_PIN);
  if (pir == HIGH) {
    Serial.println("motion detected");
  } else {
    Serial.println("no motion");
  }

  cycle++;
  delay(80);
}
'''.lstrip()

UNSUPPORTED_SKETCH = r'''
#include <WiFi.h>
void setup() {}
void loop() {}
'''.lstrip()


def open_tcp(host: str, port: int, proxy_url: str | None, timeout: float = 20.0) -> socket.socket:
    if not proxy_url:
        return socket.create_connection((host, port), timeout=timeout)
    p = urllib.parse.urlparse(proxy_url)
    auth = ""
    if p.username:
        cred = f"{p.username}:{urllib.parse.unquote(p.password or '')}".encode()
        auth = "Proxy-Authorization: Basic " + base64.b64encode(cred).decode() + "\r\n"
    s = socket.create_connection((p.hostname, p.port), timeout=timeout)
    req = f"CONNECT {host}:{port} HTTP/1.1\r\nHost: {host}:{port}\r\n{auth}\r\n"
    s.sendall(req.encode())
    buf = b""
    while b"\r\n\r\n" not in buf:
        chunk = s.recv(4096)
        if not chunk:
            s.close()
            raise RuntimeError("proxy closed during CONNECT")
        buf += chunk
    status_line = buf.split(b"\r\n", 1)[0].decode("latin-1")
    if " 200 " not in status_line:
        s.close()
        raise RuntimeError(f"proxy CONNECT failed: {status_line}")
    return s


def http_get_json(host: str, port: int, path: str, proxy_url: str | None, timeout: float = 20.0):
    s = open_tcp(host, port, proxy_url, timeout=timeout)
    try:
        s.settimeout(timeout)
        req = f"GET {path} HTTP/1.1\r\nHost: {host}:{port}\r\nConnection: close\r\n\r\n"
        s.sendall(req.encode())
        raw = b""
        while True:
            chunk = s.recv(4096)
            if not chunk:
                break
            raw += chunk
    finally:
        s.close()
    head, _, body = raw.partition(b"\r\n\r\n")
    status_line = head.split(b"\r\n", 1)[0].decode("latin-1")
    code = int(status_line.split(" ", 2)[1])
    return code, json.loads(body.decode("utf-8"))


class SimpleWSClient:
    def __init__(self, host: str, port: int, path: str, proxy_url: str | None, timeout: float = 30.0):
        self.sock = open_tcp(host, port, proxy_url, timeout=timeout)
        self.sock.settimeout(timeout)
        self.buf = bytearray()
        key = base64.b64encode(secrets.token_bytes(16)).decode()
        req = (
            f"GET {path} HTTP/1.1\r\n"
            f"Host: {host}:{port}\r\n"
            f"Upgrade: websocket\r\n"
            f"Connection: Upgrade\r\n"
            f"Sec-WebSocket-Key: {key}\r\n"
            f"Sec-WebSocket-Version: 13\r\n\r\n"
        )
        self.sock.sendall(req.encode())
        while b"\r\n\r\n" not in self.buf:
            chunk = self.sock.recv(4096)
            if not chunk:
                raise RuntimeError("EOF during WebSocket handshake")
            self.buf.extend(chunk)
        idx = self.buf.index(b"\r\n\r\n")
        head = bytes(self.buf[:idx]).decode("latin-1")
        del self.buf[:idx + 4]
        lines = head.split("\r\n")
        if " 101 " not in lines[0]:
            raise RuntimeError(f"WebSocket upgrade failed: {lines[0]}")
        hdrs = {l.split(":", 1)[0].strip().lower(): l.split(":", 1)[1].strip() for l in lines[1:] if ":" in l}
        expected = base64.b64encode(
            hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()
        ).decode()
        if hdrs.get("sec-websocket-accept") != expected:
            raise RuntimeError("Invalid Sec-WebSocket-Accept header")

    def _read_exact(self, n: int) -> bytes:
        while len(self.buf) < n:
            chunk = self.sock.recv(4096)
            if not chunk:
                raise EOFError("WebSocket closed")
            self.buf.extend(chunk)
        out = bytes(self.buf[:n])
        del self.buf[:n]
        return out

    def _send_frame(self, opcode: int, payload: bytes):
        mask = secrets.token_bytes(4)
        hdr = bytearray([0x80 | opcode])
        n = len(payload)
        if n < 126:
            hdr.append(0x80 | n)
        elif n < 65536:
            hdr.append(0x80 | 126)
            hdr.extend(struct.pack(">H", n))
        else:
            hdr.append(0x80 | 127)
            hdr.extend(struct.pack(">Q", n))
        hdr.extend(mask)
        masked = bytes(b ^ mask[i % 4] for i, b in enumerate(payload))
        self.sock.sendall(bytes(hdr) + masked)

    def send_json(self, obj: dict):
        self._send_frame(1, json.dumps(obj, ensure_ascii=False).encode("utf-8"))

    def recv_json(self, timeout: float = 30.0) -> dict | None:
        self.sock.settimeout(timeout)
        msg_buf = bytearray()
        try:
            while True:
                b1, b2 = self._read_exact(2)
                fin, op, masked, n = b1 & 0x80, b1 & 0x0F, b2 & 0x80, b2 & 0x7F
                if n == 126:
                    n = struct.unpack(">H", self._read_exact(2))[0]
                elif n == 127:
                    n = struct.unpack(">Q", self._read_exact(8))[0]
                mask = self._read_exact(4) if masked else None
                data = self._read_exact(n)
                if mask:
                    data = bytes(b ^ mask[i % 4] for i, b in enumerate(data))
                if op == 8:
                    return None
                if op == 9:
                    self._send_frame(10, data)
                    continue
                if op == 10:
                    continue
                if op in (1, 2):
                    msg_buf = bytearray(data)
                else:
                    msg_buf.extend(data)
                if fin:
                    return json.loads(msg_buf.decode("utf-8", "replace"))
        except EOFError:
            return None

    def close(self):
        try:
            self._send_frame(8, struct.pack(">H", 1000))
        except Exception:
            pass
        try:
            self.sock.close()
        except Exception:
            pass


class Logger:
    def __init__(self, path: str | None):
        self.lines: list[str] = []
        self.path = path

    def log(self, line: str):
        print(line, flush=True)
        self.lines.append(line)

    def save(self):
        if self.path:
            os.makedirs(os.path.dirname(os.path.abspath(self.path)), exist_ok=True)
            with open(self.path, "w", encoding="utf-8") as f:
                f.write("\n".join(self.lines) + "\n")


def resolve_proxy(host: str, explicit_proxy: str | None, no_proxy: bool) -> str | None:
    if no_proxy:
        return None
    if explicit_proxy:
        return explicit_proxy
    if host in ("127.0.0.1", "localhost", "::1"):
        return None
    env_px = os.environ.get("HTTPS_PROXY") or os.environ.get("https_proxy")
    if env_px:
        return env_px.rsplit(":", 1)[0] + ":3130"
    return None


def main() -> int:
    ap = argparse.ArgumentParser(description="BenchCore E2E client")
    ap.add_argument("--host", default="100.67.98.121")
    ap.add_argument("--port", type=int, default=8650)
    ap.add_argument("--proxy", default=None, help="Explicit HTTP CONNECT proxy URL")
    ap.add_argument("--no-proxy", action="store_true", help="Connect directly without proxy")
    ap.add_argument("--transcript", default=None, help="Path to write full transcript")
    args = ap.parse_args()

    proxy = resolve_proxy(args.host, args.proxy, args.no_proxy)
    logger = Logger(args.transcript)
    legs: dict[str, tuple[bool, str]] = {}

    logger.log(f"=== BenchCore E2E Proof ===")
    logger.log(f"Target: http://{args.host}:{args.port} (proxy: {'yes (tailnet :3130)' if proxy else 'direct'})")
    logger.log(f"Timestamp (UTC): {time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())}")
    logger.log("")

    # 1. GET /health
    logger.log("--- Leg 1: GET /health ---")
    try:
        code, health = http_get_json(args.host, args.port, "/health", proxy)
        logger.log(f"HTTP {code} {json.dumps(health)}")
        ok = code == 200 and health.get("ok") is True and health.get("service") == "benchcore" and "g++" in health.get("compiler", "")
        legs["health"] = (ok, f"HTTP {code}, version={health.get('version')}, compiler={health.get('compiler')}")
    except Exception as e:
        logger.log(f"ERROR: {e!r}")
        legs["health"] = (False, str(e))

    # 2. GET /libraries
    logger.log("\n--- Leg 2: GET /libraries ---")
    try:
        code, libs_resp = http_get_json(args.host, args.port, "/libraries", proxy)
        lib_names = [l["name"] for l in libs_resp.get("libraries", [])]
        logger.log(f"HTTP {code} libraries ({len(lib_names)}): {', '.join(lib_names)}")
        ok = code == 200 and "Adafruit SSD1306" in lib_names and "DHT sensor library" in lib_names
        legs["libraries"] = (ok, f"{len(lib_names)} entries")
    except Exception as e:
        logger.log(f"ERROR: {e!r}")
        legs["libraries"] = (False, str(e))

    # 3. Unsupported library loud failure
    logger.log("\n--- Leg 3: Unsupported library rejection (WiFi.h) ---")
    try:
        ws = SimpleWSClient(args.host, args.port, "/session", proxy)
        try:
            req = {"type": "run", "sketch": UNSUPPORTED_SKETCH, "libraries": []}
            logger.log(f"C->S: {json.dumps({'type': 'run', 'sketch': '<#include <WiFi.h> ...>', 'libraries': []})}")
            ws.send_json(req)
            resp = ws.recv_json(timeout=15)
            logger.log(f"S->C: {json.dumps(resp)}")
            ok = (
                isinstance(resp, dict)
                and resp.get("type") == "compile_error"
                and resp.get("stage") == "libraries"
                and "WiFi.h" in resp.get("message", "")
            )
            legs["unsupported_lib"] = (ok, resp.get("message", "")[:120] if isinstance(resp, dict) else str(resp))
        finally:
            ws.close()
    except Exception as e:
        logger.log(f"ERROR: {e!r}")
        legs["unsupported_lib"] = (False, str(e))

    # 4. Full hardware E2E sketch
    logger.log("\n--- Leg 4: Full E2E sketch (GPIO32 blink + DHT33 + PIR4 + SSD1306 0x3C + stop) ---")
    started_ok = False
    gpio32_mode_out = False
    gpio32_writes: list[int] = []
    dht_requests = 0
    pir_reads = 0
    pir_flipped_to_1 = False
    saw_motion_before_flip = False
    saw_motion_after_flip = False
    serial_text = ""
    i2c_3c_cmds = 0
    i2c_3c_data_pkts = 0
    i2c_3c_data_bytes = 0
    i2c_3c_nonzero_bytes = 0
    stopped_msg = None
    stop_sent = False

    try:
        ws = SimpleWSClient(args.host, args.port, "/session", proxy)
        try:
            run_msg = {
                "type": "run",
                "sketch": E2E_SKETCH,
                "libraries": ["Adafruit SSD1306", "DHT sensor library"],
            }
            logger.log(f"C->S: {json.dumps({'type': 'run', 'libraries': run_msg['libraries'], 'sketch_bytes': len(E2E_SKETCH)})}")
            ws.send_json(run_msg)

            deadline = time.monotonic() + 45.0
            while time.monotonic() < deadline:
                msg = ws.recv_json(timeout=10.0)
                if msg is None:
                    logger.log("S->C: <WebSocket closed>")
                    break
                t = msg.get("type")

                # Log frames (condense repetitive SSD1306 GDDRAM chunks after first 3)
                if t == "i2cWrite" and msg.get("addr") == 0x3C and msg.get("data") and msg["data"][0] == 0x40:
                    i2c_3c_data_pkts += 1
                    payload = msg["data"][1:]
                    i2c_3c_data_bytes += len(payload)
                    i2c_3c_nonzero_bytes += sum(1 for b in payload if b != 0)
                    if i2c_3c_data_pkts <= 3 or i2c_3c_data_pkts == 64:
                        logger.log(f"S->C: {json.dumps(msg)}  [data pkt #{i2c_3c_data_pkts}]")
                    elif i2c_3c_data_pkts == 4:
                        logger.log("S->C: ... (remaining SSD1306 0x40 GDDRAM packets condensed) ...")
                else:
                    logger.log(f"S->C: {json.dumps(msg)}")

                if t == "started":
                    started_ok = True
                elif t in ("compile_error", "protocol_error", "process_error"):
                    break
                elif t == "pinMode":
                    if msg.get("gpio") == 32 and msg.get("mode") == "out":
                        gpio32_mode_out = True
                elif t == "digitalWrite":
                    if msg.get("gpio") == 32:
                        gpio32_writes.append(msg.get("value"))
                elif t == "i2cWrite":
                    if msg.get("addr") == 0x3C and msg.get("data") and msg["data"][0] == 0x00:
                        i2c_3c_cmds += 1
                elif t == "serial":
                    chunk = msg.get("data", "")
                    serial_text += chunk
                    if "motion detected" in chunk:
                        if pir_flipped_to_1:
                            saw_motion_after_flip = True
                        else:
                            saw_motion_before_flip = True
                elif t == "dhtRead":
                    dht_requests += 1
                    reply = {"type": "value", "id": msg["id"], "value": {"temp": 26.5, "hum": 41.0}}
                    logger.log(f"C->S: {json.dumps(reply)}")
                    ws.send_json(reply)
                elif t == "digitalRead":
                    if msg.get("gpio") == 4:
                        pir_reads += 1
                        val = 0 if pir_reads == 1 else 1
                        if val == 1:
                            pir_flipped_to_1 = True
                        reply = {"type": "value", "id": msg["id"], "value": val}
                        logger.log(f"C->S: {json.dumps(reply)}")
                        ws.send_json(reply)
                elif t == "stopped":
                    stopped_msg = msg
                    break

                # Check if all interactive assertions are satisfied -> send stop
                have_blink = (1 in gpio32_writes) and (0 in gpio32_writes) and len(gpio32_writes) >= 4
                have_dht = dht_requests >= 1 and ("26.5" in serial_text)
                have_pir = (pir_reads >= 2) and (not saw_motion_before_flip) and saw_motion_after_flip
                have_oled = i2c_3c_cmds > 0 and i2c_3c_data_bytes >= 1024 and i2c_3c_nonzero_bytes > 0
                if not stop_sent and started_ok and have_blink and have_dht and have_pir and have_oled:
                    stop_msg = {"type": "stop"}
                    logger.log(f"C->S: {json.dumps(stop_msg)}")
                    ws.send_json(stop_msg)
                    stop_sent = True
        finally:
            ws.close()
    except Exception as e:
        logger.log(f"ERROR: {e!r}")

    legs["gpio32_blink"] = (
        gpio32_mode_out and (1 in gpio32_writes) and (0 in gpio32_writes),
        f"pinMode_out={gpio32_mode_out}, writes={gpio32_writes}",
    )
    legs["dht33_serial"] = (
        dht_requests >= 1 and ("26.5" in serial_text),
        f"dht_requests={dht_requests}, saw_26_5={'26.5' in serial_text}",
    )
    legs["pir4_motion"] = (
        pir_reads >= 2 and (not saw_motion_before_flip) and saw_motion_after_flip,
        f"pir_reads={pir_reads}, motion_before_flip={saw_motion_before_flip}, motion_after_flip={saw_motion_after_flip}",
    )
    legs["ssd1306_i2c_0x3c"] = (
        i2c_3c_cmds > 0 and i2c_3c_data_bytes >= 1024 and i2c_3c_nonzero_bytes > 0,
        f"cmd_txns={i2c_3c_cmds}, data_pkts={i2c_3c_data_pkts}, gddram_bytes={i2c_3c_data_bytes}, nonzero_bytes={i2c_3c_nonzero_bytes}",
    )
    legs["stop_lifecycle"] = (
        stop_sent and isinstance(stopped_msg, dict) and stopped_msg.get("reason") == "stop",
        f"stop_sent={stop_sent}, stopped={stopped_msg}",
    )

    logger.log("\n=== Summary ===")
    all_ok = True
    for name, (ok, detail) in legs.items():
        status = "PASS" if ok else "FAIL"
        if not ok:
            all_ok = False
        logger.log(f"  [{status}] {name}: {detail}")
    logger.log(f"\nOverall: {'ALL PASS' if all_ok else 'FAILED'}")
    logger.save()
    return 0 if all_ok else 1


if __name__ == "__main__":
    sys.exit(main())
