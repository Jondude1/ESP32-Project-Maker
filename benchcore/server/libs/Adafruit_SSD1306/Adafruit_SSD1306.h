// BenchCore shim of Adafruit_SSD1306 (I2C only). Emits the same I2C byte stream shape as the upstream driver:
// each command is its own 0x00-control transaction, display() sends 0x22/0x21 window commands then the
// buffer in 16-byte 0x40-control data transactions.
#pragma once
#include "Adafruit_GFX.h"
#include "Wire.h"

#define SSD1306_BLACK 0
#define SSD1306_WHITE 1
#define SSD1306_INVERSE 2
#define SSD1306_SWITCHCAPVCC 0x02
#define SSD1306_EXTERNALVCC 0x01

class Adafruit_SSD1306 : public Adafruit_GFX {
 public:
  Adafruit_SSD1306(uint8_t w, uint8_t h, TwoWire *twi = &Wire, int8_t rst_pin = -1);
  bool begin(uint8_t vcs = SSD1306_SWITCHCAPVCC, uint8_t addr = 0x3C, bool reset = true, bool periphBegin = true);
  void display();
  void clearDisplay();
  void invertDisplay(bool i);
  void dim(bool dim);
  void drawPixel(int16_t x, int16_t y, uint16_t color) override;
  void fillRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t color) override;
  void drawFastHLine(int16_t x, int16_t y, int16_t w, uint16_t color) override { fillRect(x, y, w, 1, color); }
  void drawFastVLine(int16_t x, int16_t y, int16_t h, uint16_t color) override { fillRect(x, y, 1, h, color); }
  void setRotation(uint8_t r);
  void ssd1306_command(uint8_t c);
  void startscrollright(uint8_t, uint8_t) {}
  void stopscroll() {}
  uint8_t *getBuffer() { return buffer_; }
 private:
  TwoWire *wire_;
  int8_t rst_;
  uint8_t addr_ = 0x3C;
  uint8_t vcc_ = SSD1306_SWITCHCAPVCC;
  uint8_t w_, h_;
  uint8_t buffer_[128 * 8];
  void rawPixel(int16_t x, int16_t y, uint16_t color);
};
