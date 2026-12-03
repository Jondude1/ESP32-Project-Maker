#!/usr/bin/env python3
"""Smoke test for liverelay_server.py (stdlib only).

Starts liverelay_server.py on an ephemeral local port with a test token and verifies:
  1. GET /health shape (ok=true, service="liverelay", app_connected=false)
  2. WS /session without token -> HTTP 401
  3. WS /session with wrong token -> HTTP 401
  4. WS /session with invalid role -> HTTP 400
  5. Helios request with no app connected -> relay's immediate no-app result
  6. App connects -> /health reports app_connected=true
  7. App hello frame -> forwarded to Helios with "from": "app"
  8. Full Helios -> App -> Helios round-trip with "from" stamping
  9. WS ping/pong keep-alive
 10. App disconnect -> /health reports app_connected=false and subsequent Helios request gets no-app result
"""
import os
import socket
import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "tools"))

from live_session import SimpleWSClient, UpgradeError, http_get_json  # noqa: E402

SERVER_SCRIPT = REPO_ROOT / "liverelay" / "server" / "liverelay_server.py"
TEST_TOKEN = "smoke-test-token-only"


def pick_free_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def wait_for_health(port: int, timeout: float = 5.0) -> dict:
    deadline = time.monotonic() + timeout
    last_err = None
    while time.monotonic() < deadline:
        try:
            code, body = http_get_json("127.0.0.1", port, "/health", proxy_url=None, timeout=1.0)
            if code == 200:
                return body
        except Exception as e:
            last_err = e
            time.sleep(0.05)
    raise RuntimeError(f"liverelay failed to start on port {port}: {last_err}")


