package player

import (
	"bufio"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"math/rand"
	"os"
	"os/exec"
	"runtime"
	"strings"
	"sync"
	"time"

	"github.com/Evan1238/Lirava/desktop/internal/model"
	"github.com/Evan1238/Lirava/desktop/internal/online"
	"github.com/Evan1238/Lirava/desktop/internal/store"
)

var eqBandsHz = [10]int{31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000}

type mpvMeta struct {
	SampleRateHz int
	BitDepth     int
	BitrateKbps  int
	Channels     int
	CodecLabel   string
}

// Engine manages desktop playback state, queue, and optional native mpv Pure Direct IPC.
type Engine struct {
	mu       sync.Mutex
	store    *store.Store
	online   *online.Engine
	mockMode bool
	mpvPath  string

	proc     *exec.Cmd
	sockPath string
	ipc      io.ReadWriteCloser
	ipcReady chan struct{}
	reqID    int
	loadGen  uint64
	pending  map[int]chan map[string]any
	disposed bool

	queue             []model.Track
	currentIndex      int
	isPlaying         bool
	positionMs        int64
	durationMs        int64
	mpvMeta           mpvMeta
	pendingSeekMs     int64
	pendingAutoPlay   bool
	suppressEofUntil  time.Time

	onState func(model.PlaybackState)
	onTick  func(positionMs, durationMs int64, isPlaying bool, currentIndex int)
}

// NewEngine creates a player engine with optional mpv IPC when mpv is present on PATH.
func NewEngine(st *store.Store, onl *online.Engine, onState func(model.PlaybackState), onTick func(int64, int64, bool, int)) *Engine {
	mpvPath, _ := exec.LookPath("mpv")
	mock := os.Getenv("LIRAVA_MOCK_AUDIO") == "1"
	e := &Engine{
		store:        st,
		online:       onl,
		mockMode:     mock,
		mpvPath:      mpvPath,
		pending:      make(map[int]chan map[string]any),
		queue:        []model.Track{},
		currentIndex: -1,
		onState:      onState,
		onTick:       onTick,
	}
	if !mock && mpvPath != "" && st.Settings().EngineMode == "mpv" {
		go e.startMpv()
	}
	return e
}

// MpvAvailable reports whether a local mpv binary was detected.
func (e *Engine) MpvAvailable() bool {
	return e.mpvPath != ""
}

func (e *Engine) useMpvLocked() bool {
	return !e.mockMode && e.mpvPath != "" && e.store.Settings().EngineMode == "mpv"
}

// EnsureEngineMode starts or stops mpv depending on the active engineMode setting.
func (e *Engine) EnsureEngineMode() {
	e.mu.Lock()
	wantMpv := e.useMpvLocked()
	hasProc := e.proc != nil
	hasTrack := e.currentIndex >= 0 && e.currentIndex < len(e.queue)
	playing := e.isPlaying
	idx := e.currentIndex
	pos := e.positionMs
	e.mu.Unlock()

	if wantMpv && !hasProc {
		go e.startMpv()
		if hasTrack && playing {
			e.PlayIndex(idx, pos, true, "", nil)
			return
		}
	} else if !wantMpv && hasProc {
		e.stopMpv()
	}
	e.emitState()
}

