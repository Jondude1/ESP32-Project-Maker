# ESP32 Project Maker - small ST7735 driver (160x128, RGB565) for the touch display.
# Runs on REAL MicroPython: the screen is a framebuf.FrameBuffer in RGB565, and show() sends it to the
# display over SPI with CASET / RASET / RAMWR, exactly like a hardware driver. The bench's ST7735
# model decodes those bytes into pixels - nothing is faked in the UI.
#
# Colours: framebuf stores RGB565 little-endian but the panel wants big-endian, so use color565()
# (it returns the byte-swapped value) for every colour you pass to fill / text / rect.
#
# touch(): SIMULATED touch controller. Returns (x, y) in screen pixels for the last tap on the bench
# display (tap it while a run is active), or None. Each tap is returned once.
import framebuf
import utime
import _bench

WIDTH = 160
HEIGHT = 128


def color565(r, g, b):
    c = ((r & 0xF8) << 8) | ((g & 0xFC) << 3) | (b >> 3)
    return ((c & 0xFF) << 8) | (c >> 8)


def touch():
    t = _bench.touchRead()
    return t if t else None


class ST7735(framebuf.FrameBuffer):
    def __init__(self, spi, cs, dc, rst):
        self.spi = spi
        self.cs = cs
        self.dc = dc
        self.rst = rst
        self.width = WIDTH
        self.height = HEIGHT
        self.buf = bytearray(WIDTH * HEIGHT * 2)
        super().__init__(self.buf, WIDTH, HEIGHT, framebuf.RGB565)
        self.cs.value(1)
        self.reset()
        self._init_display()

    def _cmd(self, c, data=None):
        self.cs.value(0)
        self.dc.value(0)
        self.spi.write(bytes([c]))
        if data:
            self.dc.value(1)
            self.spi.write(data)
        self.cs.value(1)

    def reset(self):
        self.rst.value(1)
        utime.sleep_ms(5)
        self.rst.value(0)
        utime.sleep_ms(5)
        self.rst.value(1)
        utime.sleep_ms(5)

    def _init_display(self):
        self._cmd(0x01)             # software reset
        self._cmd(0x11)             # sleep out
        self._cmd(0x3A, b"\x05")    # 16-bit colour (RGB565)
        self._cmd(0x36, b"\x60")    # landscape, 160 wide x 128 tall
        self._cmd(0x29)             # display on

    def show(self):
        self._cmd(0x2A, b"\x00\x00\x00\x9f")   # column window 0..159
        self._cmd(0x2B, b"\x00\x00\x00\x7f")   # row window 0..127
        self.cs.value(0)
        self.dc.value(0)
        self.spi.write(b"\x2c")                # RAMWR: pixel data follows
        self.dc.value(1)
        self.spi.write(self.buf)
        self.cs.value(1)
