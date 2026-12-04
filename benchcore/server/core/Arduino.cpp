// BenchCore Arduino core implementation + JSON-lines pipe bridge. See ../../PROTOCOL.md.
#include "Arduino.h"
#include <poll.h>
#include <unistd.h>
#include <chrono>
#include <map>
#include <vector>
#include <algorithm>

namespace bc {
namespace {

struct J {
  enum T { Null, Bool, Num, Str, Arr, Obj } t = Null;
  bool b = false;
  double n = 0;
  std::string s;
  std::vector<J> a;
  std::map<std::string, J> o;
  const J *get(const char *k) const { auto it = o.find(k); return it == o.end() ? nullptr : &it->second; }
};

struct Parser {
  const std::string &s;
  size_t i = 0;
  explicit Parser(const std::string &str) : s(str) {}
  void ws() { while (i < s.size() && isspace((unsigned char)s[i])) i++; }
  bool str(std::string &out) {
    if (i >= s.size() || s[i] != '"') return false;
    i++;
    while (i < s.size() && s[i] != '"') {
      char c = s[i++];
      if (c == '\\' && i < s.size()) {
        char e = s[i++];
        switch (e) {
          case 'n': out += '\n'; break; case 't': out += '\t'; break; case 'r': out += '\r'; break;
          case 'b': out += '\b'; break; case 'f': out += '\f'; break;
          case 'u': {
            if (i + 4 > s.size()) return false;
            unsigned cp = (unsigned)strtoul(s.substr(i, 4).c_str(), nullptr, 16); i += 4;
            if (cp < 0x80) out += (char)cp;
            else if (cp < 0x800) { out += (char)(0xC0 | (cp >> 6)); out += (char)(0x80 | (cp & 0x3F)); }
            else { out += (char)(0xE0 | (cp >> 12)); out += (char)(0x80 | ((cp >> 6) & 0x3F)); out += (char)(0x80 | (cp & 0x3F)); }
            break;
          }
          default: out += e;
        }
      } else out += c;
    }
    if (i >= s.size()) return false;
    i++;
    return true;
  }
  bool val(J &v) {
    ws();
    if (i >= s.size()) return false;
    char c = s[i];
    if (c == '{') {
      v.t = J::Obj; i++; ws();
      if (i < s.size() && s[i] == '}') { i++; return true; }
      for (;;) {
        ws(); std::string k; if (!str(k)) return false; ws();
        if (i >= s.size() || s[i] != ':') return false; i++;
        if (!val(v.o[k])) return false; ws();
        if (i < s.size() && s[i] == ',') { i++; continue; }
        if (i < s.size() && s[i] == '}') { i++; return true; }
        return false;
      }
    }
    if (c == '[') {
      v.t = J::Arr; i++; ws();
      if (i < s.size() && s[i] == ']') { i++; return true; }
      for (;;) {
        v.a.emplace_back();
        if (!val(v.a.back())) return false; ws();
        if (i < s.size() && s[i] == ',') { i++; continue; }
        if (i < s.size() && s[i] == ']') { i++; return true; }
        return false;
      }
    }
    if (c == '"') { v.t = J::Str; return str(v.s); }
    if (s.compare(i, 4, "true") == 0) { v.t = J::Bool; v.b = true; i += 4; return true; }
    if (s.compare(i, 5, "false") == 0) { v.t = J::Bool; v.b = false; i += 5; return true; }
    if (s.compare(i, 4, "null") == 0) { v.t = J::Null; i += 4; return true; }
    char *end = nullptr;
    v.n = strtod(s.c_str() + i, &end);
    if (end == s.c_str() + i) return false;
    v.t = J::Num; i = end - s.c_str();
    return true;
  }
};

struct Reply { bool isError; J value; };

int protoFd = -1;
std::string inbuf, serialOut, spiOut, serialRx;
std::map<long, Reply> replies;
long nextId = 1;
const auto t0 = std::chrono::steady_clock::now();
const int kRequestTimeoutMs = 5000;
const size_t kSpiChunk = 1024;
const size_t kSerialChunk = 256;

void emitRaw(const std::string &line) {
  if (protoFd < 0) return;
  std::string out = line + "\n";
  size_t off = 0;
  while (off < out.size()) {
    ssize_t n = write(protoFd, out.data() + off, out.size() - off);
    if (n < 0) { _exit(0); }  // server went away
    off += (size_t)n;
  }
}

std::string esc(const std::string &s) {
  std::string o;
  for (unsigned char c : s) {
    switch (c) {
      case '"': o += "\\\""; break; case '\\': o += "\\\\"; break;
      case '\n': o += "\\n"; break; case '\r': o += "\\r"; break; case '\t': o += "\\t"; break;
      default:
        if (c < 0x20) { char b[8]; snprintf(b, sizeof b, "\\u%04x", c); o += b; }
        else o += (char)c;
    }
  }
  return o;
}

void serialFlush() {
  if (serialOut.empty()) return;
  std::string d; d.swap(serialOut);
  emitRaw("{\"type\":\"serial\",\"data\":\"" + esc(d) + "\"}");
}

void spiFlush() {
  if (spiOut.empty()) return;
  std::string line = "{\"type\":\"spiWrite\",\"data\":[";
  char b[8];
  for (size_t i = 0; i < spiOut.size(); i++) {
    snprintf(b, sizeof b, i ? ",%u" : "%u", (unsigned)(unsigned char)spiOut[i]);
    line += b;
  }
  line += "]}";
  spiOut.clear();
  emitRaw(line);
}

void handleLine(const std::string &line) {
  J m; Parser p(line);
  if (!p.val(m) || m.t != J::Obj) return;
  const J *t = m.get("type");
  if (!t || t->t != J::Str) return;
  if (t->s == "value" || t->s == "error") {
    const J *id = m.get("id");
    if (!id) return;
    Reply r{t->s == "error", J()};
    if (const J *v = m.get("value")) r.value = *v;
    replies[(long)id->n] = r;
  } else if (t->s == "serialIn") {
    if (const J *d = m.get("data")) if (d->t == J::Str) serialRx += d->s;
  } else if (t->s == "stop") {
    flushAll();
    _exit(0);
  }
}

// Wait up to timeoutMs for pipe input (0 = just drain what is there) and dispatch complete lines.
void pump(int timeoutMs) {
  struct pollfd p; p.fd = 0; p.events = POLLIN; p.revents = 0;
  int r = poll(&p, 1, timeoutMs);
  if (r > 0) {
    if (p.revents & POLLIN) {
      char buf[4096];
      ssize_t n = read(0, buf, sizeof buf);
      if (n <= 0) { flushAll(); _exit(0); }
      inbuf.append(buf, (size_t)n);
      size_t pos;
      while ((pos = inbuf.find('\n')) != std::string::npos) {
        std::string line = inbuf.substr(0, pos);
        inbuf.erase(0, pos + 1);
        handleLine(line);
      }
    } else if (p.revents & (POLLHUP | POLLERR | POLLNVAL)) {
      flushAll(); _exit(0);
    }
  }
}

bool request(const std::string &body, long &id, Reply &out) {
  id = nextId++;
  event("{" + body + ",\"id\":" + std::to_string(id) + "}");
  auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(kRequestTimeoutMs);
  for (;;) {
    auto it = replies.find(id);
    if (it != replies.end()) { out = it->second; replies.erase(it); return !out.isError; }
    auto left = std::chrono::duration_cast<std::chrono::milliseconds>(deadline - std::chrono::steady_clock::now()).count();
    if (left <= 0) { out.isError = true; return false; }
    pump((int)std::min<long long>(left, 100));
  }
}

}  // namespace

void flushAll() { serialFlush(); spiFlush(); }

void event(const std::string &line) { flushAll(); emitRaw(line); }

void spiBytes(const uint8_t *data, size_t n) {
  serialFlush();
  while (n) {
    size_t room = kSpiChunk - spiOut.size();
    size_t k = std::min(room, n);
    spiOut.append((const char *)data, k);
    data += k; n -= k;
    if (spiOut.size() >= kSpiChunk) spiFlush();
  }
}

size_t serialAppend(uint8_t c) {
  spiFlush();
  serialOut += (char)c;
  if (c == '\n' || serialOut.size() >= kSerialChunk) serialFlush();
  return 1;
}

void neoPixel(int gpio, const uint8_t *rgb, int count) {
  std::string line = "{\"type\":\"neoPixel\",\"gpio\":" + std::to_string(gpio) + ",\"colors\":[";
  char b[24];
  for (int i = 0; i < count; i++) {
    snprintf(b, sizeof b, i ? ",[%u,%u,%u]" : "[%u,%u,%u]", rgb[i * 3], rgb[i * 3 + 1], rgb[i * 3 + 2]);
    line += b;
  }
  line += "]}";
  event(line);
}

bool dhtRead(int gpio, float &temp, float &hum) {
  long id; Reply r;
  if (!request("\"type\":\"dhtRead\",\"gpio\":" + std::to_string(gpio), id, r)) return false;
  const J *t = r.value.get("temp"), *h = r.value.get("hum");
  if (!t || !h) return false;
  temp = (float)t->n; hum = (float)h->n;
  return true;
}

void start() {
  protoFd = dup(1);
  dup2(2, 1);  // stray printf()/cout from the sketch goes to stderr, never into the protocol
}

void yieldPoint() {
  flushAll();
  pump(0);
  usleep(100);  // an empty loop() must not pin a CPU core
}

}  // namespace bc

