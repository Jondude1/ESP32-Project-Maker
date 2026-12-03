# ESP32 Project Maker - MicroPython `neopixel` shim (runs on REAL MicroPython).
# Same behaviour as the real module: NeoPixel(pin, n) keeps a buffer in WS2812 wire order (G, R, B),
# item access works with (r, g, b) tuples, and write() "sends" the buffer. Here write() hands the colours
# (converted back to R, G, B) to the virtual bench, which lights the strip wired to that GPIO.
import _bench


class NeoPixel:
    ORDER = (1, 0, 2, 3)  # wire order G, R, B, (W)

    def __init__(self, pin, n, bpp=3, timing=1):
        self.pin = pin
        self.n = n
        self.bpp = bpp
        self.buf = bytearray(n * bpp)

    def __len__(self):
        return self.n

    def _index(self, i):
        if i < 0:
            i += self.n
        if not 0 <= i < self.n:
            raise IndexError("NeoPixel index out of range")
        return i

    def __setitem__(self, i, v):
        i = self._index(i)
        o = i * self.bpp
        for c in range(self.bpp):
            self.buf[o + self.ORDER[c]] = v[c] if c < len(v) else 0

    def __getitem__(self, i):
        i = self._index(i)
        o = i * self.bpp
        return tuple(self.buf[o + self.ORDER[c]] for c in range(self.bpp))

    def fill(self, v):
        for i in range(self.n):
            self[i] = v

    def write(self):
        rgb = bytearray(self.n * 3)
        for i in range(self.n):
            o = i * self.bpp
            rgb[i * 3] = self.buf[o + 1]      # R
            rgb[i * 3 + 1] = self.buf[o]      # G
            rgb[i * 3 + 2] = self.buf[o + 2]  # B
        _bench.neoPixelWrite(self.pin._id, bytes(rgb))
