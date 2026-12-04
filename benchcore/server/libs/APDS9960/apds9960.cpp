#include "apds9960.h"
bool APDS9960::readReg(uint8_t reg, uint8_t &v) {
  Wire.beginTransmission(addr_);
  Wire.write(reg);
  Wire.endTransmission();
  if (Wire.requestFrom(addr_, (uint8_t)1) != 1) return false;
  v = (uint8_t)Wire.read();
  return true;
}
bool APDS9960::begin(uint8_t addr) {
  addr_ = addr;
  uint8_t id = 0;
  return readReg(0x92, id) && id == 0xAB;
}
int APDS9960::gesture() { uint8_t v; return readReg(0xAF, v) ? v : -1; }
String APDS9960::gestureName() {
  switch (gesture()) {
    case 1: return String("up");
    case 2: return String("down");
    case 3: return String("left");
    case 4: return String("right");
    case 5: return String("near");
    case 6: return String("far");
    default: return String("none");
  }
}
int APDS9960::proximity() { uint8_t v; return readReg(0x9C, v) ? v : -1; }
