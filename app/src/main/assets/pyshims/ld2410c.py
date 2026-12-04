# ESP32 Project Maker - LD2410C mmWave presence shim (runs on REAL MicroPython).
# The real sensor streams binary frames over UART; the simulator answers directly from the
# virtual bench. The pins are the BOARD's TX/RX GPIO numbers (the ones wired to the sensor's
# RX and TX), e.g. LD2410C(tx=17, rx=18).
import _bench


class LD2410C:
    def __init__(self, tx, rx):
        self.tx = tx._id if hasattr(tx, "_id") else int(tx)
        self.rx = rx._id if hasattr(rx, "_id") else int(rx)

    def _read(self):
        return _bench.ld2410Read(self.tx, self.rx)

    def presence(self):
        return self._read()[0] > 0.5

    def distance_cm(self):
        return self._read()[1]
