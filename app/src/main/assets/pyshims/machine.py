# ESP32 Project Maker - virtual MicroPython `machine` module (runs on REAL MicroPython v1.24.1).
# Every hardware access goes through the native `_bench` module -> Kotlin BenchBridge -> the one
# virtual hardware bus. Implemented: Pin, ADC, PWM, I2C/SoftI2C, SPI, UART, Timer, plus freq(),
# reset(), unique_id(), idle(), disable_irq()/enable_irq(), time_pulse_us().
# NOT implemented (raise NotImplementedError honestly): Pin.irq, Timer hardware precision,
# RTC, TouchPad, DAC, SDCard, I2S, deepsleep. Timers only fire inside utime sleeps/ticks calls.
import _bench
import utime

# ESP32 MicroPython constant values (so printed constants match real hardware)
_MODE_IN, _MODE_OUT, _MODE_PUP, _MODE_PDOWN = 0, 1, 2, 3  # BenchBridge.pinMode encoding


class Pin:
    IN = 1
    OUT = 3
    OPEN_DRAIN = 7
    PULL_UP = 2
    PULL_DOWN = 1
    PULL_HOLD = 4
    IRQ_FALLING = 2
    IRQ_RISING = 1
    WAKE_LOW = 4
    WAKE_HIGH = 5

    def __init__(self, id, mode=-1, pull=-1, *, value=None, drive=None, hold=None, alt=None):
        if isinstance(id, Pin):
            id = id._id
        self._id = int(id)
        self._mode = Pin.IN
        self._pull = -1
        self._od_released = True
        if mode != -1 or pull != -1 or value is not None:
            self.init(mode, pull, value=value)

    def init(self, mode=-1, pull=-1, *, value=None, drive=None, hold=None, alt=None):
        if mode != -1:
            self._mode = mode
        if pull != -1:
            self._pull = pull
        self._apply()
        if value is not None:
            self.value(value)

    def _apply(self):
        if self._mode == Pin.OUT:
            _bench.pinMode(self._id, _MODE_OUT)
        elif self._mode == Pin.OPEN_DRAIN:
            self._release()
        elif self._pull == Pin.PULL_UP:
            _bench.pinMode(self._id, _MODE_PUP)
        elif self._pull == Pin.PULL_DOWN:
            _bench.pinMode(self._id, _MODE_PDOWN)
        else:
            _bench.pinMode(self._id, _MODE_IN)

    def _release(self):
        _bench.pinMode(self._id, _MODE_PUP if self._pull == Pin.PULL_UP else _MODE_IN)

    def value(self, x=None):
        if x is None:
            return _bench.pinRead(self._id)
        if self._mode == Pin.OPEN_DRAIN:
            if x:
                self._release()
            else:
                _bench.pinMode(self._id, _MODE_OUT)
                _bench.pinWrite(self._id, 0)
        else:
            _bench.pinWrite(self._id, 1 if x else 0)

    def __call__(self, x=None):
        return self.value(x)

    def on(self):
        self.value(1)

    def off(self):
        self.value(0)

    def toggle(self):
        self.value(0 if self.value() else 1)

    def mode(self, m=None):
        if m is None:
            return self._mode
        self.init(mode=m)

    def pull(self, p=None):
        if p is None:
            return None if self._pull == -1 else self._pull
        self.init(pull=p)

    def irq(self, *args, **kwargs):
        raise NotImplementedError("Pin.irq is not supported by the simulator - poll pin.value() instead")

    def __repr__(self):
        return "Pin(%d)" % self._id


class ADC:
    ATTN_0DB = 0
    ATTN_2_5DB = 1
    ATTN_6DB = 2
    ATTN_11DB = 3
    WIDTH_9BIT = 0
    WIDTH_10BIT = 1
    WIDTH_11BIT = 2
    WIDTH_12BIT = 3

    def __init__(self, pin, *, atten=ATTN_0DB):
        self._id = pin._id if isinstance(pin, Pin) else int(pin)
        self._atten = atten

    def read(self):
        return _bench.adcRead(self._id)

    def read_u16(self):
        return _bench.adcRead(self._id) * 65535 // 4095

    def read_uv(self):
        return _bench.adcRead(self._id) * 3300000 // 4095

    def atten(self, a):
        self._atten = a

    def width(self, w):
        pass


