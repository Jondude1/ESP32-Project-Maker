# Adafruit_GFX (BenchCore shim)
Implemented: drawPixel (pure virtual, supplied by the driver), fillRect, fillScreen, drawFastH/VLine, drawLine,
drawRect, drawCircle, fillCircle, drawBitmap (1bpp, with/without bg), drawChar, setCursor, setTextSize,
setTextColor (1 and 2 arg), setTextWrap, write/print/println (via Print), width(), height().
Not implemented: triangles, round rects, custom fonts (GFXfont), getTextBounds, setRotation (see drivers),
Adafruit_GFX_Button, canvas classes. Font: classic 5x7 for ASCII 32..126 only (public-domain data, as in Adafruit's glcdfont.c).
