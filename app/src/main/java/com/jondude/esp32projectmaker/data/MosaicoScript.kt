package com.jondude.esp32projectmaker.data

/** The MicroPython program prefilled into [MosaicoProject]. Pin map is in the MosaicoProject KDoc. */
object MosaicoScript {
    val MICROPYTHON: String = """
# MOSAICO - the modular ESP32-S3 demo.
# What it does, in bench terms:
#   * The touch display shows a home view: light %, motion, LED state (and your last tap).
#   * The light sensor (LDR) sets the colour of the NeoPixel LEDs.
#   * The motion sensor (PIR) flips the LEDs to a bright red alert and shows MOTION! on screen.
#   * A status line prints to the console once a second.
# Try it: press Run, then drag the World sliders (Light, Motion) or tap the screen.
#
# Wiring (ESP32-S3):  PIR OUT -> GPIO4      LDR divider -> GPIO1 (ADC)     NeoPixel DIN -> GPIO48
#   Display SPI: SCK 12, MOSI 11, CS 10, DC 9, RST 14      touch: T_CS 15, T_IRQ 16
#   Camera: SPI shares SCK/MOSI, MISO 13, CS 17; I2C SDA 8, SCL 18 (not used by this script)

# --- 1. Imports ---------------------------------------------------------
# machine = pins/buses, utime = delays, neopixel = LED strip driver, st7735 = display driver.
import utime
import neopixel
import st7735
from machine import Pin, ADC, SPI

# --- 2. Set up the hardware ----------------------------------------------
light = ADC(Pin(1))                       # LDR divider: bigger number = brighter room (0..4095)
pir = Pin(4, Pin.IN)                      # motion sensor: 1 while it sees movement
strip = neopixel.NeoPixel(Pin(48, Pin.OUT), 8)   # 8 WS2812 LEDs on one data wire

Pin(15, Pin.OUT).value(1)                 # touch chip-select: idle (not talking to the touch chip)
Pin(17, Pin.OUT).value(1)                 # camera chip-select: idle (camera is on the same SPI wires)

spi = SPI(1, baudrate=20000000, sck=Pin(12), mosi=Pin(11))
screen = st7735.ST7735(spi, cs=Pin(10, Pin.OUT), dc=Pin(9, Pin.OUT), rst=Pin(14, Pin.OUT))

# Colours for the screen (color565 packs red, green, blue into the screen's format).
BLACK = st7735.color565(0, 0, 0)
WHITE = st7735.color565(255, 255, 255)
CYAN = st7735.color565(0, 220, 255)
GREY = st7735.color565(150, 150, 150)
RED = st7735.color565(220, 30, 30)

# --- 3. Helpers -----------------------------------------------------------
def led_colour(percent):
    # Light -> LED colour. Dark room: bright warm glow. Dim room: medium soft white.
    # Bright room: dim blue (the LEDs are not needed, so they rest quietly).
    if percent < 35:
        return (255, 120, 20), "warm"
    if percent < 70:
        return (90, 90, 60), "soft"
    return (0, 10, 50), "dim blue"

ALERT = (255, 0, 0)                       # motion! bright red on every LED

def draw(percent, motion, leds, tap):
    screen.fill(BLACK)
    screen.text("MOSAICO", 4, 4, CYAN)
    screen.text("Light:  %d%%" % percent, 4, 26, WHITE)
    screen.text("Motion: " + ("YES" if motion else "no"), 4, 42, WHITE)
    screen.text("LEDs:   " + leds, 4, 58, WHITE)
    if tap:
        screen.text("Tap: %d,%d" % tap, 4, 74, GREY)
    if motion:
        screen.fill_rect(0, 92, 160, 36, RED)
        screen.text("MOTION!", 52, 106, WHITE)
    screen.show()

# --- 4. Main loop: runs until you press Stop -----------------------------
last_state = None
last_draw = -1000
last_print = -1000
tap = None
while True:
    percent = light.read() * 100 // 4095  # light as 0..100 %
    motion = pir.value() == 1             # True while something moves
    touched = st7735.touch()              # (x, y) of a new tap, or None
    if touched:
        tap = touched

    if motion:
        colour, leds = ALERT, "ALERT"
    else:
        colour, leds = led_colour(percent)
    strip.fill(colour)
    strip.write()                         # send the colours to the LEDs

    now = utime.ticks_ms()
    state = (percent, motion, leds, tap)
    # Redraw when something changed (and at least once a second).
    if state != last_state or utime.ticks_diff(now, last_draw) >= 1000:
        draw(percent, motion, leds, tap)
        last_state = state
        last_draw = now
    if utime.ticks_diff(now, last_print) >= 1000:
        print("MOSAICO light=%d%% motion=%s leds=%s" % (percent, "YES" if motion else "no", leds))
        last_print = now

    utime.sleep_ms(200)                   # check again 5 times a second
""".trimStart()
}
