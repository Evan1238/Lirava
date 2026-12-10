package online

import (
	"bytes"
	"context"
	"crypto/rand"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/Evan1238/Lirava/desktop/internal/model"
)

const (
	ytMusicAPIBase       = "https://music.youtube.com/youtubei/v1"
	ytMusicOrigin        = "https://music.youtube.com"
	ytWebRemixClientID   = "67"
	ytWebRemixClientVer  = "1.20260707.12.00"
	ytWebUserAgent       = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"
	ytStreamCacheTTL     = 15 * time.Minute
)

var (
	reArtworkW = regexp.MustCompile(`=w\d+-h\d+[^&\s]*`)
	reArtworkS = regexp.MustCompile(`=s\d+[^&\s]*`)
)

// ResolvedStream holds a resolved audio URL and headers for a YouTube Music or online track.
type ResolvedStream struct {
	VideoID     string            `json:"videoId"`
	URL         string            `json:"url"`
	BitrateKbps int               `json:"bitrateKbps"`
	MimeType    string            `json:"mimeType"`
	ClientName  string            `json:"clientName"`
	Headers     map[string]string `json:"headers"`
	ResolvedAt  time.Time         `json:"-"`
}

// YtMusicClient implements YouTube Music InnerTube browsing, search, details, and stream resolution.
type YtMusicClient struct {
	httpClient  *http.Client
	mu          sync.RWMutex
	visitorData string
	streamCache map[string]ResolvedStream
}

// NewYtMusicClient creates a YouTube Music InnerTube client.
func NewYtMusicClient(httpClient *http.Client) *YtMusicClient {
	if httpClient == nil {
		httpClient = &http.Client{Timeout: 15 * time.Second}
	}
	return &YtMusicClient{
		httpClient:  httpClient,
		streamCache: make(map[string]ResolvedStream),
	}
}

// UpsizeArtworkURL rewrites Googleusercontent / ggpht artwork dimensions to targetPx.
func UpsizeArtworkURL(raw string, targetPx int) string {
	cleaned := strings.TrimSpace(raw)
	if cleaned == "" {
		return ""
	}
	repl := fmt.Sprintf("=w%d-h%d-l90-rj", targetPx, targetPx)
	if reArtworkW.MatchString(cleaned) {
		return reArtworkW.ReplaceAllString(cleaned, repl)
	}
	if reArtworkS.MatchString(cleaned) {
		return reArtworkS.ReplaceAllString(cleaned, repl)
	}
	return cleaned
}

// ParseDurationText parses mm:ss or hh:mm:ss into milliseconds.
func ParseDurationText(text string) int64 {
	trimmed := strings.TrimSpace(text)
	if trimmed == "" {
		return 0
	}
	parts := strings.Split(trimmed, ":")
	if len(parts) == 2 {
		m, err1 := strconv.ParseInt(parts[0], 10, 64)
		s, err2 := strconv.ParseInt(parts[1], 10, 64)
		if err1 == nil && err2 == nil {
			return (m*60 + s) * 1000
		}
	} else if len(parts) == 3 {
		h, err1 := strconv.ParseInt(parts[0], 10, 64)
		m, err2 := strconv.ParseInt(parts[1], 10, 64)
		s, err3 := strconv.ParseInt(parts[2], 10, 64)
		if err1 == nil && err2 == nil && err3 == nil {
			return (h*3600 + m*60 + s) * 1000
		}
	}
	return 0
}

func (c *YtMusicClient) postYoutubei(ctx context.Context, endpoint string, extra map[string]any) (map[string]any, error) {
	c.mu.RLock()
	vd := c.visitorData
	c.mu.RUnlock()

	clientCtx := map[string]any{
		"clientName":    "WEB_REMIX",
		"clientVersion": ytWebRemixClientVer,
		"hl":            "en",
		"gl":            "US",
	}
	if vd != "" {
		clientCtx["visitorData"] = vd
	}
	payload := map[string]any{
		"context": map[string]any{
			"client": clientCtx,
		},
	}
	for k, v := range extra {
		payload[k] = v
	}
	bodyBytes, err := json.Marshal(payload)
	if err != nil {
		return nil, err
	}

	req, err := http.NewRequestWithContext(ctx, http.MethodPost, fmt.Sprintf("%s/%s?prettyPrint=false", ytMusicAPIBase, endpoint), bytes.NewReader(bodyBytes))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Origin", ytMusicOrigin)
	req.Header.Set("Referer", ytMusicOrigin+"/")
	req.Header.Set("User-Agent", ytWebUserAgent)
	req.Header.Set("Accept-Language", "en-US,en;q=0.9")
	req.Header.Set("Cookie", "PREF=f6=40000000&hl=en&gl=US; SOCS=CAI")
	req.Header.Set("X-YouTube-Client-Name", ytWebRemixClientID)
	req.Header.Set("X-YouTube-Client-Version", ytWebRemixClientVer)
	if vd != "" {
		req.Header.Set("X-Goog-Visitor-Id", vd)
	}

	resp, err := c.httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()

	raw, err := io.ReadAll(io.LimitReader(resp.Body, 8*1024*1024))
	if err != nil {
		return nil, err
	}
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, fmt.Errorf("youtubei HTTP %d on %s", resp.StatusCode, endpoint)
	}
	var root map[string]any
	if err := json.Unmarshal(raw, &root); err != nil {
		return nil, err
	}
	if rc := asMap(root["responseContext"]); rc != nil {
		if newVD := asStr(rc["visitorData"]); newVD != "" {
			c.mu.Lock()
			c.visitorData = newVD
			c.mu.Unlock()
		}
	}
	return root, nil
}

