// flashd — the ESP32 Project Maker flash service for Jon's bench Pi.
//
// A tiny token-gated HTTP service (Go standard library only, static
// binary) that lives on the Pi next to espflash. The app sends a flash
// package (the exact code that ran in the simulator, hash-stamped);
// flashd identifies the board on USB, REFUSES to flash anything whose
// MAC does not match the package's expectedMac, flashes it, verifies
// file hashes on-device (MicroPython path), and streams the board's
// boot output back.
//
// Endpoints:
//   GET  /health        -> {ok, service, version, espflash, firmware[]}
//   GET  /detect        -> {devices: [{port, chip, mac, flashSize}]}
//   POST /jobs          -> start a flash job, returns {jobId}
//   GET  /jobs/{id}     -> {status, log, result}
//
// Everything except /health requires "Authorization: Bearer <token>".
package main

import (
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"
)

const version = "1.0.0"

var (
	homeDir   string
	token     string
	espflash  string
	jobsMu    sync.Mutex
	jobs      = map[string]*job{}
	jobSeq    int
	startTime = time.Now()
)

// ---------------------------------------------------------------- log

type jobLog struct {
	mu  sync.Mutex
	buf strings.Builder
}

func (l *jobLog) printf(format string, args ...interface{}) {
	l.mu.Lock()
	defer l.mu.Unlock()
	line := fmt.Sprintf(format, args...)
	fmt.Fprintf(&l.buf, "[%s] %s\n", time.Now().Format("15:04:05"), line)
	fmt.Print("flashd: " + line + "\n")
}

func (l *jobLog) string() string {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.buf.String()
}

// ---------------------------------------------------------------- types

type manifestFile struct {
	Path           string  `json:"path"`
	Sha256         string  `json:"sha256"`
	SizeBytes      int     `json:"sizeBytes"`
	Address        *string `json:"address"` // e.g. "0x10000" for binary segments, null for files
	RunsOnHardware *bool   `json:"runsOnHardware"`
}

type manifest struct {
	Format         string         `json:"format"`
	Version        int            `json:"version"`
	ProjectID      string         `json:"projectId"`
	ProjectName    string         `json:"projectName"`
	CreatedAtMs    int64          `json:"createdAtEpochMs"`
	Language       string         `json:"language"` // "micropython" | "arduino"
	Chip           string         `json:"chip"`
	BenchID        string         `json:"benchId"`
	BoardName      string         `json:"boardName"`
	Files          []manifestFile `json:"files"`
	PackageHash    string         `json:"packageHash"`
}

type flashRequest struct {
	Manifest     manifest          `json:"manifest"`
	Files        map[string]string `json:"files"` // path -> base64 content
	ExpectedMac  string            `json:"expectedMac"`
	FlashFirmware bool             `json:"flashFirmware"`
	Port         string            `json:"port"`
}

type deviceInfo struct {
	Port      string `json:"port"`
	Chip      string `json:"chip"`
	Mac       string `json:"mac"`
	FlashSize string `json:"flashSize"`
}

type job struct {
	ID     string
	Status string // queued | running | done | error
	Log    *jobLog
	Result map[string]interface{}
	req    flashRequest
}

// ---------------------------------------------------------------- detect

func serialPorts() []string {
	var out []string
	for _, pat := range []string{"/dev/ttyUSB*", "/dev/ttyACM*"} {
		matches, _ := filepath.Glob(pat)
		sort.Strings(matches)
		out = append(out, matches...)
	}
	return out
}

func boardInfo(port string) (*deviceInfo, error) {
	cmd := exec.Command(espflash, "board-info", "--port", port)
	out, err := cmd.CombinedOutput()
	if err != nil {
		return nil, fmt.Errorf("espflash board-info on %s: %v (%s)", port, err, truncate(string(out), 200))
	}
	d := &deviceInfo{Port: port}
	for _, line := range strings.Split(string(out), "\n") {
		line = strings.TrimSpace(line)
		switch {
		case strings.HasPrefix(line, "Chip type:"):
			d.Chip = strings.TrimSpace(strings.TrimPrefix(line, "Chip type:"))
		case strings.HasPrefix(line, "MAC address:"):
			d.Mac = strings.ToLower(strings.TrimSpace(strings.TrimPrefix(line, "MAC address:")))
		case strings.HasPrefix(line, "Flash size:"):
			d.FlashSize = strings.TrimSpace(strings.TrimPrefix(line, "Flash size:"))
		}
	}
	if d.Mac == "" {
		return nil, fmt.Errorf("could not parse board-info for %s", port)
	}
	return d, nil
}

