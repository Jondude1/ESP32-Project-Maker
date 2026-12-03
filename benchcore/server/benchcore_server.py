#!/usr/bin/env python3
"""BenchCore service: compiles an Arduino sketch against the BenchCore core and relays its JSON-lines
pipe to a WebSocket client. Stdlib only (own minimal HTTP + RFC 6455 server) so the image needs no pip."""
import asyncio, base64, hashlib, json, os, re, resource, shutil, struct, subprocess, sys, tempfile
from pathlib import Path

VERSION = "0.1.0"
HERE = Path(__file__).resolve().parent
PORT = int(os.environ.get("BENCHCORE_PORT", "8650"))
CACHE = Path(os.environ.get("BENCHCORE_CACHE", "/tmp/benchcore-cache"))
MAX_RUN_SECONDS = int(os.environ.get("BENCHCORE_MAX_RUN_SECONDS", "600"))
COMPILE_TIMEOUT = 120
MAX_SKETCH_BYTES = 256 * 1024
MAX_WS_FRAME = 1024 * 1024
MAX_ERR_CHARS = 8000
MAX_SESSIONS = 4
SESSIONS = None
CACHE_LOCK = None

CATALOG = json.loads((HERE / "libraries.json").read_text())
LIBS = CATALOG["libraries"]
CORE_HEADERS = set(CATALOG["core_headers"])
STD_HEADERS = set(CATALOG["std_headers"])
GXX = os.environ.get("CXX", "g++")
COMPILER = subprocess.run([GXX, "--version"], capture_output=True, text=True).stdout.splitlines()[0]


def norm(s):
    return re.sub(r"[^a-z0-9]", "", s.lower())


def find_lib(name):
    n = norm(name)
    for lib in LIBS:
        if n == norm(lib["name"]) or n in [norm(a) for a in lib.get("aliases", [])]:
            return lib
    return None


def supported_names():
    return [l["name"] for l in LIBS]


def header_owner(h):
    for lib in LIBS:
        if h in lib["headers"]:
            return lib
    return None


def resolve_libraries(declared):
    """-> (libs_to_link, error_message). Declared names must be supported; includes must be declared or core."""
    chosen, bad = [], []
    for name in declared:
        lib = find_lib(name) if isinstance(name, str) else None
        if lib is None:
            bad.append(str(name))
        elif lib not in chosen:
            chosen.append(lib)
    if bad:
        return None, (f"Unsupported library: {', '.join(bad)}. BenchCore does not have it and will not fake it. "
                      f"Supported libraries: {', '.join(supported_names())}.")
    return chosen, None


def with_deps(libs):
    out = []

    def add(l):
        if l not in out:
            for d in l.get("deps", []):
                add(find_lib(d))
            out.append(l)
    for l in libs:
        add(l)
    return out


INCLUDE_RE = re.compile(r'^\s*#\s*include\s*([<"])([^>"]+)[>"]', re.M)


def prescan(sketch, declared_libs):
    allowed_libs = with_deps(declared_libs)
    allowed = {h for l in allowed_libs for h in l["headers"]}
    for m in INCLUDE_RE.finditer(sketch):
        kind, h = m.group(1), m.group(2).strip()
        if h in CORE_HEADERS or h in STD_HEADERS or h in allowed:
            continue
        owner = header_owner(h)
        if owner is not None:
            return (f'#include <{h}> belongs to the supported library "{owner["name"]}", but it was not declared. '
                    f'Add "{owner["name"]}" to the libraries list.')
        return (f'Unsupported library: #include {m.group(1)}{h}{">" if kind == "<" else chr(34)} is not available in BenchCore '
                f'(single-file sketches only; nothing is stubbed silently). '
                f'Supported libraries: {", ".join(supported_names())}.')
    return None


