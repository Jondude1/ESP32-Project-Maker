#!/usr/bin/env python3
"""Live Helios session relay service for ESP32 Project Maker (Phase 4).

Stdlib-only asyncio HTTP + RFC 6455 WebSocket server (mirrors benchcore_server.py).
Pairs one Android app WebSocket (?role=app&token=...) with any number of Helios CLI
WebSockets (?role=helios&token=...), forwarding JSON text frames verbatim while stamping
"from" on each forwarded frame. If no app is connected, Helios requests receive an
immediate relay-generated error result.
"""
import asyncio
import base64
import hashlib
import hmac
import json
import os
import struct
import sys
import time
import urllib.parse

VERSION = "0.1.0"
WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
MAX_WS_FRAME = 2 * 1024 * 1024  # 2 MiB


def get_port() -> int:
    return int(os.environ.get("LIVE_RELAY_PORT", "8651"))


def get_token() -> str:
    return os.environ.get("LIVE_RELAY_TOKEN", "").strip()


def get_ping_interval() -> float:
    return float(os.environ.get("LIVE_RELAY_PING_INTERVAL", "25"))


def get_pong_timeout() -> float:
    return float(os.environ.get("LIVE_RELAY_PONG_TIMEOUT", "65"))


# ---- minimal RFC 6455 WebSocket ----
class WS:
    def __init__(self, r: asyncio.StreamReader, w: asyncio.StreamWriter, peer_label: str):
        self.r = r
        self.w = w
        self.peer_label = peer_label
        self.lock = asyncio.Lock()
        self.closed = False
        self.last_activity = time.monotonic()

    async def _frame(self, op: int, payload: bytes) -> None:
        hdr = bytes([0x80 | op])
        n = len(payload)
        if n < 126:
            hdr += bytes([n])
        elif n < 65536:
            hdr += b"\x7e" + struct.pack(">H", n)
        else:
            hdr += b"\x7f" + struct.pack(">Q", n)
        async with self.lock:
            if self.closed:
                return
            self.w.write(hdr + payload)
            await self.w.drain()

    async def send(self, obj: dict) -> None:
        if not self.closed:
            await self._frame(1, json.dumps(obj, ensure_ascii=False).encode("utf-8"))

    async def ping(self, payload: bytes = b"liverelay") -> None:
        if not self.closed:
            await self._frame(9, payload)

    async def close(self, code: int = 1000, reason: str = "") -> None:
        if not self.closed:
            payload = struct.pack(">H", code) + reason.encode("utf-8")[:123]
            try:
                await self._frame(8, payload)
            except Exception:
                pass
            self.closed = True
        try:
            self.w.close()
        except Exception:
            pass

    async def recv(self) -> str | None:
        """Next text message, or None when the peer closed / dropped."""
        buf = bytearray()
        try:
            while True:
                b1, b2 = await self.r.readexactly(2)
                self.last_activity = time.monotonic()
                fin = bool(b1 & 0x80)
                op = b1 & 0x0F
                masked = bool(b2 & 0x80)
                n = b2 & 0x7F
                if n == 126:
                    n = struct.unpack(">H", await self.r.readexactly(2))[0]
                elif n == 127:
                    n = struct.unpack(">Q", await self.r.readexactly(8))[0]
                if n > MAX_WS_FRAME:
                    await self.close(1009, "message too large")
                    return None
                mask = await self.r.readexactly(4) if masked else None
                data = await self.r.readexactly(n) if n > 0 else b""
                self.last_activity = time.monotonic()
                if mask:
                    data = bytes(b ^ mask[i % 4] for i, b in enumerate(data))

                # Control frames (may appear between fragmented frames per RFC 6455)
                if op == 8:
                    await self.close(1000)
                    return None
                if op == 9:
                    await self._frame(10, data)
                    continue
                if op == 10:
                    continue

                if op in (1, 2):
                    buf = bytearray(data)
                elif op == 0:
                    buf.extend(data)
                else:
                    await self.close(1003, "unsupported opcode")
                    return None

                if len(buf) > MAX_WS_FRAME:
                    await self.close(1009, "message too large")
                    return None
                if fin:
                    return buf.decode("utf-8", "replace")
        except (asyncio.IncompleteReadError, ConnectionError, OSError):
            self.closed = True
            return None


