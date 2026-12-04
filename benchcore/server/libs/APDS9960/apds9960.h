// BenchCore sim of the APDS-9960 gesture/proximity sensor, register-lite: ID reg 0x92 (0xAB), proximity reg 0x9C,
// gesture code reg 0xAF (the real FIFO-based gesture engine is not modelled; the app supplies the decoded code).
#pragma once
#include "Arduino.h"
#include "Wire.h"
class APDS9960 {
 public:
  bool begin(uint8_t addr = 0x39);
  int gesture();            // 0 none,1 up,2 down,3 left,4 right,5 near,6 far; -1 on bus error
  String gestureName();
  int proximity();          // 0..255; -1 on bus error
 private:
  bool readReg(uint8_t reg, uint8_t &v);
  uint8_t addr_ = 0x39;
};
