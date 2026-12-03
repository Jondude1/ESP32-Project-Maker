# DHT (BenchCore shim of the Adafruit DHT sensor library)
Implemented: DHT(pin, DHT11|DHT12|DHT21|DHT22), begin, readTemperature(S, force), readHumidity, convertCtoF/FtoC,
computeHeatIndex. Each read is one synchronous dhtRead round trip (no 2 s caching, `force` ignored); a client error or
5 s timeout returns NaN like a real DHT timeout. Not implemented: raw bit-banged timing, DHT_Unified.