// BrowseHome fetches FEmusic_home shelves.
func (c *YtMusicClient) BrowseHome(ctx context.Context) ([]model.YtShelf, error) {
	root, err := c.postYoutubei(ctx, "browse", map[string]any{"browseId": "FEmusic_home"})
	if err != nil {
		return nil, err
	}
	return ParseHomeOrExploreShelves(root), nil
}

// BrowseExplore fetches FEmusic_explore shelves (New releases, charts, moods).
func (c *YtMusicClient) BrowseExplore(ctx context.Context) ([]model.YtShelf, error) {
	root, err := c.postYoutubei(ctx, "browse", map[string]any{"browseId": "FEmusic_explore"})
	if err != nil {
		return nil, err
	}
	return ParseHomeOrExploreShelves(root), nil
}

// Search queries YouTube Music search endpoint.
func (c *YtMusicClient) Search(ctx context.Context, query string, filterParams string) ([]model.YtShelf, error) {
	extra := map[string]any{"query": query}
	if filterParams != "" {
		extra["params"] = filterParams
	}
	root, err := c.postYoutubei(ctx, "search", extra)
	if err != nil {
		return nil, err
	}
	return ParseSearchShelves(root), nil
}

// BrowseDetail fetches an album, playlist, or artist page by browseId.
func (c *YtMusicClient) BrowseDetail(ctx context.Context, browseID string) (model.YtCollectionDetail, error) {
	norm := browseID
	if strings.HasPrefix(norm, "PL") {
		norm = "VL" + norm
	}
	root, err := c.postYoutubei(ctx, "browse", map[string]any{"browseId": norm})
	if err != nil {
		return model.YtCollectionDetail{}, err
	}
	return ParseCollectionDetail(browseID, root), nil
}

// InvalidateStreamCache removes any cached resolved stream URL for a videoId.
func (c *YtMusicClient) InvalidateStreamCache(videoID string) {
	videoID = strings.TrimPrefix(strings.TrimPrefix(strings.TrimSpace(videoID), "yt:"), "ytmusic://")
	if videoID == "" {
		return
	}
	c.mu.Lock()
	delete(c.streamCache, videoID)
	c.mu.Unlock()
}

func randomCPN() string {
	const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
	b := make([]byte, 16)
	_, _ = rand.Read(b)
	for i := range b {
		b[i] = alphabet[int(b[i])%len(alphabet)]
	}
	return string(b)
}

