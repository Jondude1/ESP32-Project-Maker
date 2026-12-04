#!/usr/bin/env python3
"""arduinobuild: real Arduino-ESP32 compile service (arduino-cli + esp32:esp32 core)."""
import base64, glob, json, os, shutil, subprocess, tempfile, threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from libmap import BOOTLOADER_ADDRESS, CHIP_FQBN, LIBRARY_MAP

VERSION = "1.0.0"
PORT = int(os.environ.get("ARDUINOBUILD_PORT", "8653"))
COMPILE_TIMEOUT = 900  # Athena is a modest build host; a cold ESP32-S3 core build takes minutes
MAX_BODY = 1_000_000
_lock = threading.Lock()  # one compile at a time; the box is shared


def _run(cmd, timeout=30):
    return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)


def _health():
    cli = _run(["arduino-cli", "version"]).stdout.strip()
    cores = _run(["arduino-cli", "core", "list"]).stdout.strip().splitlines()
    core = next((l for l in cores if l.startswith("esp32:esp32")), "missing")
    return {"ok": True, "service": "arduinobuild", "version": VERSION,
            "arduinoCli": cli, "core": " ".join(core.split())}


def _tail(text, n=40):
    return "\n".join(text.strip().splitlines()[-n:])


def _fail(stage, message):
    return {"ok": False, "stage": stage, "message": message}


def _core_dir():
    hits = glob.glob(os.path.join(os.environ["ARDUINO_DIRECTORIES_DATA"],
                                  "packages/esp32/hardware/esp32/*"))
    return hits[0] if hits else None


def compile_sketch(req):
    chip = str(req.get("chip", "")).strip().lower()
    fqbn = CHIP_FQBN.get(chip)
    if not fqbn:
        return _fail("setup", f"Unknown chip '{req.get('chip')}'. Supported: {', '.join(CHIP_FQBN)}.")
    sketch = req.get("sketch")
    if not isinstance(sketch, str) or not sketch.strip():
        return _fail("setup", "The request has no sketch source.")
    libs = req.get("libraries") or []
    for name in libs:
        if name not in LIBRARY_MAP:
            if name == "BenchSensors":
                return _fail("libraries", "BenchSensors is a simulator-only library (it fakes sensors inside "
                             "BenchCore) and has no real Arduino equivalent, so this sketch can't be compiled "
                             "for a real board as written.")
            return _fail("libraries", f"Library '{name}' isn't mapped to an installable Arduino library, "
                         "so the real compile can't use it. It may be simulator-only.")
    core = _core_dir()
    if not core:
        return _fail("setup", "The esp32 core is not installed in this build image.")

    with _lock, tempfile.TemporaryDirectory(prefix="ab-") as tmp:
        sk = os.path.join(tmp, "sketch")
        out = os.path.join(tmp, "out")
        os.makedirs(sk)
        with open(os.path.join(sk, "sketch.ino"), "w", encoding="utf-8") as f:
            f.write(sketch)
        try:
            r = _run(["arduino-cli", "compile", "--fqbn", fqbn, "--output-dir", out, sk],
                     timeout=COMPILE_TIMEOUT)
        except subprocess.TimeoutExpired:
            return _fail("compile", f"Compile timed out after {COMPILE_TIMEOUT} s.")
        if r.returncode != 0:
            return _fail("compile", _tail(r.stderr + "\n" + r.stdout) or "arduino-cli failed with no output.")
        parts = [
            ("bootloader.bin", f"{out}/sketch.ino.bootloader.bin", BOOTLOADER_ADDRESS.get(chip, 0x0)),
            ("partitions.bin", f"{out}/sketch.ino.partitions.bin", 0x8000),
            ("boot_app0.bin", os.path.join(core, "tools/partitions/boot_app0.bin"), 0xE000),
            ("app.bin", f"{out}/sketch.ino.bin", 0x10000),
        ]
        binaries = []
        for name, path, addr in parts:
            if not os.path.isfile(path):
                return _fail("compile", f"Compile finished but {name} was not produced ({os.path.basename(path)}).")
            with open(path, "rb") as f:
                binaries.append({"name": name, "address": addr,
                                 "base64": base64.b64encode(f.read()).decode()})
        return {"ok": True, "fqbn": fqbn, "binaries": binaries}


class Handler(BaseHTTPRequestHandler):
    def _send(self, obj, code=200):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path.split("?")[0] == "/health":
            self._send(_health())
        else:
            self._send({"ok": False, "message": "not found"}, 404)

    def do_POST(self):
        if self.path.split("?")[0] != "/compile":
            return self._send({"ok": False, "message": "not found"}, 404)
        try:
            n = int(self.headers.get("Content-Length", "0"))
            if n > MAX_BODY:
                return self._send(_fail("setup", "Request too large."))
            req = json.loads(self.rfile.read(n) or b"{}")
            if not isinstance(req, dict):
                raise ValueError("body must be a JSON object")
        except ValueError as e:
            return self._send(_fail("setup", f"Bad request: {e}"))
        try:
            self._send(compile_sketch(req))
        except Exception as e:  # noqa: BLE001
            self._send(_fail("setup", f"Internal error: {e}"))

    def log_message(self, fmt, *args):
        print("%s %s" % (self.address_string(), fmt % args), flush=True)


if __name__ == "__main__":
    print(f"arduinobuild listening on :{PORT}", flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
