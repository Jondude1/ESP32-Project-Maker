# VL53L5CX (BenchCore register-lite sim)
begin(TwoWire&, addr=0x29) checks ID reg 0x00 == 0xF0; getZones reads 128 bytes at reg 0x10 (64 LE uint16 mm);
getCentreDistanceCm = median of zones 27/28/35/36 / 10. Not the real ST ULD protocol/firmware upload.