# ---- relay state ----
class RelayState:
    def __init__(self) -> None:
        self.app_ws: WS | None = None
        self.helios_peers: set[WS] = set()
        self._peer_seq = 0

    def next_label(self, role: str) -> str:
        self._peer_seq += 1
        return f"{role}-{self._peer_seq}"

    @property
    def app_connected(self) -> bool:
        return self.app_ws is not None and not self.app_ws.closed

    async def set_app(self, ws: WS) -> None:
        old = self.app_ws
        self.app_ws = ws
        if old is not None and old is not ws and not old.closed:
            print(f"[liverelay] replacing previous app connection {old.peer_label} with {ws.peer_label}", flush=True)
            await old.close(4001, "replaced by new app connection")

    def remove_app(self, ws: WS) -> None:
        if self.app_ws is ws:
            self.app_ws = None

    def add_helios(self, ws: WS) -> None:
        self.helios_peers.add(ws)

    def remove_helios(self, ws: WS) -> None:
        self.helios_peers.discard(ws)

    async def forward_to_helios(self, obj: dict) -> None:
        stamped = dict(obj)
        stamped["from"] = "app"
        dead: list[WS] = []
        for peer in list(self.helios_peers):
            try:
                await peer.send(stamped)
            except Exception:
                dead.append(peer)
        for peer in dead:
            self.helios_peers.discard(peer)
            await peer.close(1011, "write failed")

    async def forward_to_app(self, obj: dict, sender: WS) -> None:
        target = self.app_ws
        if target is None or target.closed:
            await sender.send({
                "type": "result",
                "id": obj.get("id"),
                "ok": False,
                "error": "no app connected",
            })
            return
        stamped = dict(obj)
        stamped["from"] = "helios"
        try:
            await target.send(stamped)
        except Exception:
            self.remove_app(target)
            await target.close(1011, "write failed")
            await sender.send({
                "type": "result",
                "id": obj.get("id"),
                "ok": False,
                "error": "no app connected",
            })


STATE = RelayState()


async def keepalive_loop(ws: WS, ping_interval: float, pong_timeout: float) -> None:
    try:
        while not ws.closed:
            await asyncio.sleep(ping_interval)
            if ws.closed:
                return
            idle = time.monotonic() - ws.last_activity
            if idle > pong_timeout:
                print(f"[liverelay] dropping dead peer {ws.peer_label} (idle {idle:.1f}s)", flush=True)
                await ws.close(1001, "ping timeout")
                return
            try:
                await ws.ping()
            except Exception:
                await ws.close(1011, "ping failed")
                return
    except asyncio.CancelledError:
        return


async def run_app_session(ws: WS) -> None:
    await STATE.set_app(ws)
    print(f"[liverelay] app connected ({ws.peer_label})", flush=True)
    ka = asyncio.create_task(keepalive_loop(ws, get_ping_interval(), get_pong_timeout()))
    try:
        while True:
            text = await ws.recv()
            if text is None:
                return
            try:
                obj = json.loads(text)
                if not isinstance(obj, dict):
                    raise ValueError("expected JSON object")
            except Exception:
                await ws.send({"type": "error", "error": "frame must be a JSON object"})
                continue
            await STATE.forward_to_helios(obj)
    finally:
        ka.cancel()
        STATE.remove_app(ws)
        await ws.close()
        print(f"[liverelay] app disconnected ({ws.peer_label})", flush=True)


async def run_helios_session(ws: WS) -> None:
    STATE.add_helios(ws)
    print(f"[liverelay] helios connected ({ws.peer_label}, total={len(STATE.helios_peers)})", flush=True)
    ka = asyncio.create_task(keepalive_loop(ws, get_ping_interval(), get_pong_timeout()))
    try:
        while True:
            text = await ws.recv()
            if text is None:
                return
            try:
                obj = json.loads(text)
                if not isinstance(obj, dict):
                    raise ValueError("expected JSON object")
            except Exception:
                await ws.send({
                    "type": "result",
                    "id": None,
                    "ok": False,
                    "error": "frame must be a JSON object",
                })
                continue
            await STATE.forward_to_app(obj, ws)
    finally:
        ka.cancel()
        STATE.remove_helios(ws)
        await ws.close()
        print(f"[liverelay] helios disconnected ({ws.peer_label}, total={len(STATE.helios_peers)})", flush=True)


