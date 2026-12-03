// BenchCore shim of Adafruit_NeoPixel: show() sends the colours to the app (RGB order) as one neoPixel event.
#pragma once
#include "Arduino.h"
#include <vector>
#define NEO_RGB 0x06
#define NEO_RBG 0x09
#define NEO_GRB 0x52
#define NEO_GBR 0x61
#define NEO_BRG 0x18
#define NEO_BGR 0x24
#define NEO_RGBW 0xA6
#define NEO_GRBW 0xD2
#define NEO_KHZ400 0x0100
#define NEO_KHZ800 0x0000
typedef uint8_t neoPixelType;
typedef uint16_t neoPixelFreq;

class Adafruit_NeoPixel {
 public:
  Adafruit_NeoPixel(uint16_t n, int16_t pin = 6, uint16_t type = NEO_GRB + NEO_KHZ800);
  void begin() {}
  void show();
  bool canShow() { return true; }
  void setPin(int16_t p) { pin_ = p; }
  void setPixelColor(uint16_t n, uint8_t r, uint8_t g, uint8_t b);
  void setPixelColor(uint16_t n, uint8_t r, uint8_t g, uint8_t b, uint8_t w) { setPixelColor(n, r, g, b); }
  void setPixelColor(uint16_t n, uint32_t c) { setPixelColor(n, (uint8_t)(c >> 16), (uint8_t)(c >> 8), (uint8_t)c); }
  void fill(uint32_t c = 0, uint16_t first = 0, uint16_t count = 0);
  void clear() { fill(0); }
  void setBrightness(uint8_t b) { brightness_ = b; }
  uint8_t getBrightness() const { return brightness_; }
  uint16_t numPixels() const { return n_; }
  uint32_t getPixelColor(uint16_t n) const;
  static uint32_t Color(uint8_t r, uint8_t g, uint8_t b) { return ((uint32_t)r << 16) | ((uint32_t)g << 8) | b; }
  static uint32_t Color(uint8_t r, uint8_t g, uint8_t b, uint8_t w) { return ((uint32_t)w << 24) | Color(r, g, b); }
  static uint32_t ColorHSV(uint16_t hue, uint8_t sat = 255, uint8_t val = 255);
  static uint32_t gamma32(uint32_t x) { return x; }
 private:
  uint16_t n_;
  int16_t pin_;
  uint8_t brightness_ = 255;
  std::vector<uint8_t> px_;  // 3 bytes per LED, R,G,B, unscaled
};
