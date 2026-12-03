// BenchCore shim of Adafruit_GFX (API-compatible subset; see README.md in this folder).
#pragma once
#include "Arduino.h"

class Adafruit_GFX : public Print {
 public:
  Adafruit_GFX(int16_t w, int16_t h) : WIDTH(w), HEIGHT(h), _width(w), _height(h) {}
  virtual void drawPixel(int16_t x, int16_t y, uint16_t color) = 0;
  virtual void fillRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t color);
  virtual void fillScreen(uint16_t color) { fillRect(0, 0, _width, _height, color); }
  virtual void drawFastHLine(int16_t x, int16_t y, int16_t w, uint16_t color) { fillRect(x, y, w, 1, color); }
  virtual void drawFastVLine(int16_t x, int16_t y, int16_t h, uint16_t color) { fillRect(x, y, 1, h, color); }
  virtual void startWrite() {}
  virtual void endWrite() {}
  void drawLine(int16_t x0, int16_t y0, int16_t x1, int16_t y1, uint16_t color);
  void drawRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t color);
  void drawCircle(int16_t x0, int16_t y0, int16_t r, uint16_t color);
  void fillCircle(int16_t x0, int16_t y0, int16_t r, uint16_t color);
  void drawBitmap(int16_t x, int16_t y, const uint8_t bitmap[], int16_t w, int16_t h, uint16_t color);
  void drawBitmap(int16_t x, int16_t y, const uint8_t bitmap[], int16_t w, int16_t h, uint16_t color, uint16_t bg);
  void drawChar(int16_t x, int16_t y, unsigned char c, uint16_t color, uint16_t bg, uint8_t size);
  void setCursor(int16_t x, int16_t y) { cursor_x = x; cursor_y = y; }
  int16_t getCursorX() const { return cursor_x; }
  int16_t getCursorY() const { return cursor_y; }
  void setTextSize(uint8_t s) { textsize = s ? s : 1; }
  void setTextColor(uint16_t c) { textcolor = textbgcolor = c; }
  void setTextColor(uint16_t c, uint16_t bg) { textcolor = c; textbgcolor = bg; }
  void setTextWrap(bool w) { wrap = w; }
  using Print::write;
  size_t write(uint8_t c) override;
  int16_t width() const { return _width; }
  int16_t height() const { return _height; }
  uint8_t getRotation() const { return rotation; }
 protected:
  int16_t WIDTH, HEIGHT, _width, _height;
  int16_t cursor_x = 0, cursor_y = 0;
  uint16_t textcolor = 0xFFFF, textbgcolor = 0xFFFF;
  uint8_t textsize = 1, rotation = 0;
  bool wrap = true;
};
