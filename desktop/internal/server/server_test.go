package server_test

import (
	"bytes"
	"encoding/binary"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"path/filepath"
	"strings"
	"testing"
	"testing/fstest"
	"time"

	"github.com/Evan1238/Lirava/desktop/internal/model"
	"github.com/Evan1238/Lirava/desktop/internal/server"
	"github.com/gorilla/websocket"
)

func startTestServer(t *testing.T) *server.Server {
	t.Helper()
	t.Setenv("LIRAVA_MOCK_AUDIO", "1")
	t.Setenv("LIRAVA_SYNC_DIR", filepath.Join(t.TempDir(), "sync"))
	webFS := fstest.MapFS{
		"index.html": {Data: []byte("<!doctype html><title>Lirava Music</title>")},
	}
	assetsFS := fstest.MapFS{
		"lirava-icon.svg": {Data: []byte("<svg></svg>")},
	}
	srv, err := server.Start(server.Options{
		Port:          0,
		DiscoveryPort: -1,
		DataDir:       filepath.Join(t.TempDir(), "data"),
		AutoScan:      false,
		WebFS:         webFS,
		AssetsFS:      assetsFS,
	})
	if err != nil {
		t.Fatalf("server.Start failed: %v", err)
	}
	t.Cleanup(srv.Close)
	return srv
}

func minimalWAVBytes() []byte {
	var buf bytes.Buffer
	buf.WriteString("RIFF")
	_ = binary.Write(&buf, binary.LittleEndian, uint32(36+4000))
	buf.WriteString("WAVEfmt ")
	_ = binary.Write(&buf, binary.LittleEndian, uint32(16))
	_ = binary.Write(&buf, binary.LittleEndian, uint16(1))
	_ = binary.Write(&buf, binary.LittleEndian, uint16(2))
	_ = binary.Write(&buf, binary.LittleEndian, uint32(44100))
	_ = binary.Write(&buf, binary.LittleEndian, uint32(176400))
	_ = binary.Write(&buf, binary.LittleEndian, uint16(4))
	_ = binary.Write(&buf, binary.LittleEndian, uint16(16))
	buf.WriteString("data")
	_ = binary.Write(&buf, binary.LittleEndian, uint32(4000))
	buf.Write(make([]byte, 4000))
	return buf.Bytes()
}

