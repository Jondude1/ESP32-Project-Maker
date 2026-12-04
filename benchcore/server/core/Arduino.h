// BenchCore Arduino core - public header. Every hardware call is forwarded over the JSON-lines pipe
// (stdout/stdin of the sketch process) to the BenchCore server, which relays it to the app.
#pragma once
#include <stdint.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdarg.h>
#include <math.h>
#include <cmath>
#include <cstdlib>
#include <string>
#include <type_traits>

using std::abs;

#define HIGH 0x1
#define LOW 0x0
#define INPUT 0x01
#define OUTPUT 0x03
#define INPUT_PULLUP 0x05
#define INPUT_PULLDOWN 0x09
#define LED_BUILTIN 2
#define LSBFIRST 0
#define MSBFIRST 1
#define DEC 10
#define HEX 16
#define OCT 8
#define BIN 2
#define PI 3.1415926535897932384626433832795
#define HALF_PI 1.5707963267948966192313216916398
#define TWO_PI 6.283185307179586476925286766559
#define DEG_TO_RAD 0.017453292519943295769236907684886
#define RAD_TO_DEG 57.295779513082320876798154814105
#define PROGMEM
#define PSTR(s) (s)
#define F(s) (s)
#define pgm_read_byte(a) (*(const uint8_t *)(a))
#define pgm_read_word(a) (*(const uint16_t *)(a))
#define _BV(b) (1UL << (b))
#define bitRead(v, b) (((v) >> (b)) & 0x01)
#define bitSet(v, b) ((v) |= (1UL << (b)))
#define bitClear(v, b) ((v) &= ~(1UL << (b)))
#define bitWrite(v, b, bv) ((bv) ? bitSet(v, b) : bitClear(v, b))
#define lowByte(w) ((uint8_t)((w) & 0xff))
#define highByte(w) ((uint8_t)((w) >> 8))
#define sq(x) ((x) * (x))
#define radians(d) ((d) * DEG_TO_RAD)
#define degrees(r) ((r) * RAD_TO_DEG)
#define interrupts()
#define noInterrupts()

typedef uint8_t byte;
typedef bool boolean;
typedef unsigned int word;

template <class T, class U> auto min(const T &a, const U &b) -> typename std::common_type<T, U>::type { return (b < a) ? b : a; }
template <class T, class U> auto max(const T &a, const U &b) -> typename std::common_type<T, U>::type { return (a < b) ? b : a; }
template <class T, class L, class H> T constrain(T x, L lo, H hi) { return x < lo ? (T)lo : (x > hi ? (T)hi : x); }
long map(long x, long in_min, long in_max, long out_min, long out_max);
long random(long maxv);
long random(long minv, long maxv);
void randomSeed(unsigned long seed);

// ---- BenchCore bridge API (used by the core and library shims) ----
namespace bc {
void event(const std::string &json_line);               // flush buffered Serial/SPI, then emit one event line
void neoPixel(int gpio, const uint8_t *rgb, int count);  // neoPixel event, rgb = 3 bytes per LED (R,G,B)
bool dhtRead(int gpio, float &temp, float &hum);         // synchronous dhtRead; false = error/timeout
void spiBytes(const uint8_t *data, size_t n);            // coalesced spiWrite
void flushAll();
size_t serialAppend(uint8_t c);
void start();
void yieldPoint();
}

void pinMode(uint8_t pin, uint8_t mode);
void digitalWrite(uint8_t pin, uint8_t val);
int digitalRead(uint8_t pin);
int analogRead(uint8_t pin);
void analogWrite(uint8_t pin, int value);
// Precise servo channel of the sim: emits {"type":"servoPulse","gpio":N,"pulseUs":M}. The Servo library uses this
// instead of analogWrite, whose 0..255 duty at a fixed 1 kHz cannot express 500-2500 us servo pulses.
void benchServoPulse(uint8_t pin, int pulseUs);
void delay(unsigned long ms);
void delayMicroseconds(unsigned int us);
unsigned long millis();
unsigned long micros();
void yield();

