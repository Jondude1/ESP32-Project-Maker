package main

// MicroPython raw-REPL client over the serial port: enter raw REPL,
// execute code snippets, upload files in base64 chunks, and verify
// file hashes on-device. This is the same protocol mpremote/pyboard
// use; implemented here because the bench Pi has no Python.

import (
	"encoding/base64"
	"fmt"
	"strings"
	"time"
)

type repl struct {
	sp  *serialPort
	log *jobLog
}

// readUntil accumulates serial output until one of the markers appears
// or the deadline passes. Returns what was read.
func (r *repl) readUntil(deadline time.Time, markers ...string) string {
	var sb strings.Builder
	buf := make([]byte, 512)
	for time.Now().Before(deadline) {
		n, err := r.sp.Read(buf)
		if n > 0 {
			sb.Write(buf[:n])
			s := sb.String()
			for _, m := range markers {
				if strings.Contains(s, m) {
					return s
				}
			}
		}
		if err != nil {
			break
		}
	}
	return sb.String()
}

// drain discards whatever the board prints for d.
func (r *repl) drain(d time.Duration) string {
	return r.readUntil(time.Now().Add(d), "\x00NEVER\x00")
}

// probe reports whether a MicroPython REPL answers on the port.
func (r *repl) probe() bool {
	r.sp.Write([]byte("\x03\x03")) // Ctrl-C x2: interrupt anything running
	time.Sleep(150 * time.Millisecond)
	r.drain(300 * time.Millisecond)
	r.sp.Write([]byte("\r\n"))
	out := r.readUntil(time.Now().Add(1200*time.Millisecond), ">>>")
	return strings.Contains(out, ">>>") || strings.Contains(out, "MicroPython")
}

// enterRaw switches to raw REPL and waits for the '>' prompt.
func (r *repl) enterRaw() error {
	r.sp.Write([]byte("\x03\x03"))
	time.Sleep(120 * time.Millisecond)
	r.drain(250 * time.Millisecond)
	r.sp.Write([]byte("\x01"))
	out := r.readUntil(time.Now().Add(2*time.Second), "raw REPL")
	if !strings.Contains(out, "raw REPL") {
		return fmt.Errorf("board did not enter raw REPL (got %q)", truncate(out, 120))
	}
	r.readUntil(time.Now().Add(500*time.Millisecond), ">")
	return nil
}

// exec runs code in raw REPL and returns its stdout. Protocol: send
// code, Ctrl-D -> "OK", stdout, \x04, stderr, \x04, ">".
func (r *repl) exec(code string) (string, error) {
	if _, err := r.sp.Write([]byte(code)); err != nil {
		return "", err
	}
	if _, err := r.sp.Write([]byte("\x04")); err != nil {
		return "", err
	}
	okOut := r.readUntil(time.Now().Add(3*time.Second), "OK", "\x04")
	if !strings.Contains(okOut, "OK") {
		return "", fmt.Errorf("no OK from raw REPL (got %q)", truncate(okOut, 120))
	}
	stdout := r.readUntil(time.Now().Add(5*time.Second), "\x04")
	stdout = strings.TrimSuffix(stdout, "\x04")
	stderr := r.readUntil(time.Now().Add(2*time.Second), "\x04")
	if strings.Contains(stderr, "Error") || strings.Contains(stderr, "Traceback") {
		return stdout, fmt.Errorf("board error: %s", truncate(strings.TrimSpace(stderr), 300))
	}
	r.readUntil(time.Now().Add(500*time.Millisecond), ">")
	return stdout, nil
}

func (r *repl) exitRaw() {
	r.sp.Write([]byte("\x02")) // Ctrl-B: back to friendly REPL
	time.Sleep(100 * time.Millisecond)
	r.drain(200 * time.Millisecond)
}

// uploadFile writes one file to the board filesystem in base64 chunks.
func (r *repl) uploadFile(path string, content []byte) error {
	if _, err := r.exec(fmt.Sprintf("f=open(%q,'wb')", path)); err != nil {
		return fmt.Errorf("open %s: %w", path, err)
	}
	const chunk = 1024 // raw bytes per exec; base64 inflates to ~1366 chars
	for off := 0; off < len(content); off += chunk {
		end := off + chunk
		if end > len(content) {
			end = len(content)
		}
		b64 := base64.StdEncoding.EncodeToString(content[off:end])
		code := fmt.Sprintf("import binascii\nf.write(binascii.a2b_base64(%q))", b64)
		if _, err := r.exec(code); err != nil {
			r.exec("f.close()")
			return fmt.Errorf("write %s @%d: %w", path, off, err)
		}
	}
	if _, err := r.exec("f.close()"); err != nil {
		return fmt.Errorf("close %s: %w", path, err)
	}
	return nil
}

// hashFile asks the board for the SHA-256 of a file it holds.
func (r *repl) hashFile(path string) (string, error) {
	code := fmt.Sprintf("import hashlib\nprint(hashlib.sha256(open(%q,'rb').read()).hexdigest())", path)
	out, err := r.exec(code)
	if err != nil {
		return "", err
	}
	h := strings.TrimSpace(out)
	if len(h) != 64 {
		return "", fmt.Errorf("unexpected hash reply for %s: %q", path, truncate(h, 80))
	}
	return strings.ToLower(h), nil
}

func truncate(s string, n int) string {
	if len(s) <= n {
		return s
	}
	return s[:n] + "…"
}