func (e *Engine) startMpv() {
	e.mu.Lock()
	if e.disposed || e.mpvPath == "" || e.proc != nil {
		e.mu.Unlock()
		return
	}
	sock := mpvSocketPath()
	cleanupMpvSocket(sock)
	e.sockPath = sock
	readyCh := make(chan struct{})
	e.ipcReady = readyCh
	s := e.store.Settings()

	ao := "pipewire,alsa,pulse"
	if runtime.GOOS == "windows" {
		ao = "wasapi,win32"
	}

	args := []string{
		"--no-video",
		"--idle=yes",
		"--no-terminal",
		"--force-window=no",
		"--gapless-audio=yes",
		"--audio-client-name=Lirava",
		"--ao=" + ao,
		"--audio-format=float",
		"--audio-swresample-o=resampler=soxr,precision=28",
		"--audio-resample-cutoff=0.96",
		"--audio-buffer=0.25",
		"--demuxer-max-bytes=64MiB",
		fmt.Sprintf("--volume=%d", s.Volume),
		fmt.Sprintf("--speed=%.2f", s.Speed),
		"--input-ipc-server=" + sock,
	}
	cmd := exec.Command(e.mpvPath, args...)
	if err := cmd.Start(); err != nil {
		close(readyCh)
		e.mu.Unlock()
		return
	}
	e.proc = cmd
	e.mu.Unlock()

	go e.connectIPCRetry(sock, readyCh)

	_ = cmd.Wait()
	e.mu.Lock()
	if e.ipc != nil {
		_ = e.ipc.Close()
		e.ipc = nil
	}
	e.proc = nil
	if e.ipcReady == readyCh {
		select {
		case <-readyCh:
		default:
			close(readyCh)
		}
		e.ipcReady = nil
	}
	shouldRestart := !e.disposed && e.useMpvLocked()
	e.mu.Unlock()
	cleanupMpvSocket(sock)

	if shouldRestart {
		time.Sleep(1200 * time.Millisecond)
		go e.startMpv()
	}
}

func (e *Engine) stopMpv() {
	e.mu.Lock()
	ipc := e.ipc
	proc := e.proc
	sock := e.sockPath
	readyCh := e.ipcReady
	e.ipc = nil
	e.proc = nil
	e.ipcReady = nil
	e.mu.Unlock()

	if readyCh != nil {
		select {
		case <-readyCh:
		default:
			close(readyCh)
		}
	}
	if ipc != nil {
		_ = ipc.Close()
	}
	if proc != nil && proc.Process != nil {
		_ = proc.Process.Kill()
	}
	cleanupMpvSocket(sock)
}

func (e *Engine) connectIPCRetry(sock string, readyCh chan struct{}) {
	closeReady := func() {
		if readyCh == nil {
			return
		}
		select {
		case <-readyCh:
		default:
			close(readyCh)
		}
	}
	for attempt := 0; attempt < 40; attempt++ {
		e.mu.Lock()
		if e.disposed || e.sockPath != sock {
			e.mu.Unlock()
			closeReady()
			return
		}
		e.mu.Unlock()

		conn, err := dialMpvIPC(sock)
		if err == nil {
			e.mu.Lock()
			e.ipc = conn
			e.mu.Unlock()
			e.observeProperty(1, "time-pos")
			e.observeProperty(2, "duration")
			e.observeProperty(3, "pause")
			e.observeProperty(4, "eof-reached")
			e.observeProperty(5, "audio-params")
			e.observeProperty(6, "audio-bitrate")
			e.applyAudioChain()
			closeReady()
			e.readIPCLoop(conn)
			return
		}
		time.Sleep(80 * time.Millisecond)
	}
	closeReady()
}

func (e *Engine) waitForMpvIPC(timeout time.Duration) bool {
	e.mu.Lock()
	if e.ipc != nil {
		e.mu.Unlock()
		return true
	}
	if !e.useMpvLocked() || e.disposed {
		e.mu.Unlock()
		return false
	}
	needStart := e.proc == nil
	ch := e.ipcReady
	e.mu.Unlock()

	if needStart {
		go e.startMpv()
	}
	deadline := time.Now().Add(timeout)
	for time.Now().Before(deadline) {
		e.mu.Lock()
		hasIPC := e.ipc != nil
		ch = e.ipcReady
		disposed := e.disposed || !e.useMpvLocked()
		e.mu.Unlock()
		if hasIPC {
			return true
		}
		if disposed {
			return false
		}
		if ch != nil {
			select {
			case <-ch:
				e.mu.Lock()
				hasIPC = e.ipc != nil
				e.mu.Unlock()
				return hasIPC
			case <-time.After(80 * time.Millisecond):
			}
		} else {
			time.Sleep(40 * time.Millisecond)
		}
	}
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.ipc != nil
}

func (e *Engine) readIPCLoop(conn io.ReadWriteCloser) {
	scanner := bufio.NewScanner(conn)
	scanner.Buffer(make([]byte, 64*1024), 1024*1024)
	for scanner.Scan() {
		line := strings.TrimSpace(scanner.Text())
		if line == "" {
			continue
		}
		var msg map[string]any
		if err := json.Unmarshal([]byte(line), &msg); err != nil {
			continue
		}
		e.handleIPCMessage(msg)
	}
}

