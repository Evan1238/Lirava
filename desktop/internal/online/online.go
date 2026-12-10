package online

import (
	"context"
	"crypto/sha1"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"html"
	"io"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
	"unicode"

	"github.com/Evan1238/Lirava/desktop/internal/model"
)

const (
	ytSongsFilter  = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
	ytAlbumsFilter = "EgWKAQIYAWoKEAkQBRAKEAMQBA%3D%3D"
)

var reLrcLine = regexp.MustCompile(`^\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\]\s*(.*)$`)

var regionalMarkers = []string{
	"lagu", "indo", "indonesia", "indonesian", "favorit", "selamanya", "cinta", "sakitnya",
	"negoro", "rembulan", "pundhut", "dangdut", "koplo", "galau", "musik", "terbaru",
	"terpopuler", "hits indo", "campursari", "pop indo", "kenangan", "asmara",
	"bersyarat", "rindu", "hati", "sayang", "kekasih", "malam", "syahdu",
	"datang", "pergi", "aku", "bukan", "jodoh", "mimpi", "manis", "salah", "lirik",
}

const fallbackArtworkSVG = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256">
  <defs>
    <linearGradient id="g" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#2c2c34"/>
      <stop offset="100%" stop-color="#19191f"/>
    </linearGradient>
  </defs>
  <rect width="256" height="256" rx="20" fill="url(#g)"/>
  <circle cx="128" cy="128" r="54" fill="#fa233b" fill-opacity="0.16"/>
  <path d="M148 84v62.5a20.5 20.5 0 1 1-12-18.6V97.4l-36 8.4v49.7a20.5 20.5 0 1 1-12-18.6V95.2a8 8 0 0 1 6.1-7.8l46-10.8A6 6 0 0 1 148 84z" fill="#fa233b"/>