func detectAll() []deviceInfo {
	ports := serialPorts()
	if len(ports) == 0 {
		// The USB-serial drivers are modules on the Pi's OS; load and retry once.
		exec.Command("modprobe", "cp210x").Run()
		exec.Command("modprobe", "ch341").Run()
		time.Sleep(400 * time.Millisecond)
		ports = serialPorts()
	}
	var out []deviceInfo
	for _, p := range ports {
		if d, err := boardInfo(p); err == nil {
			out = append(out, *d)
		}
	}
	if out == nil {
		out = []deviceInfo{}
	}
	return out
}

// ---------------------------------------------------------------- flashing

func runEspflash(log *jobLog, args ...string) error {
	log.printf("$ espflash %s", strings.Join(args, " "))
	cmd := exec.Command(espflash, args...)
	out, err := cmd.CombinedOutput()
	for _, line := range strings.Split(strings.TrimRight(string(out), "\n"), "\n") {
		if strings.TrimSpace(line) != "" {
			log.printf("  %s", line)
		}
	}
	if err != nil {
		return fmt.Errorf("espflash %s failed: %v", strings.Join(args, " "), err)
	}
	return nil
}

func firmwareImageFor(chip string) (string, error) {
	c := strings.ToLower(chip)
	var name string
	switch {
	case strings.Contains(c, "esp32-s3") || strings.Contains(c, "esp32s3"):
		name = "ESP32_GENERIC_S3-v1.24.1.bin"
	case strings.Contains(c, "esp32"):
		name = "ESP32_GENERIC-v1.24.1.bin"
	default:
		return "", fmt.Errorf("no MicroPython firmware mapping for chip %q", chip)
	}
	p := filepath.Join(homeDir, "firmware", name)
	if _, err := os.Stat(p); err != nil {
		return "", fmt.Errorf("firmware image %s not installed on the Pi", name)
	}
	return p, nil
}

func sha256Hex(b []byte) string {
	h := sha256.Sum256(b)
	return hex.EncodeToString(h[:])
}

// captureBoot opens the port, hard-resets the board and records what
// it prints for d.
func captureBoot(port string, d time.Duration, log *jobLog) string {
	sp, err := openSerial(port)
	if err != nil {
		log.printf("boot capture: cannot open %s: %v", port, err)
		return ""
	}
	defer sp.Close()
	sp.hardReset()
	r := &repl{sp: sp, log: log}
	out := r.drain(d)
	log.printf("boot output:\n%s", strings.TrimSpace(out))
	return out
}

func runJob(j *job) {
	j.Status = "running"
	log := j.Log
	req := j.req
	fail := func(format string, args ...interface{}) {
		log.printf("FAILED: "+format, args...)
		j.Status = "error"
		j.Result = map[string]interface{}{"error": fmt.Sprintf(format, args...)}
	}

	// 1. Verify the package locally before touching any hardware.
	decoded := map[string][]byte{}
	for _, mf := range req.Manifest.Files {
		b64, ok := req.Files[mf.Path]
		if !ok {
			fail("package is missing file %s", mf.Path)
			return
		}
		raw, err := base64.StdEncoding.DecodeString(b64)
		if err != nil {
			fail("file %s is not valid base64", mf.Path)
			return
		}
		if got := sha256Hex(raw); !strings.EqualFold(got, mf.Sha256) {
			fail("hash mismatch for %s (manifest %s, actual %s) — package is corrupt or was edited", mf.Path, mf.Sha256, got)
			return
		}
		decoded[mf.Path] = raw
	}
	log.printf("package verified: %s (%s, %s) hash %s", req.Manifest.ProjectName, req.Manifest.BoardName, req.Manifest.Language, req.Manifest.PackageHash)

	// 2. Identify the board and enforce the expected MAC.
	if req.ExpectedMac == "" {
		fail("no expectedMac in the request — refusing to flash an unidentified board")
		return
	}
	devices := detectAll()
	if len(devices) == 0 {
		fail("no board detected on the Pi's USB ports")
		return
	}
	var dev *deviceInfo
	for i := range devices {
		if req.Port == "" || devices[i].Port == req.Port {
			if strings.EqualFold(devices[i].Mac, req.ExpectedMac) {
				dev = &devices[i]
				break
			}
		}
	}
	if dev == nil {
		found := []string{}
		for _, d := range devices {
			found = append(found, fmt.Sprintf("%s (%s, %s)", d.Port, d.Chip, d.Mac))
		}
		fail("expected board %s not found. Connected: %s — refusing to flash the wrong board", req.ExpectedMac, strings.Join(found, "; "))
		return
	}
	log.printf("board confirmed: %s %s MAC %s on %s", dev.Chip, dev.FlashSize, dev.Mac, dev.Port)

	result := map[string]interface{}{
		"mac":         dev.Mac,
		"chip":        dev.Chip,
		"port":        dev.Port,
		"packageHash": req.Manifest.PackageHash,
		"projectName": req.Manifest.ProjectName,
		"boardName":   req.Manifest.BoardName,
		"language":    req.Manifest.Language,
		"flashedAtMs": time.Now().UnixMilli(),
	}

	switch req.Manifest.Language {
	case "micropython":
		if err := flashMicroPython(log, req, dev, decoded, result); err != nil {
			fail("%v", err)
			return
		}
	case "arduino":
		if err := flashBinary(log, req, dev, decoded); err != nil {
			fail("%v", err)
			return
		}
	default:
		fail("unknown package language %q", req.Manifest.Language)
		return
	}

	boot := captureBoot(dev.Port, 4*time.Second, log)
	result["bootLog"] = boot
	j.Result = result
	j.Status = "done"
	log.printf("DONE: %s flashed to %s", req.Manifest.ProjectName, dev.Mac)
	if raw, err := json.MarshalIndent(result, "", "  "); err == nil {
		os.WriteFile(filepath.Join(homeDir, "last-result.json"), raw, 0o644)
	}
}

