# Bundled Python (runs on the real MicroPython interpreter)

- `ssd1306.py` - the upstream MicroPython SSD1306 driver, byte-for-byte unmodified, from
  micropython-lib (`micropython/drivers/display/ssd1306/ssd1306.py`), MIT licensed,
  Copyright (c) the MicroPython and micropython-lib authors (https://github.com/micropython/micropython-lib).
- `machine.py`, `utime.py`, `dht.py` - ESP32 Project Maker shims written for this app (virtual
  `machine` module bound to the simulated hardware bus via the native `_bench` module).
- `framebuf` is MicroPython's own native module (extmod/modframebuf.c, MIT), compiled into the library.