// ---------------------------------------------------------------- Arduino API
void pinMode(uint8_t pin, uint8_t mode) {
  const char *m = "in";
  if (mode == OUTPUT) m = "out"; else if (mode == INPUT_PULLUP) m = "in_pullup"; else if (mode == INPUT_PULLDOWN) m = "in_pulldown";
  bc::event("{\"type\":\"pinMode\",\"gpio\":" + std::to_string(pin) + ",\"mode\":\"" + m + "\"}");
}
void digitalWrite(uint8_t pin, uint8_t val) {
  bc::event("{\"type\":\"digitalWrite\",\"gpio\":" + std::to_string(pin) + ",\"value\":" + (val ? "1" : "0") + "}");
}
void analogWrite(uint8_t pin, int value) {
  value = value < 0 ? 0 : (value > 255 ? 255 : value);
  bc::event("{\"type\":\"analogWrite\",\"gpio\":" + std::to_string(pin) + ",\"duty\":" + std::to_string(value) + "}");
}
void benchServoPulse(uint8_t pin, int pulseUs) {
  bc::event("{\"type\":\"servoPulse\",\"gpio\":" + std::to_string(pin) + ",\"pulseUs\":" + std::to_string(pulseUs) + "}");
}
bool benchPresenceRead(int tx, int rx, float &distanceCm) {
  distanceCm = -1;
  long id; bc::Reply r;
  if (!bc::request("\"type\":\"presenceRead\",\"tx\":" + std::to_string(tx) + ",\"rx\":" + std::to_string(rx), id, r)) return false;
  const bc::J *p = r.value.get("present"), *d = r.value.get("distanceCm");
  if (!p || !d) return false;
  distanceCm = (float)d->n;
  bool present = p->t == bc::J::Bool ? p->b : p->n != 0;
  return present;
}
int benchMicLevel(int gpio) {
  long id; bc::Reply r;
  if (!bc::request("\"type\":\"micRead\",\"gpio\":" + std::to_string(gpio), id, r)) return -1;
  if (r.value.t != bc::J::Num) return -1;
  int v = (int)r.value.n;
  return v < 0 ? 0 : (v > 100 ? 100 : v);
}
int digitalRead(uint8_t pin) {
  long id; bc::Reply r;
  if (!bc::request("\"type\":\"digitalRead\",\"gpio\":" + std::to_string(pin), id, r)) return LOW;
  return (r.value.t == bc::J::Bool ? r.value.b : r.value.n != 0) ? HIGH : LOW;
}
int analogRead(uint8_t pin) {
  long id; bc::Reply r;
  if (!bc::request("\"type\":\"analogRead\",\"gpio\":" + std::to_string(pin), id, r)) return 0;
  int v = (int)r.value.n;
  return v < 0 ? 0 : (v > 4095 ? 4095 : v);
}
void delay(unsigned long ms) {
  bc::flushAll();
  auto end = std::chrono::steady_clock::now() + std::chrono::milliseconds(ms);
  for (;;) {
    auto left = std::chrono::duration_cast<std::chrono::milliseconds>(end - std::chrono::steady_clock::now()).count();
    if (left <= 0) break;
    bc::pump((int)std::min<long long>(left, 10));
  }
  bc::pump(0);
}
void delayMicroseconds(unsigned int us) {
  if (us >= 1000) { delay(us / 1000); us %= 1000; }
  if (us) usleep(us);
}
unsigned long millis() {
  return (unsigned long)std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - bc::t0).count();
}
unsigned long micros() {
  return (unsigned long)std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - bc::t0).count();
}
void yield() { bc::yieldPoint(); }
long map(long x, long in_min, long in_max, long out_min, long out_max) {
  if (in_max == in_min) return out_min;
  return (x - in_min) * (out_max - out_min) / (in_max - in_min) + out_min;
}
long random(long maxv) { return maxv <= 0 ? 0 : rand() % maxv; }
long random(long minv, long maxv) { return minv >= maxv ? minv : minv + rand() % (maxv - minv); }
void randomSeed(unsigned long seed) { srand((unsigned)seed); }