</svg>`

// Engine coordinates YouTube Music, Radio Paradise FLAC, JioSaavn, Audius, Internet Archive, and LRCLIB.
type Engine struct {
	httpClient *http.Client
	artClient  *http.Client
	YTMusic    *YtMusicClient

	mu         sync.RWMutex
	trackURLs  map[string]model.Track
	homeCache  *cachedHome
	newCache   *cachedNew
	radioCache *cachedRadio
}

type cachedHome struct {
	data      model.OnlineHomeResponse
	fetchedAt time.Time
}

type cachedNew struct {
	data      model.OnlineNewResponse
	fetchedAt time.Time
}

type cachedRadio struct {
	data      []model.Track
	fetchedAt time.Time
}

// NewEngine creates an online catalog and stream resolution engine.
func NewEngine() *Engine {
	client := &http.Client{Timeout: 12 * time.Second}
	artClient := &http.Client{Timeout: 6 * time.Second}
	return &Engine{
		httpClient: client,
		artClient:  artClient,
		YTMusic:    NewYtMusicClient(client),
		trackURLs:  make(map[string]model.Track),
	}
}

// ProxyArtURL wraps a remote http(s) artwork URL in /api/art/proxy/<base64url> so browser consoles never see upstream 403/503 errors.
func ProxyArtURL(rawURL string) string {
	trimmed := strings.TrimSpace(rawURL)
	if trimmed == "" {
		return ""
	}
	if strings.HasPrefix(trimmed, "/api/art/") {
		return trimmed
	}
	if !strings.HasPrefix(trimmed, "http://") && !strings.HasPrefix(trimmed, "https://") {
		return trimmed
	}
	return "/api/art/proxy/" + base64.RawURLEncoding.EncodeToString([]byte(trimmed))
}

func proxyArtPtr(p *string) *string {
	if p == nil || strings.TrimSpace(*p) == "" {
		return nil
	}
	proxied := ProxyArtURL(*p)
	return &proxied
}

// ServeArtProxy fetches and caches remote artwork or serves a crisp SVG cover fallback on upstream failure.
func (e *Engine) ServeArtProxy(w http.ResponseWriter, r *http.Request, encodedB64 string, artCacheDir string) {
	serveFallback := func() {
		w.Header().Set("Content-Type", "image/svg+xml; charset=utf-8")
		w.Header().Set("Cache-Control", "public, max-age=300")
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte(fallbackArtworkSVG))
	}

	rawBytes, err := base64.RawURLEncoding.DecodeString(strings.TrimSpace(encodedB64))
	if err != nil || len(rawBytes) == 0 {
		serveFallback()
		return
	}
	targetURL := string(rawBytes)
	u, err := url.Parse(targetURL)
	if err != nil || (u.Scheme != "http" && u.Scheme != "https") || u.Host == "" {
		serveFallback()
		return
	}
	hostOnly := u.Hostname()
	if ip := net.ParseIP(hostOnly); ip != nil && (ip.IsLoopback() || ip.IsPrivate()) {
		serveFallback()
		return
	}

	sum := sha1.Sum([]byte(targetURL))
	cacheKey := "remote_" + hex.EncodeToString(sum[:])[:20]

	if artCacheDir != "" {
		for _, ext := range []string{"jpg", "png", "webp"} {
			p := filepath.Join(artCacheDir, cacheKey+"."+ext)
			if st, err := os.Stat(p); err == nil && st.Size() > 128 {
				if data, err := os.ReadFile(p); err == nil {
					w.Header().Set("Content-Type", mimeForArtExt(ext))
					w.Header().Set("Cache-Control", "public, max-age=86400")
					w.WriteHeader(http.StatusOK)
					_, _ = w.Write(data)
					return
				}
			}
		}
		if st, err := os.Stat(filepath.Join(artCacheDir, cacheKey+".fail")); err == nil && time.Since(st.ModTime()) < 5*time.Minute {
			serveFallback()
			return
		}
	}

	req, err := http.NewRequestWithContext(r.Context(), http.MethodGet, targetURL, nil)
	if err != nil {
		serveFallback()
		return
	}
	req.Header.Set("User-Agent", ytWebUserAgent)
	req.Header.Set("Accept", "image/avif,image/webp,image/png,image/jpeg,image/*,*/*;q=0.8")

	resp, err := e.artClient.Do(req)
	if err != nil {
		if artCacheDir != "" {
			_ = os.WriteFile(filepath.Join(artCacheDir, cacheKey+".fail"), []byte("1"), 0o644)
		}
		serveFallback()
		return
	}
	defer resp.Body.Close()

	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		if artCacheDir != "" {
			_ = os.WriteFile(filepath.Join(artCacheDir, cacheKey+".fail"), []byte("1"), 0o644)
		}
		serveFallback()
		return
	}

	ctype := strings.ToLower(resp.Header.Get("Content-Type"))
	if !strings.HasPrefix(ctype, "image/") {
		serveFallback()
		return
	}

	data, err := io.ReadAll(io.LimitReader(resp.Body, 6*1024*1024))
	if err != nil || len(data) < 128 {
		serveFallback()
		return
	}

	ext := "jpg"
	switch {
	case strings.Contains(ctype, "png"):
		ext = "png"
	case strings.Contains(ctype, "webp"):
		ext = "webp"
	}
	if artCacheDir != "" {
		_ = os.WriteFile(filepath.Join(artCacheDir, cacheKey+"."+ext), data, 0o644)
	}

	w.Header().Set("Content-Type", mimeForArtExt(ext))
	w.Header().Set("Cache-Control", "public, max-age=86400")
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(data)
}

func mimeForArtExt(ext string) string {
	switch ext {
	case "png":
		return "image/png"
	case "webp":
		return "image/webp"
	default:
		return "image/jpeg"
	}
}

func (e *Engine) rememberTracks(tracks []model.Track) {
	if len(tracks) == 0 {
		return
	}
	e.mu.Lock()
	defer e.mu.Unlock()
	for _, tr := range tracks {
		if tr.ID != "" {
			e.trackURLs[tr.ID] = tr
		}
	}
}

// RadioParadiseStations returns the built-in 16-bit/44.1kHz FLAC radio stations with proxied art.
func RadioParadiseStations() []model.Track {
	artMain := ProxyArtURL("https://img.radioparadise.com/covers/l/10867.jpg")
	artMellow := ProxyArtURL("https://img.radioparadise.com/covers/l/10220.jpg")
	artRock := ProxyArtURL("https://img.radioparadise.com/covers/l/8732.jpg")
	artGlobal := ProxyArtURL("https://img.radioparadise.com/covers/l/10540.jpg")
	mimeFlac := "audio/flac"
	kbps900 := 900
	sr441 := 44100
	depth16 := 16
	gEclectic := "Eclectic Lossless"
	gChill := "Ambient & Soul"
	gRock := "Alt-Rock & Indie"
	gWorld := "Global & Groove"

	return []model.Track{
		{
			ID:           "rp:main",
			Title:        "Radio Paradise · Main Mix (16-bit FLAC)",
			Artist:       "Eclectic · Listener-Supported Lossless",
			Album:        "Radio Paradise FLAC",
			ContentURI:   "https://stream.radioparadise.com/flac",
			ArtworkURI:   &artMain,
			MimeType:     &mimeFlac,
			BitrateKbps:  &kbps900,
			SampleRateHz: &sr441,
			BitDepth:     &depth16,
			ChannelCount: 2,
			FolderName:   "Radio Paradise FLAC",
			Source:       model.TrackSourceHiResOnline,
			Genre:        &gEclectic,
		},
		{
			ID:           "rp:mellow",
			Title:        "Radio Paradise · Mellow Mix (16-bit FLAC)",
			Artist:       "Ambient, Acoustic & Soul · Lossless",
			Album:        "Radio Paradise FLAC",
			ContentURI:   "https://stream.radioparadise.com/mellow-flac",
			ArtworkURI:   &artMellow,
			MimeType:     &mimeFlac,
			BitrateKbps:  &kbps900,
			SampleRateHz: &sr441,
			BitDepth:     &depth16,
			ChannelCount: 2,
			FolderName:   "Radio Paradise FLAC",
			Source:       model.TrackSourceHiResOnline,
			Genre:        &gChill,
		},
		{
			ID:           "rp:rock",
			Title:        "Radio Paradise · Rock Mix (16-bit FLAC)",
			Artist:       "Alt-Rock & Indie · Lossless",
			Album:        "Radio Paradise FLAC",
			ContentURI:   "https://stream.radioparadise.com/rock-flac",
			ArtworkURI:   &artRock,
			MimeType:     &mimeFlac,
			BitrateKbps:  &kbps900,
			SampleRateHz: &sr441,
			BitDepth:     &depth16,
			ChannelCount: 2,
			FolderName:   "Radio Paradise FLAC",
			Source:       model.TrackSourceHiResOnline,
			Genre:        &gRock,
		},
		{
			ID:           "rp:global",
			Title:        "Radio Paradise · Global Mix (16-bit FLAC)",
			Artist:       "World, Groove & Jazz · Lossless",
			Album:        "Radio Paradise FLAC",
			ContentURI:   "https://stream.radioparadise.com/global-flac",
			ArtworkURI:   &artGlobal,
			MimeType:     &mimeFlac,
			BitrateKbps:  &kbps900,
			SampleRateHz: &sr441,
			BitDepth:     &depth16,
			ChannelCount: 2,
			FolderName:   "Radio Paradise FLAC",
			Source:       model.TrackSourceHiResOnline,
			Genre:        &gWorld,
		},
	}
}

// FetchRadioStations fetches live currently-playing album covers for Radio Paradise channels 0..3.
func (e *Engine) FetchRadioStations(ctx context.Context) []model.Track {
	e.mu.RLock()
	if e.radioCache != nil && time.Since(e.radioCache.fetchedAt) < 2*time.Minute {
		out := make([]model.Track, len(e.radioCache.data))
		copy(out, e.radioCache.data)
		e.mu.RUnlock()
		return out
	}
	e.mu.RUnlock()

	stations := RadioParadiseStations()
	var wg sync.WaitGroup
	for i := range stations {
		wg.Add(1)
		go func(idx int) {
			defer wg.Done()
			c, cancel := context.WithTimeout(ctx, 4*time.Second)
			defer cancel()
			obj, _, err := e.fetchJSON(c, fmt.Sprintf("https://api.radioparadise.com/api/now_playing?chan=%d", idx))
			if err != nil || obj == nil {
				return
			}
			if cover := firstNonEmpty(asStr(obj["cover"]), asStr(obj["cover_med"])); cover != "" {
				p := ProxyArtURL(cover)
				stations[idx].ArtworkURI = &p
			}
			nowArtist := strings.TrimSpace(asStr(obj["artist"]))
			nowTitle := strings.TrimSpace(asStr(obj["title"]))
			if nowArtist != "" && nowTitle != "" {
				stations[idx].Artist = fmt.Sprintf("Now Playing: %s - %s", nowArtist, nowTitle)
			}
		}(i)
	}
	wg.Wait()

	e.mu.Lock()
	e.radioCache = &cachedRadio{data: stations, fetchedAt: time.Now()}
	e.mu.Unlock()
	return stations
}

func (e *Engine) fetchJSON(ctx context.Context, rawURL string) (map[string]any, []any, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, rawURL, nil)
	if err != nil {
		return nil, nil, err
	}
	req.Header.Set("User-Agent", ytWebUserAgent)
	req.Header.Set("Accept", "application/json, text/plain, */*")

	resp, err := e.httpClient.Do(req)
	if err != nil {
		return nil, nil, err
	}
	defer resp.Body.Close()

	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, nil, fmt.Errorf("HTTP %d from %s", resp.StatusCode, rawURL)
	}
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 4*1024*1024))
	if err != nil {
		return nil, nil, err
	}
	trimmed := strings.TrimSpace(string(raw))
	if strings.HasPrefix(trimmed, "[") {
		var arr []any
		if err := json.Unmarshal(raw, &arr); err != nil {
			return nil, nil, err
		}
		return nil, arr, nil
	}
	var obj map[string]any
	if err := json.Unmarshal(raw, &obj); err != nil {
		return nil, nil, err
	}
	return obj, nil, nil
}

// SearchJioSaavn queries JioSaavn and decrypts 320kbps AAC/M4A stream URLs.
func (e *Engine) SearchJioSaavn(ctx context.Context, query string, limit int) []model.Track {
	clean := strings.TrimSpace(query)
	if clean == "" {
		return nil
	}
	u := fmt.Sprintf("https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&cc=in&includeMetaTags=1&n=%d&p=1&q=%s",
		limit, url.QueryEscape(clean))
	obj, _, err := e.fetchJSON(ctx, u)
	if err != nil || obj == nil {
		return nil
	}
	rows := asSlice(obj["results"])
	tracks := make([]model.Track, 0, len(rows))
	mime := "audio/mp4"
	kbps := 320
	sr := 44100

	for _, raw := range rows {
		row := asMap(raw)
		if row == nil {
			continue
		}
		info := asMap(row["more_info"])
		if info == nil {
			info = row
		}
		enc := asStr(info["encrypted_media_url"])
		if enc == "" {
			continue
		}
		decoded := DesEcbDecryptBase64(enc, "38346591")
		if !strings.HasPrefix(decoded, "http://") && !strings.HasPrefix(decoded, "https://") {
			continue
		}
		decoded = strings.ReplaceAll(decoded, "_96.mp4", "_320.mp4")
		decoded = strings.ReplaceAll(decoded, "_160.mp4", "_320.mp4")

		sec := asInt(info["duration"])
		if sec <= 0 {
			sec = asInt(row["duration"])
		}
		durMs := int64(180000)
		if sec > 0 {
			durMs = int64(sec) * 1000
		}
		title := stripEmojis(html.UnescapeString(firstNonEmpty(asStr(row["title"]), asStr(row["song"]), "Unknown")))
		artist := stripEmojis(html.UnescapeString(firstNonEmpty(asStr(info["music"]), asStr(row["subtitle"]), "Unknown Artist")))
		if len(artist) > 80 {
			artist = artist[:80]
		}
		album := stripEmojis(html.UnescapeString(firstNonEmpty(asStr(info["album"]), "Single")))
		art := ProxyArtURL(strings.ReplaceAll(asStr(row["image"]), "-150x150.", "-500x500."))

		tracks = append(tracks, model.Track{
			ID:           "jiosaavn:" + asStr(row["id"]),
			Title:        title,
			Artist:       artist,
			Album:        album,
			DurationMs:   durMs,
			ContentURI:   decoded,
			ArtworkURI:   strPtrOrNil(art),
			MimeType:     &mime,
			BitrateKbps:  &kbps,
			SampleRateHz: &sr,
			ChannelCount: 2,
			FolderName:   "JioSaavn HD",
			Source:       model.TrackSourceHiResOnline,
		})
	}
	e.rememberTracks(tracks)
	return tracks
}

// SearchAudius queries Audius public API for streamable 320kbps tracks.
func (e *Engine) SearchAudius(ctx context.Context, query string, limit int) []model.Track {
	clean := strings.TrimSpace(query)
	if clean == "" {
		return nil
	}
	u := fmt.Sprintf("https://api.audius.co/v1/tracks/search?query=%s&limit=%d&app_name=LiravaDesktop",
		url.QueryEscape(clean), limit)
	obj, _, err := e.fetchJSON(ctx, u)
	if err != nil || obj == nil {
		return nil
	}
	items := asSlice(obj["data"])
	tracks := make([]model.Track, 0, len(items))
	mime := "audio/mpeg"
	kbps := 320
	sr := 48000

	for _, raw := range items {
		item := asMap(raw)
		if item == nil {
			continue
		}
		id := asStr(item["id"])
		if id == "" {
			continue
		}
		if streamable, ok := item["is_streamable"].(bool); ok && !streamable {
			continue
		}
		durSec := asInt(item["duration"])
		if durSec <= 0 {
			durSec = 180
		}
		artworkMap := asMap(item["artwork"])
		rawArt := firstNonEmpty(asStr(artworkMap["480x480"]), asStr(artworkMap["1000x1000"]), asStr(artworkMap["150x150"]))
		art := ProxyArtURL(rawArt)
		genre := stripEmojis(asStr(item["genre"]))
		artist := stripEmojis(firstNonEmpty(asStr(asMap(item["user"])["name"]), "Audius Artist"))
		title := stripEmojis(firstNonEmpty(asStr(item["title"]), "Unknown"))
		tracks = append(tracks, model.Track{
			ID:           "audius:" + id,
			Title:        title,
			Artist:       artist,
			Album:        "Audius Hi-Fi",
			DurationMs:   int64(durSec) * 1000,
			ContentURI:   fmt.Sprintf("https://api.audius.co/v1/tracks/%s/stream?app_name=LiravaDesktop", url.PathEscape(id)),
			ArtworkURI:   strPtrOrNil(art),
			MimeType:     &mime,
			BitrateKbps:  &kbps,
			SampleRateHz: &sr,
			ChannelCount: 2,
			FolderName:   "Audius 320k",
			Source:       model.TrackSourceHiResOnline,
			Genre:        strPtrOrNil(genre),
		})
	}
	e.rememberTracks(tracks)
	return tracks
}

// SearchArchiveFlac searches Internet Archive audio items with FLAC files.
func (e *Engine) SearchArchiveFlac(ctx context.Context, query string, limit int) []model.Track {
	clean := strings.TrimSpace(query)
	if clean == "" {
		return nil
	}
	q := fmt.Sprintf("(%s) AND mediatype:audio AND format:Flac", clean)
	u := fmt.Sprintf("https://archive.org/advancedsearch.php?q=%s&fl[]=identifier,title,creator&rows=%d&page=1&output=json",
		url.QueryEscape(q), limit)
	obj, _, err := e.fetchJSON(ctx, u)
	if err != nil || obj == nil {
		return nil
	}
	docs := asSlice(asMap(obj["response"])["docs"])
	if len(docs) > 4 {
		docs = docs[:4]
	}

	var mu sync.Mutex
	var wg sync.WaitGroup
	var tracks []model.Track
	mime := "audio/flac"
	kbps := 1411
	sr := 44100
	depth := 16
	genre := "Lossless"

	for _, rawDoc := range docs {
		doc := asMap(rawDoc)
		id := asStr(doc["identifier"])
		if id == "" {
			continue
		}
		wg.Add(1)
		go func(doc map[string]any, id string) {
			defer wg.Done()
			metaObj, _, err := e.fetchJSON(ctx, fmt.Sprintf("https://archive.org/metadata/%s/files", url.PathEscape(id)))
			if err != nil || metaObj == nil {
				return
			}
			files := asSlice(metaObj["result"])
			for _, rf := range files {
				fm := asMap(rf)
				fname := asStr(fm["name"])
				if !strings.HasSuffix(strings.ToLower(fname), ".flac") {
					continue
				}
				durMs := int64(210000)
				if fSec, err := strconv.ParseFloat(asStr(fm["length"]), 64); err == nil && fSec > 0 {
					durMs = int64(fSec * 1000)
				}
				art := ProxyArtURL(fmt.Sprintf("https://archive.org/services/img/%s", url.PathEscape(id)))
				tr := model.Track{
					ID:           "archive:" + id,
					Title:        stripEmojis(firstNonEmpty(asStr(fm["title"]), asStr(doc["title"]), id)),
					Artist:       stripEmojis(firstNonEmpty(asStr(doc["creator"]), "Internet Archive")),
					Album:        "Archive Hi-Res FLAC",
					DurationMs:   durMs,
					ContentURI:   fmt.Sprintf("https://archive.org/download/%s/%s", url.PathEscape(id), url.PathEscape(fname)),
					ArtworkURI:   &art,
					MimeType:     &mime,
					BitrateKbps:  &kbps,
					SampleRateHz: &sr,
					BitDepth:     &depth,
					ChannelCount: 2,
					FolderName:   "Archive FLAC",
					Source:       model.TrackSourceHiResOnline,
					Genre:        &genre,
				}
				mu.Lock()
				tracks = append(tracks, tr)
				mu.Unlock()
				break
			}
		}(doc, id)
	}
	wg.Wait()
	e.rememberTracks(tracks)
	return tracks
}

// FetchHomeCatalog returns pure-English Home editorial cards, shelves, Radio Paradise FLAC, JioSaavn & Audius trending.
func (e *Engine) FetchHomeCatalog(ctx context.Context) model.OnlineHomeResponse {
	e.mu.RLock()
	if e.homeCache != nil && time.Since(e.homeCache.fetchedAt) < 5*time.Minute {
		cached := e.homeCache.data
		e.mu.RUnlock()
		return cached
	}
	e.mu.RUnlock()

	var (
		wg       sync.WaitGroup
		ytPop    []model.YtShelf
		ytElec   []model.YtShelf
		jioHits  []model.Track
		audius   []model.Track
		stations []model.Track
	)

	wg.Add(5)
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 6*time.Second)
		defer cancel()
		ytPop, _ = e.YTMusic.Search(c, "The Weeknd After Hours", ytSongsFilter)
	}()
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 6*time.Second)
		defer cancel()
		ytElec, _ = e.YTMusic.Search(c, "Daft Punk Random Access Memories", ytAlbumsFilter)
	}()
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 6*time.Second)
		defer cancel()
		jioHits = e.SearchJioSaavn(c, "Blinding Lights", 8)
	}()
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 6*time.Second)
		defer cancel()
		audius = e.SearchAudius(c, "synthwave", 6)
	}()
	go func() {
		defer wg.Done()
		stations = e.FetchRadioStations(ctx)
	}()
	wg.Wait()

	if jioHits == nil {
		jioHits = []model.Track{}
	}
	if audius == nil {
		audius = []model.Track{}
	}

	hero := make([]model.CatalogCard, 0, 2)
	shelves := make([]model.CatalogShelf, 0, 8)

	var ytAlbums []interface{}
	var ytSongs []interface{}
	seenHero := make(map[string]struct{})
	seenItem := make(map[string]struct{})

	for _, sh := range append(FilterCleanEnglishShelves(ytElec), FilterCleanEnglishShelves(ytPop)...) {
		for _, it := range sh.Items {
			if _, ok := seenItem[it.ID]; ok {
				continue
			}
			seenItem[it.ID] = struct{}{}
			if it.Kind == model.YtKindSong {
				if tr := it.ToTrack(); tr != nil {
					tr.Title = StripEmojis(tr.Title)
					tr.Artist = StripEmojis(tr.Artist)
					tr.ArtworkURI = proxyArtPtr(tr.ArtworkURI)
					e.rememberTracks([]model.Track{*tr})
					ytSongs = append(ytSongs, *tr)
				}
			} else if it.Kind == model.YtKindAlbum || it.Kind == model.YtKindPlaylist {
				card := ytItemToCatalogCard(it)
				if len(hero) < 2 && card.ArtworkURI != nil {
					if _, dup := seenHero[card.ID]; !dup {
						seenHero[card.ID] = struct{}{}
						heroCard := card
						heroCard.Badge = "Featured Album"
						hero = append(hero, heroCard)
					}
				}
				ytAlbums = append(ytAlbums, card)
			}
		}
	}

	if len(ytAlbums) > 0 {
		shelves = append(shelves, model.CatalogShelf{
			ID:    "yt-essential-albums",
			Title: "Essential Albums",
			Items: ytAlbums,
		})
	}
	if len(ytSongs) > 0 {
		shelves = append(shelves, model.CatalogShelf{
			ID:    "yt-quick-picks",
			Title: "Quick Picks",
			Items: ytSongs,
		})
	}

	if len(hero) < 2 && len(jioHits) > 0 {
		for _, tr := range jioHits {
			if len(hero) >= 2 {
				break
			}
			trCopy := tr
			hero = append(hero, model.CatalogCard{
				ID:         tr.ID,
				Kind:       "SONG",
				Title:      tr.Title,
				Subtitle:   tr.Artist,
				ArtworkURI: tr.ArtworkURI,
				Source:     string(tr.Source),
				Badge:      "320k AAC",
				Track:      &trCopy,
			})
		}
	}
	if len(hero) < 2 && len(stations) > 0 {
		for _, st := range stations {
			if len(hero) >= 2 {
				break
			}
			stCopy := st
			hero = append(hero, model.CatalogCard{
				ID:         st.ID,
				Kind:       "SONG",
				Title:      st.Title,
				Subtitle:   st.Artist,
				ArtworkURI: st.ArtworkURI,
				Source:     string(st.Source),
				Badge:      "Lossless FLAC",
				Track:      &stCopy,
			})
		}
	}

	if len(jioHits) > 0 {
		items := make([]interface{}, 0, len(jioHits))
		for _, tr := range jioHits {
			items = append(items, tr)
		}
		shelves = append(shelves, model.CatalogShelf{
			ID:    "jiosaavn-trending",
			Title: "Popular in 320k AAC",
			Items: items,
		})
	}
	if len(audius) > 0 {
		items := make([]interface{}, 0, len(audius))
		for _, tr := range audius {
			items = append(items, tr)
		}
		shelves = append(shelves, model.CatalogShelf{
			ID:    "audius-hifi",
			Title: "Independent Hi-Fi",
			Items: items,
		})
	}

	res := model.OnlineHomeResponse{
		Hero:           hero,
		Shelves:        shelves,
		RadioStations:  stations,
		JioTrending:    jioHits,
		AudiusTrending: audius,
	}
	e.mu.Lock()
	e.homeCache = &cachedHome{data: res, fetchedAt: time.Now()}
	e.mu.Unlock()
	return res
}

// FetchNewCatalog returns pure-English featured banners, charts, and new releases for /api/online/new.
func (e *Engine) FetchNewCatalog(ctx context.Context) model.OnlineNewResponse {
	e.mu.RLock()
	if e.newCache != nil && time.Since(e.newCache.fetchedAt) < 5*time.Minute {
		cached := e.newCache.data
		e.mu.RUnlock()
		return cached
	}
	e.mu.RUnlock()

	var (
		wg         sync.WaitGroup
		ytRel1     []model.YtShelf
		ytRel2     []model.YtShelf
		chartHits  []model.Track
	)
	wg.Add(3)
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 6*time.Second)
		defer cancel()
		ytRel1, _ = e.YTMusic.Search(c, "Billie Eilish Hit Me Hard and Soft", ytSongsFilter)
	}()
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 6*time.Second)
		defer cancel()
		ytRel2, _ = e.YTMusic.Search(c, "Dua Lipa Radical Optimism", ytAlbumsFilter)
	}()
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 6*time.Second)
		defer cancel()
		chartHits = e.SearchJioSaavn(c, "Coldplay", 12)
	}()
	wg.Wait()

	banners := make([]model.CatalogCard, 0, 2)
	charts := make([]model.Track, 0, 20)
	newReleases := make([]model.CatalogCard, 0, 24)

	cleanExplore := append(FilterCleanEnglishShelves(ytRel1), FilterCleanEnglishShelves(ytRel2)...)

	seenTrack := make(map[string]struct{})
	seenCard := make(map[string]struct{})
	for _, sh := range cleanExplore {
		for _, it := range sh.Items {
			if it.Kind == model.YtKindSong {
				if tr := it.ToTrack(); tr != nil && len(charts) < 20 {
					tr.Title = StripEmojis(tr.Title)
					tr.Artist = StripEmojis(tr.Artist)
					if isLikelyRegional(tr.Title) || isLikelyRegional(tr.Artist) {
						continue
					}
					if _, dup := seenTrack[tr.ID]; dup {
						continue
					}
					seenTrack[tr.ID] = struct{}{}
					tr.ArtworkURI = proxyArtPtr(tr.ArtworkURI)
					e.rememberTracks([]model.Track{*tr})
					charts = append(charts, *tr)
				}
			} else if it.Kind == model.YtKindAlbum || it.Kind == model.YtKindPlaylist {
				card := ytItemToCatalogCard(it)
				if _, dup := seenCard[card.ID]; dup {
					continue
				}
				seenCard[card.ID] = struct{}{}
				if len(banners) < 2 && card.ArtworkURI != nil {
					b := card
					b.Badge = "New Release"
					banners = append(banners, b)
				} else if len(newReleases) < 24 {
					newReleases = append(newReleases, card)
				}
			}
		}
	}

	for _, tr := range chartHits {
		if len(charts) >= 20 {
			break
		}
		if _, dup := seenTrack[tr.ID]; dup {
			continue
		}
		seenTrack[tr.ID] = struct{}{}
		charts = append(charts, tr)
	}

	if len(banners) < 2 && len(charts) > 0 {
		for i := 0; i < len(charts) && len(banners) < 2; i++ {
			tr := charts[i]
			banners = append(banners, model.CatalogCard{
				ID:         tr.ID,
				Kind:       "SONG",
				Title:      tr.Title,
				Subtitle:   tr.Artist,
				ArtworkURI: tr.ArtworkURI,
				Source:     string(tr.Source),
				Badge:      "Top Chart",
				Track:      &tr,
			})
		}
	}

	res := model.OnlineNewResponse{
		Banners:     banners,
		Charts:      charts,
		NewReleases: newReleases,
	}
	e.mu.Lock()
	e.newCache = &cachedNew{data: res, fetchedAt: time.Now()}
	e.mu.Unlock()
	return res
}

// SearchAll searches Archive FLAC, YouTube Music, JioSaavn 320k, and Audius Hi-Fi concurrently.
func (e *Engine) SearchAll(ctx context.Context, query string) model.OnlineSearchResponse {
	clean := strings.TrimSpace(query)
	if clean == "" {
		return model.OnlineSearchResponse{
			Tracks:  []model.Track{},
			Albums:  []model.CatalogCard{},
			Artists: []model.CatalogCard{},
		}
	}

	var (
		wg        sync.WaitGroup
		archive   []model.Track
		jio       []model.Track
		audius    []model.Track
		ytShelves []model.YtShelf
	)

	wg.Add(4)
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 7*time.Second)
		defer cancel()
		archive = e.SearchArchiveFlac(c, clean, 4)
	}()
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 6*time.Second)
		defer cancel()
		jio = e.SearchJioSaavn(c, clean, 12)
	}()
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 6*time.Second)
		defer cancel()
		audius = e.SearchAudius(c, clean, 8)
	}()
	go func() {
		defer wg.Done()
		c, cancel := context.WithTimeout(ctx, 7*time.Second)
		defer cancel()
		ytShelves, _ = e.YTMusic.Search(c, clean, "")
	}()
	wg.Wait()

	var ytTracks []model.Track
	albums := make([]model.CatalogCard, 0)
	artists := make([]model.CatalogCard, 0)
	for _, sh := range ytShelves {
		for _, it := range sh.Items {
			switch it.Kind {
			case model.YtKindSong:
				if tr := it.ToTrack(); tr != nil {
					tr.Title = StripEmojis(tr.Title)
					tr.Artist = StripEmojis(tr.Artist)
					tr.ArtworkURI = proxyArtPtr(tr.ArtworkURI)
					e.rememberTracks([]model.Track{*tr})
					ytTracks = append(ytTracks, *tr)
				}
			case model.YtKindAlbum, model.YtKindPlaylist:
				albums = append(albums, ytItemToCatalogCard(it))
			case model.YtKindArtist:
				artists = append(artists, ytItemToCatalogCard(it))
			}
		}
	}

	tracks := make([]model.Track, 0, len(archive)+len(ytTracks)+len(jio)+len(audius))
	tracks = append(tracks, archive...)
	tracks = append(tracks, ytTracks...)
	tracks = append(tracks, jio...)
	tracks = append(tracks, audius...)

	return model.OnlineSearchResponse{
		Tracks:  tracks,
		Albums:  albums,
		Artists: artists,
	}
}

// FetchDetail fetches an album, playlist, or artist detail page.
func (e *Engine) FetchDetail(ctx context.Context, id, source, kind string) (model.YtCollectionDetail, error) {
	id = strings.TrimSpace(id)
	if id == "" {
		return model.YtCollectionDetail{}, fmt.Errorf("missing id")
	}
	if strings.HasPrefix(id, "archive:") {
		archiveID := strings.TrimPrefix(id, "archive:")
		return e.fetchArchiveDetail(ctx, archiveID)
	}
	detail, err := e.YTMusic.BrowseDetail(ctx, id)
	if err != nil {
		return model.YtCollectionDetail{}, err
	}
	detail.Title = StripEmojis(detail.Title)
	detail.Subtitle = StripEmojis(detail.Subtitle)
	detail.ArtworkURI = proxyArtPtr(detail.ArtworkURI)
	for i := range detail.Tracks {
		detail.Tracks[i].Title = StripEmojis(detail.Tracks[i].Title)
		detail.Tracks[i].Artist = StripEmojis(detail.Tracks[i].Artist)
		detail.Tracks[i].ArtworkURI = proxyArtPtr(detail.Tracks[i].ArtworkURI)
	}
	e.rememberTracks(detail.Tracks)
	return detail, nil
}

func (e *Engine) fetchArchiveDetail(ctx context.Context, archiveID string) (model.YtCollectionDetail, error) {
	metaObj, _, err := e.fetchJSON(ctx, fmt.Sprintf("https://archive.org/metadata/%s", url.PathEscape(archiveID)))
	if err != nil || metaObj == nil {
		return model.YtCollectionDetail{}, fmt.Errorf("archive metadata not found")
	}
	md := asMap(metaObj["metadata"])
	title := StripEmojis(firstNonEmpty(asStr(md["title"]), archiveID))
	creator := StripEmojis(firstNonEmpty(asStr(md["creator"]), "Internet Archive"))
	art := ProxyArtURL(fmt.Sprintf("https://archive.org/services/img/%s", url.PathEscape(archiveID)))
	mime := "audio/flac"
	kbps := 1411
	sr := 44100
	depth := 16

	var tracks []model.Track
	for _, rf := range asSlice(metaObj["files"]) {
		fm := asMap(rf)
		fname := asStr(fm["name"])
		if !strings.HasSuffix(strings.ToLower(fname), ".flac") {
			continue
		}
		durMs := int64(210000)
		if fSec, err := strconv.ParseFloat(asStr(fm["length"]), 64); err == nil && fSec > 0 {
			durMs = int64(fSec * 1000)
		}
		tracks = append(tracks, model.Track{
			ID:           fmt.Sprintf("archive:%s:%s", archiveID, fname),
			Title:        StripEmojis(firstNonEmpty(asStr(fm["title"]), strings.TrimSuffix(fname, ".flac"))),
			Artist:       creator,
			Album:        title,
			DurationMs:   durMs,
			ContentURI:   fmt.Sprintf("https://archive.org/download/%s/%s", url.PathEscape(archiveID), url.PathEscape(fname)),
			ArtworkURI:   &art,
			MimeType:     &mime,
			BitrateKbps:  &kbps,
			SampleRateHz: &sr,
			BitDepth:     &depth,
			ChannelCount: 2,
			FolderName:   "Archive FLAC",
			Source:       model.TrackSourceHiResOnline,
		})
	}
	if tracks == nil {
		tracks = []model.Track{}
	}
	e.rememberTracks(tracks)
	return model.YtCollectionDetail{
		ID:             "archive:" + archiveID,
		Kind:           model.YtKindAlbum,
		Title:          title,
		Subtitle:       creator,
		ArtworkURI:     &art,
		Tracks:         tracks,
		RelatedShelves: []model.YtShelf{},
	}, nil
}

// ResolveStream resolves any online track ID or contentUri into a direct stream URL + headers + local proxy URL.
func (e *Engine) ResolveStream(ctx context.Context, id, source string) (model.StreamResolveResponse, error) {
	id = strings.TrimSpace(id)
	source = strings.TrimSpace(source)
	if id == "" {
		return model.StreamResolveResponse{}, fmt.Errorf("missing id")
	}

	proxyURL := fmt.Sprintf("/api/online/stream?id=%s&source=%s&raw=1", url.QueryEscape(id), url.QueryEscape(source))

	if strings.HasPrefix(id, "yt:") || strings.HasPrefix(id, "ytmusic://") || source == string(model.TrackSourceYouTubeMusic) {
		vid := strings.TrimPrefix(strings.TrimPrefix(id, "yt:"), "ytmusic://")
		resolved, err := e.YTMusic.ResolveStream(ctx, vid)
		if err != nil {
			return model.StreamResolveResponse{}, err
		}
		return model.StreamResolveResponse{
			OK:          true,
			StreamURL:   resolved.URL,
			ProxyURL:    proxyURL,
			MimeType:    resolved.MimeType,
			BitrateKbps: resolved.BitrateKbps,
			Headers:     resolved.Headers,
		}, nil
	}

	for _, st := range RadioParadiseStations() {
		if st.ID == id {
			mime := "audio/flac"
			if st.MimeType != nil {
				mime = *st.MimeType
			}
			return model.StreamResolveResponse{
				OK:          true,
				StreamURL:   st.ContentURI,
				ProxyURL:    proxyURL,
				MimeType:    mime,
				BitrateKbps: 900,
				Headers:     map[string]string{},
			}, nil
		}
	}

	e.mu.RLock()
	cached, ok := e.trackURLs[id]
	e.mu.RUnlock()
	if ok && strings.HasPrefix(cached.ContentURI, "http") {
		mime := "audio/mpeg"
		if cached.MimeType != nil {
			mime = *cached.MimeType
		}
		kbps := 320
		if cached.BitrateKbps != nil {
			kbps = *cached.BitrateKbps
		}
		return model.StreamResolveResponse{
			OK:          true,
			StreamURL:   cached.ContentURI,
			ProxyURL:    proxyURL,
			MimeType:    mime,
			BitrateKbps: kbps,
			Headers:     map[string]string{},
		}, nil
	}

	if strings.HasPrefix(id, "audius:") {
		aid := strings.TrimPrefix(id, "audius:")
		return model.StreamResolveResponse{
			OK:          true,
			StreamURL:   fmt.Sprintf("https://api.audius.co/v1/tracks/%s/stream?app_name=LiravaDesktop", url.PathEscape(aid)),
			ProxyURL:    proxyURL,
			MimeType:    "audio/mpeg",
			BitrateKbps: 320,
			Headers:     map[string]string{},
		}, nil
	}

	return model.StreamResolveResponse{}, fmt.Errorf("unable to resolve online stream for %s", id)
}

// ProxyAudioStream proxies an upstream audio URL to the browser with HTTP Range support, CORS headers, and 403 cache invalidation retry.
func (e *Engine) ProxyAudioStream(w http.ResponseWriter, r *http.Request, id, source string) {
	proxyClient := &http.Client{Timeout: 0}
	isYT := strings.HasPrefix(id, "yt:") || strings.HasPrefix(id, "ytmusic://") || source == string(model.TrackSourceYouTubeMusic)

	var resp *http.Response
	var resolved model.StreamResolveResponse
	var err error

	for attempt := 0; attempt < 2; attempt++ {
		resolved, err = e.ResolveStream(r.Context(), id, source)
		if err != nil || resolved.StreamURL == "" {
			http.Error(w, "Stream unavailable", http.StatusBadGateway)
			return
		}
		method := http.MethodGet
		if r.Method == http.MethodHead {
			method = http.MethodHead
		}
		req, reqErr := http.NewRequestWithContext(r.Context(), method, resolved.StreamURL, nil)
		if reqErr != nil {
			http.Error(w, "Invalid stream URL", http.StatusBadGateway)
			return
		}
		for k, v := range resolved.Headers {
			req.Header.Set(k, v)
		}
		if rng := r.Header.Get("Range"); rng != "" {
			req.Header.Set("Range", rng)
		}
		resp, err = proxyClient.Do(req)
		if err != nil {
			http.Error(w, "Upstream stream error", http.StatusBadGateway)
			return
		}
		if (resp.StatusCode == http.StatusForbidden || resp.StatusCode == http.StatusGone) && isYT && attempt == 0 {
			resp.Body.Close()
			e.YTMusic.InvalidateStreamCache(id)
			continue
		}
		break
	}
	if resp == nil {
		http.Error(w, "Upstream stream error", http.StatusBadGateway)
		return
	}
	defer resp.Body.Close()

	for _, hdr := range []string{"Content-Type", "Content-Length", "Content-Range", "Accept-Ranges"} {
		if v := resp.Header.Get(hdr); v != "" {
			w.Header().Set(hdr, v)
		}
	}
	if w.Header().Get("Accept-Ranges") == "" && (w.Header().Get("Content-Length") != "" || w.Header().Get("Content-Range") != "") {
		w.Header().Set("Accept-Ranges", "bytes")
	}
	if w.Header().Get("Content-Type") == "" && resolved.MimeType != "" {
		w.Header().Set("Content-Type", resolved.MimeType)
	}
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.WriteHeader(resp.StatusCode)
	if r.Method != http.MethodHead {
		_, _ = io.Copy(w, resp.Body)
	}
}

// FetchSyncedLyrics fetches synced or plain lyrics from LRCLIB.
func (e *Engine) FetchSyncedLyrics(ctx context.Context, title, artist string, durationMs int64) model.LyricsResponse {
	reParen := regexp.MustCompile(`\([^)]*\)`)
	cleanTitle := strings.TrimSpace(reParen.ReplaceAllString(title, ""))
	cleanArtist := strings.TrimSpace(artist)
	if cleanTitle == "" {
		return model.LyricsResponse{SyncKind: "NONE", Lines: []model.LyricLine{}}
	}

	durSec := int64(0)
	if durationMs > 1000 {
		durSec = (durationMs + 500) / 1000
	}

	getURL := fmt.Sprintf("https://lrclib.net/api/get?track_name=%s&artist_name=%s",
		url.QueryEscape(cleanTitle), url.QueryEscape(cleanArtist))
	if durSec > 0 {
		getURL += fmt.Sprintf("&duration=%d", durSec)
	}

	match, _, _ := e.fetchJSON(ctx, getURL)
	if match == nil || (asStr(match["syncedLyrics"]) == "" && asStr(match["plainLyrics"]) == "") {
		searchURL := fmt.Sprintf("https://lrclib.net/api/search?track_name=%s&artist_name=%s",
			url.QueryEscape(cleanTitle), url.QueryEscape(cleanArtist))
		_, list, _ := e.fetchJSON(ctx, searchURL)
		if len(list) > 0 {
			for _, item := range list {
				m := asMap(item)
				if asStr(m["syncedLyrics"]) != "" {
					match = m
					break
				}
			}
			if match == nil {
				match = asMap(list[0])
			}
		}
	}
	if match == nil {
		return model.LyricsResponse{SyncKind: "NONE", Lines: []model.LyricLine{}}
	}

	if synced := asStr(match["syncedLyrics"]); synced != "" {
		var lines []model.LyricLine
		for _, raw := range strings.Split(synced, "\n") {
			m := reLrcLine.FindStringSubmatch(strings.TrimSpace(raw))
			if len(m) < 5 {
				continue
			}
			minVal, _ := strconv.ParseInt(m[1], 10, 64)
			secVal, _ := strconv.ParseInt(m[2], 10, 64)
			var msVal int64
			if m[3] != "" {
				frac := m[3]
				for len(frac) < 3 {
					frac += "0"
				}
				msVal, _ = strconv.ParseInt(frac[:3], 10, 64)
			}
			txt := strings.TrimSpace(m[4])
			if txt != "" {
				lines = append(lines, model.LyricLine{
					StartMs: (minVal*60+secVal)*1000 + msVal,
					Text:    txt,
				})
			}
		}
		if lines == nil {
			lines = []model.LyricLine{}
		}
		return model.LyricsResponse{Provider: "LRCLIB", SyncKind: "LINE", Lines: lines}
	}

	if plain := asStr(match["plainLyrics"]); plain != "" {
		var lines []model.LyricLine
		for _, raw := range strings.Split(plain, "\n") {
			txt := strings.TrimSpace(raw)
			if txt != "" {
				lines = append(lines, model.LyricLine{StartMs: -1, Text: txt})
			}
		}
		if lines == nil {
			lines = []model.LyricLine{}
		}
		return model.LyricsResponse{Provider: "LRCLIB", SyncKind: "PLAIN", Lines: lines}
	}

	return model.LyricsResponse{SyncKind: "NONE", Lines: []model.LyricLine{}}
}

func ytItemToCatalogCard(it model.YtItem) model.CatalogCard {
	var tr *model.Track
	if it.Kind == model.YtKindSong {
		tr = it.ToTrack()
		if tr != nil {
			tr.Title = StripEmojis(tr.Title)
			tr.Artist = StripEmojis(tr.Artist)
			tr.ArtworkURI = proxyArtPtr(tr.ArtworkURI)
		}
	}
	return model.CatalogCard{
		ID:         it.ID,
		Kind:       string(it.Kind),
		Title:      StripEmojis(it.Title),
		Subtitle:   StripEmojis(it.Subtitle),
		ArtworkURI: proxyArtPtr(it.ArtworkURI),
		BrowseID:   it.BrowseID,
		VideoID:    it.VideoID,
		Source:     string(model.TrackSourceYouTubeMusic),
		Track:      tr,
	}
}

// FilterCleanEnglishShelves removes regional Indonesian Geo-IP shelves/items and strips emojis.
func FilterCleanEnglishShelves(shelves []model.YtShelf) []model.YtShelf {
	var out []model.YtShelf
	for _, sh := range shelves {
		cleanTitle := StripEmojis(sh.Title)
		if cleanTitle == "" || isLikelyRegional(cleanTitle) {
			continue
		}
		var cleanItems []model.YtItem
		for _, it := range sh.Items {
			it.Title = StripEmojis(it.Title)
			it.Subtitle = StripEmojis(it.Subtitle)
			it.Artist = StripEmojis(it.Artist)
			if it.Title == "" || isLikelyRegional(it.Title) || isLikelyRegional(it.Subtitle) {
				continue
			}
			cleanItems = append(cleanItems, it)
		}
		if len(cleanItems) > 0 {
			out = append(out, model.YtShelf{
				Title:    cleanTitle,
				Subtitle: sh.Subtitle,
				Items:    cleanItems,
			})
		}
	}
	return out
}

func isLikelyRegional(s string) bool {
	lower := strings.ToLower(strings.TrimSpace(s))
	if lower == "" {
		return false
	}
	for _, marker := range regionalMarkers {
		if strings.Contains(lower, marker) {
			return true
		}
	}
	return false
}

// StripEmojis removes pictographs/emojis and normalizes whitespace.
func StripEmojis(s string) string {
	var b strings.Builder
	prevSpace := false
	for _, r := range s {
		if isEmojiRune(r) {
			continue
		}
		if unicode.IsSpace(r) {
			if !prevSpace {
				b.WriteByte(' ')
				prevSpace = true
			}
			continue
		}
		prevSpace = false
		b.WriteRune(r)
	}
	return strings.TrimSpace(b.String())
}

func isEmojiRune(r rune) bool {
	if r == 0x200d || r == 0xfe0f || r == 0xfe0e {
		return true
	}
	if r >= 0x1F000 && r <= 0x1FAFF {
		return true
	}
	if r >= 0x2600 && r <= 0x27BF {
		return true
	}
	return false
}

func firstNonEmpty(values ...string) string {
	for _, v := range values {
		if strings.TrimSpace(v) != "" {
			return strings.TrimSpace(v)
		}
	}
	return ""
}

func minInt(a, b int) int {
	if a < b {
		return a
	}
	return b
}

// Unused helper kept cleanly out of build warnings
func stripEmojis(s string) string { return StripEmojis(s) }