class String {
 public:
  String() {}
  String(const char *s) : s_(s ? s : "") {}
  String(const String &o) = default;
  String(char c) : s_(1, c) {}
  String(unsigned char v, unsigned char base = 10) { s_ = fmtUInt((unsigned long)v, base); }
  String(int v, unsigned char base = 10) { s_ = fmtInt((long)v, base); }
  String(unsigned int v, unsigned char base = 10) { s_ = fmtUInt((unsigned long)v, base); }
  String(long v, unsigned char base = 10) { s_ = fmtInt(v, base); }
  String(unsigned long v, unsigned char base = 10) { s_ = fmtUInt(v, base); }
  String(float v, unsigned char dec = 2) { s_ = fmtFloat(v, dec); }
  String(double v, unsigned char dec = 2) { s_ = fmtFloat(v, dec); }
  String &operator=(const String &o) = default;
  String &operator=(const char *s) { s_ = s ? s : ""; return *this; }
  unsigned int length() const { return (unsigned int)s_.size(); }
  const char *c_str() const { return s_.c_str(); }
  char charAt(unsigned int i) const { return i < s_.size() ? s_[i] : 0; }
  char operator[](unsigned int i) const { return charAt(i); }
  char &operator[](unsigned int i) { return s_[i]; }
  String substring(unsigned int from) const { return from >= s_.size() ? String() : String(s_.substr(from).c_str()); }
  String substring(unsigned int from, unsigned int to) const {
    if (from > to) { unsigned int t = from; from = to; to = t; }
    if (from >= s_.size()) return String();
    return String(s_.substr(from, to - from).c_str());
  }
  int indexOf(char c, unsigned int from = 0) const { size_t p = s_.find(c, from); return p == std::string::npos ? -1 : (int)p; }
  int indexOf(const String &t, unsigned int from = 0) const { size_t p = s_.find(t.s_, from); return p == std::string::npos ? -1 : (int)p; }
  int lastIndexOf(char c) const { size_t p = s_.rfind(c); return p == std::string::npos ? -1 : (int)p; }
  int lastIndexOf(const String &t) const { size_t p = s_.rfind(t.s_); return p == std::string::npos ? -1 : (int)p; }
  bool concat(const String &o) { s_ += o.s_; return true; }
  bool concat(const char *s) { if (s) s_ += s; return true; }
  bool concat(char c) { s_ += c; return true; }
  bool concat(unsigned char v) { s_ += fmtUInt(v, 10); return true; }
  bool concat(int v) { s_ += fmtInt(v, 10); return true; }
  bool concat(unsigned int v) { s_ += fmtUInt(v, 10); return true; }
  bool concat(long v) { s_ += fmtInt(v, 10); return true; }
  bool concat(unsigned long v) { s_ += fmtUInt(v, 10); return true; }
  bool concat(float v) { s_ += fmtFloat(v, 2); return true; }
  bool concat(double v) { s_ += fmtFloat(v, 2); return true; }
  template <class T> String &operator+=(const T &v) { concat(v); return *this; }
  long toInt() const { return strtol(s_.c_str(), nullptr, 10); }
  float toFloat() const { return (float)strtod(s_.c_str(), nullptr); }
  double toDouble() const { return strtod(s_.c_str(), nullptr); }
  bool equals(const String &o) const { return s_ == o.s_; }
  bool equals(const char *o) const { return s_ == (o ? o : ""); }
  bool equalsIgnoreCase(const String &o) const;
  bool startsWith(const String &p) const { return s_.compare(0, p.s_.size(), p.s_) == 0 && s_.size() >= p.s_.size(); }
  bool endsWith(const String &p) const { return s_.size() >= p.s_.size() && s_.compare(s_.size() - p.s_.size(), p.s_.size(), p.s_) == 0; }
  bool isEmpty() const { return s_.empty(); }
  void toUpperCase();
  void toLowerCase();
  void trim();
  void replace(const String &from, const String &to);
  void remove(unsigned int idx, unsigned int count = 0xFFFFFFFF);
  bool reserve(unsigned int n) { s_.reserve(n); return true; }
  bool operator==(const String &o) const { return s_ == o.s_; }
  bool operator==(const char *o) const { return equals(o); }
  bool operator!=(const String &o) const { return s_ != o.s_; }
  bool operator!=(const char *o) const { return !equals(o); }
  bool operator<(const String &o) const { return s_ < o.s_; }
  bool operator>(const String &o) const { return s_ > o.s_; }
  const std::string &std() const { return s_; }
 private:
  static std::string fmtInt(long v, unsigned char base);
  static std::string fmtUInt(unsigned long v, unsigned char base);
  static std::string fmtFloat(double v, unsigned char dec);
  std::string s_;
};
inline String operator+(const String &a, const String &b) { String r(a); r.concat(b); return r; }
template <class T, class = typename std::enable_if<!std::is_same<T, String>::value>::type>
String operator+(const String &a, const T &b) { String r(a); r.concat(b); return r; }
template <class T, class = typename std::enable_if<!std::is_same<T, String>::value>::type>
String operator+(const T &a, const String &b) { String r(a); r.concat(b); return r; }

