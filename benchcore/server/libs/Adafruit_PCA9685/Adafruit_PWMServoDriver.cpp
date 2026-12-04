#include "Adafruit_PWMServoDriver.h"
#define MODE1 0x00
#define PRESCALE 0xFE
#define LED0_ON_L 0x06
void Adafruit_PWMServoDriver::write8(uint8_t reg, uint8_t val) {
  i2c_->beginTransmission(addr_);
  i2c_->write(reg);
  i2c_->write(val);
  i2c_->endTransmission();
}
void Adafruit_PWMServoDriver::reset() { write8(MODE1, 0x80); }
bool Adafruit_PWMServoDriver::begin(uint8_t prescale) {
  reset();
  write8(MODE1, 0x20);  // auto-increment, awake
  if (prescale) {
    // real driver: sleep, write prescale, wake
    write8(MODE1, 0x30); write8(PRESCALE, prescale); write8(MODE1, 0x20);
  } else {
    setPWMFreq(freq_);
  }
  return true;
}
void Adafruit_PWMServoDriver::setPWMFreq(float freq) {
  if (freq < 1) freq = 1;
  if (freq > 3500) freq = 3500;
  freq_ = freq;
  float prescaleval = ((25000000.0f / 4096.0f) / freq) - 1;
  if (prescaleval < 3) prescaleval = 3;
  if (prescaleval > 255) prescaleval = 255;
  uint8_t prescale = (uint8_t)(prescaleval + 0.5f);
  write8(MODE1, 0x30);  // sleep + auto-increment
  write8(PRESCALE, prescale);
  write8(MODE1, 0x20);  // wake
  delay(5);
  write8(MODE1, 0xA0);  // restart + auto-increment
}
uint8_t Adafruit_PWMServoDriver::setPWM(uint8_t ch, uint16_t on, uint16_t off) {
  i2c_->beginTransmission(addr_);
  i2c_->write(LED0_ON_L + 4 * ch);
  i2c_->write(on & 0xFF);
  i2c_->write(on >> 8);
  i2c_->write(off & 0xFF);
  i2c_->write(off >> 8);
  return i2c_->endTransmission();
}
void Adafruit_PWMServoDriver::setPin(uint8_t ch, uint16_t value, bool invert) {
  if (value > 4095) value = 4095;
  if (invert) {
    if (value == 0) setPWM(ch, 4096, 0);
    else if (value == 4095) setPWM(ch, 0, 4096);
    else setPWM(ch, 0, 4095 - value);
  } else {
    if (value == 4095) setPWM(ch, 4096, 0);
    else if (value == 0) setPWM(ch, 0, 4096);
    else setPWM(ch, 0, value);
  }
}
uint16_t Adafruit_PWMServoDriver::getPWM(uint8_t ch) {
  i2c_->beginTransmission(addr_);
  i2c_->write(LED0_ON_L + 4 * ch + 2);  // OFF_L
  i2c_->endTransmission();
  if (i2c_->requestFrom((uint8_t)addr_, (uint8_t)2) != 2) return 0;
  uint16_t lo = i2c_->read();
  uint16_t hi = i2c_->read();
  return (uint16_t)((hi << 8) | lo);
}
void Adafruit_PWMServoDriver::writeMicroseconds(uint8_t ch, uint16_t us) {
  double pulselength = 1000000.0 / freq_ / 4096.0;  // us per tick
  setPWM(ch, 0, (uint16_t)(us / pulselength));
}