// ---------------------------------------------------------------- String
std::string String::fmtInt(long v, unsigned char base) {
  if (base == 10) return std::to_string(v);
  return fmtUInt((unsigned long)v, base);
}
std::string String::fmtUInt(unsigned long v, unsigned char base) {
  if (base < 2 || base > 16) base = 10;
  if (v == 0) return "0";
  std::string r;
  while (v) { r.insert(r.begin(), "0123456789ABCDEF"[v % base]); v /= base; }
  return r;
}
std::string String::fmtFloat(double v, unsigned char dec) {
  if (std::isnan(v)) return "nan";
  if (std::isinf(v)) return v < 0 ? "-inf" : "inf";
  char buf[64];
  snprintf(buf, sizeof buf, "%.*f", dec, v);
  return buf;
}
bool String::equalsIgnoreCase(const String &o) const {
  if (s_.size() != o.s_.size()) return false;
  for (size_t i = 0; i < s_.size(); i++) if (tolower((unsigned char)s_[i]) != tolower((unsigned char)o.s_[i])) return false;
  return true;
}
void String::toUpperCase() { for (auto &c : s_) c = (char)toupper((unsigned char)c); }
void String::toLowerCase() { for (auto &c : s_) c = (char)tolower((unsigned char)c); }
void String::trim() {
  size_t b = 0, e = s_.size();
  while (b < e && isspace((unsigned char)s_[b])) b++;
  while (e > b && isspace((unsigned char)s_[e - 1])) e--;
  s_ = s_.substr(b, e - b);
}
void String::replace(const String &from, const String &to) {
  if (from.s_.empty()) return;
  size_t pos = 0;
  while ((pos = s_.find(from.s_, pos)) != std::string::npos) { s_.replace(pos, from.s_.size(), to.s_); pos += to.s_.size(); }
}
void String::remove(unsigned int idx, unsigned int count) { if (idx < s_.size()) s_.erase(idx, count); }

