package com.jondude.esp32projectmaker.data

/** Arduino twins of [FletcherScript]: identical "presence-watch" logic for the body, a heartbeat for the eye. */
object FletcherArduino {

    val BODY_LIBRARIES: List<String> = listOf(
        "Adafruit PCA9685",
        "VL53L5CX",
        "APDS9960",
        "BenchSensors",
        "Adafruit NeoPixel"
    )

    val BODY: String = """
// FLETCHER (body) - "presence-watch": the arm sleeps folded until someone shows up.
//   Radar (LD2410C) says nobody -> PARK + dim blue eye. Someone -> ALERT + green eye.
//   Closer than 60 cm (VL53L5CX) -> wrist tilts toward you, eye warm white.
//   Gesture left/right (APDS-9960) -> glance that way for 1.5 s, eye flashes purple.
// Wiring (ESP32-S3): I2C SDA GPIO8 / SCL GPIO9 -> PCA9685 0x40, VL53L5CX 0x29, APDS-9960 0x39.
//   Servos on the PCA9685: ch0 base, ch1 shoulder, ch2 elbow, ch3 wrist, ch4 roll.
//   LD2410C: sensor TX -> GPIO17, sensor RX -> GPIO18.   LED eye ring DIN -> GPIO48.

// --- 1. Libraries -------------------------------------------------------
#include <Wire.h>
#include <Adafruit_PWMServoDriver.h>
#include <vl53l5cx.h>
#include <apds9960.h>
#include <BenchSensors.h>
#include <Adafruit_NeoPixel.h>

// --- 2. Pins, devices and poses -----------------------------------------
const int I2C_SDA = 8;
const int I2C_SCL = 9;
const int RADAR_TX = 17;
const int RADAR_RX = 18;
const int EYE_PIN = 48;
const int EYE_LEDS = 12;

Adafruit_PWMServoDriver pwm(0x40);
VL53L5CX tof;
APDS9960 apds;
Adafruit_NeoPixel eye(EYE_LEDS, EYE_PIN, NEO_GRB + NEO_KHZ800);

// Poses in degrees: base, shoulder, elbow, wrist, roll.
const int PARK[5]       = {90, 60, 120, 90, 90};   // folded, head down-ish
const int ALERT[5]      = {90, 100, 80, 110, 90};  // head up, facing forward
const int LOOK_LEFT[5]  = {55, 100, 80, 110, 90};  // ALERT with the base turned
const int LOOK_RIGHT[5] = {125, 100, 80, 110, 90};

int current[5];                                    // where we believe each servo is

// --- 3. Helpers ---------------------------------------------------------
// A servo wants a pulse of 0.5 ms (0 deg) to 2.5 ms (180 deg); the driver takes microseconds directly.
void setAngle(int ch, int deg) {
  deg = constrain(deg, 0, 180);
  pwm.writeMicroseconds(ch, 500 + (2000L * deg) / 180);
}

// Glide: step each joint toward the target by at most 3 degrees, 15 ms apart, so the arm moves smoothly.
void moveTo(const int target[5]) {
  while (true) {
    bool moving = false;
    for (int i = 0; i < 5; i++) {
      int d = target[i] - current[i];
      if (d > 3) d = 3;
      if (d < -3) d = -3;
      if (d != 0) {
        current[i] += d;
        setAngle(i, current[i]);
        moving = true;
      }
    }
    if (!moving) return;
    delay(15);
  }
}

void setEye(uint8_t r, uint8_t g, uint8_t b) {
  eye.fill(Adafruit_NeoPixel::Color(r, g, b));
  eye.show();
}

String poseText() {
  String s = "";
  for (int i = 0; i < 5; i++) { s += current[i]; if (i < 4) s += ","; }
  return s;
}

bool awake = false;
String eyeName = "asleep";
unsigned long lostAt = 0;
bool lostSet = false;
int lastGesture = 0;
unsigned long lastStatus = 0;

// --- 4. Setup -----------------------------------------------------------
void setup() {
  Serial.begin(115200);
  Wire.begin(I2C_SDA, I2C_SCL);
  pwm.begin();
  pwm.setPWMFreq(50);                              // servos expect a pulse every 20 ms = 50 Hz
  tof.begin(Wire, 0x29);
  apds.begin(0x39);
  eye.begin();

  // Assume the servos start folded at PARK and command PARK first. We never know where a servo really is
  // at power-up, so jumping straight to a far pose would make the arm snap (the real build keeps the servos
  // detached until the first command for the same reason).
  for (int i = 0; i < 5; i++) { current[i] = PARK[i]; setAngle(i, PARK[i]); }
  setEye(0, 0, 24);
}

// --- 5. Loop (about 5 times a second) -----------------------------------
void loop() {
  float cm = -1;
  bool seen = ld2410Presence(RADAR_TX, RADAR_RX, cm);
  unsigned long now = millis();

  if (!seen) {
    // Nobody: wait about 2 s (people shuffle about), then fold away.
    if (awake) {
      if (!lostSet) { lostAt = now; lostSet = true; }
      else if (now - lostAt >= 2000) {
        Serial.println("presence: nobody - parking");
        moveTo(PARK);
        setEye(0, 0, 24);
        eyeName = "asleep";
        awake = false;
        lostSet = false;
      }
    }
  } else {
    lostSet = false;
    if (!awake) {
      Serial.print("presence: someone at ");
      Serial.print((int)cm);
      Serial.println(" cm");
      moveTo(ALERT);
      setEye(0, 40, 0);
      eyeName = "awake";
      awake = true;
    }

    // Depth eyes: under 60 cm, tilt the wrist toward the person and warm the ring.
    float dist = tof.getCentreDistanceCm();
    int want[5] = {ALERT[0], ALERT[1], ALERT[2], ALERT[3], ALERT[4]};
    if (dist >= 0 && dist < 60) {
      want[3] = constrain((int)(110 - (60 - dist) / 3), 80, 130);
      if (eyeName != "close") { setEye(48, 32, 16); eyeName = "close"; }
    } else if (eyeName == "close") {
      setEye(0, 40, 0);
      eyeName = "awake";
    }
    want[0] = current[0];                          // keep wherever the base is looking
    moveTo(want);

    // Gesture: react once when it changes, not on every pass while the World slider stays on it.
    int g = apds.gesture();
    if (g != lastGesture && (g == 3 || g == 4)) {
      Serial.println(g == 3 ? "gesture: left" : "gesture: right");
      setEye(24, 0, 32);
      moveTo(g == 3 ? LOOK_LEFT : LOOK_RIGHT);
      delay(1500);
      moveTo(ALERT);
      if (eyeName == "close") setEye(48, 32, 16); else setEye(0, 40, 0);
    }
    lastGesture = g;
  }

  if (now - lastStatus >= 2000) {
    lastStatus = now;
    Serial.print("FLETCHER presence="); Serial.print(seen ? "yes" : "no");
    Serial.print(" dist="); Serial.print((int)cm);
    Serial.print("cm pose="); Serial.print(poseText());
    Serial.print(" eye="); Serial.println(eyeName);
  }
  delay(200);
}
""".trimStart().trimEnd()

    val EYE: String = """
// FLETCHER (eye) - XIAO ESP32-S3 Sense.
// The real Sense streams its camera over Wi-Fi/MQTT to Home Assistant. BenchCore has no camera library, so the
// camera is modelled on the MicroPython side; this sketch only proves the board is alive.
void setup() {
  Serial.begin(115200);
}

void loop() {
  Serial.println("eye: alive (sim - camera is modelled on the MicroPython side)");
  delay(2000);
}
""".trimStart().trimEnd()
}