# ---- prototype pass: Arduino auto-declares functions; we do it for simple top-level definitions only ----
SIMPLE_TYPES = r"(?:void|bool|boolean|char|byte|int|long|short|float|double|String|uint8_t|uint16_t|uint32_t|int8_t|int16_t|int32_t|size_t|unsigned(?:\s+(?:char|int|long|short))?)"
DEF_RE = re.compile(r"^((?:static\s+|inline\s+)*" + SIMPLE_TYPES + r"[\s\*&]+)([A-Za-z_]\w*)\s*\(([^()]*)\)\s*\{", re.M)


def blank_noncode(src):
    """Same-length copy with comments, string/char literals and preprocessor lines blanked (newlines kept)."""
    out, i, n = [], 0, len(src)
    while i < n:
        c = src[i]
        if src.startswith("//", i):
            j = src.find("\n", i); j = n if j < 0 else j
            out.append(" " * (j - i)); i = j
        elif src.startswith("/*", i):
            j = src.find("*/", i + 2); j = n if j < 0 else j + 2
            out.append(re.sub(r"[^\n]", " ", src[i:j])); i = j
        elif c in "\"'":
            j = i + 1
            while j < n and src[j] != c:
                j += 2 if src[j] == "\\" else 1
            j = min(j + 1, n)
            out.append(re.sub(r"[^\n]", " ", src[i:j])); i = j
        elif c == "#" and re.match(r"[ \t]*$", src[src.rfind("\n", 0, i) + 1:i]):
            j = i
            while j < n and src[j] != "\n":
                j = j + 2 if src[j] == "\\" and j + 1 < n else j + 1
            out.append(" " * (j - i)); i = j
        else:
            out.append(c); i += 1
    return "".join(out)


def add_prototypes(src):
    """-> (prototype_block, char offset of the first function definition) or ("", 0)."""
    clean = blank_noncode(src)
    depth, depths = 0, []
    for ch in clean:
        depths.append(depth)
        depth += (ch == "{") - (ch == "}")
    protos, first = [], None
    for m in DEF_RE.finditer(clean):
        if depths[m.start()] != 0:
            continue
        name, args = m.group(2), m.group(3).strip()
        if "=" in args:
            continue  # default args cannot be repeated on a prototype; leave to the author
        if re.search(r"\b" + re.escape(name) + r"\s*\([^()]*\)\s*;", clean):
            continue  # already declared
        protos.append(f"{m.group(1).strip()} {name}({args});")
        first = m.start() if first is None else first
    return ("\n".join(protos) + "\n", first) if protos else ("", 0)


def wrap_sketch(sketch):
    block, off = add_prototypes(sketch)
    if not block:
        return '#include <Arduino.h>\n#line 1 "sketch.ino"\n' + sketch
    line_of_first = sketch.count("\n", 0, off) + 1
    return ('#include <Arduino.h>\n#line 1 "sketch.ino"\n' + sketch[:off] + "\n" + block
            + f'#line {line_of_first} "sketch.ino"\n' + sketch[off:])


# ---- compile ----
def newest_header_mtime():
    return max(p.stat().st_mtime for p in HERE.rglob("*.h"))


async def run_cmd(args, timeout):
    p = await asyncio.create_subprocess_exec(*args, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.STDOUT)
    try:
        out, _ = await asyncio.wait_for(p.communicate(), timeout)
    except asyncio.TimeoutError:
        p.kill()
        return -1, f"compiler timed out after {timeout}s"
    return p.returncode, out.decode("utf-8", "replace")


async def ensure_object(src, incs):
    """Compile a core/lib .cpp to a cached .o (rebuilt when the source or any header changed)."""
    obj = CACHE / (str(src.relative_to(HERE)).replace("/", "_") + ".o")
    async with CACHE_LOCK:
        if obj.exists() and obj.stat().st_mtime >= max(src.stat().st_mtime, newest_header_mtime()):
            return obj, None
        CACHE.mkdir(parents=True, exist_ok=True)
        rc, out = await run_cmd([GXX, "-std=c++17", "-O1", "-c", str(src), "-o", str(obj), *incs], COMPILE_TIMEOUT)
        return (obj, None) if rc == 0 else (None, out)