// ---------------------------------------------------------------- Print / Stream / Serial
size_t Print::printf(const char *fmt, ...) {
  char stackBuf[256];
  va_list ap; va_start(ap, fmt);
  va_list ap2; va_copy(ap2, ap);
  int n = vsnprintf(stackBuf, sizeof stackBuf, fmt, ap);
  va_end(ap);
  size_t r = 0;
  if (n >= 0 && (size_t)n < sizeof stackBuf) r = write((const uint8_t *)stackBuf, (size_t)n);
  else if (n > 0) { std::vector<char> big((size_t)n + 1); vsnprintf(big.data(), big.size(), fmt, ap2); r = write((const uint8_t *)big.data(), (size_t)n); }
  va_end(ap2);
  return r;
}

int Stream::timedRead() {
  auto end = std::chrono::steady_clock::now() + std::chrono::milliseconds(timeout_);
  for (;;) {
    int c = read();
    if (c >= 0) return c;
    auto left = std::chrono::duration_cast<std::chrono::milliseconds>(end - std::chrono::steady_clock::now()).count();
    if (left <= 0) return -1;
    bc::pump((int)std::min<long long>(left, 10));
  }
}
String Stream::readStringUntil(char terminator) {
  String r; int c;
  while ((c = timedRead()) >= 0 && c != (unsigned char)terminator) r.concat((char)c);
  return r;
}
String Stream::readString() {
  String r; int c;
  while ((c = timedRead()) >= 0) r.concat((char)c);
  return r;
}
long Stream::parseInt() {
  int c;
  while ((c = timedRead()) >= 0 && c != '-' && !isdigit(c)) {}
  if (c < 0) return 0;
  bool neg = c == '-';
  long v = neg ? 0 : c - '0';
  while (isdigit(peek())) v = v * 10 + (read() - '0');
  return neg ? -v : v;
}
size_t Stream::readBytes(char *buf, size_t n) {
  size_t k = 0; int c;
  while (k < n && (c = timedRead()) >= 0) buf[k++] = (char)c;
  return k;
}

