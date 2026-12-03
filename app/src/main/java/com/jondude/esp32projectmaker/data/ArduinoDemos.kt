package com.jondude.esp32projectmaker.data

/**
 * Arduino C++ demo sketches for the two shipped benches ([DemoProject] and [MosaicoProject]).
 * Every pin number matches the shipped bench wiring, and every library is in BenchCore's
 * supported list (`/libraries`). Plain-language comments explain each block.
 */
object ArduinoDemos {

    val DEMO_LIBRARIES: List<String> = listOf(
        "Adafruit GFX Library",
        "Adafruit SSD1306",
        "DHT sensor library"
    )

    val DEMO: String = """
// Demo for the starter bench (ESP32 DevKitC V4):
//   LED (through 220 ohm)  -> GPIO32
//   DHT22 DATA             -> GPIO33
//   SSD1306 OLED (I2C)     -> SDA GPIO21, SCL GPIO22 (address 0x3C)
// Tip: drag the World sliders (Temperature, Humidity) while this runs.

// --- 1. Libraries -------------------------------------------------------
// Wire talks I2C; GFX draws text and shapes; SSD1306 drives the OLED; DHT reads the sensor.
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <DHT.h>

// --- 2. Pin numbers (match the wires on the bench) ----------------------
const int LED_PIN = 32;
const int DHT_PIN = 33;
const int I2C_SDA = 21;
const int I2C_SCL = 22;

Adafruit_SSD1306 display(128, 64, &Wire, -1);   // 128x64 OLED, no reset pin
DHT dht(DHT_PIN, DHT22);                        // DHT22 sensor on GPIO33

int readingCount = 0;

// --- 3. Setup: runs once at boot ----------------------------------------
void setup() {
  Serial.begin(115200);
  pinMode(LED_PIN, OUTPUT);                     // GPIO32 drives the LED
  dht.begin();
  Wire.begin(I2C_SDA, I2C_SCL);                 // start I2C on SDA=21, SCL=22

  // Wake up the 128x64 OLED at I2C address 0x3C.
  if (display.begin(SSD1306_SWITCHCAPVCC, 0x3C)) {
    display.clearDisplay();
    display.setTextSize(1);
    display.setTextColor(SSD1306_WHITE);
    display.setCursor(0, 0);
    display.println("ESP32 bench");
    display.println("Starting...");
    display.display();
  }
  Serial.println("Demo sketch ready (LED GPIO32, DHT22 GPIO33, OLED 0x3C).");
}

// --- 4. Loop: runs over and over until you press Stop -------------------
void loop() {
  // Turn the LED on for the first half of the cycle.
  digitalWrite(LED_PIN, HIGH);

  // Ask the bench's DHT22 for temperature (C) and humidity (%).
  float temp = dht.readTemperature();
  float hum = dht.readHumidity();
  readingCount++;

  // Print the reading to the Serial monitor.
  Serial.print("#");
  Serial.print(readingCount);
  Serial.print("  temperature=");
  Serial.print(temp, 1);
  Serial.print(" C  humidity=");
  Serial.print(hum, 1);
  Serial.println(" %");

  // Redraw the OLED with the fresh numbers.
  display.clearDisplay();
  display.setTextSize(1);
  display.setTextColor(SSD1306_WHITE);
  display.setCursor(0, 0);
  display.println("ESP32 bench");
  display.setCursor(0, 20);
  display.print("Temp: ");
  display.print(temp, 1);
  display.println(" C");
  display.setCursor(0, 32);
  display.print("Hum:  ");
  display.print(hum, 1);
  display.println(" %");
  display.setCursor(0, 52);
  display.print("Reading #");
  display.println(readingCount);
  display.display();

  delay(1000);                                  // LED stays on for 1 s ...
  digitalWrite(LED_PIN, LOW);                   // ... then off for 1 s
  delay(1000);                                  // total cycle: 2 s
}
""".trimStart()

    val MOSAICO_LIBRARIES: List<String> = listOf(
        "Adafruit GFX Library",
        "Adafruit ST7735 and ST7789 Library",
        "Adafruit NeoPixel"
    )