func (e *Engine) sendCommand(cmd ...any) {
	e.mu.Lock()
	ipc := e.ipc
	if e.mockMode || ipc == nil {
		e.mu.Unlock()
		return
	}
	e.reqID++
	id := e.reqID
	e.mu.Unlock()

	payload, err := json.Marshal(map[string]any{
		"command":    cmd,
		"request_id": id,
	})
	if err != nil {
		return
	}
	payload = append(payload, '\n')
	_, _ = ipc.Write(payload)
}

func (e *Engine) observeProperty(id int, name string) {
	e.sendCommand("observe_property", id, name)
}

func (e *Engine) handleIPCMessage(msg map[string]any) {
	ev, _ := msg["event"].(string)
	if ev == "file-loaded" {
		e.mu.Lock()
		seekMs := e.pendingSeekMs
		e.pendingSeekMs = 0
		autoPlay := e.pendingAutoPlay
		e.isPlaying = autoPlay
		e.mu.Unlock()
		if seekMs > 500 {
			e.sendCommand("seek", float64(seekMs)/1000.0, "absolute")
		}
		e.sendCommand("set_property", "pause", !autoPlay)
		e.emitState()
		return
	}
	if ev == "end-file" {
		if reason, _ := msg["reason"].(string); reason == "error" {
			e.mu.Lock()
			e.isPlaying = false
			e.mu.Unlock()
			e.emitState()
		}
		return
	}
	if ev != "property-change" {
		return
	}
	name, _ := msg["name"].(string)
	switch name {
	case "time-pos":
		if sec, ok := msg["data"].(float64); ok {
			pos := int64(sec * 1000)
			if pos < 0 {
				pos = 0
			}
			e.mu.Lock()
			isLiveStream := e.currentIndex >= 0 && e.currentIndex < len(e.queue) && strings.HasPrefix(e.queue[e.currentIndex].ID, "rp:")
			if isLiveStream {
				// Radio Paradise Ogg FLAC embeds 60+ hour broadcast epoch timestamps; keep UI cleanly inside live elapsed range
				if e.durationMs > 0 {
					e.durationMs = 0
				}
				if pos > 8*3600*1000 {
					pos = 0
				}
			}
			e.positionMs = pos
			dur := e.durationMs
			playing := e.isPlaying
			idx := e.currentIndex
			e.mu.Unlock()
			if e.onTick != nil {
				e.onTick(pos, dur, playing, idx)
			}
		}
	case "duration":
		if sec, ok := msg["data"].(float64); ok && sec > 0 {
			e.mu.Lock()
			isLiveStream := e.currentIndex >= 0 && e.currentIndex < len(e.queue) && strings.HasPrefix(e.queue[e.currentIndex].ID, "rp:")
			var newDur int64
			if !isLiveStream {
				newDur = int64(sec * 1000)
			}
			prevDur := e.durationMs
			diff := newDur - prevDur
			if diff < 0 {
				diff = -diff
			}
			changed := (prevDur == 0 && newDur > 0) || (isLiveStream && prevDur != 0) || (newDur > 0 && diff >= 500)
			if changed {
				e.durationMs = newDur
			}
			e.mu.Unlock()
			if changed {
				e.emitState()
			}
		}
	case "pause":
		if paused, ok := msg["data"].(bool); ok {
			e.mu.Lock()
			changed := e.isPlaying != !paused
			e.isPlaying = !paused
			e.mu.Unlock()
			if changed {
				e.emitState()
			}
		}
	case "eof-reached":
		if reached, ok := msg["data"].(bool); ok && reached {
			e.mu.Lock()
			canEnd := time.Now().After(e.suppressEofUntil)
			e.mu.Unlock()
			if canEnd {
				e.onTrackEnded()
			}
		}
	case "audio-params":
		if data, ok := msg["data"].(map[string]any); ok {
			fmtStr, _ := data["format"].(string)
			depth := 0
			if strings.Contains(fmtStr, "s32") || strings.Contains(fmtStr, "float") {
				depth = 24
			} else if strings.Contains(fmtStr, "s16") {
				depth = 16
			}
			sr := intFromAny(data["samplerate"])
			ch := intFromAny(data["channel-count"])
			if ch <= 0 {
				ch = 2
			}
			e.mu.Lock()
			changed := e.mpvMeta.SampleRateHz != sr || e.mpvMeta.Channels != ch || (depth > 0 && e.mpvMeta.BitDepth != depth)
			e.mpvMeta.SampleRateHz = sr
			e.mpvMeta.Channels = ch
			if depth > 0 {
				e.mpvMeta.BitDepth = depth
			}
			e.mu.Unlock()
			if changed {
				e.emitState()
			}
		}
	case "audio-bitrate":
		if br, ok := msg["data"].(float64); ok && br > 0 {
			kbps := int(br / 1000)
			e.mu.Lock()
			firstReport := e.mpvMeta.BitrateKbps == 0 && kbps > 0
			e.mpvMeta.BitrateKbps = kbps
			e.mu.Unlock()
			if firstReport {
				e.emitState()
			}
		}
	}
}

