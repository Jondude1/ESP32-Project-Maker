# ESP32 Project Maker - PCA9685 16-channel PWM driver shim (runs on REAL MicroPython).
# The PCA9685 is an I2C chip with 16 PWM channels; each channel is described by two 12-bit
# numbers: the tick where the pulse turns ON and the tick where it turns OFF, out of 4096 ticks
# per period. The chip's own clock is 25 MHz and PRESCALE divides it down to set the period.
import utime

_MODE1 = 0x00
_LED0_ON_L = 0x06
_PRESCALE = 0xFE


class PCA9685:
    def __init__(self, i2c, address=0x40):
        self.i2c = i2c
        self.address = address
        self._write(_MODE1, 0x20)  # awake, with register auto-increment ON
        self._freq = 200

    # Tiny helpers: every register access is "write the register number, then the data".
    def _write(self, reg, value):
        self.i2c.writeto(self.address, bytes([reg, value]))

    def _read(self, reg):
        return self.i2c.readfrom_mem(self.address, reg, 1)[0]

    def freq(self, freq=None):
        """Get or set the PWM frequency in Hz. Servos want 50 Hz (a 20 ms period)."""
        if freq is None:
            return self._freq
        # prescale = 25 MHz / (4096 ticks * freq) - 1. The chip must sleep while PRESCALE changes.
        prescale = int(round(25000000.0 / (4096 * freq)) - 1)
        prescale = max(3, min(255, prescale))
        old = self._read(_MODE1)
        self._write(_MODE1, (old & 0x7F) | 0x10)  # sleep
        self._write(_PRESCALE, prescale)
        self._write(_MODE1, old)  # wake
        utime.sleep_ms(5)
        self._write(_MODE1, old | 0xA0)  # restart + auto-increment
        self._freq = freq

    def pwm(self, channel, on, off):
        """Set the raw ON and OFF ticks (0..4095) of a channel in one burst write."""
        base = _LED0_ON_L + 4 * channel
        self.i2c.writeto(
            self.address,
            bytes([base, on & 0xFF, (on >> 8) & 0x0F, off & 0xFF, (off >> 8) & 0x0F]),
        )

    def duty(self, channel, value):
        """Convenience: a pulse that starts at tick 0 and is `value` ticks (0..4095) wide."""
        value = max(0, min(4095, int(value)))
        if value == 0:
            self.pwm(channel, 0, 0x1000)  # full-OFF bit
        elif value >= 4095:
            self.pwm(channel, 0x1000, 0)  # full-ON bit
        else:
            self.pwm(channel, 0, value)


class Servo:
    """A hobby servo on a PCA9685 channel. Angle 0..180 maps to a pulse of min_us..max_us."""

    def __init__(self, pca, channel, min_us=500, max_us=2500):
        self.pca = pca
        self.channel = channel
        self.min_us = min_us
        self.max_us = max_us
        if pca.freq() != 50:
            pca.freq(50)

    def write_us(self, us):
        # One tick is period/4096; at 50 Hz the period is 20000 us.
        ticks = int(us * 4096 * self.pca.freq() / 1000000)
        self.pca.pwm(self.channel, 0, ticks)

    def angle(self, deg):
        deg = max(0, min(180, deg))
        self.write_us(self.min_us + (self.max_us - self.min_us) * deg / 180)

    def off(self):
        """Stop sending pulses (the servo goes limp)."""
        self.pca.pwm(self.channel, 0, 0x1000)