class PWM:
    def __init__(self, pin, freq=5000, duty=None, duty_u16=None, duty_ns=None):
        self._id = pin._id if isinstance(pin, Pin) else int(pin)
        self._freq = freq
        self._duty = 0
        if duty_ns is not None:
            raise NotImplementedError("PWM duty_ns is not supported by the simulator")
        if duty is not None:
            self._duty = int(duty)
        if duty_u16 is not None:
            self._duty = int(duty_u16) >> 6
        self._push()

    def _push(self):
        _bench.pwmSet(self._id, self._freq, max(0, min(1023, self._duty)))

    def init(self, freq=None, duty=None, duty_u16=None, duty_ns=None):
        if freq is not None:
            self._freq = freq
        if duty is not None:
            self._duty = int(duty)
        if duty_u16 is not None:
            self._duty = int(duty_u16) >> 6
        self._push()

    def freq(self, f=None):
        if f is None:
            return self._freq
        self._freq = int(f)
        self._push()

    def duty(self, d=None):
        if d is None:
            return self._duty
        self._duty = int(d)
        self._push()

    def duty_u16(self, d=None):
        if d is None:
            return self._duty << 6
        self._duty = int(d) >> 6
        self._push()

    def deinit(self):
        _bench.pwmStop(self._id)


class I2C:
    """Hardware-style I2C(id, scl=, sda=, freq=). The simulator routes by device address on the
    one virtual I2C bus - the scl/sda pins are accepted but not cross-checked against the wiring."""

    def __init__(self, id=-1, *, scl=None, sda=None, freq=400000):
        self._freq = freq

    def init(self, *args, **kwargs):
        pass

    def deinit(self):
        pass

    def scan(self):
        return _bench.i2cScan()

    def writeto(self, addr, buf, stop=True):
        _bench.i2cWrite(addr, bytes(buf))
        return len(buf)

    def writevto(self, addr, vector, stop=True):
        data = b"".join(bytes(v) for v in vector)
        _bench.i2cWrite(addr, data)
        return len(data)

    def readfrom(self, addr, nbytes, stop=True):
        return _bench.i2cRead(addr, nbytes)

    def readfrom_into(self, addr, buf, stop=True):
        data = _bench.i2cRead(addr, len(buf))
        for i in range(len(buf)):  # no bytearray slice assignment in this build
            buf[i] = data[i]

    def writeto_mem(self, addr, memaddr, buf, *, addrsize=8):
        _bench.i2cWrite(addr, _memaddr(memaddr, addrsize) + bytes(buf))

    def readfrom_mem(self, addr, memaddr, nbytes, *, addrsize=8):
        return _bench.i2cWriteRead(addr, _memaddr(memaddr, addrsize), nbytes)

    def readfrom_mem_into(self, addr, memaddr, buf, *, addrsize=8):
        data = _bench.i2cWriteRead(addr, _memaddr(memaddr, addrsize), len(buf))
        for i in range(len(buf)):
            buf[i] = data[i]


def _memaddr(memaddr, addrsize):
    if addrsize == 16:
        return bytes([(memaddr >> 8) & 0xFF, memaddr & 0xFF])
    return bytes([memaddr & 0xFF])


class SoftI2C(I2C):
    def __init__(self, scl=None, sda=None, *, freq=400000, timeout=255):
        I2C.__init__(self, -1, scl=scl, sda=sda, freq=freq)


