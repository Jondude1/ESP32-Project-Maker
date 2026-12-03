# Adafruit_SSD1306 (BenchCore shim) - I2C only
Implemented: constructor (w, h, &Wire, rst), begin(SSD1306_SWITCHCAPVCC|EXTERNALVCC, addr), clearDisplay, display,
drawPixel, fillRect + all Adafruit_GFX drawing/text, invertDisplay, dim, setRotation, getBuffer, ssd1306_command,
SSD1306_WHITE/BLACK/INVERSE. Sizes: 128x64 and 128x32. I2C stream shape matches upstream (0x00 command
transactions; 0x22/0x21 window then the buffer in 16-byte 0x40 data transactions).
Not implemented: SPI variants, hardware scrolling (stubs), drawBitmap acceleration. Display data is sent only on display().
