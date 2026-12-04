// BenchCore shim of Servo / ESP32Servo (subset). Pulses go out through benchServoPulse (the servoPulse event),
// the sim's precise servo channel - analogWrite's 0..255 duty at 1 kHz cannot express 500-2500 us pulses.
#pragma once
#include "Arduino.h"
class Servo {
 public:
  uint8_t attach(int pin) { return attach(pin, 500, 2500); }
  uint8_t attach(int pin, int minUs, int maxUs);
  void detach() { attached_ = false; }
  bool attached() const { return attached_; }
  void write(int angleDeg);
  void writeMicroseconds(int us);
  int read() const { return angle_; }
  int readMicroseconds() const { return us_; }
 private:
  bool attached_ = false;
  int pin_ = -1, minUs_ = 500, maxUs_ = 2500, angle_ = 0, us_ = 0;
};
