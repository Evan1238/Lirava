package library

import (
	"encoding/json"
	"fmt"
	"io/fs"
	"net/url"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"

	"github.com/Evan1238/Lirava/desktop/internal/model"
)

type cacheEntry struct {
	Track    model.Track `json:"track"`
	FilePath string      `json:"filePath"`
	MtimeMs  int64       `json:"mtimeMs"`
	Size     int64       `json:"size"`
}

// Indexer scans local music folders, caches metadata, and serves embedded/folder cover art.
type Indexer struct {
	mu          sync.RWMutex
	scanMu      sync.Mutex
	dataDir     string
	cachePath   string
	artCacheDir string
	cache       map[string]cacheEntry
	tracks      []model.Track
	byID        map[string]cacheEntry
}

// NewIndexer creates a local library indexer storing caches in dataDir.
func NewIndexer(dataDir string) (*Indexer, error) {
	artDir := filepath.Join(dataDir, "art-cache")
	if err := os.MkdirAll(artDir, 0o755); err != nil {
		return nil, err
	}
	idx := &Indexer{
		dataDir:     dataDir,
		cachePath:   filepath.Join(dataDir, "scan-cache.json"),
		artCacheDir: artDir,
		cache:       make(map[string]cacheEntry),
		tracks:      []model.Track{},
		byID:        make(map[string]cacheEntry),
	}
	idx.loadCache()
	return idx, nil
}

func (idx *Indexer) loadCache() {
	raw, err := os.ReadFile(idx.cachePath)
	if err != nil {
		return
	}
	var parsed map[string]cacheEntry
	if err := json.Unmarshal(raw, &parsed); err == nil && parsed != nil {
		idx.cache = parsed
	}
}

func (idx *Indexer) saveCacheLocked() {
	payload, err := json.Marshal(idx.cache)
	if err != nil {
		return
	}
	tmp := fmt.Sprintf("%s.tmp.%d", idx.cachePath, os.Getpid())
	if err := os.WriteFile(tmp, payload, 0o644); err != nil {
		return
	}
	if err := os.Rename(tmp, idx.cachePath); err != nil {
		_ = os.Remove(tmp)
	}
}

func collectAudioFiles(folders []string) []string {
	var files []string
	seen := make(map[string]struct{})

	for _, root := range folders {
		root = strings.TrimSpace(root)
		if root == "" {
			continue
		}
		info, err := os.Stat(root)
		if err != nil || !info.IsDir() {
			continue
		}
		rootDepth := strings.Count(filepath.Clean(root), string(filepath.Separator))
		_ = filepath.WalkDir(root, func(p string, d fs.DirEntry, walkErr error) error {
			if walkErr != nil {
				return nil
			}
			name := d.Name()
			if name != "." && strings.HasPrefix(name, ".") {
				if d.IsDir() {
					return filepath.SkipDir
				}
				return nil
			}
			if d.IsDir() {
				depth := strings.Count(filepath.Clean(p), string(filepath.Separator)) - rootDepth
				if depth > 5 {
					return filepath.SkipDir
				}
				return nil
			}
			if isSupportedAudioExt(filepath.Ext(name)) {
				if _, ok := seen[p]; !ok {
					seen[p] = struct{}{}
					files = append(files, p)
				}
			}
			return nil
		})
	}
	return files
}

// ScanFolders scans all configured folders concurrently and refreshes the in-memory track index.
func (idx *Indexer) ScanFolders(folders []string) []model.Track {
	idx.scanMu.Lock()
	defer idx.scanMu.Unlock()

	files := collectAudioFiles(folders)
	results := make([]cacheEntry, 0, len(files))

	idx.mu.RLock()
	existingCache := make(map[string]cacheEntry, len(idx.cache))
	for k, v := range idx.cache {
		existingCache[k] = v
	}
	idx.mu.RUnlock()

	jobs := make(chan string, len(files))
	for _, fp := range files {
		jobs <- fp
	}
	close(jobs)

	var resMu sync.Mutex
	var wg sync.WaitGroup
	workers := 4
	if len(files) < workers {
		workers = len(files)
	}
	if workers < 1 {
		workers = 1
	}

	for w := 0; w < workers; w++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for fp := range jobs {
				st, err := os.Stat(fp)
				if err != nil {
					continue
				}
				mtime := st.ModTime().UnixMilli()
				size := st.Size()
				if cached, ok := existingCache[fp]; ok && cached.MtimeMs == mtime && cached.Size == size && cached.Track.ID != "" {
					resMu.Lock()
					results = append(results, cached)
					resMu.Unlock()
					continue
				}
				probed, err := ProbeFile(fp, false)
				if err != nil {
					continue
				}
				entry := cacheEntry{
					Track:    probed.Track,
					FilePath: probed.FilePath,
					MtimeMs:  probed.MtimeMs,
					Size:     probed.Size,
				}
				resMu.Lock()
				results = append(results, entry)
				resMu.Unlock()
			}
		}()
	}
	wg.Wait()

	sort.Slice(results, func(i, j int) bool {
		return results[i].Track.DateAddedSec > results[j].Track.DateAddedSec
	})

	tracks := make([]model.Track, len(results))
	byID := make(map[string]cacheEntry, len(results))
	newCache := make(map[string]cacheEntry, len(results))
	for i, r := range results {
		tracks[i] = r.Track
		byID[r.Track.ID] = r
		newCache[r.FilePath] = r
	}

	idx.mu.Lock()
	idx.tracks = tracks
	idx.byID = byID
	idx.cache = newCache
	idx.saveCacheLocked()
	idx.mu.Unlock()

	return idx.Tracks()
}

