package com.jondude.esp32projectmaker.data

/** MicroPython programs prefilled into [FletcherProject]'s two benches. Pin map is in the FletcherProject KDoc. */
object FletcherScript {

    /** Body bench: "presence-watch" (Arduino twin in [FletcherArduino.BODY]). */
    val BODY: String = """
# FLETCHER (body) - "presence-watch": the arm sleeps folded until someone shows up.
# What it does, in bench terms:
#   * Radar (LD2410C) says whether a person is there. Nobody -> the arm folds to PARK and the eye ring goes dim blue.
#   * Someone there -> the arm lifts its head to ALERT and the ring turns green.
#   * Closer than 60 cm (depth sensor, VL53L5CX) -> the wrist tilts toward you and the ring turns warm white.
#   * Gesture sensor (APDS-9960) sees "left" / "right" -> the arm glances that way for 1.5 s (ring flashes purple).
# Try it: press Run, open the World tab, switch Presence on, then slide Distance under 60 cm and set Gesture.
#
# Wiring (ESP32-S3): one I2C bus SDA GPIO8 / SCL GPIO9 -> PCA9685 (0x40), VL53L5CX (0x29), APDS-9960 (0x39)
#   Servos on the PCA9685: ch0 base, ch1 shoulder, ch2 elbow, ch3 wrist, ch4 roll (powered from the 5 V 5 A supply)
#   LD2410C UART: sensor TX -> GPIO17, sensor RX -> GPIO18      LED eye ring DIN -> GPIO48

# --- 1. Imports ---------------------------------------------------------
# machine = pins and buses, utime = delays, pca9685 = servo driver, the rest are the sensor drivers.
import utime
import neopixel
import pca9685
import vl53l5cx
import apds9960
import ld2410c
from machine import Pin, I2C

# --- 2. Set up the hardware ----------------------------------------------
i2c = I2C(0, sda=Pin(8), scl=Pin(9))      # the ONE I2C bus every chip shares
pca = pca9685.PCA9685(i2c)                # servo driver, address 0x40
pca.freq(50)                              # servos expect a pulse every 20 ms = 50 Hz
tof = vl53l5cx.VL53L5CX(i2c)              # depth eyes in the head
gesture = apds9960.APDS9960(i2c)          # gesture sensor
radar = ld2410c.LD2410C(tx=17, rx=18)     # presence radar in the base
eye = neopixel.NeoPixel(Pin(48, Pin.OUT), 12)   # 12-LED eye ring on one data wire

# Servo channels 0-4 = base, shoulder, elbow, wrist, roll.
servos = [pca9685.Servo(pca, ch) for ch in range(5)]

# --- 3. Poses (degrees: base, shoulder, elbow, wrist, roll) ------------------
PARK = [90, 60, 120, 90, 90]              # folded, head down-ish
ALERT = [90, 100, 80, 110, 90]            # head up, facing forward
LOOK_LEFT = [55, 100, 80, 110, 90]        # ALERT with the base turned
LOOK_RIGHT = [125, 100, 80, 110, 90]

# Eye colours by state.
ASLEEP = (0, 0, 24)                       # dim blue
AWAKE = (0, 40, 0)                        # green
CLOSE = (48, 32, 16)                      # warm white: someone is close
FLASH = (24, 0, 32)                       # purple: gesture seen

# --- 4. Helpers -----------------------------------------------------------
# Assume the servos start folded at PARK and command PARK first. We never know where a servo really is at
# power-up, so jumping straight to a far pose would make the arm snap; the real build also keeps the servos
# detached until the first command for the same reason.
current = list(PARK)
for i in range(5):
    servos[i].angle(current[i])

def move_to(target):
    # Glide: step every joint toward the target by at most 3 degrees, 15 ms apart, so the arm moves smoothly.
    while True:
        moving = False
        for i in range(5):
            d = target[i] - current[i]
            if d > 3:
                d = 3
            elif d < -3:
                d = -3
            if d != 0:
                current[i] += d
                servos[i].angle(current[i])
                moving = True
        if not moving:
            return
        utime.sleep_ms(15)

def set_eye(colour):
    eye.fill(colour)
    eye.write()

def pose_text():
    return ",".join([str(a) for a in current])

# --- 5. Main loop (about 5 times a second) ------------------------------------
set_eye(ASLEEP)
awake = False
eye_name = "asleep"
lost_at = None                            # when the radar last stopped seeing anyone
last_gesture = "none"
last_status = utime.ticks_ms()

while True:
    seen = radar.presence()
    cm = radar.distance_cm()
    now = utime.ticks_ms()

    if not seen:
        # Nobody: wait about 2 s (people shuffle about), then fold away.
        if awake:
            if lost_at is None:
                lost_at = now
            elif utime.ticks_diff(now, lost_at) >= 2000:
                print("presence: nobody - parking")
                move_to(PARK)
                set_eye(ASLEEP)
                eye_name = "asleep"
                awake = False
                lost_at = None
    else:
        lost_at = None
        if not awake:
            print("presence: someone at %d cm" % cm)
            move_to(ALERT)
            set_eye(AWAKE)
            eye_name = "awake"
            awake = True

        # Depth eyes: under 60 cm, tilt the wrist toward the person ("look at" move) and warm the ring.
        dist = tof.distance_cm()
        want = list(ALERT)
        if dist < 60:
            wrist = int(110 - (60 - dist) / 3)
            want[3] = max(80, min(130, wrist))
            if eye_name != "close":
                set_eye(CLOSE)
                eye_name = "close"
        elif eye_name == "close":
            set_eye(AWAKE)
            eye_name = "awake"
        want[0] = current[0]              # keep wherever the base is looking
        if want != current:
            move_to(want)

        # Gesture: react once when it changes, not on every pass while the World slider stays on it.
        g = gesture.gesture()
        if g != last_gesture and g in ("left", "right"):
            print("gesture: " + g)
            set_eye(FLASH)
            move_to(LOOK_LEFT if g == "left" else LOOK_RIGHT)
            utime.sleep_ms(1500)
            move_to(ALERT)
            set_eye(CLOSE if eye_name == "close" else AWAKE)
        last_gesture = g

    if utime.ticks_diff(now, last_status) >= 2000:
        last_status = now
        print("FLETCHER presence=%s dist=%dcm pose=%s eye=%s" % (("yes" if seen else "no"), cm, pose_text(), eye_name))
    utime.sleep_ms(200)
""".trimStart().trimEnd()