HardwareSerial Serial;
size_t HardwareSerial::write(uint8_t c) {
  return bc::serialAppend(c);
}
int HardwareSerial::available() { bc::pump(0); return (int)bc::serialRx.size(); }
int HardwareSerial::read() {
  bc::pump(0);
  if (bc::serialRx.empty()) return -1;
  unsigned char c = (unsigned char)bc::serialRx[0];
  bc::serialRx.erase(0, 1);
  return c;
}
int HardwareSerial::peek() { bc::pump(0); return bc::serialRx.empty() ? -1 : (unsigned char)bc::serialRx[0]; }
void HardwareSerial::flush() { bc::flushAll(); }

// ---------------------------------------------------------------- Wire
TwoWire Wire;
void TwoWire::beginTransmission(uint8_t addr) { addr_ = addr; txLen_ = 0; }
size_t TwoWire::write(uint8_t c) { if (txLen_ >= sizeof tx_) return 0; tx_[txLen_++] = c; return 1; }
uint8_t TwoWire::endTransmission(bool) {
  if (txLen_) {
    std::string line = "{\"type\":\"i2cWrite\",\"addr\":" + std::to_string(addr_) + ",\"data\":[";
    char b[8];
    for (int i = 0; i < txLen_; i++) { snprintf(b, sizeof b, i ? ",%u" : "%u", tx_[i]); line += b; }
    line += "]}";
    bc::event(line);
  }
  txLen_ = 0;
  return 0;
}
uint8_t TwoWire::requestFrom(uint8_t addr, uint8_t n, bool) {
  rxLen_ = rxPos_ = 0;
  long id; bc::Reply r;
  if (!bc::request("\"type\":\"i2cRead\",\"addr\":" + std::to_string(addr) + ",\"n\":" + std::to_string(n), id, r)) return 0;
  if (r.value.t != bc::J::Arr) return 0;
  for (auto &v : r.value.a) { if (rxLen_ >= sizeof rx_ || rxLen_ >= n) break; rx_[rxLen_++] = (uint8_t)v.n; }
  return (uint8_t)rxLen_;
}
int TwoWire::available() { return rxLen_ - rxPos_; }
int TwoWire::read() { return rxPos_ < rxLen_ ? rx_[rxPos_++] : -1; }
int TwoWire::peek() { return rxPos_ < rxLen_ ? rx_[rxPos_] : -1; }

// ---------------------------------------------------------------- SPI
SPIClass SPI;
uint8_t SPIClass::transfer(uint8_t b) { bc::spiBytes(&b, 1); return 0; }
uint16_t SPIClass::transfer16(uint16_t w) { uint8_t b[2] = {(uint8_t)(w >> 8), (uint8_t)w}; bc::spiBytes(b, 2); return 0; }
void SPIClass::transfer(void *buf, size_t n) { bc::spiBytes((const uint8_t *)buf, n); memset(buf, 0, n); }
void SPIClass::writeBytes(const uint8_t *data, uint32_t n) { bc::spiBytes(data, n); }
