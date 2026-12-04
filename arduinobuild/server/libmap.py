"""App/BenchCore library name -> Arduino Library Manager name (None = core, no install)."""

LIBRARY_MAP = {
    "Adafruit GFX Library": "Adafruit GFX Library",
    "Adafruit SSD1306": "Adafruit SSD1306",
    "Adafruit ST7735 and ST7789 Library": "Adafruit ST7735 and ST7789 Library",
    "DHT sensor library": "DHT sensor library",
    "Adafruit NeoPixel": "Adafruit NeoPixel",
    "Adafruit PCA9685": "Adafruit PWM Servo Driver Library",
    "Servo": "ESP32Servo",
    "VL53L5CX": "STM32duino VL53L5CX",
    "APDS9960": "Adafruit APDS9960 Library",
    "Serial": None,
    "Wire": None,
    "SPI": None,
}

CHIP_FQBN = {
    "esp32": "esp32:esp32:esp32",
    "esp32s3": "esp32:esp32:esp32s3",
    "esp32s2": "esp32:esp32:esp32s2",
    "esp32c3": "esp32:esp32:esp32c3",
    "esp32c6": "esp32:esp32:esp32c6",
    "esp32h2": "esp32:esp32:esp32h2",
}

BOOTLOADER_ADDRESS = {"esp32": 0x1000}  # every other chip: 0x0
