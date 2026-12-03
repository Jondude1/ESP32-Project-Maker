# LiveRelay Protocol Specification (v0.1.0)

LiveRelay is a lightweight, token-gated WebSocket relay that pairs **ESP32 Project Maker** (running on Jon's Android device) with **Helios** (`tools/live_session.py`, running from the home-stack / VM shell) so Helios can join the currently open project in real time using the exact same `AgentTools` surface as the in-app Guide.

## Transport & Endpoints

Default deployment: Athena (`100.67.98.121`), TCP port `8651`.

### `GET /health`
- **Auth:** None (open liveness check).
- **Response (`200 OK`, `application/json`):**
  ```json
  {
    "ok": true,
    "service": "liverelay",
    "version": "0.1.0",
    "app_connected": false
  }
  ```

### `WS /session?role=<app|helios>&token=<token>`
- **Auth:** Required on every upgrade request. Token must match the server's `LIVE_RELAY_TOKEN` environment variable (constant-time comparison).
  - Wrong or missing token (or unconfigured server token): **`HTTP 401 Unauthorized`** with `{"ok": false, "error": "unauthorized"}`.
  - Missing or invalid `role` (must be `app` or `helios`): **`HTTP 400 Bad Request`**.
  - Non-WebSocket request: **`HTTP 426 Upgrade Required`**.
  - Query parameters may appear in any order; `Authorization: Bearer <token>` is also accepted as a fallback.

## Slot Model & Forwarding

- **App slot:** Exactly **one** active `app` connection at a time. If a new `app` authenticates while an older `app` socket is still open, the relay closes the older socket with WebSocket close code `4001` (`replaced by new app connection`) and installs the new socket.
- **Helios slots:** **Any number** of concurrent `helios` connections.
- **Verbatim forwarding + `"from"` stamp:**
  - All frames are UTF-8 JSON objects in RFC 6455 text frames (max frame size 2 MiB).
  - Every frame from a `helios` peer is forwarded verbatim to the `app` slot with `"from": "helios"` stamped onto the object.
  - Every frame from the `app` slot is forwarded verbatim to all connected `helios` peers with `"from": "app"` stamped onto the object.
- **No app connected:** If a `helios` peer sends a frame while no `app` is connected (or the app socket fails on write), the relay immediately replies to that `helios` peer:
  ```json
  {
    "type": "result",
    "id": "<same id or null>",
    "ok": false,
    "error": "no app connected"
  }
  ```

## Application Frame Types

### 1. App greeting (`app -> helios`, unsolicited)
Sent immediately when the app WebSocket opens (and again if the user switches/renames the open project during an active session):
```json
{
  "type": "hello",
  "project": "Mosaico — ESP32-S3"
}
```
(Forwarded to `helios` peers with `"from": "app"`.)

### 2. Tool request (`helios -> app`)
```json
{
  "type": "request",
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "tool": "read_bench",
  "args": {}
}
```
Supported `tool` names:
- **`ping`** — liveness check; app replies with `{"ok": true, "announcement": "pong", "data": {"pong": true, "project": "...", "boardId": "..."}}`.
- **All `AgentTools` tools** (Brief A):
  - Read: `read_bench`, `count_parts`, `read_code`, `read_console`, `read_checks`
  - Mutate (RunLock-checked, announced in Guide transcript as `Helios (live): ...`, undoable): `place_part`, `move_part`, `remove_part`, `add_wire`, `remove_wire`, `set_code`
  - Highlight: `highlight_part`, `highlight_pin`, `highlight_wire`, `clear_highlight`
  - Runtime: `run`, `stop`
  - Undo: `undo`

### 3. Tool result (`app -> helios`)
Success:
```json
{
  "type": "result",
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "ok": true,
  "announcement": "Placed LED red 'led-red-1' on the bench",
  "data": {
    "instanceId": "led-red-1",
    "partId": "led-red",
    "displayName": "LED red",
    "x": 420.0,
    "y": 420.0
  }
}
```

Failure (e.g. RunLock refusal, invalid pin, unknown tool, nothing to undo):
```json
{
  "type": "result",
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "ok": false,
  "error": "Bench is locked while code is running — stop the code first."
}
```
(Forwarded to `helios` peers with `"from": "app"`.)

## Keep-Alive & Dead Peers

- The relay responds to client WebSocket `PING` (opcode `0x9`) frames with a matching `PONG` (opcode `0xA`).
- The relay sends periodic `PING` frames (default every 25 s, configurable via `LIVE_RELAY_PING_INTERVAL`) and closes peers that show no frame/pong activity past `LIVE_RELAY_PONG_TIMEOUT` (default 65 s) with close code `1001`.
- Client frames sent to the relay must be masked per RFC 6455; server frames sent by the relay are unmasked.
