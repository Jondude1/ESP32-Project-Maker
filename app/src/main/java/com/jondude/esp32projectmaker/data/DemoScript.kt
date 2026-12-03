package com.jondude.esp32projectmaker.data

/** The MicroPython example for [DemoProject]: LED on GPIO32, DHT22 on GPIO33, SSD1306 OLED on I2C (SDA 21 / SCL 22). */
object DemoScript {
    val MICROPYTHON: String = """
# Demo for the starter bench:
#   LED (through 220 ohm)  -> GPIO32
#   DHT22 DATA             -> GPIO33
#   SSD1306 OLED (I2C)     -> SDA GPIO21, SCL GPIO22
# Tip: drag the World sliders (temperature / humidity) while this runs.

# --- 1. Imports ---------------------------------------------------------
# machine = the hardware (pins, buses); utime = delays; dht and ssd1306 are device drivers.
import utime
import dht
import ssd1306
from machine import Pin, I2C

# --- 2. Set up the hardware ----------------------------------------------
led = Pin(32, Pin.OUT)              # GPIO32 as an output, drives the LED
sensor = dht.DHT22(Pin(33))         # the DHT22 data line is on GPIO33

# I2C bus 0 on the board's default pins. The OLED listens at address 0x3C.
i2c = I2C(0, scl=Pin(22), sda=Pin(21))
print("I2C devices found:", [hex(a) for a in i2c.scan()])

oled = ssd1306.SSD1306_I2C(128, 64, i2c)    # 128x64 pixel screen

# --- 3. Main loop: runs until you press Stop -----------------------------
count = 0
while True:
    # Blink: on for the first half of each cycle, off for the second.
    led.value(1)

    # Ask the sensor for a fresh reading, then read the two values.
    sensor.measure()
    temp = sensor.temperature()     # degrees C
    hum = sensor.humidity()         # percent relative humidity
    count += 1
    print("#%d  temperature=%.1f C  humidity=%.1f %%" % (count, temp, hum))

    # Draw on the OLED: clear, write text lines, then show() sends it to the screen.
    oled.fill(0)
    oled.text("ESP32 bench", 0, 0)
    oled.text("Temp: %.1f C" % temp, 0, 20)
    oled.text("Hum:  %.1f %%" % hum, 0, 32)
    oled.text("Reading #%d" % count, 0, 52)
    oled.show()

    utime.sleep_ms(1000)            # LED stays on for 1 s ...
    led.value(0)                    # ... then off for the other second
    utime.sleep_ms(1000)            # total loop time: 2 s
""".trimStart()
}
