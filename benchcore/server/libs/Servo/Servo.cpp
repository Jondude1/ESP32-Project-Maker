#include "Servo.h"
uint8_t Servo::attach(int pin, int minUs, int maxUs) {
  pin_ = pin; minUs_ = minUs; maxUs_ = maxUs; attached_ = true;
  return (uint8_t)pin;
}
void Servo::write(int angleDeg) {
  if (angleDeg < 0) angleDeg = 0;
  if (angleDeg > 180) angleDeg = 180;
  angle_ = angleDeg;
  writeMicroseconds(minUs_ + (int)((long)(maxUs_ - minUs_) * angleDeg / 180));
  angle_ = angleDeg;
}
void Servo::writeMicroseconds(int us) {
  if (!attached_) return;
  if (us < minUs_) us = minUs_;
  if (us > maxUs_) us = maxUs_;
  us_ = us;
  angle_ = (int)((long)(us - minUs_) * 180 / (maxUs_ > minUs_ ? maxUs_ - minUs_ : 1));
  benchServoPulse((uint8_t)pin_, us);
}
