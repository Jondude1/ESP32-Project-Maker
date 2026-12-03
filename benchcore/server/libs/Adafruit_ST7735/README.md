# Adafruit_ST7735 (BenchCore shim)
Implemented: constructors (cs,dc,rst) and (cs,dc,mosi,sclk,rst) [hardware SPI used either way], initR(any tab),
drawPixel, fillRect, fillScreen, drawFastH/VLine, setAddrWindow, invertDisplay + all Adafruit_GFX text/shapes,
INITR_* and ST77XX_*/ST7735_* colours. Emits SWRESET/SLPOUT/COLMOD/MADCTL/NORON/DISPON, CASET/RASET/RAMWR with DC
toggled via digitalWrite(dc) and CS via digitalWrite(cs). Panel is 160x128 landscape (what the app's St7735Device
models); setRotation() only records the value. Not implemented: initB/initG/initR variants' per-tab offsets,
setRotation geometry, pushColor, drawRGBBitmap, scrolling. Init delays are shortened (50 ms vs 150 ms).
