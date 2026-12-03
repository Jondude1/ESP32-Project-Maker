# Adafruit_NeoPixel (BenchCore shim)
Implemented: (n, pin, type), begin, show, setPixelColor (r,g,b / r,g,b,w / uint32), fill, clear, setBrightness,
getBrightness, numPixels, getPixelColor, Color, ColorHSV, gamma32 (identity). show() emits one neoPixel event with
[R,G,B] per LED. The colour-order flag (NEO_GRB...) is accepted but irrelevant: colours are always passed in R,G,B.
Brightness is applied at show() (upstream applies it at setPixelColor), so getPixelColor returns unscaled values. Max 1024 LEDs.
Not implemented: RGBW white channel, 400 kHz timing, rainbow()/sine8/gamma tables.
