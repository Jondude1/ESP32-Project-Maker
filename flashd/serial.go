package main

// Minimal Linux serial port handling from the standard library only
// (termios via ioctl syscalls). Sufficient for 115200 8N1 raw mode and
// DTR/RTS modem-line control on arm64 Linux (the bench Pi).

import (
	"fmt"
	"os"
	"syscall"
	"time"
	"unsafe"
)

const (
	tcgets = 0x5401
	tcsets = 0x5402
	tiocmbis = 0x5416
	tiocmbic = 0x5417

	tiocmDTR = 0x002
	tiocmRTS = 0x004

	// baud rate code for 115200 in termios c_cflag (BOTHER-free classic encoding)
	b115200 = 0x1002 // CBAUD value used by the Linux kernel for 115200 (B115200 = 0010002 octal)
)

// termios mirrors the kernel struct termios for arm64 (asm-generic).
type termios struct {
	Iflag  uint32
	Oflag  uint32
	Cflag  uint32
	Lflag  uint32
	Line   byte
	Cc     [19]byte
	Ispeed uint32
	Ospeed uint32
}

func ioctl(fd uintptr, req uint, arg unsafe.Pointer) error {
	_, _, errno := syscall.Syscall(syscall.SYS_IOCTL, fd, uintptr(req), uintptr(arg))
	if errno != 0 {
		return errno
	}
	return nil
}

type serialPort struct {
	f *os.File
}

func openSerial(path string) (*serialPort, error) {
	f, err := os.OpenFile(path, os.O_RDWR|syscall.O_NOCTTY|syscall.O_NONBLOCK, 0)
	if err != nil {
		return nil, err
	}
	sp := &serialPort{f: f}
	if err := sp.configure(); err != nil {
		f.Close()
		return nil, err
	}
	// back to blocking mode (reads then honour the termios VTIME)
	const sysFcntl = 25 // arm64
	r1, _, errno := syscall.Syscall(sysFcntl, f.Fd(), 3 /* F_GETFL */, 0)
	if errno != 0 {
		f.Close()
		return nil, errno
	}
	_, _, errno = syscall.Syscall(sysFcntl, f.Fd(), 4 /* F_SETFL */, r1 & ^uintptr(syscall.O_NONBLOCK))
	if errno != 0 {
		f.Close()
		return nil, errno
	}
	return sp, nil
}

func (sp *serialPort) configure() error {
	fd := sp.f.Fd()
	var t termios
	if err := ioctl(fd, tcgets, unsafe.Pointer(&t)); err != nil {
		return fmt.Errorf("tcgets: %w", err)
	}
	// raw mode, 115200, 8N1, CREAD | CLOCAL
	t.Iflag = 0
	t.Oflag = 0
	t.Lflag = 0
	t.Cflag = b115200 | 0x30 /* CS8 */ | 0x80 /* CREAD */ | 0x800 /* CLOCAL */
	t.Cc[6] = 0 // VMIN
	t.Cc[5] = 1 // VTIME = 0.1s
	t.Ispeed = 115200
	t.Ospeed = 115200
	if err := ioctl(fd, tcsets, unsafe.Pointer(&t)); err != nil {
		return fmt.Errorf("tcsets: %w", err)
	}
	return nil
}

func (sp *serialPort) setLines(dtr, rts bool) {
	fd := sp.f.Fd()
	var bits uint32
	if dtr {
		bits |= tiocmDTR
	}
	if rts {
		bits |= tiocmRTS
	}
	if bits != 0 {
		ioctl(fd, tiocmbis, unsafe.Pointer(&bits))
	}
	var clear uint32
	if !dtr {
		clear |= tiocmDTR
	}
	if !rts {
		clear |= tiocmRTS
	}
	if clear != 0 {
		ioctl(fd, tiocmbic, unsafe.Pointer(&clear))
	}
}

// hardReset pulses the ESP32 EN line exactly like esptool: on the
// CP2102/CH340 auto-reset circuit, asserting RTS pulls EN low (reset
// held); releasing it boots the chip. DTR (GPIO0) stays deasserted so
// the chip boots the flashed firmware, not the download stub.
func (sp *serialPort) hardReset() {
	sp.setLines(false, true) // EN low
	time.Sleep(150 * time.Millisecond)
	sp.setLines(false, false) // EN high -> boot
}

func (sp *serialPort) Write(b []byte) (int, error)  { return sp.f.Write(b) }
func (sp *serialPort) Read(b []byte) (int, error)   { return sp.f.Read(b) }
func (sp *serialPort) Close() error                 { return sp.f.Close() }
