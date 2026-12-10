package store

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"math/big"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"sort"
	"strings"
	"sync"
	"time"

	"github.com/Evan1238/Lirava/desktop/internal/model"
)

// StoreData is the JSON schema persisted in store.json.
type StoreData struct {
	Version       int                  `json:"version"`
	DeviceName    string               `json:"deviceName"`
	Pin           string               `json:"pin"`
	PairedDevices []model.PairedDevice `json:"pairedDevices"`
	Favorites     []model.Track        `json:"favorites"`
	Playlists     []model.UserPlaylist `json:"playlists"`
	History       []model.Track        `json:"history"`
	MusicFolders  []string             `json:"musicFolders"`
	Settings      model.Settings       `json:"settings"`
}

// Store manages persistent Lirava desktop configuration, pairing tokens, and library state.
type Store struct {
	mu        sync.RWMutex
	dataDir   string
	syncDir   string
	storePath string
	data      StoreData
}

// ResolveDataDir determines the platform-appropriate persistent application data folder.
func ResolveDataDir() string {
	if v := strings.TrimSpace(os.Getenv("LIRAVA_DATA_DIR")); v != "" {
		abs, err := filepath.Abs(v)
		if err == nil {
			return abs
		}
		return v
	}
	if runtime.GOOS == "linux" {
		if xdg := strings.TrimSpace(os.Getenv("XDG_DATA_HOME")); xdg != "" {
			return filepath.Join(xdg, "lirava-desktop")
		}
		if home, err := os.UserHomeDir(); err == nil && home != "" {
			return filepath.Join(home, ".local", "share", "lirava-desktop")
		}
	}
	if cfg, err := os.UserConfigDir(); err == nil && cfg != "" {
		return filepath.Join(cfg, "LiravaDesktop")
	}
	return filepath.Join(os.TempDir(), "lirava-desktop")
}

// ResolveSyncFolder determines the target folder for synced tracks uploaded from Android.
func ResolveSyncFolder() string {
	if v := strings.TrimSpace(os.Getenv("LIRAVA_SYNC_DIR")); v != "" {
		abs, err := filepath.Abs(v)
		if err == nil {
			return abs
		}
		return v
	}
	home, err := os.UserHomeDir()
	if err != nil || home == "" {
		return filepath.Join(os.TempDir(), "Lirava Sync")
	}
	return filepath.Join(home, "Music", "Lirava Sync")
}

func defaultMusicFolders(syncDir string) []string {
	home, err := os.UserHomeDir()
	if err != nil || home == "" {
		return []string{syncDir}
	}
	musicDir := filepath.Join(home, "Music")
	if musicDir == syncDir {
		return []string{musicDir}
	}
	return []string{musicDir, syncDir}
}

func generatePin() string {
	n, err := rand.Int(rand.Reader, big.NewInt(900000))
	if err != nil {
		return fmt.Sprintf("%06d", 100000+(time.Now().UnixNano()%900000))
	}
	return fmt.Sprintf("%06d", 100000+n.Int64())
}

func generateUUID() string {
	b := make([]byte, 16)
	_, _ = rand.Read(b)
	b[6] = (b[6] & 0x0f) | 0x40
	b[8] = (b[8] & 0x3f) | 0x80
	return fmt.Sprintf("%08x-%04x-%04x-%04x-%012x", b[0:4], b[4:6], b[6:8], b[8:10], b[10:16])
}