func TestAuthPairingUploadRangeAndWebSocket(t *testing.T) {
	srv := startTestServer(t)
	base := fmt.Sprintf("http://127.0.0.1:%d", srv.Port())
	client := &http.Client{Timeout: 5 * time.Second}

	// 1. Public /api/health and /api/sync/info
	res, err := client.Get(base + "/api/health")
	if err != nil || res.StatusCode != 200 {
		t.Fatalf("health failed: err=%v status=%v", err, res)
	}
	res.Body.Close()

	// 2. Phone request without token is rejected with 401
	req, _ := http.NewRequest(http.MethodGet, base+"/api/library", nil)
	req.Header.Set("X-Lirava-Client", "phone")
	unauthRes, err := client.Do(req)
	if err != nil || unauthRes.StatusCode != 401 {
		t.Fatalf("expected 401 for unauth phone, got err=%v status=%v", err, unauthRes)
	}
	unauthRes.Body.Close()

	// 3. Wrong PIN returns 403
	badPair, _ := client.Post(base+"/api/sync/pair", "application/json", strings.NewReader(`{"pin":"000000","deviceName":"Phone"}`))
	if srv.Store.Pin() != "000000" && badPair.StatusCode != 403 {
		t.Fatalf("expected 403 for wrong PIN, got %d", badPair.StatusCode)
	}
	badPair.Body.Close()

	// 4. Valid PIN returns token
	pairBody := fmt.Sprintf(`{"pin":%q,"deviceName":"Pixel 8"}`, srv.Store.Pin())
	pairRes, err := client.Post(base+"/api/sync/pair", "application/json", strings.NewReader(pairBody))
	if err != nil || pairRes.StatusCode != 200 {
		t.Fatalf("pair failed: %v", err)
	}
	var pairOut struct {
		OK    bool   `json:"ok"`
		Token string `json:"token"`
	}
	_ = json.NewDecoder(pairRes.Body).Decode(&pairOut)
	pairRes.Body.Close()
	if !pairOut.OK || pairOut.Token == "" {
		t.Fatalf("expected pair token, got %+v", pairOut)
	}

	// 5. Connect phone WebSocket and desktop WebSocket
	wsURL := fmt.Sprintf("ws://127.0.0.1:%d/ws?token=%s&name=Pixel8", srv.Port(), pairOut.Token)
	phoneWS, _, err := websocket.DefaultDialer.Dial(wsURL, nil)
	if err != nil {
		t.Fatalf("phone WS dial failed: %v", err)
	}
	defer phoneWS.Close()

	var initMsg map[string]any
	if err := phoneWS.ReadJSON(&initMsg); err != nil {
		t.Fatalf("failed reading WS init state: %v", err)
	}
	if initMsg["type"] != "state" || initMsg["pin"] != "" {
		t.Fatalf("unexpected phone WS init: %+v", initMsg)
	}

	// 6. Upload a track using X-Lirava-Token
	wavData := minimalWAVBytes()
	upReq, _ := http.NewRequest(http.MethodPost, base+"/api/sync/upload-track", bytes.NewReader(wavData))
	upReq.Header.Set("X-Lirava-Token", pairOut.Token)
	upReq.Header.Set("X-Track-Filename", "Pixel_Track.wav")
	upReq.Header.Set("X-Track-Title", "Pixel Song")
	upReq.Header.Set("X-Track-Artist", "Pixel Artist")
	upRes, err := client.Do(upReq)
	if err != nil || upRes.StatusCode != 200 {
		t.Fatalf("upload failed: err=%v res=%v", err, upRes)
	}
	var upOut struct {
		OK    bool        `json:"ok"`
		Track model.Track `json:"track"`
	}
	_ = json.NewDecoder(upRes.Body).Decode(&upOut)
	upRes.Body.Close()
	if !upOut.OK || upOut.Track.Title != "Pixel Song" {
		t.Fatalf("unexpected upload response: %+v", upOut)
	}

	// 7. Stream uploaded track with HTTP Range 206
	streamReq, _ := http.NewRequest(http.MethodGet, fmt.Sprintf("%s/api/stream/%s?token=%s", base, upOut.Track.ID, pairOut.Token), nil)
	streamReq.Header.Set("Range", "bytes=0-15")
	streamRes, err := client.Do(streamReq)
	if err != nil || streamRes.StatusCode != 206 {
		t.Fatalf("expected 206 Partial Content, got err=%v status=%v", err, streamRes)
	}
	chunk, _ := io.ReadAll(streamRes.Body)
	streamRes.Body.Close()
	if len(chunk) != 16 || !bytes.Equal(chunk, wavData[:16]) {
		t.Fatalf("unexpected range bytes: len=%d", len(chunk))
	}

	// 8. Handoff track to desktop, then handoff back to phone via WS
	handoffBody, _ := json.Marshal(map[string]any{
		"track":      upOut.Track,
		"positionMs": 1200,
		"isPlaying":  true,
	})
	hReq, _ := http.NewRequest(http.MethodPost, base+"/api/sync/handoff", bytes.NewReader(handoffBody))
	hReq.Header.Set("X-Lirava-Token", pairOut.Token)
	hRes, err := client.Do(hReq)
	if err != nil || hRes.StatusCode != 200 {
		t.Fatalf("handoff failed: %v", err)
	}
	hRes.Body.Close()

	htpRes, err := client.Post(base+"/api/sync/handoff-to-phone", "application/json", strings.NewReader("{}"))
	if err != nil || htpRes.StatusCode != 200 {
		t.Fatalf("handoff-to-phone failed: err=%v res=%v", err, htpRes)
	}
	htpRes.Body.Close()

	// Drain until handoff_to_phone arrives on phoneWS
	_ = phoneWS.SetReadDeadline(time.Now().Add(3 * time.Second))
	gotHandoff := false
	for i := 0; i < 10; i++ {
		var msg map[string]any
		if err := phoneWS.ReadJSON(&msg); err != nil {
			break
		}
		if msg["type"] == "handoff_to_phone" {
			gotHandoff = true
			break
		}
	}
	if !gotHandoff {
		t.Fatalf("expected handoff_to_phone WS message on connected phone")
	}

	// 9. Embedded static root serves HTML
	rootRes, err := client.Get(base + "/")
	if err != nil || rootRes.StatusCode != 200 {
		t.Fatalf("static root failed: %v", err)
	}
	rootBody, _ := io.ReadAll(rootRes.Body)
	rootRes.Body.Close()
	if !strings.Contains(string(rootBody), "Lirava Music") {
		t.Fatalf("expected embedded index.html, got %q", string(rootBody))
	}
}
