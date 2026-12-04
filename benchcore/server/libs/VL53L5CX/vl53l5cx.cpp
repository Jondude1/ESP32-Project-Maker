#include "vl53l5cx.h"
bool VL53L5CX::readReg(uint8_t reg, uint8_t *buf, uint8_t n) {
  w_->beginTransmission(addr_);
  w_->write(reg);
  w_->endTransmission();
  if (w_->requestFrom(addr_, n) != n) return false;
  for (uint8_t i = 0; i < n; i++) buf[i] = (uint8_t)w_->read();
  return true;
}
bool VL53L5CX::begin(TwoWire &w, uint8_t addr) {
  w_ = &w; addr_ = addr;
  uint8_t id = 0;
  return readReg(0x00, &id, 1) && id == 0xF0;
}
bool VL53L5CX::getZones(uint16_t zones[64]) {
  if (!w_) return false;
  uint8_t b[128];
  if (!readReg(0x10, b, 128)) return false;
  for (int i = 0; i < 64; i++) zones[i] = (uint16_t)(b[2 * i] | (b[2 * i + 1] << 8));
  return true;
}
float VL53L5CX::getCentreDistanceCm() {
  uint16_t z[64];
  if (!getZones(z)) return -1;
  uint16_t c[4] = {z[27], z[28], z[35], z[36]};
  for (int i = 0; i < 4; i++)
    for (int j = i + 1; j < 4; j++)
      if (c[j] < c[i]) { uint16_t t = c[i]; c[i] = c[j]; c[j] = t; }
  return ((c[1] + c[2]) / 2.0f) / 10.0f;
}