func (e *Engine) onTrackEnded() {
	e.mu.Lock()
	qLen := len(e.queue)
	idx := e.currentIndex
	e.mu.Unlock()
	if qLen == 0 {
		return
	}
	repeat := e.store.Settings().RepeatMode
	if repeat == "ONE" {
		e.SeekMs(0)
		e.Play()
		return
	}
	if idx < qLen-1 {
		e.Next()
	} else if repeat == "ALL" {
		e.PlayIndex(0, 0, true, "", nil)
	} else {
		e.mu.Lock()
		e.isPlaying = false
		e.mu.Unlock()
		e.emitState()
	}
}

func (e *Engine) applyAudioChain() {
	s := e.store.Settings()
	e.sendCommand("set_property", "volume", s.Volume)
	if s.PureDirect {
		e.sendCommand("set_property", "af", "")
		e.sendCommand("set_property", "speed", 1.0)
		return
	}
	e.sendCommand("set_property", "speed", s.Speed)
	if s.EqEnabled && len(s.EqBands) == 10 {
		var filters []string
		for i, g := range s.EqBands {
			if g > -0.25 && g < 0.25 {
				continue
			}
			filters = append(filters, fmt.Sprintf("equalizer=f=%d:width_type=o:w=1.0:g=%.1f", eqBandsHz[i], g))
		}
		e.sendCommand("set_property", "af", strings.Join(filters, ","))
	} else {
		e.sendCommand("set_property", "af", "")
	}
}

func (e *Engine) resolvePlayableURL(track model.Track, resolvedStreamURL string, headers map[string]string) (string, map[string]string) {
	if strings.HasPrefix(resolvedStreamURL, "http://") || strings.HasPrefix(resolvedStreamURL, "https://") {
		return resolvedStreamURL, headers
	}
	uri := strings.TrimSpace(track.ContentURI)
	if strings.HasPrefix(uri, "file://") {
		p := strings.TrimPrefix(uri, "file://")
		if runtime.GOOS == "windows" && len(p) > 2 && p[0] == '/' && p[2] == ':' {
			p = p[1:]
		}
		return p, nil
	}
	if strings.HasPrefix(uri, "/") {
		return uri, nil
	}
	if e.online != nil && (strings.HasPrefix(uri, "ytmusic://") ||
		strings.HasPrefix(track.ID, "yt:") ||
		track.Source == model.TrackSourceYouTubeMusic ||
		strings.HasPrefix(track.ID, "rp:") ||
		strings.HasPrefix(track.ID, "audius:")) {
		ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
		defer cancel()
		if res, err := e.online.ResolveStream(ctx, track.ID, string(track.Source)); err == nil && res.StreamURL != "" {
			return res.StreamURL, res.Headers
		}
	}
	return uri, headers
}

