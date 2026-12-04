// BenchCore shim of Adafruit_PWMServoDriver (PCA9685 16-channel PWM/servo driver). Emits the real register
// protocol over Wire: MODE1 0x00, PRESCALE 0xFE, LEDn_ON_L = 0x06 + 4*n (ON_L, ON_H, OFF_L, OFF_H).
#pragma once
#include "Arduino.h"
#include "Wire.h"
class Adafruit_PWMServoDriver {
 public:
  Adafruit_PWMServoDriver(uint8_t addr = 0x40, TwoWire &i2c = Wire) : addr_(addr), i2c_(&i2c) {}
  bool begin(uint8_t prescale = 0);
  void reset();
  void setPWMFreq(float freq);
  uint8_t setPWM(uint8_t ch, uint16_t on, uint16_t off);
  void setPin(uint8_t ch, uint16_t value, bool invert = false);
  uint16_t getPWM(uint8_t ch);  // returns the OFF count read back via requestFrom (0 on bus error)
  void writeMicroseconds(uint8_t ch, uint16_t us);
 private:
  void write8(uint8_t reg, uint8_t val);
  uint8_t addr_;
  TwoWire *i2c_;
  float freq_ = 50;
};
