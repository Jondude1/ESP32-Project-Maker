# ESP32 Project Maker - VL53L5CX 8x8 time-of-flight shim (runs on REAL MicroPython).
# DOCUMENTED SIMPLIFICATION: the real sensor needs a ~84 KB firmware upload and a long register
# protocol. The simulator exposes a register-lite chip instead: reg 0x00 = id (0xF0), reg 0x01 =
# status (0x01 = data ready), regs 0x10..0x8F = 64 zones x uint16 little-endian millimetres, 8x8
# row-major. Zone values come from the World distance slider.


class VL53L5CX:
    def __init__(self, i2c, address=0x29):
        self.i2c = i2c
        self.address = address
        if self.i2c.readfrom_mem(address, 0x00, 1)[0] != 0xF0:
            raise OSError("VL53L5CX not found")

    def zones_mm(self):
        """64 distances in millimetres, row by row."""
        raw = self.i2c.readfrom_mem(self.address, 0x10, 128)
        return [raw[2 * i] | (raw[2 * i + 1] << 8) for i in range(64)]

    def distance_cm(self):
        """Median of the four centre zones, in centimetres."""
        z = self.zones_mm()
        centre = sorted([z[27], z[28], z[35], z[36]])
        return (centre[1] + centre[2]) / 2 / 10
