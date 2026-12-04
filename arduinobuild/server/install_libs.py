import subprocess, sys
from libmap import LIBRARY_MAP

names = sorted({v for v in LIBRARY_MAP.values() if v})
for n in names:
    print("installing", n, flush=True)
    r = subprocess.run(["arduino-cli", "lib", "install", n])
    if r.returncode:
        sys.exit(f"library install failed: {n}")
