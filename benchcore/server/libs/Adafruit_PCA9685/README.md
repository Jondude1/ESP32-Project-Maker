# Adafruit PCA9685 (BenchCore shim of Adafruit_PWMServoDriver)
Implemented: constructor(addr=0x40, TwoWire&), begin, reset, setPWMFreq, setPWM, setPin(invert), getPWM (OFF count via
requestFrom read-back), writeMicroseconds (uses last setPWMFreq, default 50 Hz). Real register traffic over Wire.
Not implemented: oscillator-frequency calibration, output-mode/sleep/wakeup helpers.