func (e *Engine) loadIntoMpv(gen uint64, targetURL string, hdrs map[string]string, autoPlay bool) {
	if targetURL == "" {
		return
	}
	if !e.waitForMpvIPC(3 * time.Second) {
		return
	}
	e.mu.Lock()
	stale := e.loadGen != gen || e.disposed || !e.useMpvLocked()
	e.mu.Unlock()
	if stale {
		return
	}

	ua := "LiravaDesktop/2.1"
	var headerList []string
	for k, v := range hdrs {
		if strings.EqualFold(k, "User-Agent") {
			if strings.TrimSpace(v) != "" {
				ua = strings.TrimSpace(v)
			}
			continue
		}
		headerList = append(headerList, fmt.Sprintf("%s: %s", k, v))
	}
	if headerList == nil {
		headerList = []string{}
	}
	e.sendCommand("set_property", "user-agent", ua)
	e.sendCommand("set_property", "http-header-fields", headerList)
	e.sendCommand("loadfile", targetURL, "replace")
	e.sendCommand("set_property", "pause", !autoPlay)
}

// PlayTracks replaces the queue and starts playback at startIndex.
func (e *Engine) PlayTracks(tracks []model.Track, startIndex int, startMs int64, autoPlay bool, resolvedStreamURL string, headers map[string]string) model.PlaybackState {
	if len(tracks) == 0 {
		return e.State()
	}
	if startIndex < 0 {
		startIndex = 0
	}
	if startIndex >= len(tracks) {
		startIndex = len(tracks) - 1
	}
	cp := make([]model.Track, len(tracks))
	copy(cp, tracks)
	e.mu.Lock()
	e.queue = cp
	e.mu.Unlock()
	return e.PlayIndex(startIndex, startMs, autoPlay, resolvedStreamURL, headers)
}

// PlayIndex plays the track at index in the current queue.
func (e *Engine) PlayIndex(index int, startMs int64, autoPlay bool, resolvedStreamURL string, headers map[string]string) model.PlaybackState {
	e.mu.Lock()
	if index < 0 || index >= len(e.queue) {
		e.mu.Unlock()
		return e.State()
	}
	e.currentIndex = index
	track := e.queue[index]
	if startMs < 0 {
		startMs = 0
	}
	e.positionMs = startMs
	e.durationMs = track.DurationMs
	e.mpvMeta = mpvMeta{}
	e.pendingSeekMs = startMs
	e.pendingAutoPlay = autoPlay
	e.isPlaying = autoPlay
	e.suppressEofUntil = time.Now().Add(1200 * time.Millisecond)
	e.loadGen++
	gen := e.loadGen
	useMpv := e.useMpvLocked()
	e.mu.Unlock()

	e.store.RecordPlay(track)

	if useMpv {
		go func() {
			targetURL, hdrs := e.resolvePlayableURL(track, resolvedStreamURL, headers)
			e.loadIntoMpv(gen, targetURL, hdrs, autoPlay)
		}()
	}

	e.emitState()
	return e.State()
}

func (e *Engine) TogglePlayPause() model.PlaybackState {
	e.mu.Lock()
	if e.currentIndex < 0 && len(e.queue) > 0 {
		e.mu.Unlock()
		return e.PlayIndex(0, 0, true, "", nil)
	}
	e.isPlaying = !e.isPlaying
	playing := e.isPlaying
	useMpv := e.useMpvLocked()
	e.mu.Unlock()

	if useMpv {
		e.sendCommand("set_property", "pause", !playing)
	}
	e.emitState()
	return e.State()
}

func (e *Engine) Play() model.PlaybackState {
	e.mu.Lock()
	e.isPlaying = true
	useMpv := e.useMpvLocked()
	e.mu.Unlock()
	if useMpv {
		e.sendCommand("set_property", "pause", false)
	}
	e.emitState()
	return e.State()
}

func (e *Engine) Pause() model.PlaybackState {
	e.mu.Lock()
	e.isPlaying = false
	useMpv := e.useMpvLocked()
	e.mu.Unlock()
	if useMpv {
		e.sendCommand("set_property", "pause", true)
	}
	e.emitState()
	return e.State()
}

func (e *Engine) Next() model.PlaybackState {
	e.mu.Lock()
	qLen := len(e.queue)
	cur := e.currentIndex
	e.mu.Unlock()
	if qLen == 0 {
		return e.State()
	}
	nextIdx := (cur + 1) % qLen
	if e.store.Settings().Shuffle && qLen > 1 {
		pool := make([]int, 0, qLen-1)
		for i := 0; i < qLen; i++ {
			if i != cur {
				pool = append(pool, i)
			}
		}
		nextIdx = pool[rand.Intn(len(pool))]
	}
	return e.PlayIndex(nextIdx, 0, true, "", nil)
}

