# ESP32 Project Maker - MicroPython `dht` shim (runs on REAL MicroPython).
# The real driver bit-bangs the DHT wire protocol in C; here measure() asks the virtual
# bench (BenchBridge.dhtRead) for the DHT wired to that GPIO and returns the simulated
# environment. Raises OSError if no DHT is wired to the pin, like a real timeout.
import _bench


class DHTBase:
    def __init__(self, pin):
        self.pin = pin
        self._t = 0.0
        self._h = 0.0
        self._measured = False

    def measure(self):
        t, h = _bench.dhtRead(self.pin._id)
        self._t, self._h, self._measured = self._conv(t, h)

    def _conv(self, t, h):
        return t, h, True

    def temperature(self):
        return self._t

    def humidity(self):
        return self._h


class DHT11(DHTBase):
    def _conv(self, t, h):
        return int(round(t)), int(round(h)), True


class DHT22(DHTBase):
    pass