class Print {
 public:
  virtual ~Print() {}
  virtual size_t write(uint8_t c) = 0;
  virtual size_t write(const uint8_t *buf, size_t n) { size_t k = 0; while (n--) k += write(*buf++); return k; }
  size_t write(const char *s) { return s ? write((const uint8_t *)s, strlen(s)) : 0; }
  size_t write(const char *s, size_t n) { return write((const uint8_t *)s, n); }
  size_t print(const char *s) { return write(s); }
  size_t print(const String &s) { return write((const uint8_t *)s.c_str(), s.length()); }
  size_t print(char c) { return write((uint8_t)c); }
  size_t print(unsigned char v, int base = DEC) { return printNum((unsigned long)v, base); }
  size_t print(int v, int base = DEC) { return printSigned((long)v, base); }
  size_t print(unsigned int v, int base = DEC) { return printNum((unsigned long)v, base); }
  size_t print(long v, int base = DEC) { return printSigned(v, base); }
  size_t print(unsigned long v, int base = DEC) { return printNum(v, base); }
  size_t print(double v, int digits = 2) { return print(String(v, (unsigned char)digits)); }
  size_t println() { return write((const uint8_t *)"\r\n", 2); }
  size_t println(const char *s) { return print(s) + println(); }
  size_t println(const String &s) { return print(s) + println(); }
  size_t println(char c) { return print(c) + println(); }
  size_t println(unsigned char v, int base = DEC) { return print(v, base) + println(); }
  size_t println(int v, int base = DEC) { return print(v, base) + println(); }
  size_t println(unsigned int v, int base = DEC) { return print(v, base) + println(); }
  size_t println(long v, int base = DEC) { return print(v, base) + println(); }
  size_t println(unsigned long v, int base = DEC) { return print(v, base) + println(); }
  size_t println(double v, int digits = 2) { return print(v, digits) + println(); }
  size_t printf(const char *fmt, ...) __attribute__((format(printf, 2, 3)));
  void flush() {}
 private:
  size_t printNum(unsigned long v, int base) { return print(String(v, (unsigned char)(base < 2 ? 10 : base))); }
  size_t printSigned(long v, int base) { return base == 10 || base < 2 ? print(String(v)) : printNum((unsigned long)v, base); }
};

class Stream : public Print {
 public:
  virtual int available() = 0;
  virtual int read() = 0;
  virtual int peek() = 0;
  void setTimeout(unsigned long ms) { timeout_ = ms; }
  String readStringUntil(char terminator);
  String readString();
  long parseInt();
  size_t readBytes(char *buf, size_t n);
 protected:
  unsigned long timeout_ = 1000;
  int timedRead();
};

class HardwareSerial : public Stream {
 public:
  void begin(unsigned long baud = 115200, uint32_t config = 0, int8_t rx = -1, int8_t tx = -1) {}
  void end() {}
  using Print::write;
  size_t write(uint8_t c) override;
  int available() override;
  int read() override;
  int peek() override;
  void flush();
  operator bool() const { return true; }
};
extern HardwareSerial Serial;

class TwoWire : public Stream {
 public:
  void begin() {}
  bool begin(int sda, int scl, uint32_t freq = 0) { return true; }
  void setClock(uint32_t) {}
  void beginTransmission(uint8_t addr);
  void beginTransmission(int addr) { beginTransmission((uint8_t)addr); }
  uint8_t endTransmission(bool stop = true);
  uint8_t requestFrom(uint8_t addr, uint8_t n, bool stop = true);
  uint8_t requestFrom(int addr, int n) { return requestFrom((uint8_t)addr, (uint8_t)n, true); }
  uint8_t requestFrom(int addr, int n, int stop) { return requestFrom((uint8_t)addr, (uint8_t)n, stop != 0); }
  using Print::write;
  size_t write(uint8_t c) override;
  int available() override;
  int read() override;
  int peek() override;
 private:
  uint8_t addr_ = 0;
  uint8_t tx_[32];
  uint8_t txLen_ = 0;
  uint8_t rx_[256];
  uint16_t rxLen_ = 0, rxPos_ = 0;
};
extern TwoWire Wire;

#define SPI_MODE0 0
#define SPI_MODE1 1
#define SPI_MODE2 2
#define SPI_MODE3 3
class SPISettings {
 public:
  SPISettings(uint32_t clock = 1000000, uint8_t bitOrder = MSBFIRST, uint8_t dataMode = SPI_MODE0) {}
};
class SPIClass {
 public:
  void begin() {}
  void begin(int8_t sck, int8_t miso, int8_t mosi, int8_t ss = -1) {}
  void end() {}
  void beginTransaction(SPISettings) {}
  void endTransaction() {}
  void setBitOrder(uint8_t) {}
  void setDataMode(uint8_t) {}
  void setClockDivider(uint32_t) {}
  void setFrequency(uint32_t) {}
  uint8_t transfer(uint8_t b);
  uint16_t transfer16(uint16_t w);
  void transfer(void *buf, size_t n);
  void write(uint8_t b) { transfer(b); }
  void write16(uint16_t w) { transfer16(w); }
  void writeBytes(const uint8_t *data, uint32_t n);
};
extern SPIClass SPI;