# ---- HTTP ----
def http_response(status: str, body, ctype: str = "application/json") -> bytes:
    b = body if isinstance(body, bytes) else json.dumps(body, indent=2).encode("utf-8")
    return (
        f"HTTP/1.1 {status}\r\n"
        f"Content-Type: {ctype}\r\n"
        f"Content-Length: {len(b)}\r\n"
        f"Access-Control-Allow-Origin: *\r\n"
        f"Connection: close\r\n\r\n"
    ).encode("latin-1") + b


def verify_token(provided: str, expected: str) -> bool:
    if not expected or not provided:
        return False
    return hmac.compare_digest(provided, expected)


async def handle(r: asyncio.StreamReader, w: asyncio.StreamWriter) -> None:
    upgraded = False
    try:
        head = await asyncio.wait_for(r.readuntil(b"\r\n\r\n"), 15)
        lines = head.decode("latin-1").split("\r\n")
        parts = lines[0].split(" ", 2)
        if len(parts) < 2:
            w.write(http_response("400 Bad Request", {"ok": False, "error": "malformed request"}))
            await w.drain()
            return
        method, target = parts[0], parts[1]
        hdrs = {
            line.split(":", 1)[0].strip().lower(): line.split(":", 1)[1].strip()
            for line in lines[1:]
            if ":" in line
        }
        parsed = urllib.parse.urlsplit(target)
        path = parsed.path

        if method == "GET" and path == "/health":
            w.write(http_response("200 OK", {
                "ok": True,
                "service": "liverelay",
                "version": VERSION,
                "app_connected": STATE.app_connected,
            }))
            await w.drain()
            return

        if method == "GET" and path == "/session":
            qs = urllib.parse.parse_qs(parsed.query, keep_blank_values=True)
            token = (qs.get("token") or [""])[0].strip()
            if not token:
                auth = hdrs.get("authorization", "")
                if auth.lower().startswith("bearer "):
                    token = auth[7:].strip()

            expected = get_token()
            if not verify_token(token, expected):
                w.write(http_response("401 Unauthorized", {"ok": False, "error": "unauthorized"}))
                await w.drain()
                return

            role = (qs.get("role") or [""])[0].strip().lower()
            if role not in ("app", "helios"):
                w.write(http_response("400 Bad Request", {"ok": False, "error": "role must be 'app' or 'helios'"}))
                await w.drain()
                return

            if hdrs.get("upgrade", "").lower() != "websocket" or "sec-websocket-key" not in hdrs:
                w.write(http_response("426 Upgrade Required", {"ok": False, "error": "WebSocket upgrade required"}))
                await w.drain()
                return

            accept = base64.b64encode(
                hashlib.sha1((hdrs["sec-websocket-key"] + WS_GUID).encode("ascii")).digest()
            ).decode("ascii")
            w.write(
                (
                    "HTTP/1.1 101 Switching Protocols\r\n"
                    "Upgrade: websocket\r\n"
                    "Connection: Upgrade\r\n"
                    f"Sec-WebSocket-Accept: {accept}\r\n\r\n"
                ).encode("latin-1")
            )
            await w.drain()
            upgraded = True
            ws = WS(r, w, STATE.next_label(role))
            if role == "app":
                await run_app_session(ws)
            else:
                await run_helios_session(ws)
            return

        w.write(http_response("404 Not Found", {
            "ok": False,
            "error": "not found",
            "routes": ["GET /health", "WS /session?role=app|helios&token=..."],
        }))
        await w.drain()
    except (asyncio.IncompleteReadError, asyncio.TimeoutError, ConnectionError, OSError):
        pass
    except Exception as e:
        # Never print query strings or tokens.
        print(f"[liverelay] connection error: {type(e).__name__}: {e}", file=sys.stderr, flush=True)
    finally:
        if not upgraded:
            try:
                w.close()
            except Exception:
                pass


async def main() -> None:
    port = get_port()
    token_set = bool(get_token())
    if not token_set:
        print("[liverelay] WARNING: LIVE_RELAY_TOKEN is empty — all /session connections will be rejected with 401.", file=sys.stderr, flush=True)
    server = await asyncio.start_server(handle, "0.0.0.0", port, limit=1 << 20)
    print(f"[liverelay] {VERSION} listening on :{port} (token_configured={token_set})", flush=True)
    async with server:
        await server.serve_forever()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        pass
