#include "Adafruit_ST7735.h"
#include <vector>

Adafruit_ST7735::Adafruit_ST7735(int8_t cs, int8_t dc, int8_t rst) : Adafruit_GFX(160, 128), cs_(cs), dc_(dc), rst_(rst) {}
Adafruit_ST7735::Adafruit_ST7735(int8_t cs, int8_t dc, int8_t, int8_t, int8_t rst) : Adafruit_GFX(160, 128), cs_(cs), dc_(dc), rst_(rst) {}

void Adafruit_ST7735::cmd(uint8_t c) { digitalWrite(dc_, LOW); SPI.write(c); }
void Adafruit_ST7735::data(const uint8_t *d, size_t n) { digitalWrite(dc_, HIGH); SPI.writeBytes(d, (uint32_t)n); }

void Adafruit_ST7735::initR(uint8_t) {
  if (cs_ >= 0) { pinMode(cs_, OUTPUT); digitalWrite(cs_, HIGH); }
  pinMode(dc_, OUTPUT);
  SPI.begin();
  if (rst_ >= 0) {
    pinMode(rst_, OUTPUT);
    digitalWrite(rst_, HIGH); delay(10);
    digitalWrite(rst_, LOW); delay(10);
    digitalWrite(rst_, HIGH); delay(10);
  }
  select(true);
  cmd(0x01); delay(50);          // SWRESET (upstream waits 150 ms; shortened)
  cmd(0x11); delay(50);          // SLPOUT
  cmd(0x3A); data8(0x05);        // COLMOD: 16-bit
  cmd(0x36); data8(0xC8);        // MADCTL (stored by the app device, rotation 0 only is modelled)
  cmd(0x13);                     // NORON
  cmd(0x29);                     // DISPON
  select(false);
}

void Adafruit_ST7735::window(int16_t x0, int16_t y0, int16_t x1, int16_t y1) {
  uint8_t c[4] = {(uint8_t)(x0 >> 8), (uint8_t)x0, (uint8_t)(x1 >> 8), (uint8_t)x1};
  cmd(0x2A); data(c, 4);
  uint8_t r[4] = {(uint8_t)(y0 >> 8), (uint8_t)y0, (uint8_t)(y1 >> 8), (uint8_t)y1};
  cmd(0x2B); data(r, 4);
}

void Adafruit_ST7735::ramwr() { cmd(0x2C); digitalWrite(dc_, HIGH); }

void Adafruit_ST7735::setAddrWindow(uint8_t x0, uint8_t y0, uint8_t x1, uint8_t y1) {
  select(true); window(x0, y0, x1, y1); ramwr(); select(false);
}

void Adafruit_ST7735::drawPixel(int16_t x, int16_t y, uint16_t color) {
  if (x < 0 || y < 0 || x >= _width || y >= _height) return;
  select(true);
  window(x, y, x, y);
  ramwr();
  uint8_t px[2] = {(uint8_t)(color >> 8), (uint8_t)color};
  SPI.writeBytes(px, 2);
  select(false);
}

void Adafruit_ST7735::fillRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t color) {
  if (x < 0) { w += x; x = 0; }
  if (y < 0) { h += y; y = 0; }
  if (x + w > _width) w = _width - x;
  if (y + h > _height) h = _height - y;
  if (w <= 0 || h <= 0) return;
  select(true);
  window(x, y, x + w - 1, y + h - 1);
  ramwr();
  size_t total = (size_t)w * h;
  std::vector<uint8_t> buf(std::min<size_t>(total, 512) * 2);
  for (size_t i = 0; i < buf.size(); i += 2) { buf[i] = (uint8_t)(color >> 8); buf[i + 1] = (uint8_t)color; }
  while (total) {
    size_t n = std::min<size_t>(total, buf.size() / 2);
    SPI.writeBytes(buf.data(), (uint32_t)(n * 2));
    total -= n;
  }
  select(false);
}

void Adafruit_ST7735::invertDisplay(bool i) { select(true); cmd(i ? 0x21 : 0x20); select(false); }