func (e *Engine) Previous() model.PlaybackState {
	e.mu.Lock()
	qLen := len(e.queue)
	cur := e.currentIndex
	pos := e.positionMs
	e.mu.Unlock()
	if qLen == 0 {
		return e.State()
	}
	if pos > 3500 {
		return e.SeekMs(0)
	}
	prevIdx := (cur - 1 + qLen) % qLen
	return e.PlayIndex(prevIdx, 0, true, "", nil)
}

func (e *Engine) SeekMs(ms int64) model.PlaybackState {
	if ms < 0 {
		ms = 0
	}
	e.mu.Lock()
	e.positionMs = ms
	useMpv := e.useMpvLocked()
	e.mu.Unlock()
	if useMpv {
		e.sendCommand("seek", float64(ms)/1000.0, "absolute")
	}
	e.emitState()
	return e.State()
}

func (e *Engine) SetVolume(vol int) model.PlaybackState {
	if vol < 0 {
		vol = 0
	} else if vol > 100 {
		vol = 100
	}
	e.store.UpdateSettings(store.SettingsPatch{Volume: &vol})
	e.mu.Lock()
	useMpv := e.useMpvLocked()
	e.mu.Unlock()
	if useMpv {
		e.sendCommand("set_property", "volume", vol)
	}
	e.emitState()
	return e.State()
}

func (e *Engine) SetSpeed(speed float64) model.PlaybackState {
	e.store.UpdateSettings(store.SettingsPatch{Speed: &speed})
	e.applyAudioChain()
	e.emitState()
	return e.State()
}

func (e *Engine) SetPureDirect(enabled bool) model.PlaybackState {
	e.store.UpdateSettings(store.SettingsPatch{PureDirect: &enabled})
	e.applyAudioChain()
	e.emitState()
	return e.State()
}

func (e *Engine) SetEq(enabled bool, bands []float64) model.PlaybackState {
	patch := store.SettingsPatch{EqEnabled: &enabled}
	if len(bands) == 10 {
		patch.EqBands = &bands
	}
	e.store.UpdateSettings(patch)
	e.applyAudioChain()
	e.emitState()
	return e.State()
}

func (e *Engine) CycleRepeatMode() model.PlaybackState {
	cur := e.store.Settings().RepeatMode
	next := "ALL"
	if cur == "ALL" {
		next = "ONE"
	} else if cur == "ONE" {
		next = "OFF"
	}
	e.store.UpdateSettings(store.SettingsPatch{RepeatMode: &next})
	e.emitState()
	return e.State()
}

func (e *Engine) ToggleShuffle() model.PlaybackState {
	next := !e.store.Settings().Shuffle
	e.store.UpdateSettings(store.SettingsPatch{Shuffle: &next})
	e.emitState()
	return e.State()
}

func (e *Engine) AddToQueue(track model.Track) model.PlaybackState {
	if track.ID == "" {
		return e.State()
	}
	e.mu.Lock()
	empty := len(e.queue) == 0 || e.currentIndex < 0
	if !empty {
		e.queue = append(e.queue, track)
	}
	e.mu.Unlock()
	if empty {
		return e.PlayTracks([]model.Track{track}, 0, 0, true, "", nil)
	}
	e.emitState()
	return e.State()
}

func (e *Engine) PlayNext(track model.Track) model.PlaybackState {
	if track.ID == "" {
		return e.State()
	}
	e.mu.Lock()
	empty := len(e.queue) == 0 || e.currentIndex < 0
	if !empty {
		insertAt := e.currentIndex + 1
		nextQ := make([]model.Track, 0, len(e.queue)+1)
		nextQ = append(nextQ, e.queue[:insertAt]...)
		nextQ = append(nextQ, track)
		nextQ = append(nextQ, e.queue[insertAt:]...)
		e.queue = nextQ
	}
	e.mu.Unlock()
	if empty {
		return e.PlayTracks([]model.Track{track}, 0, 0, true, "", nil)
	}
	e.emitState()
	return e.State()
}

