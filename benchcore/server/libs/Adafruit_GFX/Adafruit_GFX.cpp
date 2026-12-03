#include "Adafruit_GFX.h"
#include "glcdfont.h"

void Adafruit_GFX::fillRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t color) {
  for (int16_t j = y; j < y + h; j++)
    for (int16_t i = x; i < x + w; i++) drawPixel(i, j, color);
}

void Adafruit_GFX::drawLine(int16_t x0, int16_t y0, int16_t x1, int16_t y1, uint16_t color) {
  int16_t steep = abs(y1 - y0) > abs(x1 - x0);
  if (steep) { int16_t t = x0; x0 = y0; y0 = t; t = x1; x1 = y1; y1 = t; }
  if (x0 > x1) { int16_t t = x0; x0 = x1; x1 = t; t = y0; y0 = y1; y1 = t; }
  int16_t dx = x1 - x0, dy = abs(y1 - y0), err = dx / 2, ystep = y0 < y1 ? 1 : -1;
  for (; x0 <= x1; x0++) {
    if (steep) drawPixel(y0, x0, color); else drawPixel(x0, y0, color);
    err -= dy;
    if (err < 0) { y0 += ystep; err += dx; }
  }
}

void Adafruit_GFX::drawRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t color) {
  drawFastHLine(x, y, w, color);
  drawFastHLine(x, y + h - 1, w, color);
  drawFastVLine(x, y, h, color);
  drawFastVLine(x + w - 1, y, h, color);
}

void Adafruit_GFX::drawCircle(int16_t x0, int16_t y0, int16_t r, uint16_t color) {
  int16_t f = 1 - r, ddx = 1, ddy = -2 * r, x = 0, y = r;
  drawPixel(x0, y0 + r, color); drawPixel(x0, y0 - r, color);
  drawPixel(x0 + r, y0, color); drawPixel(x0 - r, y0, color);
  while (x < y) {
    if (f >= 0) { y--; ddy += 2; f += ddy; }
    x++; ddx += 2; f += ddx;
    drawPixel(x0 + x, y0 + y, color); drawPixel(x0 - x, y0 + y, color);
    drawPixel(x0 + x, y0 - y, color); drawPixel(x0 - x, y0 - y, color);
    drawPixel(x0 + y, y0 + x, color); drawPixel(x0 - y, y0 + x, color);
    drawPixel(x0 + y, y0 - x, color); drawPixel(x0 - y, y0 - x, color);
  }
}

void Adafruit_GFX::fillCircle(int16_t x0, int16_t y0, int16_t r, uint16_t color) {
  for (int16_t dy = -r; dy <= r; dy++) {
    int16_t dx = (int16_t)sqrt((double)r * r - (double)dy * dy);
    drawFastHLine(x0 - dx, y0 + dy, 2 * dx + 1, color);
  }
}

void Adafruit_GFX::drawBitmap(int16_t x, int16_t y, const uint8_t bitmap[], int16_t w, int16_t h, uint16_t color) {
  int16_t byteWidth = (w + 7) / 8;
  for (int16_t j = 0; j < h; j++)
    for (int16_t i = 0; i < w; i++)
      if (pgm_read_byte(&bitmap[j * byteWidth + i / 8]) & (128 >> (i & 7))) drawPixel(x + i, y + j, color);
}

void Adafruit_GFX::drawBitmap(int16_t x, int16_t y, const uint8_t bitmap[], int16_t w, int16_t h, uint16_t color, uint16_t bg) {
  int16_t byteWidth = (w + 7) / 8;
  for (int16_t j = 0; j < h; j++)
    for (int16_t i = 0; i < w; i++)
      drawPixel(x + i, y + j, (pgm_read_byte(&bitmap[j * byteWidth + i / 8]) & (128 >> (i & 7))) ? color : bg);
}

// Classic 5x7 font in a 6x8 cell. Vertical runs of set (or, with an opaque background, clear) pixels are
// drawn with one fillRect each so a TFT driver can push a window instead of one pixel at a time.
void Adafruit_GFX::drawChar(int16_t x, int16_t y, unsigned char c, uint16_t color, uint16_t bg, uint8_t size) {
  if (x >= _width || y >= _height || x + 6 * size - 1 < 0 || y + 8 * size - 1 < 0) return;
  bool opaque = bg != color;
  for (int8_t i = 0; i < 6; i++) {
    uint8_t line = i < 5 ? pgm_read_byte(&font[c * 5 + i]) : 0;
    int8_t j = 0;
    while (j < 8) {
      bool on = line & (1 << j);
      int8_t k = j;
      while (k < 8 && (bool)(line & (1 << k)) == on) k++;
      if (on || opaque) fillRect(x + i * size, y + j * size, size, (k - j) * size, on ? color : bg);
      j = k;
    }
  }
}

size_t Adafruit_GFX::write(uint8_t c) {
  if (c == '\n') { cursor_x = 0; cursor_y += textsize * 8; }
  else if (c != '\r') {
    if (wrap && cursor_x + textsize * 6 > _width) { cursor_x = 0; cursor_y += textsize * 8; }
    drawChar(cursor_x, cursor_y, c, textcolor, textbgcolor, textsize);
    cursor_x += textsize * 6;
  }
  return 1;
}
