// BenchCore sim bus helpers (NOT included by Arduino.h; only the BenchSensors library pulls this in).
// Synchronous device calls into the app's simulated environment:
//   presenceRead {tx, rx}  -> {"present":0|1,"distanceCm":<float>}   error/timeout => not present, distance -1
//   micRead {gpio}         -> int 0..100                              error/timeout => -1
#pragma once
bool benchPresenceRead(int tx, int rx, float &distanceCm);  // true = present; distanceCm = -1 on failure
int benchMicLevel(int gpio);                                 // 0..100, or -1 on failure