func generateToken() string {
	b := make([]byte, 24)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

func defaultHostName() string {
	h, err := os.Hostname()
	if err == nil && strings.TrimSpace(h) != "" {
		return strings.TrimSpace(h)
	}
	if runtime.GOOS == "windows" {
		return "Lirava Windows"
	}
	return "Lirava Desktop"
}

func createDefaultState(syncDir string) StoreData {
	defaultEngine := "webaudio"
	if runtime.GOOS == "linux" {
		if _, err := exec.LookPath("mpv"); err == nil {
			defaultEngine = "mpv"
		}
	}
	return StoreData{
		Version:       1,
		DeviceName:    defaultHostName(),
		Pin:           generatePin(),
		PairedDevices: []model.PairedDevice{},
		Favorites:     []model.Track{},
		Playlists:     []model.UserPlaylist{},
		History:       []model.Track{},
		MusicFolders:  defaultMusicFolders(syncDir),
		Settings: model.Settings{
			Theme:            "dark",
			Language:         "en",
			PureDirect:       true,
			Volume:           85,
			EqEnabled:        false,
			EqBands:          []float64{0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
			Speed:            1.0,
			RepeatMode:       "OFF",
			Shuffle:          false,
			EngineMode:       defaultEngine,
			VocalAttenuation: 0,
			CrossfadeSec:     0,
		},
	}
}

// New initializes a persistent Store at dataDir (or ResolveDataDir if empty).
func New(dataDir string) (*Store, error) {
	if strings.TrimSpace(dataDir) == "" {
		dataDir = ResolveDataDir()
	}
	syncDir := ResolveSyncFolder()
	if err := os.MkdirAll(dataDir, 0o755); err != nil {
		return nil, err
	}
	if err := os.MkdirAll(syncDir, 0o755); err != nil {
		return nil, err
	}
	s := &Store{
		dataDir:   dataDir,
		syncDir:   syncDir,
		storePath: filepath.Join(dataDir, "store.json"),
	}
	s.load()
	return s, nil
}

func (s *Store) DataDir() string { return s.dataDir }
func (s *Store) SyncDir() string { return s.syncDir }

func (s *Store) load() {
	def := createDefaultState(s.syncDir)
	raw, err := os.ReadFile(s.storePath)
	if err != nil {
		s.data = def
		_ = s.writeAtomicLocked()
		return
	}
	var parsed StoreData
	if err := json.Unmarshal(raw, &parsed); err != nil {
		s.data = def
		_ = s.writeAtomicLocked()
		return
	}
	if parsed.Version == 0 {
		parsed.Version = 1
	}
	if strings.TrimSpace(parsed.DeviceName) == "" {
		parsed.DeviceName = def.DeviceName
	}
	if len(strings.TrimSpace(parsed.Pin)) != 6 {
		parsed.Pin = generatePin()
	}
	if parsed.PairedDevices == nil {
		parsed.PairedDevices = []model.PairedDevice{}
	}
	if parsed.Favorites == nil {
		parsed.Favorites = []model.Track{}
	}
	if parsed.Playlists == nil {
		parsed.Playlists = []model.UserPlaylist{}
	}
	if parsed.History == nil {
		parsed.History = []model.Track{}
	}
	if len(parsed.MusicFolders) == 0 {
		parsed.MusicFolders = def.MusicFolders
	} else {
		parsed.MusicFolders = dedupeStrings(append(parsed.MusicFolders, s.syncDir))
	}
	if parsed.Settings.Theme != "light" {
		parsed.Settings.Theme = "dark"
	}
	if parsed.Settings.Language != "id" {
		parsed.Settings.Language = "en"
	}
	if parsed.Settings.Volume < 0 || parsed.Settings.Volume > 100 {
		parsed.Settings.Volume = 85
	}
	if len(parsed.Settings.EqBands) != 10 {
		parsed.Settings.EqBands = []float64{0, 0, 0, 0, 0, 0, 0, 0, 0, 0}
	}
	if parsed.Settings.Speed < 0.5 || parsed.Settings.Speed > 2.0 {
		parsed.Settings.Speed = 1.0
	}
	if parsed.Settings.RepeatMode != "ALL" && parsed.Settings.RepeatMode != "ONE" {
		parsed.Settings.RepeatMode = "OFF"
	}
	if parsed.Settings.EngineMode != "mpv" {
		parsed.Settings.EngineMode = "webaudio"
	}
	if parsed.Settings.VocalAttenuation < 0 {
		parsed.Settings.VocalAttenuation = 0
	} else if parsed.Settings.VocalAttenuation > 100 {
		parsed.Settings.VocalAttenuation = 100
	}
	if parsed.Settings.CrossfadeSec < 0 {
		parsed.Settings.CrossfadeSec = 0
	} else if parsed.Settings.CrossfadeSec > 8 {
		parsed.Settings.CrossfadeSec = 8
	}
	s.data = parsed
}

func (s *Store) writeAtomicLocked() error {
	payload, err := json.MarshalIndent(s.data, "", "  ")
	if err != nil {
		return err
	}
	tmp := fmt.Sprintf("%s.tmp.%d.%d", s.storePath, os.Getpid(), time.Now().UnixNano())
	if err := os.WriteFile(tmp, payload, 0o600); err != nil {
		return err
	}
	if err := os.Rename(tmp, s.storePath); err != nil {
		_ = os.Remove(tmp)
		return err
	}
	return nil
}

func dedupeStrings(items []string) []string {
	seen := make(map[string]struct{}, len(items))
	out := make([]string, 0, len(items))
	for _, item := range items {
		if item == "" {
			continue
		}
		if _, ok := seen[item]; ok {
			continue
		}
		seen[item] = struct{}{}
		out = append(out, item)
	}
	return out
}

func (s *Store) DeviceName() string {
	s.mu.RLock()
	defer s.mu.RUnlock()
	return s.data.DeviceName
}

func (s *Store) Pin() string {
	s.mu.RLock()
	defer s.mu.RUnlock()
	return s.data.Pin
}

func (s *Store) RotatePin() string {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.data.Pin = generatePin()
	_ = s.writeAtomicLocked()
	return s.data.Pin
}

func (s *Store) PairDevice(pin, deviceName string) *model.PairedDevice {
	s.mu.Lock()
	defer s.mu.Unlock()
	if strings.TrimSpace(pin) != s.data.Pin {
		return nil
	}
	cleanName := strings.TrimSpace(deviceName)
	if len(cleanName) > 64 {
		cleanName = cleanName[:64]
	}
	if cleanName == "" {
		cleanName = "Android Phone"
	}
	now := time.Now().UnixMilli()
	entry := model.PairedDevice{
		Token:      generateToken(),
		DeviceName: cleanName,
		PairedAtMs: now,
		LastSeenMs: now,
	}
	filtered := make([]model.PairedDevice, 0, len(s.data.PairedDevices)+1)
	for _, d := range s.data.PairedDevices {
		if d.DeviceName != cleanName {
			filtered = append(filtered, d)
		}
	}
	filtered = append(filtered, entry)
	s.data.PairedDevices = filtered
	_ = s.writeAtomicLocked()
	return &entry
}

func (s *Store) VerifyToken(token string) *model.PairedDevice {
	if token == "" {
		return nil
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	for i := range s.data.PairedDevices {
		if s.data.PairedDevices[i].Token == token {
			s.data.PairedDevices[i].LastSeenMs = time.Now().UnixMilli()
			copyVal := s.data.PairedDevices[i]
			return &copyVal
		}
	}
	return nil
}

func (s *Store) UnpairDevice(token string) bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := make([]model.PairedDevice, 0, len(s.data.PairedDevices))
	removed := false
	for _, d := range s.data.PairedDevices {
		if d.Token == token {
			removed = true
			continue
		}
		out = append(out, d)
	}
	if removed {
		s.data.PairedDevices = out
		_ = s.writeAtomicLocked()
	}
	return removed
}

func (s *Store) PairedDevices(includeTokens bool) []model.PairedDevice {
	s.mu.RLock()
	defer s.mu.RUnlock()
	out := make([]model.PairedDevice, len(s.data.PairedDevices))
	for i, d := range s.data.PairedDevices {
		if !includeTokens {
			d.Token = ""
		}
		out[i] = d
	}
	return out
}

func (s *Store) Favorites() []model.Track {
	s.mu.RLock()
	defer s.mu.RUnlock()
	out := make([]model.Track, len(s.data.Favorites))
	copy(out, s.data.Favorites)
	return out
}

func (s *Store) ToggleFavorite(track model.Track) (added bool, favorites []model.Track) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if track.ID == "" {
		out := make([]model.Track, len(s.data.Favorites))
		copy(out, s.data.Favorites)
		return false, out
	}
	idx := -1
	for i, t := range s.data.Favorites {
		if t.ID == track.ID {
			idx = i
			break
		}
	}
	if idx >= 0 {
		s.data.Favorites = append(s.data.Favorites[:idx], s.data.Favorites[idx+1:]...)
		added = false
	} else {
		s.data.Favorites = append([]model.Track{track}, s.data.Favorites...)
		added = true
	}
	_ = s.writeAtomicLocked()
	out := make([]model.Track, len(s.data.Favorites))
	copy(out, s.data.Favorites)
	return added, out
}

func (s *Store) History() []model.Track {
	s.mu.RLock()
	defer s.mu.RUnlock()
	out := make([]model.Track, len(s.data.History))
	copy(out, s.data.History)
	return out
}

func (s *Store) RecordPlay(track model.Track) {
	if track.ID == "" {
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	next := make([]model.Track, 0, 80)
	next = append(next, track)
	for _, t := range s.data.History {
		if t.ID != track.ID {
			next = append(next, t)
			if len(next) >= 80 {
				break
			}
		}
	}
	s.data.History = next
	_ = s.writeAtomicLocked()
}

func (s *Store) Playlists() []model.UserPlaylist {
	s.mu.RLock()
	defer s.mu.RUnlock()
	out := make([]model.UserPlaylist, len(s.data.Playlists))
	for i, pl := range s.data.Playlists {
		tracksCopy := make([]model.Track, len(pl.Tracks))
		copy(tracksCopy, pl.Tracks)
		pl.Tracks = tracksCopy
		out[i] = pl
	}
	return out
}

func (s *Store) CreatePlaylist(name string, tracks []model.Track) (model.UserPlaylist, []model.UserPlaylist) {
	s.mu.Lock()
	defer s.mu.Unlock()
	cleanName := strings.TrimSpace(name)
	if cleanName == "" {
		cleanName = "New Playlist"
	}
	seen := make(map[string]struct{}, len(tracks))
	unique := make([]model.Track, 0, len(tracks))
	for _, tr := range tracks {
		if tr.ID == "" {
			continue
		}
		if _, ok := seen[tr.ID]; ok {
			continue
		}
		seen[tr.ID] = struct{}{}
		unique = append(unique, tr)
	}
	pl := model.UserPlaylist{
		ID:          generateUUID(),
		Name:        cleanName,
		Tracks:      unique,
		CreatedAtMs: time.Now().UnixMilli(),
	}
	s.data.Playlists = append([]model.UserPlaylist{pl}, s.data.Playlists...)
	_ = s.writeAtomicLocked()
	return pl, s.playlistsLocked()
}

func (s *Store) AddTrackToPlaylist(playlistID string, track model.Track) (*model.UserPlaylist, []model.UserPlaylist) {
	if track.ID == "" {
		return nil, s.Playlists()
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	for i := range s.data.Playlists {
		if s.data.Playlists[i].ID == playlistID {
			exists := false
			for _, t := range s.data.Playlists[i].Tracks {
				if t.ID == track.ID {
					exists = true
					break
				}
			}
			if !exists {
				s.data.Playlists[i].Tracks = append(s.data.Playlists[i].Tracks, track)
				_ = s.writeAtomicLocked()
			}
			pl := s.data.Playlists[i]
			return &pl, s.playlistsLocked()
		}
	}
	return nil, s.playlistsLocked()
}

func (s *Store) RemoveTrackFromPlaylist(playlistID, trackID string) (*model.UserPlaylist, []model.UserPlaylist) {
	s.mu.Lock()
	defer s.mu.Unlock()
	for i := range s.data.Playlists {
		if s.data.Playlists[i].ID == playlistID {
			filtered := make([]model.Track, 0, len(s.data.Playlists[i].Tracks))
			for _, t := range s.data.Playlists[i].Tracks {
				if t.ID != trackID {
					filtered = append(filtered, t)
				}
			}
			s.data.Playlists[i].Tracks = filtered
			_ = s.writeAtomicLocked()
			pl := s.data.Playlists[i]
			return &pl, s.playlistsLocked()
		}
	}
	return nil, s.playlistsLocked()
}

func (s *Store) DeletePlaylist(playlistID string) (bool, []model.UserPlaylist) {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := make([]model.UserPlaylist, 0, len(s.data.Playlists))
	removed := false
	for _, pl := range s.data.Playlists {
		if pl.ID == playlistID {
			removed = true
			continue
		}
		out = append(out, pl)
	}
	if removed {
		s.data.Playlists = out
		_ = s.writeAtomicLocked()
	}
	return removed, s.playlistsLocked()
}

func (s *Store) playlistsLocked() []model.UserPlaylist {
	out := make([]model.UserPlaylist, len(s.data.Playlists))
	for i, pl := range s.data.Playlists {
		tracksCopy := make([]model.Track, len(pl.Tracks))
		copy(tracksCopy, pl.Tracks)
		pl.Tracks = tracksCopy
		out[i] = pl
	}
	return out
}

func (s *Store) MusicFolders() []string {
	s.mu.RLock()
	defer s.mu.RUnlock()
	out := make([]string, len(s.data.MusicFolders))
	copy(out, s.data.MusicFolders)
	return out
}

func (s *Store) AddMusicFolder(folderPath string) bool {
	trimmed := strings.TrimSpace(folderPath)
	if trimmed == "" {
		return false
	}
	resolved, err := filepath.Abs(trimmed)
	if err != nil {
		return false
	}
	info, err := os.Stat(resolved)
	if err != nil || !info.IsDir() {
		return false
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	for _, f := range s.data.MusicFolders {
		if f == resolved {
			return true
		}
	}
	s.data.MusicFolders = append(s.data.MusicFolders, resolved)
	_ = s.writeAtomicLocked()
	return true
}

func (s *Store) RemoveMusicFolder(folderPath string) bool {
	trimmed := strings.TrimSpace(folderPath)
	if trimmed == "" {
		return false
	}
	resolved, err := filepath.Abs(trimmed)
	if err != nil {
		resolved = trimmed
	}
	if resolved == s.syncDir {
		return false
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	out := make([]string, 0, len(s.data.MusicFolders))
	for _, f := range s.data.MusicFolders {
		if f != resolved {
			out = append(out, f)
		}
	}
	s.data.MusicFolders = out
	_ = s.writeAtomicLocked()
	return true
}

func (s *Store) Settings() model.Settings {
	s.mu.RLock()
	defer s.mu.RUnlock()
	cp := s.data.Settings
	cp.EqBands = append([]float64(nil), s.data.Settings.EqBands...)
	return cp
}

// SettingsPatch specifies optional settings fields to update.
type SettingsPatch struct {
	Theme            *string    `json:"theme,omitempty"`
	Language         *string    `json:"language,omitempty"`
	PureDirect       *bool      `json:"pureDirect,omitempty"`
	Volume           *int       `json:"volume,omitempty"`
	EqEnabled        *bool      `json:"eqEnabled,omitempty"`
	EqBands          *[]float64 `json:"eqBands,omitempty"`
	Speed            *float64   `json:"speed,omitempty"`
	RepeatMode       *string    `json:"repeatMode,omitempty"`
	Shuffle          *bool      `json:"shuffle,omitempty"`
	EngineMode       *string    `json:"engineMode,omitempty"`
	VocalAttenuation *int       `json:"vocalAttenuation,omitempty"`
	CrossfadeSec     *int       `json:"crossfadeSec,omitempty"`
}

func (s *Store) UpdateSettings(patch SettingsPatch) model.Settings {
	s.mu.Lock()
	defer s.mu.Unlock()
	if patch.Theme != nil {
		if *patch.Theme == "light" {
			s.data.Settings.Theme = "light"
		} else {
			s.data.Settings.Theme = "dark"
		}
	}
	if patch.Language != nil {
		if *patch.Language == "id" {
			s.data.Settings.Language = "id"
		} else {
			s.data.Settings.Language = "en"
		}
	}
	if patch.PureDirect != nil {
		s.data.Settings.PureDirect = *patch.PureDirect
	}
	if patch.Volume != nil {
		v := *patch.Volume
		if v < 0 {
			v = 0
		} else if v > 100 {
			v = 100
		}
		s.data.Settings.Volume = v
	}
	if patch.EqEnabled != nil {
		s.data.Settings.EqEnabled = *patch.EqEnabled
	}
	if patch.EqBands != nil && len(*patch.EqBands) == 10 {
		bands := make([]float64, 10)
		for i, b := range *patch.EqBands {
			if b < -12 {
				b = -12
			} else if b > 12 {
				b = 12
			}
			bands[i] = b
		}
		s.data.Settings.EqBands = bands
	}
	if patch.Speed != nil {
		sp := *patch.Speed
		if sp < 0.5 {
			sp = 0.5
		} else if sp > 2.0 {
			sp = 2.0
		}
		s.data.Settings.Speed = sp
	}
	if patch.RepeatMode != nil {
		switch *patch.RepeatMode {
		case "ALL", "ONE":
			s.data.Settings.RepeatMode = *patch.RepeatMode
		default:
			s.data.Settings.RepeatMode = "OFF"
		}
	}
	if patch.Shuffle != nil {
		s.data.Settings.Shuffle = *patch.Shuffle
	}
	if patch.EngineMode != nil {
		if *patch.EngineMode == "mpv" {
			s.data.Settings.EngineMode = "mpv"
		} else {
			s.data.Settings.EngineMode = "webaudio"
		}
	}
	if patch.VocalAttenuation != nil {
		va := *patch.VocalAttenuation
		if va < 0 {
			va = 0
		} else if va > 100 {
			va = 100
		}
		s.data.Settings.VocalAttenuation = va
	}
	if patch.CrossfadeSec != nil {
		cf := *patch.CrossfadeSec
		if cf < 0 {
			cf = 0
		} else if cf > 8 {
			cf = 8
		}
		s.data.Settings.CrossfadeSec = cf
	}
	_ = s.writeAtomicLocked()
	cp := s.data.Settings
	cp.EqBands = append([]float64(nil), s.data.Settings.EqBands...)
	return cp
}

// MergeLibrary performs a 2-way deduplicating merge between phone and desktop libraries.
func (s *Store) MergeLibrary(favorites []model.Track, playlists []model.UserPlaylist, history []model.Track) model.SyncMergeResult {
	s.mu.Lock()
	defer s.mu.Unlock()

	favMap := make(map[string]model.Track, len(s.data.Favorites)+len(favorites))
	favOrder := make([]string, 0, len(s.data.Favorites)+len(favorites))
	for _, t := range s.data.Favorites {
		if t.ID != "" {
			favMap[t.ID] = t
			favOrder = append(favOrder, t.ID)
		}
	}
	favoritesAdded := 0
	for _, t := range favorites {
		if t.ID == "" {
			continue
		}
		if _, ok := favMap[t.ID]; !ok {
			favMap[t.ID] = t
			favOrder = append(favOrder, t.ID)
			favoritesAdded++
		}
	}
	mergedFavs := make([]model.Track, 0, len(favOrder))
	for _, id := range favOrder {
		mergedFavs = append(mergedFavs, favMap[id])
	}
	s.data.Favorites = mergedFavs

	plMap := make(map[string]*model.UserPlaylist, len(s.data.Playlists)+len(playlists))
	for i := range s.data.Playlists {
		pl := s.data.Playlists[i]
		cp := model.UserPlaylist{
			ID:          pl.ID,
			Name:        pl.Name,
			CreatedAtMs: pl.CreatedAtMs,
			Tracks:      append([]model.Track(nil), pl.Tracks...),
		}
		plMap[cp.ID] = &cp
	}
	playlistsAdded := 0
	for _, incoming := range playlists {
		if incoming.ID == "" {
			continue
		}
		existing, ok := plMap[incoming.ID]
		if !ok {
			seen := make(map[string]struct{}, len(incoming.Tracks))
			deduped := make([]model.Track, 0, len(incoming.Tracks))
			for _, tr := range incoming.Tracks {
				if tr.ID == "" {
					continue
				}
				if _, exists := seen[tr.ID]; !exists {
					seen[tr.ID] = struct{}{}
					deduped = append(deduped, tr)
				}
			}
			name := strings.TrimSpace(incoming.Name)
			if name == "" {
				name = "Imported Playlist"
			}
			createdAt := incoming.CreatedAtMs
			if createdAt <= 0 {
				createdAt = time.Now().UnixMilli()
			}
			plMap[incoming.ID] = &model.UserPlaylist{
				ID:          incoming.ID,
				Name:        name,
				CreatedAtMs: createdAt,
				Tracks:      deduped,
			}
			playlistsAdded++
		} else {
			seen := make(map[string]struct{}, len(existing.Tracks))
			for _, tr := range existing.Tracks {
				seen[tr.ID] = struct{}{}
			}
			for _, tr := range incoming.Tracks {
				if tr.ID == "" {
					continue
				}
				if _, exists := seen[tr.ID]; !exists {
					seen[tr.ID] = struct{}{}
					existing.Tracks = append(existing.Tracks, tr)
				}
			}
		}
	}
	mergedPlaylists := make([]model.UserPlaylist, 0, len(plMap))
	for _, pl := range plMap {
		mergedPlaylists = append(mergedPlaylists, *pl)
	}
	sort.Slice(mergedPlaylists, func(i, j int) bool {
		return mergedPlaylists[i].CreatedAtMs > mergedPlaylists[j].CreatedAtMs
	})
	s.data.Playlists = mergedPlaylists

	histSeen := make(map[string]struct{}, 80)
	mergedHistory := make([]model.Track, 0, 80)
	for _, tr := range append(append([]model.Track(nil), s.data.History...), history...) {
		if tr.ID == "" {
			continue
		}
		if _, ok := histSeen[tr.ID]; ok {
			continue
		}
		histSeen[tr.ID] = struct{}{}
		mergedHistory = append(mergedHistory, tr)
		if len(mergedHistory) >= 80 {
			break
		}
	}
	s.data.History = mergedHistory
	_ = s.writeAtomicLocked()

	return model.SyncMergeResult{
		Favorites:              append([]model.Track(nil), s.data.Favorites...),
		Playlists:              s.playlistsLocked(),
		History:                append([]model.Track(nil), s.data.History...),
		FavoritesAddedOnLaptop: favoritesAdded,
		PlaylistsAddedOnLaptop: playlistsAdded,
	}
}
