# ESP32 Project Maker - GPIO servo helper (runs on REAL MicroPython).
# A hobby servo wants a 50 Hz signal whose pulse width (0.5-2.5 ms) sets the angle.
# machine.PWM duty here is 0..1023, so the pulse is duty/1023 of the 20 ms period.
from machine import PWM


class Servo:
    def __init__(self, pin, freq=50, min_us=500, max_us=2500):
        self.freq = freq
        self.min_us = min_us
        self.max_us = max_us
        self.pwm = PWM(pin, freq=freq, duty=0)

    def write_us(self, us):
        period_us = 1000000 / self.freq
        self.pwm.duty(int(us / period_us * 1023))

    def angle(self, deg):
        deg = max(0, min(180, deg))
        self.write_us(self.min_us + (self.max_us - self.min_us) * deg / 180)

    def off(self):
        self.pwm.duty(0)
