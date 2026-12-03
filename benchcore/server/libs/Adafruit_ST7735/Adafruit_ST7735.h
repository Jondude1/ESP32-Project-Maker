// BenchCore shim of Adafruit_ST7735 (hardware-SPI path). DC/CS/RST are driven with digitalWrite; pixel
// data goes out via SPI. The panel the app models is 160 wide x 128 tall (landscape), so width()/height()
// are 160/128 regardless of setRotation().
#pragma once
#include "Adafruit_GFX.h"
#include "SPI.h"

#define INITR_GREENTAB 0x00
#define INITR_REDTAB 0x01
#define INITR_BLACKTAB 0x02
#define INITR_18GREENTAB INITR_GREENTAB
#define INITR_18REDTAB INITR_REDTAB
#define INITR_18BLACKTAB INITR_BLACKTAB
#define INITR_144GREENTAB 0x01
#define INITR_MINI160x80 0x04

#define ST77XX_BLACK 0x0000
#define ST77XX_WHITE 0xFFFF
#define ST77XX_RED 0xF800
#define ST77XX_GREEN 0x07E0
#define ST77XX_BLUE 0x001F
#define ST77XX_CYAN 0x07FF
#define ST77XX_MAGENTA 0xF81F
#define ST77XX_YELLOW 0xFFE0
#define ST77XX_ORANGE 0xFC00
#define ST7735_BLACK ST77XX_BLACK
#define ST7735_WHITE ST77XX_WHITE
#define ST7735_RED ST77XX_RED
#define ST7735_GREEN ST77XX_GREEN
#define ST7735_BLUE ST77XX_BLUE
#define ST7735_CYAN ST77XX_CYAN
#define ST7735_MAGENTA ST77XX_MAGENTA
#define ST7735_YELLOW ST77XX_YELLOW
#define ST7735_ORANGE ST77XX_ORANGE

class Adafruit_ST7735 : public Adafruit_GFX {
 public:
  Adafruit_ST7735(int8_t cs, int8_t dc, int8_t rst);
  Adafruit_ST7735(int8_t cs, int8_t dc, int8_t mosi, int8_t sclk, int8_t rst);  // software-SPI pins accepted, hardware SPI used
  void initR(uint8_t options = INITR_GREENTAB);
  void setRotation(uint8_t r) { rotation = r & 3; }
  void setAddrWindow(uint8_t x0, uint8_t y0, uint8_t x1, uint8_t y1);
  void drawPixel(int16_t x, int16_t y, uint16_t color) override;
  void fillRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t color) override;
  void drawFastHLine(int16_t x, int16_t y, int16_t w, uint16_t color) override { fillRect(x, y, w, 1, color); }
  void drawFastVLine(int16_t x, int16_t y, int16_t h, uint16_t color) override { fillRect(x, y, 1, h, color); }
  void invertDisplay(bool i);
 private:
  int8_t cs_, dc_, rst_;
  void cmd(uint8_t c);
  void data(const uint8_t *d, size_t n);
  void data8(uint8_t b) { data(&b, 1); }
  void window(int16_t x0, int16_t y0, int16_t x1, int16_t y1);
  void ramwr();
  void select(bool on) { if (cs_ >= 0) digitalWrite(cs_, on ? LOW : HIGH); }
};