def main() -> int:
    port = pick_free_port()
    env = os.environ.copy()
    env["LIVE_RELAY_PORT"] = str(port)
    env["LIVE_RELAY_TOKEN"] = TEST_TOKEN
    env["LIVE_RELAY_PING_INTERVAL"] = "60"
    env["LIVE_RELAY_PONG_TIMEOUT"] = "120"

    proc = subprocess.Popen(
        [sys.executable, str(SERVER_SCRIPT)],
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
    )
    app_ws = None
    helios_ws = None
    try:
        # 1. /health shape before app connects
        health = wait_for_health(port)
        assert health.get("ok") is True, f"bad /health ok: {health}"
        assert health.get("service") == "liverelay", f"bad /health service: {health}"
        assert health.get("app_connected") is False, f"expected app_connected=False: {health}"
        print("[PASS] 1. GET /health initial shape (app_connected=false)")

        # 2. Missing token -> 401
        try:
            SimpleWSClient("127.0.0.1", port, "/session?role=helios", timeout=3.0)
            raise AssertionError("expected 401 without token")
        except UpgradeError as e:
            assert e.status_code == 401, f"expected 401, got {e.status_code}"
        print("[PASS] 2. Missing token -> HTTP 401")

        # 3. Wrong token -> 401
        try:
            SimpleWSClient("127.0.0.1", port, "/session?role=app&token=wrong", timeout=3.0)
            raise AssertionError("expected 401 with wrong token")
        except UpgradeError as e:
            assert e.status_code == 401, f"expected 401, got {e.status_code}"
        print("[PASS] 3. Wrong token -> HTTP 401")

        # 4. Invalid role -> 400
        try:
            SimpleWSClient("127.0.0.1", port, f"/session?role=bogus&token={TEST_TOKEN}", timeout=3.0)
            raise AssertionError("expected 400 with bogus role")
        except UpgradeError as e:
            assert e.status_code == 400, f"expected 400, got {e.status_code}"
        print("[PASS] 4. Invalid role -> HTTP 400")

        # 5. Request with no app connected -> immediate relay error result
        helios_ws = SimpleWSClient("127.0.0.1", port, f"/session?role=helios&token={TEST_TOKEN}", timeout=5.0)
        helios_ws.send_json({"type": "request", "id": "req-no-app", "tool": "ping", "args": {}})
        no_app_reply = helios_ws.recv_json(timeout=3.0)
        assert no_app_reply == {
            "type": "result",
            "id": "req-no-app",
            "ok": False,
            "error": "no app connected",
        }, f"unexpected no-app reply: {no_app_reply}"
        print("[PASS] 5. Helios request with no app -> immediate 'no app connected' result")

        # 6. App connects -> /health reports app_connected=true
        app_ws = SimpleWSClient("127.0.0.1", port, f"/session?role=app&token={TEST_TOKEN}", timeout=5.0)
        time.sleep(0.05)
        code, health2 = http_get_json("127.0.0.1", port, "/health", timeout=3.0)
        assert code == 200 and health2.get("app_connected") is True, f"expected app_connected=True: {health2}"
        print("[PASS] 6. App connect updates /health app_connected=true")

        # 7. App sends unsolicited hello -> Helios receives with from="app"
        app_ws.send_json({"type": "hello", "project": "Demo Bench"})
        hello = helios_ws.recv_json(timeout=3.0)
        assert hello == {"type": "hello", "project": "Demo Bench", "from": "app"}, f"unexpected hello: {hello}"
        print("[PASS] 7. App hello forwarded to Helios with from='app'")

        # 8. Full Helios -> App -> Helios round-trip
        req = {"type": "request", "id": "req-42", "tool": "place_part", "args": {"part_type": "led-red"}}
        helios_ws.send_json(req)
        got_by_app = app_ws.recv_json(timeout=3.0)
        assert got_by_app == {
            "type": "request",
            "id": "req-42",
            "tool": "place_part",
            "args": {"part_type": "led-red"},
            "from": "helios",
        }, f"unexpected app receive: {got_by_app}"

        app_reply = {
            "type": "result",
            "id": "req-42",
            "ok": True,
            "announcement": "Placed LED red 'led-red-1' on the bench",
            "data": {"instanceId": "led-red-1"},
        }
        app_ws.send_json(app_reply)
        got_by_helios = helios_ws.recv_json(timeout=3.0)
        assert got_by_helios == {
            "type": "result",
            "id": "req-42",
            "ok": True,
            "announcement": "Placed LED red 'led-red-1' on the bench",
            "data": {"instanceId": "led-red-1"},
            "from": "app",
        }, f"unexpected helios receive: {got_by_helios}"
        print("[PASS] 8. Full helios <-> app round-trip with verbatim payload + 'from' stamp")

        # 9. WS ping/pong keep-alive
        helios_ws.last_pong = None
        helios_ws.send_ping(b"hi-relay")
        helios_ws.send_json({"type": "request", "id": "req-ping-check", "tool": "ping", "args": {}})
        _ = app_ws.recv_json(timeout=3.0)
        app_ws.send_json({"type": "result", "id": "req-ping-check", "ok": True, "announcement": "pong", "data": {"pong": True}})
        pong_round = helios_ws.recv_json(timeout=3.0)
        assert pong_round is not None and pong_round.get("id") == "req-ping-check"
        assert helios_ws.last_pong == b"hi-relay", f"expected pong payload b'hi-relay', got {helios_ws.last_pong!r}"
        print("[PASS] 9. WS ping/pong keep-alive verified")

        # 10. App disconnects -> /health app_connected=false + no-app error again
        app_ws.close()
        app_ws = None
        time.sleep(0.1)
        code, health3 = http_get_json("127.0.0.1", port, "/health", timeout=3.0)
        assert code == 200 and health3.get("app_connected") is False, f"expected app_connected=False: {health3}"
        helios_ws.send_json({"type": "request", "id": "req-after-drop", "tool": "ping", "args": {}})
        after_drop = helios_ws.recv_json(timeout=3.0)
        assert after_drop == {
            "type": "result",
            "id": "req-after-drop",
            "ok": False,
            "error": "no app connected",
        }, f"unexpected after-drop reply: {after_drop}"
        print("[PASS] 10. App disconnect clears slot and restores 'no app connected' reply")

        print("\nALL RELAY SMOKE TESTS PASSED (10/10).")
        return 0
    finally:
        if app_ws is not None:
            app_ws.close()
        if helios_ws is not None:
            helios_ws.close()
        proc.terminate()
        try:
            proc.wait(timeout=3)
        except subprocess.TimeoutExpired:
            proc.kill()


if __name__ == "__main__":
    sys.exit(main())
