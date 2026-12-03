package com.jondude.esp32projectmaker.runtime

import java.io.IOException

/** Thrown from cooperative-stop checkpoints once Stop was requested. Python sees KeyboardInterrupt("Stopped"). */
class StopRequestedException : RuntimeException("Stopped")

/** No device answered (unknown I2C address, no DHT on the pin…). Python sees OSError(ENODEV), like a NACK. */
class NoDeviceException(message: String) : IOException(message)
