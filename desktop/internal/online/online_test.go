package online_test

import (
	"crypto/des"
	"encoding/base64"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/Evan1238/Lirava/desktop/internal/model"
	"github.com/Evan1238/Lirava/desktop/internal/online"
)

func TestDesEcbDecryptBase64(t *testing.T) {
	plain := "https://aac.saavncdn.com/123/test_96.mp4"
	pad := 8 - (len(plain) % 8)
	padded := append([]byte(plain), make([]byte, pad)...)
	for i := len(plain); i < len(padded); i++ {
		padded[i] = byte(pad)
	}
	block, err := des.NewCipher([]byte("38346591"))
	if err != nil {
		t.Fatal(err)
	}
	cipher := make([]byte, len(padded))
	for off := 0; off < len(padded); off += 8 {
		block.Encrypt(cipher[off:off+8], padded[off:off+8])
	}
	b64 := base64.StdEncoding.EncodeToString(cipher)
	got := online.DesEcbDecryptBase64(b64, "38346591")
	if got != plain {
		t.Fatalf("expected %q, got %q", plain, got)
	}
}

func TestYtHelpersAndParsers(t *testing.T) {
	if ms := online.ParseDurationText("3:45"); ms != 225000 {
		t.Fatalf("expected 225000ms, got %d", ms)
	}
	if ms := online.ParseDurationText("1:02:03"); ms != 3723000 {
		t.Fatalf("expected 3723000ms, got %d", ms)
	}
	up := online.UpsizeArtworkURL("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj", 544)
	if up != "https://lh3.googleusercontent.com/abc=w544-h544-l90-rj" {
		t.Fatalf("unexpected upsized artwork url: %s", up)
	}

	root := map[string]any{
		"contents": map[string]any{
			"singleColumnBrowseResultsRenderer": map[string]any{
				"tabs": []any{
					map[string]any{
						"tabRenderer": map[string]any{
							"content": map[string]any{
								"sectionListRenderer": map[string]any{
									"contents": []any{
										map[string]any{
											"musicCarouselShelfRenderer": map[string]any{
												"header": map[string]any{
													"musicCarouselShelfBasicHeaderRenderer": map[string]any{
														"title": map[string]any{
															"runs": []any{map[string]any{"text": "Quick Picks"}},
														},
													},
												},
												"contents": []any{
													map[string]any{
														"musicTwoRowItemRenderer": map[string]any{
															"title": map[string]any{"runs": []any{map[string]any{"text": "Midnight City"}}},
															"subtitle": map[string]any{"runs": []any{
																map[string]any{"text": "Song"},
																map[string]any{"text": " · "},
																map[string]any{"text": "M83"},
															}},
															"navigationEndpoint": map[string]any{
																"watchEndpoint": map[string]any{"videoId": "dX3k_QDnzHE"},
															},
														},
													},
												},
											},
										},
									},
								},
							},
						},
					},
				},
			},
		},
	}

	shelves := online.ParseHomeOrExploreShelves(root)
	if len(shelves) != 1 || shelves[0].Title != "Quick Picks" || len(shelves[0].Items) != 1 {
		t.Fatalf("unexpected parsed shelves: %+v", shelves)
	}
	it := shelves[0].Items[0]
	if it.Kind != model.YtKindSong || it.VideoID == nil || *it.VideoID != "dX3k_QDnzHE" {
		t.Fatalf("unexpected parsed item: %+v", it)
	}
	tr := it.ToTrack()
	if tr == nil || tr.ID != "yt:dX3k_QDnzHE" || tr.ContentURI != "ytmusic://dX3k_QDnzHE" {
		t.Fatalf("unexpected Track conversion: %+v", tr)
	}
}

func TestRadioParadiseStations(t *testing.T) {
	stations := online.RadioParadiseStations()
	if len(stations) < 3 {
		t.Fatalf("expected at least 3 Radio Paradise FLAC stations, got %d", len(stations))
	}
	for _, st := range stations {
		if st.MimeType == nil || *st.MimeType != "audio/flac" {
			t.Fatalf("expected FLAC mime for %s", st.ID)
		}
	}
}

func TestStripEmojisRegionalFilterAndArtProxyFallback(t *testing.T) {
	if got := online.StripEmojis("Favorites Forever! 🫶🔥"); got != "Favorites Forever!" {
		t.Fatalf("unexpected stripped string: %q", got)
	}
	filtered := online.FilterCleanEnglishShelves([]model.YtShelf{
		{Title: "All Time Indonesian Rock Hits", Items: []model.YtItem{{ID: "1", Title: "Song"}}},
		{Title: "Favorit selamanya! 🫶", Items: []model.YtItem{{ID: "2", Title: "Lagu Lama"}}},
		{Title: "Synthwave Essentials", Items: []model.YtItem{{ID: "3", Title: "Nightcall"}}},
	})
	if len(filtered) != 1 || filtered[0].Title != "Synthwave Essentials" {
		t.Fatalf("unexpected filtered shelves: %+v", filtered)
	}

	// Verify /api/art/proxy serves 200 SVG fallback when upstream returns 503
	badUpstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusServiceUnavailable)
	}))
	defer badUpstream.Close()

	eng := online.NewEngine()
	proxiedPath := online.ProxyArtURL(badUpstream.URL + "/cover.jpg")
	if !strings.HasPrefix(proxiedPath, "/api/art/proxy/") {
		t.Fatalf("expected /api/art/proxy/ prefix, got %q", proxiedPath)
	}
	b64 := strings.TrimPrefix(proxiedPath, "/api/art/proxy/")
	rec := httptest.NewRecorder()
	req := httptest.NewRequest(http.MethodGet, proxiedPath, nil)
	eng.ServeArtProxy(rec, req, b64, t.TempDir())
	if rec.Code != http.StatusOK || !strings.Contains(rec.Header().Get("Content-Type"), "image/svg+xml") {
		t.Fatalf("expected 200 SVG fallback, got code=%d ctype=%q", rec.Code, rec.Header().Get("Content-Type"))
	}
}

func TestPickProgressiveAndAdaptiveFormatsAndCacheInvalidation(t *testing.T) {
	prog := online.PickBestProgressiveFormat([]any{
		map[string]any{"itag": 18, "url": "https://example.com/18.mp4", "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", "bitrate": 450000},
		map[string]any{"itag": 22, "url": "https://example.com/22.mp4", "mimeType": "video/mp4", "bitrate": 1200000},
	})
	if prog == nil || prog.Itag != 18 || prog.URL != "https://example.com/18.mp4" {
		t.Fatalf("expected progressive itag=18, got %+v", prog)
	}

	adap := online.PickBestAdaptiveAudioFormat([]any{
		map[string]any{"itag": 251, "url": "https://example.com/251.webm", "mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 140000},
		map[string]any{"itag": 140, "url": "https://example.com/140.m4a", "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000},
	})
	if adap == nil || adap.Itag != 140 {
		t.Fatalf("expected M4A itag=140 preference, got %+v", adap)
	}

	yt := online.NewYtMusicClient(nil)
	yt.InvalidateStreamCache("yt:abc123")
	yt.InvalidateStreamCache("ytmusic://abc123")
}