async def compile_sketch(sketch, libs, work):
    incs = ["-I", str(HERE / "core")] + [a for l in libs if l["type"] == "library" for a in ("-I", str(HERE / "libs" / l["dir"]))]
    objs = []
    sources = [HERE / "core" / "Arduino.cpp", HERE / "core" / "bench_main.cpp"]
    for l in libs:
        if l["type"] == "library":
            sources += sorted((HERE / "libs" / l["dir"]).glob("*.cpp"))
    for s in sources:
        o, err = await ensure_object(s, incs)
        if err:
            return None, f"BenchCore internal build error in {s.name}:\n{err}"
        objs.append(str(o))
    (work / "sketch.cpp").write_text(wrap_sketch(sketch))
    exe = work / "sketch"
    rc, out = await run_cmd([GXX, "-std=c++17", "-O1", str(work / "sketch.cpp"), *objs, "-o", str(exe), *incs, "-pthread"], COMPILE_TIMEOUT)
    if rc != 0:
        out = out.replace(str(work / "sketch.cpp"), "sketch.ino").replace(str(work) + "/", "")
        return None, out[:MAX_ERR_CHARS]
    return exe, None


# ---- minimal WebSocket ----
class WS:
    def __init__(self, r, w):
        self.r, self.w, self.lock, self.closed = r, w, asyncio.Lock(), False

    async def _frame(self, op, payload):
        hdr = bytes([0x80 | op])
        n = len(payload)
        hdr += bytes([n]) if n < 126 else (b"\x7e" + struct.pack(">H", n) if n < 65536 else b"\x7f" + struct.pack(">Q", n))
        async with self.lock:
            self.w.write(hdr + payload)
            await self.w.drain()

    async def send(self, obj):
        if not self.closed:
            await self._frame(1, json.dumps(obj, ensure_ascii=False).encode("utf-8"))

    async def close(self, code=1000):
        if not self.closed:
            try:
                await self._frame(8, struct.pack(">H", code))
            except Exception:
                pass
            self.closed = True
        try:
            self.w.close()
        except Exception:
            pass

    async def recv(self):
        """Next text message, or None when the peer closed / the connection dropped."""
        buf, opcode = b"", None
        try:
            while True:
                b1, b2 = await self.r.readexactly(2)
                fin, op, masked, n = b1 & 0x80, b1 & 0x0F, b2 & 0x80, b2 & 0x7F
                if n == 126:
                    n = struct.unpack(">H", await self.r.readexactly(2))[0]
                elif n == 127:
                    n = struct.unpack(">Q", await self.r.readexactly(8))[0]
                if n > MAX_WS_FRAME:
                    await self.close(1009)
                    return None
                mask = await self.r.readexactly(4) if masked else None
                data = await self.r.readexactly(n)
                if mask:
                    data = bytes(b ^ mask[i % 4] for i, b in enumerate(data))
                if op == 8:
                    await self.close()
                    return None
                if op == 9:
                    await self._frame(10, data)
                    continue
                if op == 10:
                    continue
                if op in (1, 2):
                    opcode, buf = op, data
                else:
                    buf += data
                if fin:
                    return buf.decode("utf-8", "replace")
                if len(buf) > MAX_WS_FRAME:
                    await self.close(1009)
                    return None
        except (asyncio.IncompleteReadError, ConnectionError, OSError):
            self.closed = True
            return None


def limits():
    os.setsid()
    resource.setrlimit(resource.RLIMIT_AS, (1 << 30, 1 << 30))
    resource.setrlimit(resource.RLIMIT_CPU, (MAX_RUN_SECONDS + 60, MAX_RUN_SECONDS + 60))
    resource.setrlimit(resource.RLIMIT_NPROC, (64, 64))
    resource.setrlimit(resource.RLIMIT_FSIZE, (16 << 20, 16 << 20))


