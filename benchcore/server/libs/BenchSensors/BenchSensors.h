// BenchSensors: BenchCore sim helpers for parts whose real drivers are UART/I2S protocols the sim does not model
// wire-by-wire (LD2410 mmWave presence radar, INMP441 I2S microphone). They read the app's simulated environment
// through the presenceRead / micRead device calls. On bus error/timeout they fail like hardware:
// presence -> false with distance -1, mic level -> -1.
#pragma once
#include "Arduino.h"
#include "BenchBus.h"
inline bool ld2410Presence(int txPin, int rxPin, float &distanceCm) { return benchPresenceRead(txPin, rxPin, distanceCm); }
inline int inmp441Level(int sdPin) { return benchMicLevel(sdPin); }
