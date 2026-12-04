# Servo (BenchCore shim, ESP32Servo-style subset)
Implemented: attach(pin) / attach(pin, minUs, maxUs), detach, attached, write(angle), writeMicroseconds, read,
readMicroseconds. write() maps 0..180 over [minUs, maxUs] (default 500/2500) and emits a servoPulse event.
Not implemented: multi-timer/channel allocation, PWM period configuration.