def kill_group(proc):
    try:
        os.killpg(proc.pid, 9)
    except (ProcessLookupError, PermissionError):
        pass


PROC_BOUND_TYPES = {"value", "error", "serialIn"}


async def session(ws):
    first = await asyncio.wait_for(ws.recv(), 30)
    if first is None:
        return
    try:
        msg = json.loads(first)
        assert isinstance(msg, dict) and msg.get("type") == "run"
    except Exception:
        await ws.send({"type": "protocol_error", "message": 'first message must be {"type":"run","sketch":"...","libraries":[...]}'})
        return
    sketch, declared = msg.get("sketch"), msg.get("libraries", [])
    if not isinstance(sketch, str) or not isinstance(declared, list):
        await ws.send({"type": "protocol_error", "message": '"sketch" must be a string and "libraries" a list of names'})
        return
    if len(sketch.encode("utf-8")) > MAX_SKETCH_BYTES:
        await ws.send({"type": "compile_error", "stage": "libraries", "message": f"Sketch is larger than {MAX_SKETCH_BYTES} bytes."})
        return
    libs, err = resolve_libraries(declared)
    err = err or prescan(sketch, libs)
    if err:
        await ws.send({"type": "compile_error", "stage": "libraries", "message": err})
        return
    work = Path(tempfile.mkdtemp(prefix="bc-"))
    proc = None
    try:
        exe, err = await compile_sketch(sketch, with_deps(libs), work)
        if err:
            await ws.send({"type": "compile_error", "stage": "compile", "message": err})
            return
        proc = await asyncio.create_subprocess_exec(
            str(exe), stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE,
            preexec_fn=limits, cwd=str(work), limit=8 * 1024 * 1024)
        await ws.send({"type": "started", "maxRunSeconds": MAX_RUN_SECONDS})
        stderr_buf = bytearray()
        reason = {"v": None}

        async def pump_out():
            while True:
                try:
                    line = await proc.stdout.readline()
                except ValueError:
                    await ws.send({"type": "process_error", "message": "sketch emitted a protocol line over 8 MiB"})
                    kill_group(proc)
                    return
                if not line:
                    return
                try:
                    obj = json.loads(line.decode("utf-8", "replace"))
                    assert isinstance(obj, dict) and "type" in obj
                except Exception:
                    continue  # not protocol: never forward garbage
                await ws.send(obj)

        async def pump_err():
            while True:
                chunk = await proc.stderr.read(4096)
                if not chunk:
                    return
                if len(stderr_buf) < 16384:
                    stderr_buf.extend(chunk[:16384 - len(stderr_buf)])

        async def pump_in():
            ran = True
            while True:
                text = await ws.recv()
                if text is None:
                    reason["v"] = "client_closed"
                    return
                try:
                    m = json.loads(text)
                    t = m.get("type")
                except Exception:
                    await ws.send({"type": "protocol_error", "message": "message is not a JSON object"})
                    continue
                if t == "stop":
                    reason["v"] = "stop"
                    return
                if t == "run":
                    await ws.send({"type": "protocol_error", "message": "one run per session; open a new connection"})
                elif t in PROC_BOUND_TYPES:
                    try:
                        proc.stdin.write((json.dumps(m, ensure_ascii=False) + "\n").encode("utf-8"))
                        await proc.stdin.drain()
                    except (BrokenPipeError, ConnectionResetError):
                        pass
                else:
                    await ws.send({"type": "protocol_error", "message": f"unknown message type {t!r}"})

        t_out, t_err, t_in = (asyncio.ensure_future(f()) for f in (pump_out, pump_err, pump_in))
        t_wait = asyncio.ensure_future(proc.wait())
        done, _ = await asyncio.wait({t_wait, t_in}, timeout=MAX_RUN_SECONDS, return_when=asyncio.FIRST_COMPLETED)
        if not done:
            reason["v"] = "timeout"
        elif t_wait in done and reason["v"] is None:
            reason["v"] = "exit"
        kill_group(proc)
        await proc.wait()
        try:
            await asyncio.wait_for(asyncio.gather(t_out, t_err), 3)
        except asyncio.TimeoutError:
            pass
        for t in (t_in, t_out, t_err):
            t.cancel()
        r = reason["v"]
        if r == "exit" and proc.returncode not in (0, None):
            code = proc.returncode
            how = f"signal {-code}" if code < 0 else f"exit code {code}"
            await ws.send({"type": "process_error", "message": f"sketch process died ({how})", "code": code,
                           "stderr": stderr_buf.decode("utf-8", "replace")})
            r = "crashed"
        if r != "client_closed":
            await ws.send({"type": "stopped", "reason": r, "code": proc.returncode})
    finally:
        if proc and proc.returncode is None:
            kill_group(proc)
        shutil.rmtree(work, ignore_errors=True)