func (e *Engine) RemoveFromQueue(index int) model.PlaybackState {
	e.mu.Lock()
	if index < 0 || index >= len(e.queue) || index == e.currentIndex {
		e.mu.Unlock()
		return e.State()
	}
	e.queue = append(e.queue[:index], e.queue[index+1:]...)
	if index < e.currentIndex {
		e.currentIndex--
	}
	e.mu.Unlock()
	e.emitState()
	return e.State()
}

func (e *Engine) ReorderQueue(fromIndex, toIndex int) model.PlaybackState {
	e.mu.Lock()
	n := len(e.queue)
	if fromIndex < 0 || fromIndex >= n || toIndex < 0 || toIndex >= n || fromIndex == toIndex {
		e.mu.Unlock()
		return e.State()
	}
	item := e.queue[fromIndex]
	without := append([]model.Track(nil), e.queue[:fromIndex]...)
	without = append(without, e.queue[fromIndex+1:]...)
	rebuilt := make([]model.Track, 0, n)
	rebuilt = append(rebuilt, without[:toIndex]...)
	rebuilt = append(rebuilt, item)
	rebuilt = append(rebuilt, without[toIndex:]...)
	e.queue = rebuilt
	if e.currentIndex == fromIndex {
		e.currentIndex = toIndex
	} else if fromIndex < e.currentIndex && toIndex >= e.currentIndex {
		e.currentIndex--
	} else if fromIndex > e.currentIndex && toIndex <= e.currentIndex {
		e.currentIndex++
	}
	e.mu.Unlock()
	e.emitState()
	return e.State()
}

func (e *Engine) ClearQueue() model.PlaybackState {
	e.mu.Lock()
	if e.currentIndex >= 0 && e.currentIndex < len(e.queue) {
		e.queue = []model.Track{e.queue[e.currentIndex]}
		e.currentIndex = 0
	} else {
		e.queue = []model.Track{}
		e.currentIndex = -1
		e.isPlaying = false
		e.positionMs = 0
		e.durationMs = 0
	}
	e.mu.Unlock()
	e.emitState()
	return e.State()
}

// SyncClientTick updates position/duration/isPlaying from the browser WebAudio engine when mpv is not driving playback.
func (e *Engine) SyncClientTick(positionMs, durationMs int64, isPlaying bool) {
	e.mu.Lock()
	if e.useMpvLocked() {
		e.mu.Unlock()
		return
	}
	if positionMs >= 0 {
		e.positionMs = positionMs
	}
	if durationMs > 0 {
		e.durationMs = durationMs
	}
	stateChanged := e.isPlaying != isPlaying
	e.isPlaying = isPlaying
	dur := e.durationMs
	idx := e.currentIndex
	e.mu.Unlock()

	if e.onTick != nil {
		e.onTick(positionMs, dur, isPlaying, idx)
	}
	if stateChanged {
		e.emitState()
	}
}

// State returns a snapshot of PlaybackState.
func (e *Engine) State() model.PlaybackState {
	e.mu.Lock()
	var current *model.Track
	if e.currentIndex >= 0 && e.currentIndex < len(e.queue) {
		tr := e.queue[e.currentIndex]
		current = &tr
	}
	q := make([]model.Track, len(e.queue))
	copy(q, e.queue)
	idx := e.currentIndex
	playing := e.isPlaying
	pos := e.positionMs
	dur := e.durationMs
	if dur <= 0 && current != nil {
		dur = current.DurationMs
	}
	meta := e.mpvMeta
	e.mu.Unlock()

	s := e.store.Settings()
	var sig *model.SignalInfo
	if current != nil {
		sig = buildSignalInfo(*current, meta, s)
	}

	return model.PlaybackState{
		CurrentTrack:     current,
		Queue:            q,
		CurrentIndex:     idx,
		IsPlaying:        playing,
		PositionMs:       pos,
		DurationMs:       dur,
		Volume:           s.Volume,
		PureDirect:       s.PureDirect,
		EqEnabled:        s.EqEnabled,
		EqBands:          s.EqBands,
		Speed:            s.Speed,
		RepeatMode:       s.RepeatMode,
		Shuffle:          s.Shuffle,
		EngineMode:       s.EngineMode,
		VocalAttenuation: s.VocalAttenuation,
		MpvAvailable:     e.MpvAvailable(),
		SignalInfo:       sig,
	}
}

