# ESP32 Project Maker - INMP441 I2S microphone shim (runs on REAL MicroPython).
# The simulator models sound LEVEL only (the World "Sound level" slider), not audio samples.
# sd_pin is the board GPIO wired to the mic's SD (data) pin.
import _bench


class Mic:
    def __init__(self, sd_pin):
        self.sd_pin = sd_pin._id if hasattr(sd_pin, "_id") else int(sd_pin)

    def level(self):
        """Loudness 0..100."""
        return _bench.micLevel(self.sd_pin)