class SPI:
    MSB = 0
    LSB = 1

    def __init__(self, id=-1, baudrate=1000000, *, polarity=0, phase=0, bits=8, firstbit=0, sck=None, mosi=None, miso=None):
        pass

    def init(self, *args, **kwargs):
        pass

    def deinit(self):
        pass

    def write(self, buf):
        _bench.spiWrite(bytes(buf))

    def read(self, nbytes, write=0x00):
        return _bench.spiRead(nbytes)

    def readinto(self, buf, write=0x00):
        data = _bench.spiRead(len(buf))
        for i in range(len(buf)):  # this MicroPython build has no bytearray slice assignment
            buf[i] = data[i]

    def write_readinto(self, write_buf, read_buf):
        data = _bench.spiWriteRead(bytes(write_buf))
        for i in range(len(read_buf)):  # no bytearray slice assignment in this build
            read_buf[i] = data[i]


class SoftSPI(SPI):
    pass


class UART:
    """Loopback UART: bytes written are readable back (no external device is modelled)."""

    def __init__(self, id, baudrate=9600, *args, **kwargs):
        self._id = id

    def init(self, *args, **kwargs):
        pass

    def deinit(self):
        pass

    def write(self, buf):
        if isinstance(buf, str):
            buf = buf.encode()
        _bench.uartWrite(self._id, bytes(buf))
        return len(buf)

    def read(self, nbytes=-1):
        n = _bench.uartAny(self._id)
        if n == 0:
            return None
        return _bench.uartRead(self._id, n if nbytes < 0 else min(nbytes, n))

    def readline(self):
        out = b""
        while _bench.uartAny(self._id):
            c = _bench.uartRead(self._id, 1)
            out += c
            if c == b"\n":
                break
        return out or None

    def any(self):
        return _bench.uartAny(self._id)

    def flush(self):
        pass


_timers = []


class Timer:
    """Software timer. Callbacks run on the interpreter thread, from inside utime sleep/ticks
    calls (there are no hardware interrupts) - a loop that never sleeps never fires timers."""

    ONE_SHOT = 0
    PERIODIC = 1

    def __init__(self, id=-1, *args, **kwargs):
        self._cb = None
        if kwargs:
            self.init(**kwargs)

    def init(self, *, mode=PERIODIC, period=-1, callback=None, freq=-1, tick_hz=1000):
        if freq != -1:
            period = int(1000 / freq)
        self._mode = mode
        self._period = max(1, int(period))
        self._cb = callback
        self._due = utime.ticks_add(utime.ticks_ms(), self._period)
        if self not in _timers:
            _timers.append(self)

    def deinit(self):
        self._cb = None
        if self in _timers:
            _timers.remove(self)

    def value(self):
        return 0


def _poll_timers():
    for t in list(_timers):
        if t._cb is not None and utime.ticks_diff(utime.ticks_ms(), t._due) >= 0:
            if t._mode == Timer.ONE_SHOT:
                cb = t._cb
                t.deinit()
                cb(t)
            else:
                t._due = utime.ticks_add(t._due, t._period)
                t._cb(t)


utime._poll = _poll_timers


def freq(hz=None):
    return 240000000


def unique_id():
    return b"\xde\xad\xbe\xef\x32\x01"


def idle():
    utime.sleep_ms(1)


def disable_irq():
    return 0


def enable_irq(state=0):
    pass


def reset():
    print("machine.reset(): the simulator does not reboot - stopping the run instead")
    raise SystemExit


def soft_reset():
    reset()


def deepsleep(time_ms=None):
    raise NotImplementedError("deepsleep is not supported by the simulator")


def lightsleep(time_ms=None):
    utime.sleep_ms(time_ms or 0)


def time_pulse_us(pin, pulse_level, timeout_us=1000000):
    """Microseconds the pin stays at pulse_level, -2 if it never reached it, -1 if it never left."""
    start = utime.ticks_us()
    while pin.value() != pulse_level:
        if utime.ticks_diff(utime.ticks_us(), start) > timeout_us:
            return -2
    t0 = utime.ticks_us()
    while pin.value() == pulse_level:
        if utime.ticks_diff(utime.ticks_us(), t0) > timeout_us:
            return -1
    return utime.ticks_diff(utime.ticks_us(), t0)
