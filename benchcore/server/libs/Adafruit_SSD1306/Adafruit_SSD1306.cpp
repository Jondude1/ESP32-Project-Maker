#include "Adafruit_SSD1306.h"

Adafruit_SSD1306::Adafruit_SSD1306(uint8_t w, uint8_t h, TwoWire *twi, int8_t rst_pin)
    : Adafruit_GFX(w, h), wire_(twi), rst_(rst_pin), w_(w), h_(h) {
  memset(buffer_, 0, sizeof buffer_);
}

void Adafruit_SSD1306::ssd1306_command(uint8_t c) {
  wire_->beginTransmission(addr_);
  wire_->write((uint8_t)0x00);
  wire_->write(c);
  wire_->endTransmission();
}

bool Adafruit_SSD1306::begin(uint8_t vcs, uint8_t addr, bool reset, bool) {
  if (w_ > 128 || h_ > 64 || (h_ != 32 && h_ != 64)) return false;  // panel sizes the app's device models: 128x64 / 128x32
  vcc_ = vcs;
  addr_ = addr ? addr : 0x3C;
  if (reset && rst_ >= 0) {
    pinMode(rst_, OUTPUT);
    digitalWrite(rst_, HIGH); delay(1);
    digitalWrite(rst_, LOW); delay(10);
    digitalWrite(rst_, HIGH);
  }
  memset(buffer_, 0, sizeof buffer_);
  static const uint8_t pre[] = {0xAE, 0xD5, 0x80, 0xA8};
  for (uint8_t c : pre) ssd1306_command(c);
  ssd1306_command(h_ - 1);
  ssd1306_command(0xD3); ssd1306_command(0x00);
  ssd1306_command(0x40 | 0x00);
  ssd1306_command(0x8D); ssd1306_command(vcc_ == SSD1306_EXTERNALVCC ? 0x10 : 0x14);
  ssd1306_command(0x20); ssd1306_command(0x00);  // horizontal addressing
  ssd1306_command(0xA0 | 0x01);
  ssd1306_command(0xC8);
  ssd1306_command(0xDA); ssd1306_command(h_ == 32 ? 0x02 : 0x12);
  ssd1306_command(0x81); ssd1306_command(h_ == 32 ? 0x8F : (vcc_ == SSD1306_EXTERNALVCC ? 0x9F : 0xCF));
  ssd1306_command(0xD9); ssd1306_command(vcc_ == SSD1306_EXTERNALVCC ? 0x22 : 0xF1);
  ssd1306_command(0xDB); ssd1306_command(0x40);
  ssd1306_command(0xA4);
  ssd1306_command(0xA6);
  ssd1306_command(0x2E);
  ssd1306_command(0xAF);
  return true;
}

void Adafruit_SSD1306::display() {
  ssd1306_command(0x22); ssd1306_command(0); ssd1306_command(0xFF);
  ssd1306_command(0x21); ssd1306_command(0); ssd1306_command(w_ - 1);
  uint16_t count = (uint16_t)w_ * ((h_ + 7) / 8);
  const uint8_t *p = buffer_;
  while (count) {
    wire_->beginTransmission(addr_);
    wire_->write((uint8_t)0x40);
    for (uint8_t i = 0; i < 16 && count; i++, count--) wire_->write(*p++);
    wire_->endTransmission();
  }
}

void Adafruit_SSD1306::clearDisplay() { memset(buffer_, 0, (size_t)w_ * ((h_ + 7) / 8)); }
void Adafruit_SSD1306::invertDisplay(bool i) { ssd1306_command(i ? 0xA7 : 0xA6); }
void Adafruit_SSD1306::dim(bool d) {
  ssd1306_command(0x81);
  ssd1306_command(d ? 0 : (vcc_ == SSD1306_EXTERNALVCC ? 0x9F : 0xCF));
}

void Adafruit_SSD1306::setRotation(uint8_t r) {
  rotation = r & 3;
  if (rotation & 1) { _width = HEIGHT; _height = WIDTH; } else { _width = WIDTH; _height = HEIGHT; }
}

void Adafruit_SSD1306::rawPixel(int16_t x, int16_t y, uint16_t color) {
  uint8_t &b = buffer_[x + (y / 8) * WIDTH];
  uint8_t m = 1 << (y & 7);
  if (color == SSD1306_WHITE) b |= m; else if (color == SSD1306_BLACK) b &= ~m; else b ^= m;
}

void Adafruit_SSD1306::drawPixel(int16_t x, int16_t y, uint16_t color) {
  if (x < 0 || y < 0 || x >= _width || y >= _height) return;
  int16_t t;
  switch (rotation) {
    case 1: t = x; x = WIDTH - 1 - y; y = t; break;
    case 2: x = WIDTH - 1 - x; y = HEIGHT - 1 - y; break;
    case 3: t = x; x = y; y = HEIGHT - 1 - t; break;
  }
  rawPixel(x, y, color);
}

void Adafruit_SSD1306::fillRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t color) {
  for (int16_t j = y; j < y + h; j++)
    for (int16_t i = x; i < x + w; i++) drawPixel(i, j, color);
}
