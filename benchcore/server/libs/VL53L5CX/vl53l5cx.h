// BenchCore sim of the VL53L5CX 8x8 multizone ToF sensor. REGISTER-LITE MODEL: this is NOT the ST ULD firmware
// protocol (which uploads ~80 KB of firmware over 16-bit register addresses). The sim exposes a simple I2C
// register image: reg 0x00 = device ID (0xF0), reg 0x10.. = 64 little-endian uint16 zone distances in mm
// (128 bytes). The app answers i2cRead for the chosen address from that image.
#pragma once
#include "Arduino.h"
#include "Wire.h"
class VL53L5CX {
 public:
  bool begin(TwoWire &w = Wire, uint8_t addr = 0x29);
  bool getZones(uint16_t zones[64]);   // distances in mm; false on bus error
  float getCentreDistanceCm();         // median of the centre 4 zones (27,28,35,36) / 10; -1 on error
 private:
  bool readReg(uint8_t reg, uint8_t *buf, uint8_t n);
  TwoWire *w_ = nullptr;
  uint8_t addr_ = 0x29;
};
