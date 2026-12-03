#include "Adafruit_NeoPixel.h"

Adafruit_NeoPixel::Adafruit_NeoPixel(uint16_t n, int16_t pin, uint16_t) : n_(n > 1024 ? 1024 : n), pin_(pin), px_((size_t)(n > 1024 ? 1024 : n) * 3, 0) {}

void Adafruit_NeoPixel::setPixelColor(uint16_t n, uint8_t r, uint8_t g, uint8_t b) {
  if (n >= n_) return;
  px_[n * 3] = r; px_[n * 3 + 1] = g; px_[n * 3 + 2] = b;
}

uint32_t Adafruit_NeoPixel::getPixelColor(uint16_t n) const {
  if (n >= n_) return 0;
  return Color(px_[n * 3], px_[n * 3 + 1], px_[n * 3 + 2]);
}

void Adafruit_NeoPixel::fill(uint32_t c, uint16_t first, uint16_t count) {
  if (first >= n_) return;
  uint16_t end = count == 0 ? n_ : (first + count > n_ ? n_ : first + count);
  for (uint16_t i = first; i < end; i++) setPixelColor(i, c);
}

void Adafruit_NeoPixel::show() {
  std::vector<uint8_t> out(px_);
  if (brightness_ != 255) {
    uint16_t scale = brightness_ + 1;
    for (auto &v : out) v = (uint8_t)((v * scale) >> 8);
  }
  bc::neoPixel(pin_, out.data(), n_);
}

uint32_t Adafruit_NeoPixel::ColorHSV(uint16_t hue, uint8_t sat, uint8_t val) {
  uint8_t r, g, b;
  hue = (hue * 1530L + 32768) / 65536;
  if (hue < 510) { b = 0; if (hue < 255) { r = 255; g = hue; } else { r = 510 - hue; g = 255; } }
  else if (hue < 1020) { r = 0; if (hue < 765) { g = 255; b = hue - 510; } else { g = 1020 - hue; b = 255; } }
  else if (hue < 1530) { g = 0; if (hue < 1275) { r = hue - 1020; b = 255; } else { r = 255; b = 1530 - hue; } }
  else { r = 255; g = 0; b = 0; }
  uint32_t v1 = 1 + val, s1 = 1 + sat, s2 = 255 - sat;
  return ((((((r * s1) >> 8) + s2) * v1) & 0xff00) << 8) | (((((g * s1) >> 8) + s2) * v1) & 0xff00) | (((((b * s1) >> 8) + s2) * v1) >> 8);
}
