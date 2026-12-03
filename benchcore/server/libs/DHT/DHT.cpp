#include "DHT.h"
bool DHT::read(float &t, float &h) { return bc::dhtRead(pin_, t, h); }
float DHT::readTemperature(bool S, bool) {
  float t, h;
  if (!read(t, h)) return NAN;
  return S ? convertCtoF(t) : t;
}
float DHT::readHumidity(bool) {
  float t, h;
  if (!read(t, h)) return NAN;
  return h;
}
float DHT::computeHeatIndex(float temperature, float percentHumidity, bool isFahrenheit) {
  float hi;
  if (!isFahrenheit) temperature = convertCtoF(temperature);
  hi = 0.5f * (temperature + 61.0f + ((temperature - 68.0f) * 1.2f) + (percentHumidity * 0.094f));
  if (hi > 79) {
    hi = -42.379f + 2.04901523f * temperature + 10.14333127f * percentHumidity - 0.22475541f * temperature * percentHumidity
         - 0.00683783f * temperature * temperature - 0.05481717f * percentHumidity * percentHumidity
         + 0.00122874f * temperature * temperature * percentHumidity + 0.00085282f * temperature * percentHumidity * percentHumidity
         - 0.00000199f * temperature * temperature * percentHumidity * percentHumidity;
  }
  return isFahrenheit ? hi : (hi - 32) * 0.55555f;
}