    /**
     * Eye bench: the XIAO ESP32-S3 Sense. The real Sense streams over Wi-Fi/MQTT to Home Assistant; the sim models
     * the snapshot cadence and the camera device only.
     */
    val EYE: String = """
# FLETCHER (eye) - XIAO ESP32-S3 Sense, snapshot loop.
# Honest note: the REAL Sense streams its camera over Wi-Fi to Home Assistant and runs on its own USB-C power.
# This sim models only two things: the camera device (probe + capture) and the snapshot cadence (one every 5 s).
# On the real board the camera sits on a fixed internal pin map (see arm-v1/firmware/atlas-arm-eye.yaml); the
# bench wires the SPI camera module to header pins: SCK D8 (GPIO7), MISO D9 (GPIO8), MOSI D10 (GPIO9),
# CS D0 (GPIO1), SDA D4 (GPIO5), SCL D5 (GPIO6).
import utime
import camera
from machine import Pin, I2C, SPI

i2c = I2C(0, sda=Pin(5), scl=Pin(6))
spi = SPI(1, baudrate=8000000, sck=Pin(7), mosi=Pin(9), miso=Pin(8))
cam = camera.OV2640(spi, Pin(1, Pin.OUT), i2c)
print("eye: camera id 0x%04X" % cam.probe())

n = 0
while True:
    cam.capture()                         # grab one synthetic frame into the camera FIFO
    n += 1
    print("eye: snapshot #%d - 320x240 synthetic frame (sim: no real pixels leave the Sense)" % n)
    utime.sleep_ms(5000)
""".trimStart().trimEnd()
}
