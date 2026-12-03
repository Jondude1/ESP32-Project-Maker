# ESP32 Project Maker - MicroPython `utime` / `time` shim (runs on REAL MicroPython).
# Pure-Python, on top of the native `_bench` module. sleep*() are cooperative-Stop checkpoints
# (the Kotlin bridge throws, which surfaces here as KeyboardInterrupt) and also give machine.Timer
# callbacks their turn - Timers fire from inside sleep/ticks calls, there are no hardware interrupts.
import _bench

_poll = None  # set by machine.py: runs due Timer callbacks


def ticks_ms():
    return _bench.ticksMs() & 0x3FFFFFFF


def ticks_us():
    return _bench.ticksUs() & 0x3FFFFFFF


def ticks_cpu():
    return ticks_us()


def ticks_diff(a, b):
    d = (a - b) & 0x3FFFFFFF
    return d - 0x40000000 if d & 0x20000000 else d


def ticks_add(t, delta):
    return (t + delta) & 0x3FFFFFFF


def sleep_ms(ms):
    end = _bench.ticksMs() + int(ms)
    while True:
        if _poll:
            _poll()
        left = end - _bench.ticksMs()
        if left <= 0:
            _bench.sleepMs(0)  # still a Stop checkpoint
            return
        _bench.sleepMs(min(left, 5) if _poll else left)


def sleep(seconds):
    sleep_ms(int(seconds * 1000))


def sleep_us(us):
    if us >= 2000:
        sleep_ms(us // 1000)
    else:
        end = _bench.ticksUs() + int(us)
        while _bench.ticksUs() < end:
            pass


def time():
    return _bench.ticksMs() // 1000


def time_ns():
    return _bench.ticksUs() * 1000


def localtime(secs=None):
    return (2026, 1, 1, 0, 0, 0, 3, 1)
