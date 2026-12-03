# ESP32 Project Maker - tiny driver for the SYNTHETIC OV2640 (ArduCAM-style SPI) camera module.
# There is no real sensor: probe() reads the OV2640 product id over I2C (SCCB, address 0x30) and
# capture() triggers a capture over SPI and returns the FIFO length, which the bench scales with the
# World light level (brighter scene = bigger, brighter frame).


class OV2640:
    I2C_ADDR = 0x30

    def __init__(self, spi, cs, i2c):
        self.spi = spi
        self.cs = cs
        self.i2c = i2c
        self.cs.value(1)

    def probe(self):
        """Chip id as an int: 0x2642 for an OV2640. Raises OSError if the camera isn't powered/wired."""
        b = self.i2c.readfrom_mem(self.I2C_ADDR, 0x0A, 2)
        return (b[0] << 8) | b[1]

    def _write(self, reg, val):
        self.cs.value(0)
        self.spi.write(bytes([reg | 0x80, val]))
        self.cs.value(1)

    def _read(self, reg):
        out = bytearray(2)
        self.cs.value(0)
        self.spi.write_readinto(bytes([reg, 0]), out)
        self.cs.value(1)
        return out[1]

    def capture(self):
        """Clear the FIFO, start a capture, and return the captured length in bytes."""
        self._write(0x04, 0x01)
        self._write(0x04, 0x02)
        n = self._read(0x42) | (self._read(0x43) << 8) | (self._read(0x44) << 16)
        return n