    val MOSAICO: String = """
// MOSAICO - the modular ESP32-S3 demo (Arduino C++ on BenchCore).
// What it does, in bench terms:
//   * The PIR motion sensor (GPIO4) flips the 8 NeoPixels (GPIO48) to bright red alert
//     and shows a red MOTION! banner on the ST7735 display.
//   * The light sensor / LDR (GPIO1) picks the NeoPixel colour and brightness when calm.
//   * The ST7735 display shows live status (light %, motion, LED mode).
//   * A status line prints to Serial once a second.
// Tip: press Compile & run on BenchCore, then drag the World sliders (Light, Motion).

// --- 1. Libraries -------------------------------------------------------
// SPI talks to the display; GFX + ST7735 draw on it; NeoPixel drives the LED strip.
#include <SPI.h>
#include <Adafruit_GFX.h>
#include <Adafruit_ST7735.h>
#include <Adafruit_NeoPixel.h>

// --- 2. Pin numbers (match MosaicoProject wiring on ESP32-S3-DevKitC-1) --
const int LDR_PIN      = 1;     // light sensor divider into ADC1
const int PIR_PIN      = 4;     // PIR motion sensor OUT
const int NEOPIXEL_PIN = 48;    // 8-LED WS2812 strip DIN
const int NUM_PIXELS   = 8;

const int TFT_SCK  = 12;        // ST7735 SPI clock
const int TFT_MOSI = 11;        // ST7735 SPI data
const int TFT_CS   = 10;        // ST7735 chip select
const int TFT_DC   = 9;         // ST7735 data / command
const int TFT_RST  = 14;        // ST7735 reset
const int TOUCH_CS = 15;        // keep touch CS idle (HIGH)
const int CAM_CS   = 17;        // keep camera CS idle (HIGH) on the shared SPI bus

Adafruit_NeoPixel strip(NUM_PIXELS, NEOPIXEL_PIN, NEO_GRB + NEO_KHZ800);
Adafruit_ST7735 tft(TFT_CS, TFT_DC, TFT_RST);

// Track last drawn state so we only redraw the SPI display when something changes.
int lastPercent = -1;
bool lastMotion = false;
unsigned long lastPrintMs = 0;

// --- 3. Helper: draw the status view on the 160x128 ST7735 display ------
void drawStatus(int percent, bool motion, const char *modeLabel) {
  tft.fillScreen(ST77XX_BLACK);
  tft.setTextSize(1);

  tft.setCursor(4, 4);
  tft.setTextColor(ST77XX_CYAN);
  tft.println("MOSAICO (Arduino)");

  tft.setTextColor(ST77XX_WHITE);
  tft.setCursor(4, 26);
  tft.print("Light:  ");
  tft.print(percent);
  tft.println("%");

  tft.setCursor(4, 42);
  tft.print("Motion: ");
  tft.println(motion ? "YES" : "no");

  tft.setCursor(4, 58);
  tft.print("LEDs:   ");
  tft.println(modeLabel);

  // Red alert banner along the bottom while motion is detected.
  if (motion) {
    tft.fillRect(0, 92, 160, 36, ST77XX_RED);
    tft.setCursor(52, 106);
    tft.setTextColor(ST77XX_WHITE);
    tft.print("MOTION!");
  }
}

// --- 4. Setup: runs once at boot ----------------------------------------
void setup() {
  Serial.begin(115200);
  pinMode(PIR_PIN, INPUT);

  // Hold the other SPI devices' chip-select lines HIGH so only the screen listens.
  pinMode(TOUCH_CS, OUTPUT);
  digitalWrite(TOUCH_CS, HIGH);
  pinMode(CAM_CS, OUTPUT);
  digitalWrite(CAM_CS, HIGH);

  strip.begin();
  strip.clear();
  strip.show();

  SPI.begin(TFT_SCK, -1, TFT_MOSI, TFT_CS);
  tft.initR(INITR_BLACKTAB);
  tft.fillScreen(ST77XX_BLACK);

  Serial.println("Mosaico Arduino sketch started.");
}

// --- 5. Loop: read sensors, drive LEDs, update screen -------------------
void loop() {
  // Read the LDR divider (0..4095) and scale to 0..100 %.
  int rawLight = analogRead(LDR_PIN);
  int percent = (rawLight * 100) / 4095;
  bool motion = (digitalRead(PIR_PIN) == HIGH);

  // Pick NeoPixel colour + brightness from motion and room light.
  uint32_t colour;
  uint8_t brightness;
  const char *modeLabel;
  if (motion) {
    colour = strip.Color(255, 0, 0);        // bright red alert
    brightness = 255;
    modeLabel = "ALERT";
  } else if (percent < 35) {
    colour = strip.Color(255, 120, 20);     // dark room: bright warm glow
    brightness = 255;
    modeLabel = "warm";
  } else if (percent < 70) {
    colour = strip.Color(90, 90, 60);       // dim room: medium soft light
    brightness = 180;
    modeLabel = "soft";
  } else {
    colour = strip.Color(0, 10, 50);        // bright room: dim resting blue
    brightness = 120;
    modeLabel = "dim blue";
  }

  strip.setBrightness(brightness);
  strip.fill(colour);
  strip.show();

  // Redraw the screen whenever light % or motion changes.
  if (percent != lastPercent || motion != lastMotion) {
    drawStatus(percent, motion, modeLabel);
    lastPercent = percent;
    lastMotion = motion;
  }

  // Print one summary line to Serial every second.
  unsigned long now = millis();
  if (now - lastPrintMs >= 1000) {
    Serial.print("MOSAICO light=");
    Serial.print(percent);
    Serial.print("% motion=");
    Serial.print(motion ? "YES" : "no");
    Serial.print(" leds=");
    Serial.println(modeLabel);
    lastPrintMs = now;
  }

  delay(200);                               // poll 5 times a second
}
""".trimStart()
}