func (e *Engine) emitState() {
	if e.onState != nil {
		e.onState(e.State())
	}
}

// Dispose shuts down any active mpv subprocess cleanly.
func (e *Engine) Dispose() {
	e.mu.Lock()
	e.disposed = true
	e.mu.Unlock()
	e.stopMpv()
}

func buildSignalInfo(track model.Track, meta mpvMeta, s model.Settings) *model.SignalInfo {
	sr := meta.SampleRateHz
	if sr <= 0 && track.SampleRateHz != nil {
		sr = *track.SampleRateHz
	}
	if sr <= 0 {
		sr = 48000
	}
	var bitDepthPtr *int
	if meta.BitDepth > 0 {
		v := meta.BitDepth
		bitDepthPtr = &v
	} else if track.BitDepth != nil {
		v := *track.BitDepth
		bitDepthPtr = &v
	}
	var bitratePtr *int
	if meta.BitrateKbps > 0 {
		v := meta.BitrateKbps
		bitratePtr = &v
	} else if track.BitrateKbps != nil {
		v := *track.BitrateKbps
		bitratePtr = &v
	}
	ch := meta.Channels
	if ch <= 0 {
		ch = track.ChannelCount
	}
	if ch <= 0 {
		ch = 2
	}

	mime := ""
	if track.MimeType != nil {
		mime = strings.ToLower(*track.MimeType)
	}
	isLossless := strings.Contains(mime, "flac") || strings.Contains(mime, "alac") || strings.Contains(mime, "wav") ||
		(bitDepthPtr != nil && *bitDepthPtr >= 16 && sr >= 44100)
	isHiRes := isLossless && (sr > 48000 || (bitDepthPtr != nil && *bitDepthPtr >= 24))

	codec := meta.CodecLabel
	if codec == "" {
		switch {
		case strings.Contains(mime, "flac"):
			codec = "FLAC"
		case strings.Contains(mime, "alac"):
			codec = "ALAC"
		case strings.Contains(mime, "wav"):
			codec = "PCM WAV"
		case strings.Contains(mime, "opus"):
			codec = "Opus"
		case strings.Contains(mime, "mp4"), strings.Contains(mime, "aac"):
			codec = "AAC"
		case strings.Contains(mime, "mpeg"):
			codec = "MP3"
		case track.Source == model.TrackSourceLocal:
			codec = "Local Audio"
		default:
			codec = "Stream"
		}
	}

	outputTarget := "WebAudio DSP"
	if s.EngineMode == "mpv" {
		if runtime.GOOS == "windows" {
			outputTarget = "Windows WASAPI (mpv)"
		} else {
			outputTarget = "Linux PipeWire / ALSA (mpv)"
		}
	}

	dspChain := "Bit-Transparent"
	if s.PureDirect {
		dspChain = "Pure Direct · Bit-Transparent"
	} else {
		var parts []string
		if s.EqEnabled {
			parts = append(parts, "10-Band EQ")
		}
		if s.VocalAttenuation > 0 {
			parts = append(parts, fmt.Sprintf("Sing -%d%%", s.VocalAttenuation))
		}
		if s.Speed < 0.98 || s.Speed > 1.02 {
			parts = append(parts, fmt.Sprintf("%.2fx", s.Speed))
		}
		if len(parts) > 0 {
			dspChain = strings.Join(parts, " + ")
		} else {
			dspChain = "Float32 DSP"
		}
	}

	sourceLabel := track.FolderName
	if sourceLabel == "" {
		sourceLabel = string(track.Source)
	}

	return &model.SignalInfo{
		SourceLabel:  sourceLabel,
		Codec:        codec,
		SampleRateHz: sr,
		BitDepth:     bitDepthPtr,
		BitrateKbps:  bitratePtr,
		ChannelCount: ch,
		DspChain:     dspChain,
		OutputTarget: outputTarget,
		IsLossless:   isLossless,
		IsHiRes:      isHiRes,
	}
}

func intFromAny(v any) int {
	switch n := v.(type) {
	case float64:
		return int(n)
	case int:
		return n
	}
	return 0
}