func flashMicroPython(log *jobLog, req flashRequest, dev *deviceInfo, decoded map[string][]byte, result map[string]interface{}) error {
	// Probe for a live MicroPython REPL; flash firmware when asked or
	// when no REPL answers.
	needFirmware := req.FlashFirmware
	if !needFirmware {
		sp, err := openSerial(dev.Port)
		if err != nil {
			return fmt.Errorf("open %s: %w", dev.Port, err)
		}
		r := &repl{sp: sp, log: log}
		alive := r.probe()
		sp.Close()
		if alive {
			log.printf("MicroPython REPL already answers on %s", dev.Port)
		} else {
			log.printf("no MicroPython REPL on %s — will flash firmware", dev.Port)
			needFirmware = true
		}
	}
	if needFirmware {
		img, err := firmwareImageFor(dev.Chip)
		if err != nil {
			return err
		}
		log.printf("flashing MicroPython firmware %s", filepath.Base(img))
		if err := runEspflash(log, "erase-flash", "--port", dev.Port); err != nil {
			return err
		}
		if err := runEspflash(log, "write-bin", "--port", dev.Port, "--baud", "460800", "0x1000", img); err != nil {
			return err
		}
		time.Sleep(800 * time.Millisecond)
	}

	sp, err := openSerial(dev.Port)
	if err != nil {
		return fmt.Errorf("open %s: %w", dev.Port, err)
	}
	defer sp.Close()
	r := &repl{sp: sp, log: log}
	sp.hardReset()
	time.Sleep(600 * time.Millisecond)
	r.drain(800 * time.Millisecond)
	if err := r.enterRaw(); err != nil {
		return err
	}
	verified := map[string]string{}
	for _, mf := range req.Manifest.Files {
		if mf.Address != nil {
			continue // binary segments are not filesystem files
		}
		log.printf("uploading %s (%d bytes)", mf.Path, len(decoded[mf.Path]))
		if err := r.uploadFile(mf.Path, decoded[mf.Path]); err != nil {
			r.exitRaw()
			return err
		}
		got, err := r.hashFile(mf.Path)
		if err != nil {
			r.exitRaw()
			return fmt.Errorf("verify %s: %w", mf.Path, err)
		}
		if !strings.EqualFold(got, mf.Sha256) {
			r.exitRaw()
			return fmt.Errorf("on-device hash mismatch for %s (expected %s, board has %s)", mf.Path, mf.Sha256, got)
		}
		verified[mf.Path] = got
		log.printf("verified on-device: %s sha256 %s…", mf.Path, got[:12])
	}
	r.exitRaw()
	result["verifiedFiles"] = verified
	return nil
}