func (c *YtMusicClient) probeStreamURL(ctx context.Context, rawURL, userAgent string) bool {
	probeCtx, cancel := context.WithTimeout(ctx, 4*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(probeCtx, http.MethodGet, rawURL, nil)
	if err != nil {
		return false
	}
	if userAgent != "" {
		req.Header.Set("User-Agent", userAgent)
	}
	resp, err := c.httpClient.Do(req)
	if err != nil {
		return false
	}
	_, _ = io.CopyN(io.Discard, resp.Body, 2048)
	resp.Body.Close()
	return resp.StatusCode == http.StatusOK || resp.StatusCode == http.StatusPartialContent
}

// ResolveStream resolves a YouTube videoId to a direct playable audio stream URL via InnerTube /player clients.
func (c *YtMusicClient) ResolveStream(ctx context.Context, videoID string) (*ResolvedStream, error) {
	videoID = strings.TrimPrefix(strings.TrimPrefix(strings.TrimSpace(videoID), "yt:"), "ytmusic://")
	if videoID == "" {
		return nil, fmt.Errorf("missing videoId")
	}

	c.mu.RLock()
	cached, ok := c.streamCache[videoID]
	c.mu.RUnlock()
	if ok && time.Since(cached.ResolvedAt) < ytStreamCacheTTL && cached.URL != "" {
		return &cached, nil
	}

	type clientProfile struct {
		Name        string
		ClientName  string
		ClientVer   string
		ClientID    string
		UserAgent   string
		Progressive bool
		ExtraCtx    map[string]any
	}

	androidExtra := map[string]any{
		"osName":            "Android",
		"osVersion":         "14",
		"androidSdkVersion": 34,
	}

	// Batch 1 & 2: Concurrent ANDROID progressive MP4/AAC requests beat YouTube's random A/B pf=0 drops
	// in ~400ms with full EOF seeking (zero 403 block on WebKit2GTK & mpv).
	progressiveBatch := []clientProfile{
		{Name: "ANDROID_20", ClientName: "ANDROID", ClientVer: "20.10.38", ClientID: "3", UserAgent: "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip", Progressive: true, ExtraCtx: androidExtra},
		{Name: "ANDROID_21", ClientName: "ANDROID", ClientVer: "21.26.364", ClientID: "3", UserAgent: "com.google.android.youtube/21.26.364 (Linux; U; Android 14) gzip", Progressive: true, ExtraCtx: androidExtra},
		{Name: "ANDROID_20_03", ClientName: "ANDROID", ClientVer: "20.03.35", ClientID: "3", UserAgent: "com.google.android.youtube/20.03.35 (Linux; U; Android 14) gzip", Progressive: true, ExtraCtx: androidExtra},
		{Name: "ANDROID_20_14", ClientName: "ANDROID", ClientVer: "20.14.43", ClientID: "3", UserAgent: "com.google.android.youtube/20.14.43 (Linux; U; Android 14) gzip", Progressive: true, ExtraCtx: androidExtra},
	}

	fetchWithProfile := func(reqCtx context.Context, prof clientProfile) (*ResolvedStream, error) {
		clientMap := map[string]any{
			"clientName":    prof.ClientName,
			"clientVersion": prof.ClientVer,
			"hl":            "en",
			"gl":            "US",
		}
		for k, v := range prof.ExtraCtx {
			clientMap[k] = v
		}
		bodyObj := map[string]any{
			"context":        map[string]any{"client": clientMap},
			"videoId":        videoID,
			"cpn":            randomCPN(),
			"contentCheckOk": true,
			"racyCheckOk":    true,
		}
		rawBody, _ := json.Marshal(bodyObj)

		req, err := http.NewRequestWithContext(reqCtx, http.MethodPost, "https://www.youtube.com/youtubei/v1/player?prettyPrint=false", bytes.NewReader(rawBody))
		if err != nil {
			return nil, err
		}
		req.Header.Set("Content-Type", "application/json")
		req.Header.Set("User-Agent", prof.UserAgent)
		req.Header.Set("X-YouTube-Client-Name", prof.ClientID)
		req.Header.Set("X-YouTube-Client-Version", prof.ClientVer)

		resp, err := c.httpClient.Do(req)
		if err != nil {
			return nil, err
		}
		raw, err := io.ReadAll(io.LimitReader(resp.Body, 4*1024*1024))
		resp.Body.Close()
		if err != nil || resp.StatusCode != 200 {
			return nil, fmt.Errorf("%s player status %d", prof.Name, resp.StatusCode)
		}

		var doc map[string]any
		if err := json.Unmarshal(raw, &doc); err != nil {
			return nil, err
		}
		sd := asMap(doc["streamingData"])
		if sd == nil {
			return nil, fmt.Errorf("%s no streamingData", prof.Name)
		}

		var best *audioFormatCandidate
		if prof.Progressive {
			best = PickBestProgressiveFormat(asSlice(sd["formats"]))
		} else {
			best = PickBestAdaptiveAudioFormat(asSlice(sd["adaptiveFormats"]))
		}
		if best == nil {
			return nil, fmt.Errorf("%s no playable direct format", prof.Name)
		}
		if !c.probeStreamURL(reqCtx, best.URL, prof.UserAgent) {
			return nil, fmt.Errorf("%s stream URL rejected probe", prof.Name)
		}
		kbps := maxInt(96, best.Bitrate/1000)
		if prof.Progressive && kbps > 320 {
			kbps = 128
		}
		return &ResolvedStream{
			VideoID:     videoID,
			URL:         best.URL,
			BitrateKbps: kbps,
			MimeType:    best.MimeType,
			ClientName:  prof.Name,
			Headers:     map[string]string{"User-Agent": prof.UserAgent},
			ResolvedAt:  time.Now(),
		}, nil
	}

	raceBatch := func(batch []clientProfile) (*ResolvedStream, error) {
		batchCtx, cancel := context.WithCancel(ctx)
		defer cancel()
		type resMsg struct {
			stream *ResolvedStream
			err    error
		}
		ch := make(chan resMsg, len(batch))
		for _, prof := range batch {
			p := prof
			go func() {
				st, err := fetchWithProfile(batchCtx, p)
				ch <- resMsg{stream: st, err: err}
			}()
		}
		var err error
		for i := 0; i < len(batch); i++ {
			r := <-ch
			if r.stream != nil {
				cancel()
				return r.stream, nil
			}
			if r.err != nil {
				err = r.err
			}
		}
		return nil, err
	}

	var lastErr error
	for round := 0; round < 2; round++ {
		st, err := raceBatch(progressiveBatch)
		if st != nil {
			c.mu.Lock()
			c.streamCache[videoID] = *st
			c.mu.Unlock()
			return st, nil
		}
		lastErr = err
	}

	// Tier 2 fallback: adaptive audio if a track has no progressive stream
	adaptiveFallback := []clientProfile{
		{Name: "ANDROID_ADAPTIVE", ClientName: "ANDROID", ClientVer: "20.10.38", ClientID: "3", UserAgent: "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip", Progressive: false, ExtraCtx: androidExtra},
		{
			Name:        "IOS_ADAPTIVE",
			ClientName:  "IOS",
			ClientVer:   "20.10.4",
			ClientID:    "5",
			UserAgent:   "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
			Progressive: false,
			ExtraCtx: map[string]any{
				"deviceMake":  "Apple",
				"deviceModel": "iPhone16,2",
				"osName":      "iPhone",
				"osVersion":   "18.3.2.22D82",
			},
		},
	}
	for _, prof := range adaptiveFallback {
		st, err := fetchWithProfile(ctx, prof)
		if st != nil {
			c.mu.Lock()
			c.streamCache[videoID] = *st
			c.mu.Unlock()
			return st, nil
		}
		lastErr = err
	}

	if lastErr == nil {
		lastErr = fmt.Errorf("failed to resolve audio stream for %s", videoID)
	}
	return nil, lastErr
}

type audioFormatCandidate struct {
	URL      string
	MimeType string
	Bitrate  int
	Itag     int
}

// PickBestProgressiveFormat selects a direct progressive MP4/AAC stream (preferring itag 18).
func PickBestProgressiveFormat(formats []any) *audioFormatCandidate {
	var best *audioFormatCandidate
	bestScoreVal := -1
	for _, entry := range formats {
		obj := asMap(entry)
		if obj == nil {
			continue
		}
		rawURL := asStr(obj["url"])
		if rawURL == "" {
			continue
		}
		mime := strings.ToLower(asStr(obj["mimeType"]))
		if !strings.HasPrefix(mime, "video/mp4") && !strings.HasPrefix(mime, "audio/") {
			continue
		}
		itag := asInt(obj["itag"])
		br := asInt(obj["bitrate"])
		score := br
		if itag == 18 {
			score += 10_000_000
		} else if strings.Contains(mime, "mp4a") {
			score += 1_000_000
		}
		if best == nil || score > bestScoreVal {
			bestScoreVal = score
			best = &audioFormatCandidate{
				URL:      rawURL,
				MimeType: asStr(obj["mimeType"]),
				Bitrate:  br,
				Itag:     itag,
			}
		}
	}
	return best
}

// PickBestAdaptiveAudioFormat selects the best adaptive audio format, preferring M4A/AAC for WebKit compatibility.
func PickBestAdaptiveAudioFormat(formats []any) *audioFormatCandidate {
	var best *audioFormatCandidate
	bestScoreVal := -1
	for _, entry := range formats {
		obj := asMap(entry)
		if obj == nil {
			continue
		}
		rawURL := asStr(obj["url"])
		if rawURL == "" {
			continue
		}
		mime := strings.ToLower(asStr(obj["mimeType"]))
		if !strings.HasPrefix(mime, "audio/") {
			continue
		}
		itag := asInt(obj["itag"])
		bitrate := asInt(obj["bitrate"])
		score := bitrate
		if itag == 140 || strings.Contains(mime, "mp4") || strings.Contains(mime, "mp4a") {
			score += 200_000
		}
		if best == nil || score > bestScoreVal {
			bestScoreVal = score
			best = &audioFormatCandidate{
				URL:      rawURL,
				MimeType: asStr(obj["mimeType"]),
				Bitrate:  bitrate,
				Itag:     itag,
			}
		}
	}
	return best
}

func maxInt(a, b int) int {
	if a > b {
		return a
	}
	return b
}

// ParseHomeOrExploreShelves parses YouTube Music browse shelf JSON.
func ParseHomeOrExploreShelves(root map[string]any) []model.YtShelf {
	tabs := asSlice(asMap(asMap(root["contents"])["singleColumnBrowseResultsRenderer"])["tabs"])
	if len(tabs) == 0 {
		return nil
	}
	firstTab := asMap(tabs[0])
	sectionContents := asSlice(asMap(asMap(asMap(firstTab["tabRenderer"])["content"])["sectionListRenderer"])["contents"])
	return parseSectionList(sectionContents, "", "", "")
}

// ParseSearchShelves parses YouTube Music search shelf JSON.
func ParseSearchShelves(root map[string]any) []model.YtShelf {
	tabs := asSlice(asMap(asMap(root["contents"])["tabbedSearchResultsRenderer"])["tabs"])
	if len(tabs) == 0 {
		return nil
	}
	var selected map[string]any
	for _, t := range tabs {
		tm := asMap(t)
		if tr := asMap(tm["tabRenderer"]); tr != nil && asBool(tr["selected"]) {
			selected = tm
			break
		}
	}
	if selected == nil {
		selected = asMap(tabs[0])
	}
	sectionContents := asSlice(asMap(asMap(asMap(selected["tabRenderer"])["content"])["sectionListRenderer"])["contents"])
	return parseSectionList(sectionContents, "", "", "")
}

// ParseCollectionDetail parses an album, playlist, or artist browse response.
func ParseCollectionDetail(browseID string, root map[string]any) model.YtCollectionDetail {
	kind := inferKindFromBrowseID(browseID)
	if twoCol := asMap(asMap(root["contents"])["twoColumnBrowseResultsRenderer"]); twoCol != nil {
		tabs := asSlice(twoCol["tabs"])
		var headerObj map[string]any
		if len(tabs) > 0 {
			sec := asSlice(asMap(asMap(asMap(asMap(tabs[0])["tabRenderer"])["content"])["sectionListRenderer"])["contents"])
			if len(sec) > 0 {
				headerObj = asMap(sec[0])
			}
		}
		respHeader := asMap(headerObj["musicResponsiveHeaderRenderer"])
		if respHeader == nil {
			respHeader = asMap(asMap(asMap(headerObj["musicEditablePlaylistDetailHeaderRenderer"])["header"])["musicResponsiveHeaderRenderer"])
		}
		title := runsText(asMap(respHeader["title"]))
		if title == "" {
			title = "Collection"
		}
		strapline := runsText(asMap(respHeader["straplineTextOne"]))
		subParts := nonEmptyDistinct([]string{
			strapline,
			runsText(asMap(respHeader["subtitle"])),
			runsText(asMap(respHeader["secondSubtitle"])),
		})
		subtitle := strings.Join(subParts, " · ")
		desc := runsText(asMap(asMap(asMap(respHeader["description"])["musicDescriptionShelfRenderer"])["description"]))
		artwork := extractBestThumbnail(asMap(asMap(asMap(respHeader["thumbnail"])["musicThumbnailRenderer"])["thumbnail"]))

		secContents := asSlice(asMap(asMap(twoCol["secondaryContents"])["sectionListRenderer"])["contents"])
		fallbackAlbum := ""
		if kind == model.YtKindAlbum {
			fallbackAlbum = title
		}
		shelves := parseSectionList(secContents, strapline, fallbackAlbum, artwork)
		var tracks []model.Track
		var related []model.YtShelf
		if len(shelves) > 0 {
			for _, it := range shelves[0].Items {
				if tr := it.ToTrack(); tr != nil {
					tracks = append(tracks, *tr)
				}
			}
			if len(shelves) > 1 {
				related = shelves[1:]
			}
		}
		if tracks == nil {
			tracks = []model.Track{}
		}
		if related == nil {
			related = []model.YtShelf{}
		}
		return model.YtCollectionDetail{
			ID:             browseID,
			Kind:           kind,
			Title:          title,
			Subtitle:       subtitle,
			Description:    strPtrOrNil(desc),
			ArtworkURI:     strPtrOrNil(artwork),
			Tracks:         tracks,
			RelatedShelves: related,
		}
	}

	header := asMap(root["header"])
	immersive := asMap(header["musicImmersiveHeaderRenderer"])
	detailHdr := asMap(header["musicDetailHeaderRenderer"])
	title := runsText(asMap(immersive["title"]))
	if title == "" {
		title = runsText(asMap(detailHdr["title"]))
	}
	if title == "" {
		title = "Artist"
	}
	subtitle := runsText(asMap(asMap(asMap(immersive["subscriptionButton"])["subscribeButtonRenderer"])["subscriberCountText"]))
	if subtitle == "" {
		subtitle = runsText(asMap(detailHdr["subtitle"]))
	}
	if subtitle == "" {
		subtitle = "YouTube Music"
	}
	desc := runsText(asMap(immersive["description"]))
	if desc == "" {
		desc = runsText(asMap(detailHdr["description"]))
	}
	thumbObj := asMap(asMap(asMap(immersive["thumbnail"])["musicThumbnailRenderer"])["thumbnail"])
	if thumbObj == nil {
		thumbObj = asMap(asMap(asMap(detailHdr["thumbnail"])["musicThumbnailRenderer"])["thumbnail"])
	}
	artwork := extractBestThumbnail(thumbObj)
	shelves := ParseHomeOrExploreShelves(root)
	var tracks []model.Track
	var related []model.YtShelf
	songIdx := -1
	for i, sh := range shelves {
		hasSong := false
		for _, it := range sh.Items {
			if it.Kind == model.YtKindSong && it.VideoID != nil && *it.VideoID != "" {
				hasSong = true
				break
			}
		}
		if hasSong {
			songIdx = i
			for _, it := range sh.Items {
				if tr := it.ToTrack(); tr != nil {
					tracks = append(tracks, *tr)
				}
			}
			break
		}
	}
	for i, sh := range shelves {
		if i != songIdx {
			related = append(related, sh)
		}
	}
	if tracks == nil {
		tracks = []model.Track{}
	}
	if related == nil {
		related = []model.YtShelf{}
	}
	return model.YtCollectionDetail{
		ID:             browseID,
		Kind:           kind,
		Title:          title,
		Subtitle:       subtitle,
		Description:    strPtrOrNil(desc),
		ArtworkURI:     strPtrOrNil(artwork),
		Tracks:         tracks,
		RelatedShelves: related,
	}
}

func inferKindFromBrowseID(browseID string) model.YtItemKind {
	if strings.HasPrefix(browseID, "MPREb_") {
		return model.YtKindAlbum
	}
	if strings.HasPrefix(browseID, "UC") {
		return model.YtKindArtist
	}
	return model.YtKindPlaylist
}

func parseSectionList(contents []any, fallbackArtist, fallbackAlbum, fallbackArtwork string) []model.YtShelf {
	var shelves []model.YtShelf
	for _, entry := range contents {
		obj := asMap(entry)
		if obj == nil {
			continue
		}
		if carousel := asMap(obj["musicCarouselShelfRenderer"]); carousel != nil {
			header := asMap(asMap(carousel["header"])["musicCarouselShelfBasicHeaderRenderer"])
			title := runsText(asMap(header["title"]))
			if title == "" {
				title = "Featured"
			}
			strap := runsText(asMap(header["strapline"]))
			items := parseItems(asSlice(carousel["contents"]), fallbackArtist, fallbackAlbum, fallbackArtwork)
			if len(items) > 0 {
				shelves = append(shelves, model.YtShelf{Title: title, Subtitle: strPtrOrNil(strap), Items: items})
			}
		}
		if shelf := asMap(obj["musicShelfRenderer"]); shelf != nil {
			title := runsText(asMap(shelf["title"]))
			if title == "" {
				title = "Tracks"
			}
			items := parseItems(asSlice(shelf["contents"]), fallbackArtist, fallbackAlbum, fallbackArtwork)
			if len(items) > 0 {
				shelves = append(shelves, model.YtShelf{Title: title, Items: items})
			}
		}
		if shelf := asMap(obj["musicPlaylistShelfRenderer"]); shelf != nil {
			items := parseItems(asSlice(shelf["contents"]), fallbackArtist, fallbackAlbum, fallbackArtwork)
			if len(items) > 0 {
				shelves = append(shelves, model.YtShelf{Title: "Tracks", Items: items})
			}
		}
		if grid := asMap(obj["musicGridRenderer"]); grid != nil {
			header := asMap(asMap(grid["header"])["gridHeaderRenderer"])
			title := runsText(asMap(header["title"]))
			if title == "" {
				title = "Browse"
			}
			items := parseItems(asSlice(grid["items"]), fallbackArtist, fallbackAlbum, fallbackArtwork)
			if len(items) > 0 {
				shelves = append(shelves, model.YtShelf{Title: title, Items: items})
			}
		}
		if cardShelf := asMap(obj["musicCardShelfRenderer"]); cardShelf != nil {
			title := runsText(asMap(cardShelf["title"]))
			if title != "" {
				var browseID, videoID string
				if runs := asSlice(asMap(cardShelf["title"])["runs"]); len(runs) > 0 {
					rNav := asMap(asMap(runs[0])["navigationEndpoint"])
					browseID = asStr(asMap(rNav["browseEndpoint"])["browseId"])
					videoID = asStr(asMap(rNav["watchEndpoint"])["videoId"])
				}
				if browseID != "" || videoID != "" {
					kind := model.YtKindAlbum
					if videoID != "" {
						kind = model.YtKindSong
					} else if strings.HasPrefix(browseID, "UC") {
						kind = model.YtKindArtist
					} else if strings.HasPrefix(browseID, "VL") || strings.HasPrefix(browseID, "PL") {
						kind = model.YtKindPlaylist
					}
					art := extractBestThumbnail(asMap(asMap(asMap(cardShelf["thumbnail"])["musicThumbnailRenderer"])["thumbnail"]))
					sub := runsText(asMap(cardShelf["subtitle"]))
					item := model.YtItem{
						ID:         firstNonEmptyStr(videoID, browseID, title),
						Kind:       kind,
						Title:      title,
						Subtitle:   sub,
						ArtworkURI: strPtrOrNil(art),
						VideoID:    strPtrOrNil(videoID),
						BrowseID:   strPtrOrNil(browseID),
						Artist:     sub,
					}
					shelves = append(shelves, model.YtShelf{Title: "Top Result", Items: []model.YtItem{item}})
				}
			}
			if subItems := parseItems(asSlice(cardShelf["contents"]), fallbackArtist, fallbackAlbum, fallbackArtwork); len(subItems) > 0 {
				shelves = append(shelves, model.YtShelf{Title: "Related", Items: subItems})
			}
		}
		if itemSec := asMap(obj["itemSectionRenderer"]); itemSec != nil {
			items := parseItems(asSlice(itemSec["contents"]), fallbackArtist, fallbackAlbum, fallbackArtwork)
			if len(items) > 0 {
				shelves = append(shelves, model.YtShelf{Title: "Results", Items: items})
			}
		}
	}
	return shelves
}

func firstNonEmptyStr(vals ...string) string {
	for _, v := range vals {
		if strings.TrimSpace(v) != "" {
			return v
		}
	}
	return ""
}

func parseItems(list []any, fallbackArtist, fallbackAlbum, fallbackArtwork string) []model.YtItem {
	var out []model.YtItem
	for _, raw := range list {
		obj := asMap(raw)
		if obj == nil {
			continue
		}
		if two := asMap(obj["musicTwoRowItemRenderer"]); two != nil {
			if it := parseTwoRowItem(two); it != nil {
				out = append(out, *it)
			}
			continue
		}
		if resp := asMap(obj["musicResponsiveListItemRenderer"]); resp != nil {
			if it := parseResponsiveListItem(resp, fallbackArtist, fallbackAlbum, fallbackArtwork); it != nil {
				out = append(out, *it)
			}
		}
	}
	return out
}

func parseTwoRowItem(r map[string]any) *model.YtItem {
	title := runsText(asMap(r["title"]))
	if title == "" {
		return nil
	}
	subMap := asMap(r["subtitle"])
	subRuns := asSlice(subMap["runs"])
	subtitle := runsText(subMap)
	nav := asMap(r["navigationEndpoint"])
	videoID := asStr(asMap(nav["watchEndpoint"])["videoId"])
	browseID := asStr(asMap(nav["browseEndpoint"])["browseId"])
	if browseID == "" {
		if pid := asStr(asMap(nav["watchPlaylistEndpoint"])["playlistId"]); pid != "" {
			browseID = "VL" + pid
		}
	}
	pageType := asStr(asMap(asMap(asMap(nav["browseEndpoint"])["browseEndpointContextSupportedConfigs"])["browseEndpointContextMusicConfig"])["pageType"])

	var kind model.YtItemKind
	switch {
	case videoID != "":
		kind = model.YtKindSong
	case pageType == "MUSIC_PAGE_TYPE_ALBUM" || strings.HasPrefix(browseID, "MPREb_"):
		kind = model.YtKindAlbum
	case pageType == "MUSIC_PAGE_TYPE_ARTIST" || strings.HasPrefix(browseID, "UC"):
		kind = model.YtKindArtist
	case pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || strings.HasPrefix(browseID, "VL") || strings.HasPrefix(browseID, "PL"):
		kind = model.YtKindPlaylist
	case browseID != "":
		kind = model.YtKindPlaylist
	default:
		return nil
	}

	artwork := extractBestThumbnail(asMap(asMap(asMap(r["thumbnailRenderer"])["musicThumbnailRenderer"])["thumbnail"]))
	artist := extractArtistFromRuns(subRuns)
	if artist == "" && subtitle != "" {
		parts := strings.Split(subtitle, " · ")
		if len(parts) > 1 {
			artist = parts[1]
		} else {
			artist = parts[0]
		}
	}

	id := videoID
	if id == "" {
		id = browseID
	}
	return &model.YtItem{
		ID:         id,
		Kind:       kind,
		Title:      title,
		Subtitle:   subtitle,
		ArtworkURI: strPtrOrNil(artwork),
		VideoID:    strPtrOrNil(videoID),
		BrowseID:   strPtrOrNil(browseID),
		Artist:     artist,
	}
}

var typePrefixes = map[string]bool{
	"Song": true, "Video": true, "Album": true, "Single": true, "EP": true, "Artist": true, "Playlist": true,
}

func parseResponsiveListItem(r map[string]any, fallbackArtist, fallbackAlbum, fallbackArtwork string) *model.YtItem {
	flexCols := asSlice(r["flexColumns"])
	if len(flexCols) == 0 {
		return nil
	}
	col0Runs := flexColRuns(flexCols, 0)
	title := runsFromSlice(col0Runs)
	if title == "" {
		return nil
	}
	col1Runs := flexColRuns(flexCols, 1)
	col2Runs := flexColRuns(flexCols, 2)

	var fixedDuration string
	if fixed := asSlice(r["fixedColumns"]); len(fixed) > 0 {
		fixedDuration = runsText(asMap(asMap(asMap(fixed[0])["musicResponsiveListItemFixedColumnRenderer"])["text"]))
	}

	videoID := asStr(asMap(r["playlistItemData"])["videoId"])
	if videoID == "" && len(col0Runs) > 0 {
		videoID = asStr(asMap(asMap(asMap(col0Runs[0])["navigationEndpoint"])["watchEndpoint"])["videoId"])
	}
	if videoID == "" {
		videoID = asStr(asMap(asMap(asMap(asMap(asMap(r["overlay"])["musicItemThumbnailOverlayRenderer"])["content"])["musicPlayButtonRenderer"])["playNavigationEndpoint"])["watchEndpoint"])
	}
	if videoID == "" {
		videoID = asStr(asMap(asMap(asMap(asMap(asMap(asMap(r["overlay"])["musicItemThumbnailOverlayRenderer"])["content"])["musicPlayButtonRenderer"])["playNavigationEndpoint"])["watchEndpoint"])["videoId"])
	}
	if videoID == "" {
		videoID = asStr(asMap(asMap(r["navigationEndpoint"])["watchEndpoint"])["videoId"])
	}

	navBrowseID := asStr(asMap(asMap(r["navigationEndpoint"])["browseEndpoint"])["browseId"])
	if navBrowseID == "" && len(col0Runs) > 0 {
		navBrowseID = asStr(asMap(asMap(asMap(col0Runs[0])["navigationEndpoint"])["browseEndpoint"])["browseId"])
	}
	pageType := asStr(asMap(asMap(asMap(asMap(r["navigationEndpoint"])["browseEndpoint"])["browseEndpointContextSupportedConfigs"])["browseEndpointContextMusicConfig"])["pageType"])

	var kind model.YtItemKind
	switch {
	case videoID != "":
		kind = model.YtKindSong
	case pageType == "MUSIC_PAGE_TYPE_ALBUM" || strings.HasPrefix(navBrowseID, "MPREb_"):
		kind = model.YtKindAlbum
	case pageType == "MUSIC_PAGE_TYPE_ARTIST" || strings.HasPrefix(navBrowseID, "UC"):
		kind = model.YtKindArtist
	case pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || strings.HasPrefix(navBrowseID, "VL") || strings.HasPrefix(navBrowseID, "PL"):
		kind = model.YtKindPlaylist
	default:
		return nil
	}

	var subParts []string
	if s := runsFromSlice(col1Runs); s != "" {
		subParts = append(subParts, s)
	}
	if s := runsFromSlice(col2Runs); s != "" {
		subParts = append(subParts, s)
	}
	subtitle := strings.Join(subParts, " · ")
	if subtitle == "" {
		subtitle = fallbackArtist
	}

	durationMs := ParseDurationText(fixedDuration)
	if durationMs <= 0 {
		durationMs = extractDurationFromRuns(col1Runs)
	}
	if durationMs <= 0 {
		durationMs = extractDurationFromRuns(col2Runs)
	}

	artist := extractArtistFromRuns(col1Runs)
	if artist == "" && len(col1Runs) > 0 {
		cand := asStr(asMap(col1Runs[0])["text"])
		if cand != "" && !typePrefixes[cand] && ParseDurationText(cand) == 0 {
			artist = cand
		}
	}
	if artist == "" {
		artist = fallbackArtist
	}

	album := extractAlbumFromRuns(col1Runs)
	if album == "" {
		album = extractAlbumFromRuns(col2Runs)
	}
	if album == "" {
		album = fallbackAlbum
	}

	artwork := extractBestThumbnail(asMap(asMap(asMap(r["thumbnail"])["musicThumbnailRenderer"])["thumbnail"]))
	if artwork == "" {
		artwork = fallbackArtwork
	}

	id := videoID
	if id == "" {
		id = navBrowseID
	}
	return &model.YtItem{
		ID:         id,
		Kind:       kind,
		Title:      title,
		Subtitle:   subtitle,
		ArtworkURI: strPtrOrNil(artwork),
		VideoID:    strPtrOrNil(videoID),
		BrowseID:   strPtrOrNil(navBrowseID),
		DurationMs: durationMs,
		Artist:     artist,
		Album:      album,
	}
}

func flexColRuns(flexCols []any, idx int) []any {
	if idx < 0 || idx >= len(flexCols) {
		return nil
	}
	return asSlice(asMap(asMap(asMap(flexCols[idx])["musicResponsiveListItemFlexColumnRenderer"])["text"])["runs"])
}

func extractArtistFromRuns(runs []any) string {
	var artists []string
	for _, r := range runs {
		obj := asMap(r)
		if obj == nil {
			continue
		}
		bid := asStr(asMap(asMap(obj["navigationEndpoint"])["browseEndpoint"])["browseId"])
		if strings.HasPrefix(bid, "UC") {
			if txt := asStr(obj["text"]); txt != "" {
				artists = append(artists, txt)
			}
		}
	}
	return strings.Join(artists, ", ")
}

func extractAlbumFromRuns(runs []any) string {
	for _, r := range runs {
		obj := asMap(r)
		if obj == nil {
			continue
		}
		bid := asStr(asMap(asMap(obj["navigationEndpoint"])["browseEndpoint"])["browseId"])
		if strings.HasPrefix(bid, "MPREb_") {
			if txt := asStr(obj["text"]); txt != "" {
				return txt
			}
		}
	}
	return ""
}

func extractDurationFromRuns(runs []any) int64 {
	for _, r := range runs {
		if ms := ParseDurationText(asStr(asMap(r)["text"])); ms > 0 {
			return ms
		}
	}
	return 0
}

func extractBestThumbnail(thumbObj map[string]any) string {
	list := asSlice(thumbObj["thumbnails"])
	if len(list) == 0 {
		return ""
	}
	last := asMap(list[len(list)-1])
	return UpsizeArtworkURL(asStr(last["url"]), 544)
}

func runsText(obj map[string]any) string {
	if obj == nil {
		return ""
	}
	return runsFromSlice(asSlice(obj["runs"]))
}

func runsFromSlice(runs []any) string {
	var b strings.Builder
	for _, r := range runs {
		b.WriteString(asStr(asMap(r)["text"]))
	}
	return strings.TrimSpace(b.String())
}

func nonEmptyDistinct(items []string) []string {
	seen := make(map[string]struct{}, len(items))
	var out []string
	for _, s := range items {
		s = strings.TrimSpace(s)
		if s == "" {
			continue
		}
		if _, ok := seen[s]; ok {
			continue
		}
		seen[s] = struct{}{}
		out = append(out, s)
	}
	return out
}

func strPtrOrNil(s string) *string {
	if strings.TrimSpace(s) == "" {
		return nil
	}
	cp := s
	return &cp
}

func asMap(v any) map[string]any {
	m, _ := v.(map[string]any)
	return m
}

func asSlice(v any) []any {
	s, _ := v.([]any)
	return s
}

func asStr(v any) string {
	s, _ := v.(string)
	return s
}

func asBool(v any) bool {
	b, _ := v.(bool)
	return b
}

func asInt(v any) int {
	switch n := v.(type) {
	case float64:
		return int(n)
	case int:
		return n
	case int64:
		return int(n)
	case string:
		v, _ := strconv.Atoi(n)
		return v
	}
	return 0
}
