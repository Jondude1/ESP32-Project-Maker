# LiveRelay

Standalone WebSocket relay for the **ESP32 Project Maker** Live Helios session (Phase 4). Pairs the Android app (`role=app`) with Helios's CLI (`role=helios`) so Helios can inspect and edit the open project in real time through the same `AgentTools` surface as the in-app Guide.

- **Port:** `8651` (configurable via `LIVE_RELAY_PORT`)
- **Runtime:** Python 3.11 standard library only (`server/liverelay_server.py`, zero pip dependencies), built on `python:3.11-slim-bookworm`.
- **Protocol:** see [`PROTOCOL.md`](PROTOCOL.md).

## Deployment (Athena)

Deployed beside BenchCore on Athena (`100.67.98.121`):

- **Host path:** `C:\Users\jon\mediastack\liverelay`
- **Container name:** `liverelay`
- **Port mapping:** `8651:8651`
- **Restart policy:** `unless-stopped`
- **Secret:** `LIVE_RELAY_TOKEN` lives **only** in `C:\Users\jon\mediastack\liverelay\.env` on Athena (never committed to git, never hardcoded in the app).

Deploy commands from the dev VM:
```bash
~/workspace/tooling/ssh-venv/bin/python ~/workspace/ha-slicer-ai/deploy/athena_jon.py put liverelay C:\Users\jon\mediastack\liverelay
# Generate .env on Athena once (if absent), then bring up the container:
~/workspace/tooling/ssh-venv/bin/python ~/workspace/ha-slicer-ai/deploy/athena_jon.py ps "Set-Location C:\Users\jon\mediastack\liverelay; docker compose up -d --build"
```

Verify health from the dev VM via the tailnet proxy:
```bash
ALL_PROXY="${HTTPS_PROXY%:*}:3130" curl -sS http://100.67.98.121:8651/health
```

## Local Smoke Test

```bash
python3 liverelay/tests/smoke.py
```