# ---- HTTP ----
def http_response(status, body, ctype="application/json"):
    b = body if isinstance(body, bytes) else json.dumps(body, indent=2).encode()
    return (f"HTTP/1.1 {status}\r\nContent-Type: {ctype}\r\nContent-Length: {len(b)}\r\n"
            f"Access-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n").encode() + b


async def handle(r, w):
    try:
        head = await asyncio.wait_for(r.readuntil(b"\r\n\r\n"), 15)
        lines = head.decode("latin-1").split("\r\n")
        method, target, _ = lines[0].split(" ", 2)
        hdrs = {l.split(":", 1)[0].strip().lower(): l.split(":", 1)[1].strip() for l in lines[1:] if ":" in l}
        path = target.split("?", 1)[0]
        if method == "GET" and path == "/health":
            w.write(http_response("200 OK", {"ok": True, "service": "benchcore", "version": VERSION, "compiler": COMPILER}))
        elif method == "GET" and path == "/libraries":
            w.write(http_response("200 OK", {"libraries": [
                {"name": l["name"], "version": l["version"], "note": l["note"], "type": l["type"], "headers": l["headers"]} for l in LIBS]}))
        elif method == "GET" and path == "/session" and hdrs.get("upgrade", "").lower() == "websocket" and "sec-websocket-key" in hdrs:
            if SESSIONS.locked():
                w.write(http_response("503 Service Unavailable", {"ok": False, "error": "BenchCore is busy (max concurrent sessions)"}))
            else:
                accept = base64.b64encode(hashlib.sha1((hdrs["sec-websocket-key"] + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()).decode()
                w.write(f"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: {accept}\r\n\r\n".encode())
                await w.drain()
                ws = WS(r, w)
                async with SESSIONS:
                    try:
                        await session(ws)
                    except asyncio.TimeoutError:
                        await ws.send({"type": "protocol_error", "message": "no run message within 30 s"})
                await ws.close()
                return
        else:
            w.write(http_response("404 Not Found", {"ok": False, "error": "not found", "routes": ["GET /health", "GET /libraries", "WS /session"]}))
        await w.drain()
    except Exception as e:  # noqa: BLE001 - one bad connection must never kill the service
        print(f"[benchcore] connection error: {e!r}", file=sys.stderr, flush=True)
    finally:
        try:
            w.close()
        except Exception:
            pass


async def main():
    global SESSIONS, CACHE_LOCK
    SESSIONS, CACHE_LOCK = asyncio.Semaphore(MAX_SESSIONS), asyncio.Lock()
    server = await asyncio.start_server(handle, "0.0.0.0", PORT, limit=1 << 20)
    print(f"[benchcore] {VERSION} listening on :{PORT} ({COMPILER})", flush=True)
    async with server:
        await server.serve_forever()


if __name__ == "__main__":
    asyncio.run(main())