func flashBinary(log *jobLog, req flashRequest, dev *deviceInfo, decoded map[string][]byte) error {
	type seg struct {
		addr string
		path string
		data []byte
	}
	var segs []seg
	for _, mf := range req.Manifest.Files {
		if mf.Address == nil {
			continue
		}
		segs = append(segs, seg{addr: *mf.Address, path: mf.Path, data: decoded[mf.Path]})
	}
	if len(segs) == 0 {
		return fmt.Errorf("arduino package has no binary segments — compile it on the home stack first")
	}
	sort.Slice(segs, func(i, j int) bool { return segs[i].addr < segs[j].addr })
	tmp, err := os.MkdirTemp("", "flashd-job-")
	if err != nil {
		return err
	}
	defer os.RemoveAll(tmp)
	for _, s := range segs {
		fp := filepath.Join(tmp, filepath.Base(s.path))
		if err := os.WriteFile(fp, s.data, 0o644); err != nil {
			return err
		}
		if err := runEspflash(log, "write-bin", "--port", dev.Port, "--baud", "460800", s.addr, fp); err != nil {
			return err
		}
	}
	return nil
}

// ---------------------------------------------------------------- http

func auth(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Authorization") != "Bearer "+token {
			writeJSON(w, http.StatusUnauthorized, map[string]interface{}{"ok": false, "error": "bad or missing token"})
			return
		}
		next(w, r)
	}
}

func writeJSON(w http.ResponseWriter, code int, v interface{}) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(code)
	json.NewEncoder(w).Encode(v)
}

func main() {
	homeDir = os.Getenv("FLASHD_HOME")
	if homeDir == "" {
		homeDir = "/config/flashd"
	}
	espflash = filepath.Join(homeDir, "espflash")
	token = os.Getenv("FLASHD_TOKEN")
	if token == "" {
		if raw, err := os.ReadFile(filepath.Join(homeDir, "token")); err == nil {
			token = strings.TrimSpace(string(raw))
		}
	}
	if token == "" {
		fmt.Fprintln(os.Stderr, "flashd: no token (set FLASHD_TOKEN or "+homeDir+"/token)")
		os.Exit(1)
	}
	port := os.Getenv("FLASHD_PORT")
	if port == "" {
		port = "8652"
	}

	mux := http.NewServeMux()
	mux.HandleFunc("/health", func(w http.ResponseWriter, r *http.Request) {
		fw := []string{}
		entries, _ := os.ReadDir(filepath.Join(homeDir, "firmware"))
		for _, e := range entries {
			fw = append(fw, e.Name())
		}
		_, espErr := os.Stat(espflash)
		writeJSON(w, 200, map[string]interface{}{
			"ok": true, "service": "flashd", "version": version,
			"espflash": espErr == nil, "firmware": fw,
			"uptimeSeconds": int(time.Since(startTime).Seconds()),
		})
	})
	mux.HandleFunc("/detect", auth(func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, 200, map[string]interface{}{"devices": detectAll()})
	}))
	mux.HandleFunc("/jobs", auth(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			writeJSON(w, 405, map[string]interface{}{"ok": false, "error": "POST only"})
			return
		}
		var req flashRequest
		dec := json.NewDecoder(http.MaxBytesReader(w, r.Body, 32<<20))
		if err := dec.Decode(&req); err != nil {
			writeJSON(w, 400, map[string]interface{}{"ok": false, "error": "bad package JSON: " + err.Error()})
			return
		}
		if req.Manifest.Format != "esp32-project-maker/flash-package" {
			writeJSON(w, 400, map[string]interface{}{"ok": false, "error": "not a flash package"})
			return
		}
		jobsMu.Lock()
		jobSeq++
		j := &job{ID: fmt.Sprintf("job-%d", jobSeq), Status: "queued", Log: &jobLog{}, req: req}
		jobs[j.ID] = j
		jobsMu.Unlock()
		go runJob(j)
		writeJSON(w, 202, map[string]interface{}{"jobId": j.ID})
	}))
	mux.HandleFunc("/jobs/", auth(func(w http.ResponseWriter, r *http.Request) {
		id := strings.TrimPrefix(r.URL.Path, "/jobs/")
		jobsMu.Lock()
		j := jobs[id]
		jobsMu.Unlock()
		if j == nil {
			writeJSON(w, 404, map[string]interface{}{"ok": false, "error": "no such job"})
			return
		}
		writeJSON(w, 200, map[string]interface{}{
			"jobId": j.ID, "status": j.Status, "log": j.Log.string(), "result": j.Result,
		})
	}))

	fmt.Printf("flashd %s listening on :%s (home %s)\n", version, port, homeDir)
	srv := &http.Server{Addr: ":" + port, Handler: mux}
	if err := srv.ListenAndServe(); err != nil {
		fmt.Fprintln(os.Stderr, "flashd:", err)
		os.Exit(1)
	}
}