// IndexSingleFile probes and adds or updates a single newly uploaded/synced file.
func (idx *Indexer) IndexSingleFile(filePath, overrideTitle, overrideArtist, overrideAlbum string) (model.Track, error) {
	probed, err := ProbeFile(filePath, true)
	if err != nil {
		return model.Track{}, err
	}
	if strings.TrimSpace(overrideTitle) != "" {
		probed.Track.Title = strings.TrimSpace(overrideTitle)
	}
	if strings.TrimSpace(overrideArtist) != "" {
		probed.Track.Artist = strings.TrimSpace(overrideArtist)
	}
	if strings.TrimSpace(overrideAlbum) != "" {
		probed.Track.Album = strings.TrimSpace(overrideAlbum)
	}
	if len(probed.Picture) > 64 {
		idx.writeArtCache(probed.Track.ID, probed.Picture, probed.PictureExt)
	}

	entry := cacheEntry{
		Track:    probed.Track,
		FilePath: probed.FilePath,
		MtimeMs:  probed.MtimeMs,
		Size:     probed.Size,
	}

	idx.mu.Lock()
	idx.cache[entry.FilePath] = entry
	idx.byID[entry.Track.ID] = entry
	filtered := make([]model.Track, 0, len(idx.tracks)+1)
	filtered = append(filtered, entry.Track)
	for _, t := range idx.tracks {
		if t.ID != entry.Track.ID {
			filtered = append(filtered, t)
		}
	}
	idx.tracks = filtered
	idx.saveCacheLocked()
	idx.mu.Unlock()

	return entry.Track, nil
}

// Tracks returns a snapshot of all indexed local tracks.
func (idx *Indexer) Tracks() []model.Track {
	idx.mu.RLock()
	defer idx.mu.RUnlock()
	out := make([]model.Track, len(idx.tracks))
	copy(out, idx.tracks)
	return out
}

// TrackCount returns the number of indexed local tracks.
func (idx *Indexer) TrackCount() int {
	idx.mu.RLock()
	defer idx.mu.RUnlock()
	return len(idx.tracks)
}

// ArtCacheDir returns the on-disk artwork cache directory.
func (idx *Indexer) ArtCacheDir() string {
	return idx.artCacheDir
}

// LookupByID returns the track and local OS file path for trackID if indexed.
func (idx *Indexer) LookupByID(trackID string) (model.Track, string, bool) {
	idx.mu.RLock()
	defer idx.mu.RUnlock()
	entry, ok := idx.byID[trackID]
	if !ok {
		return model.Track{}, "", false
	}
	return entry.Track, entry.FilePath, true
}

func safeArtName(trackID string) string {
	var b strings.Builder
	for _, r := range trackID {
		if (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || (r >= '0' && r <= '9') || r == '_' || r == '-' {
			b.WriteRune(r)
		} else {
			b.WriteByte('_')
		}
	}
	return b.String()
}

func (idx *Indexer) writeArtCache(trackID string, data []byte, ext string) string {
	if ext == "" {
		ext = "jpg"
	}
	safe := safeArtName(trackID)
	outPath := filepath.Join(idx.artCacheDir, safe+"."+ext)
	if err := os.WriteFile(outPath, data, 0o644); err == nil {
		return outPath
	}
	return ""
}

// GetCoverArtPath extracts and caches embedded cover art (or adjacent folder art) for trackID.
func (idx *Indexer) GetCoverArtPath(trackID string) (string, string) {
	_, filePath, ok := idx.LookupByID(trackID)
	if !ok || filePath == "" {
		return "", ""
	}
	safe := safeArtName(trackID)
	for _, ext := range []string{"jpg", "png", "webp"} {
		p := filepath.Join(idx.artCacheDir, safe+"."+ext)
		if st, err := os.Stat(p); err == nil && st.Size() > 64 {
			return p, mimeForImageExt(ext)
		}
	}
	noMarker := filepath.Join(idx.artCacheDir, safe+".none")
	if _, err := os.Stat(noMarker); err == nil {
		return "", ""
	}

	if probed, err := ProbeFile(filePath, true); err == nil && len(probed.Picture) > 64 {
		outPath := idx.writeArtCache(trackID, probed.Picture, probed.PictureExt)
		if outPath != "" {
			return outPath, mimeForImageExt(probed.PictureExt)
		}
	}

	// Fallback: look for folder cover art (cover.jpg, folder.jpg, cover.png, etc.)
	dir := filepath.Dir(filePath)
	for _, candidate := range []string{"cover.jpg", "cover.jpeg", "folder.jpg", "front.jpg", "album.jpg", "cover.png", "folder.png"} {
		cp := filepath.Join(dir, candidate)
		if st, err := os.Stat(cp); err == nil && !st.IsDir() && st.Size() > 64 {
			ext := strings.TrimPrefix(strings.ToLower(filepath.Ext(candidate)), ".")
			if ext == "jpeg" {
				ext = "jpg"
			}
			return cp, mimeForImageExt(ext)
		}
	}

	_ = os.WriteFile(noMarker, []byte("1"), 0o644)
	return "", ""
}

func mimeForImageExt(ext string) string {
	switch ext {
	case "png":
		return "image/png"
	case "webp":
		return "image/webp"
	default:
		return "image/jpeg"
	}
}

func urlPathEscape(s string) string {
	return url.PathEscape(s)
}
