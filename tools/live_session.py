#!/usr/bin/env python3
"""Helios CLI for ESP32 Project Maker Live Helios session (stdlib only, no pip).

Connects to the LiveRelay WebSocket service (?role=helios&token=...) using a
minimal RFC 6455 client (client frames masked, server frames unmasked) with
optional HTTP CONNECT proxy support (tailnet proxy ${HTTPS_PROXY%:*}:3130 by
default; pass --direct to bypass).

Examples:
  LIVE_RELAY_TOKEN=... python3 tools/live_session.py ping
  python3 tools/live_session.py --token-file /path/to/token read
  python3 tools/live_session.py parts
  python3 tools/live_session.py do place_part '{"part_type":"led-red","x":420,"y":420}'
  python3 tools/live_session.py run micropython
  python3 tools/live_session.py stop
  python3 tools/live_session.py console
  python3 tools/live_session.py checks
  python3 tools/live_session.py undo
  python3 tools/live_session.py --selftest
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
import uuid

DEFAULT_RELAY_URL = "ws://100.67.98.121:8651/session"
WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"


class UpgradeError(RuntimeError):
    def __init__(self, status_code: int, status_line: str, body: str = ""):
        self.status_code = status_code
        self.status_line = status_line
        self.body = body
        super().__init__(f"WebSocket upgrade failed: {status_line}")


def resolve_proxy(host: str, explicit_proxy: str | None, direct: bool) -> str | None:
    if direct:
        return None
    if explicit_proxy:
        return explicit_proxy
    if host in ("127.0.0.1", "localhost", "::1"):
        return None
    env_px = os.environ.get("HTTPS_PROXY") or os.environ.get("https_proxy")
    if env_px:
        return env_px.rsplit(":", 1)[0] + ":3130"
    return None


def open_tcp(host: str, port: int, proxy_url: str | None, timeout: float = 20.0) -> socket.socket:
    if not proxy_url:
        return socket.create_connection((host, port), timeout=timeout)
    p = urllib.parse.urlparse(proxy_url)
    auth = ""
    if p.username:
        cred = f"{p.username}:{urllib.parse.unquote(p.password or '')}".encode("utf-8")
        auth = "Proxy-Authorization: Basic " + base64.b64encode(cred).decode("ascii") + "\r\n"
    s = socket.create_connection((p.hostname, p.port), timeout=timeout)
    s.settimeout(timeout)
    req = f"CONNECT {host}:{port} HTTP/1.1\r\nHost: {host}:{port}\r\n{auth}\r\n"
    s.sendall(req.encode("latin-1"))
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


def http_get_json(host: str, port: int, path: str, proxy_url: str | None = None, timeout: float = 15.0):
    s = open_tcp(host, port, proxy_url, timeout=timeout)
    try:
        s.settimeout(timeout)
        req = f"GET {path} HTTP/1.1\r\nHost: {host}:{port}\r\nConnection: close\r\n\r\n"
        s.sendall(req.encode("latin-1"))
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
    """Minimal stdlib RFC 6455 WebSocket client (masks client frames, decodes server frames)."""

    def __init__(self, host: str, port: int, path: str, proxy_url: str | None = None, timeout: float = 20.0):
        self.sock = open_tcp(host, port, proxy_url, timeout=timeout)
        self.sock.settimeout(timeout)
        self.buf = bytearray()
        self.closed = False
        self.last_pong: bytes | None = None

        key = base64.b64encode(secrets.token_bytes(16)).decode("ascii")
        req = (
            f"GET {path} HTTP/1.1\r\n"
            f"Host: {host}:{port}\r\n"
            f"Upgrade: websocket\r\n"
            f"Connection: Upgrade\r\n"
            f"Sec-WebSocket-Key: {key}\r\n"
            f"Sec-WebSocket-Version: 13\r\n\r\n"
        )
        self.sock.sendall(req.encode("latin-1"))
        while b"\r\n\r\n" not in self.buf:
            chunk = self.sock.recv(4096)
            if not chunk:
                self.sock.close()
                raise RuntimeError("EOF during WebSocket handshake")
            self.buf.extend(chunk)
        idx = self.buf.index(b"\r\n\r\n")
        head = bytes(self.buf[:idx]).decode("latin-1")
        del self.buf[:idx + 4]
        lines = head.split("\r\n")
        status_line = lines[0]
        parts = status_line.split(" ", 2)
        status_code = int(parts[1]) if len(parts) > 1 and parts[1].isdigit() else 0
        hdrs = {
            l.split(":", 1)[0].strip().lower(): l.split(":", 1)[1].strip()
            for l in lines[1:]
            if ":" in l
        }
        if status_code != 101:
            body_bytes = bytes(self.buf)
            try:
                clen = int(hdrs.get("content-length", "0"))
                while len(body_bytes) < clen:
                    more = self.sock.recv(4096)
                    if not more:
                        break
                    body_bytes += more
            except Exception:
                pass
            self.sock.close()
            raise UpgradeError(status_code, status_line, body_bytes.decode("utf-8", "replace"))
        expected = base64.b64encode(
            hashlib.sha1((key + WS_GUID).encode("ascii")).digest()
        ).decode("ascii")
        if hdrs.get("sec-websocket-accept") != expected:
            self.sock.close()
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

    def _send_frame(self, opcode: int, payload: bytes) -> None:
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

    def send_json(self, obj: dict) -> None:
        self._send_frame(1, json.dumps(obj, ensure_ascii=False).encode("utf-8"))

    def send_ping(self, payload: bytes = b"ping") -> None:
        self._send_frame(9, payload)

    def recv_json(self, timeout: float = 20.0) -> dict | None:
        self.sock.settimeout(timeout)
        msg_buf = bytearray()
        try:
            while True:
                b1, b2 = self._read_exact(2)
                fin = bool(b1 & 0x80)
                op = b1 & 0x0F
                masked = bool(b2 & 0x80)
                n = b2 & 0x7F
                if n == 126:
                    n = struct.unpack(">H", self._read_exact(2))[0]
                elif n == 127:
                    n = struct.unpack(">Q", self._read_exact(8))[0]
                mask = self._read_exact(4) if masked else None
                data = self._read_exact(n) if n > 0 else b""
                if mask:
                    data = bytes(b ^ mask[i % 4] for i, b in enumerate(data))
                if op == 8:
                    self.closed = True
                    return None
                if op == 9:
                    self._send_frame(10, data)
                    continue
                if op == 10:
                    self.last_pong = data
                    continue
                if op in (1, 2):
                    msg_buf = bytearray(data)
                elif op == 0:
                    msg_buf.extend(data)
                if fin:
                    return json.loads(msg_buf.decode("utf-8", "replace"))
        except EOFError:
            self.closed = True
            return None

    def close(self, code: int = 1000) -> None:
        if not self.closed:
            try:
                self._send_frame(8, struct.pack(">H", code))
            except Exception:
                pass
            self.closed = True
        try:
            self.sock.close()
        except Exception:
            pass


def parse_relay_url(url: str) -> tuple[str, int, str]:
    raw = url.strip()
    if "://" not in raw:
        raw = "ws://" + raw
    p = urllib.parse.urlsplit(raw)
    host = p.hostname or "100.67.98.121"
    port = p.port or (443 if p.scheme in ("wss", "https") else 8651)
    path = p.path if p.path and p.path != "/" else "/session"
    return host, port, path


def load_token(token_file: str | None) -> str:
    if token_file:
        with open(token_file, "r", encoding="utf-8") as f:
            lines = [line.strip() for line in f if line.strip() and not line.strip().startswith("#")]
        for line in lines:
            if line.startswith("LIVE_RELAY_TOKEN="):
                return line.split("=", 1)[1].strip().strip('"').strip("'")
        return lines[0] if lines else ""
    return os.environ.get("LIVE_RELAY_TOKEN", "").strip()


def connect_helios(url: str, token: str, proxy_url: str | None, timeout: float) -> SimpleWSClient:
    host, port, path = parse_relay_url(url)
    qs = urllib.parse.urlencode({"role": "helios", "token": token})
    return SimpleWSClient(host, port, f"{path}?{qs}", proxy_url=proxy_url, timeout=timeout)


def send_request(ws: SimpleWSClient, tool: str, args: dict, timeout: float) -> dict:
    req_id = str(uuid.uuid4())
    ws.send_json({
        "type": "request",
        "id": req_id,
        "tool": tool,
        "args": args,
    })
    deadline = time.monotonic() + timeout
    while True:
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError(f"timed out after {timeout:.1f}s waiting for result to {tool}")
        msg = ws.recv_json(timeout=remaining)
        if msg is None:
            raise ConnectionError("relay closed connection before result arrived")
        if msg.get("type") == "result" and msg.get("id") == req_id:
            return msg
        # Unsolicited frames (e.g. hello) or other clients' results are skipped.


def build_command_request(cmd_args: list[str]) -> tuple[str, dict]:
    if not cmd_args:
        raise ValueError("missing command (use ping, read, parts, do, run, stop, console, checks, undo, or --selftest)")
    cmd = cmd_args[0].lower()
    rest = cmd_args[1:]

    if cmd == "ping":
        return "ping", {}
    if cmd == "read":
        return "read_bench", {}
    if cmd == "parts":
        return "count_parts", {}
    if cmd == "stop":
        return "stop", {}
    if cmd == "checks":
        return "read_checks", {}
    if cmd == "undo":
        return "undo", {}
    if cmd == "console":
        if rest:
            try:
                return "read_console", {"lines": int(rest[0])}
            except ValueError as e:
                raise ValueError("console takes an optional integer line count") from e
        return "read_console", {}
    if cmd == "run":
        if not rest or rest[0].lower() not in ("micropython", "arduino"):
            raise ValueError("usage: run <micropython|arduino>")
        return "run", {"language": rest[0].lower()}
    if cmd == "do":
        if not rest:
            raise ValueError("usage: do <tool> ['<json-args>']")
        tool = rest[0]
        if len(rest) >= 2:
            try:
                parsed = json.loads(rest[1])
            except json.JSONDecodeError as e:
                raise ValueError(f"invalid JSON args: {e}") from e
            if not isinstance(parsed, dict):
                raise ValueError("tool args must be a JSON object")
            return tool, parsed
        return tool, {}
    raise ValueError(f"unknown command: {cmd!r}")


def run_selftest(url: str, token: str, proxy_url: str | None, timeout: float) -> int:
    ws = None
    try:
        ws = connect_helios(url, token, proxy_url, timeout)
        ping_res = send_request(ws, "ping", {}, timeout)
        if not ping_res.get("ok"):
            print(f"FAIL: ping -> {json.dumps(ping_res, ensure_ascii=False)}")
            return 1
        read_res = send_request(ws, "read_bench", {}, timeout)
        if not read_res.get("ok"):
            print(f"FAIL: read_bench -> {json.dumps(read_res, ensure_ascii=False)}")
            return 1
        data = read_res.get("data") or {}
        name = data.get("name", "?")
        board = data.get("boardName", data.get("boardId", "?"))
        parts = len(data.get("parts") or [])
        wires = len(data.get("wires") or [])
        print(f"PASS: ping ok; read_bench ok (project={name!r}, board={board!r}, parts={parts}, wires={wires})")
        return 0
    except Exception as e:
        print(f"FAIL: {e}")
        return 1
    finally:
        if ws is not None:
            ws.close()


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(
        description="Helios CLI for ESP32 Project Maker Live Helios session"
    )
    ap.add_argument("--url", default=os.environ.get("LIVE_RELAY_URL", DEFAULT_RELAY_URL),
                    help=f"Relay WebSocket URL (default: {DEFAULT_RELAY_URL})")
    ap.add_argument("--token-file", default=None,
                    help="Read LIVE_RELAY_TOKEN from file (raw token or KEY=VALUE .env)")
    ap.add_argument("--proxy", default=None, help="Explicit HTTP CONNECT proxy URL")
    ap.add_argument("--direct", action="store_true", help="Connect directly without HTTPS_PROXY")
    ap.add_argument("--timeout", type=float, default=20.0, help="Request timeout in seconds (default: 20)")
    ap.add_argument("--selftest", action="store_true", help="Connect, ping, read_bench, print PASS/FAIL")
    ap.add_argument("command", nargs="*",
                    help="Command: ping | read | parts | do <tool> '<json>' | run <micropython|arduino> | stop | console [N] | checks | undo")
    ns = ap.parse_args(argv)

    token = load_token(ns.token_file)
    if not token:
        print(json.dumps({"type": "result", "id": None, "ok": False,
                          "error": "missing token: set LIVE_RELAY_TOKEN or pass --token-file"}))
        return 1

    host, _, _ = parse_relay_url(ns.url)
    proxy_url = resolve_proxy(host, ns.proxy, ns.direct)

    if ns.selftest or (ns.command and ns.command[0].lower() == "selftest"):
        return run_selftest(ns.url, token, proxy_url, ns.timeout)

    try:
        tool, tool_args = build_command_request(ns.command)
    except ValueError as e:
        print(json.dumps({"type": "result", "id": None, "ok": False, "error": str(e)}))
        return 1

    ws = None
    try:
        ws = connect_helios(ns.url, token, proxy_url, ns.timeout)
        result = send_request(ws, tool, tool_args, ns.timeout)
        print(json.dumps(result, ensure_ascii=False))
        return 0 if result.get("ok") is True else 1
    except UpgradeError as e:
        print(json.dumps({"type": "result", "id": None, "ok": False, "error": str(e)}))
        return 1
    except Exception as e:
        print(json.dumps({"type": "result", "id": None, "ok": False, "error": str(e)}))
        return 1
    finally:
        if ws is not None:
            ws.close()


if __name__ == "__main__":
    sys.exit(main())
