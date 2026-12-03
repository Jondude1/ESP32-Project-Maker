// BenchCore entry point: the sketch's setup()/loop() driven like the Arduino runtime does.
#include "Arduino.h"
void setup();
void loop();
int main() {
  bc::start();
  setup();
  for (;;) {
    loop();
    bc::yieldPoint();
  }
}
