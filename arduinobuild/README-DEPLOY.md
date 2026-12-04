# arduinobuild — how the Athena deployment is put together

The compile service runs on Athena (100.67.98.121:8653) as the Docker
image `arduinobuild:1.0.0`, started by the docker-compose.yml in this
folder (no volumes — everything is baked into the image).

## Why not a plain Dockerfile build?
Two Athena-specific walls, both hit and verified during Phase 6:
1. Athena's internet link stalls mid-download on the big Espressif /
   Arduino CDN files (the 336 MB esp32-arduino-libs died repeatedly),
   and arduino-cli has no resume.
2. BuildKit RUN steps on this Docker Desktop hang on multi-GB steps.

## How the image was made (rebuild path)
1. The 10 ESP32 core 3.2.0 archives (1.42 GB) were downloaded on a
   fast machine, sha256-verified against the official package index,
   and mirrored to Athena with a Range-chunk downloader
   (fetch.py — 4 MiB chunks with per-chunk retries are stall-proof).
2. In a throwaway container with the mirror + a persistent
   install-data/ dir mounted, the core + tools were laid out manually
   into arduino-cli's packages layout (unpack.py — arduino-cli 1.3.1
   ignores file:// additional index URLs, so `core install` could
   not use the mirror; the manual layout is recognised by
   `arduino-cli core list`), dfu-util was added the same way, and the
   libraries were installed with `arduino-cli lib install` (small
   files survive the link) via server/install_libs.py.
3. A NeoPixel blink compile for esp32s3 was proven inside that
   container (sketch 313,306 bytes, all outputs produced).
4. The populated tree (install-data/, incl. bin/arduino-cli and the
   warm build cache) was copied into a fresh container's own
   filesystem and frozen with `docker commit` (ENV/WORKDIR/CMD set
   via --change) as arduinobuild:1.0.0.

## Day-to-day
- `docker compose up -d` in C:\Users\jon\mediastack\arduinobuild.
- Server code lives in server/; to ship a server change: copy the
  file into a container from the image, re-commit as a new tag, bump
  the tag in docker-compose.yml, `docker compose up -d`.
- COMPILE_TIMEOUT in the server is 900 s: a cold ESP32-S3 core build
  on Athena takes minutes (warm-cache compiles are much faster).
