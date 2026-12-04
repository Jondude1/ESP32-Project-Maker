# ESP32 Project Maker - APDS-9960 gesture + proximity shim (runs on REAL MicroPython).
# Register-lite: only the ID (0x92), proximity (0x9C) and gesture (0xAF) registers are modelled.
# The configuration registers a real driver would set up first are not needed here.

_GESTURES = ("none", "up", "down", "left", "right", "near", "far")


class APDS9960:
    def __init__(self, i2c, address=0x39):
        self.i2c = i2c
        self.address = address
        if self.i2c.readfrom_mem(address, 0x92, 1)[0] != 0xAB:
            raise OSError("APDS-9960 not found")

    def gesture(self):
        """One of 'none', 'up', 'down', 'left', 'right', 'near', 'far'."""
        code = self.i2c.readfrom_mem(self.address, 0xAF, 1)[0]
        return _GESTURES[code] if code < len(_GESTURES) else "none"

    def proximity(self):
        """0 (far) .. 255 (touching)."""
        return self.i2c.readfrom_mem(self.address, 0x9C, 1)[0]
