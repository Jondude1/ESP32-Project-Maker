// BenchCore shim of the Adafruit DHT sensor library: readings come from the app via the dhtRead device call.
#pragma once
#include "Arduino.h"
#define DHT11 11
#define DHT12 12
#define DHT21 21
#define DHT22 22
#define AM2301 21
class DHT {
 public:
  DHT(uint8_t pin, uint8_t type, uint8_t count = 6) : pin_(pin), type_(type) {}
  void begin(uint8_t usec = 55) {}
  float readTemperature(bool S = false, bool force = false);
  float readHumidity(bool force = false);
  float convertCtoF(float c) { return c * 1.8f + 32; }
  float convertFtoC(float f) { return (f - 32) * 0.55555f; }
  float computeHeatIndex(float temperature, float percentHumidity, bool isFahrenheit = true);
 private:
  bool read(float &t, float &h);
  uint8_t pin_, type_;
};
