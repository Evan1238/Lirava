package server

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"io/fs"
	"mime"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/Evan1238/Lirava/desktop/internal/discovery"
	"github.com/Evan1238/Lirava/desktop/internal/library"
	"github.com/Evan1238/Lirava/desktop/internal/model"
	"github.com/Evan1238/Lirava/desktop/internal/online"
	"github.com/Evan1238/Lirava/desktop/internal/player"
	"github.com/Evan1238/Lirava/desktop/internal/store"
	"github.com/Evan1238/Lirava/desktop/internal/ws"
)

const (
	AppVersion       = "2.2.0"
	DefaultHTTPPort  = 48731
	MaxUploadBytes   = 250 * 1024 * 1024
)

// Options configures the Lirava Desktop server.
type Options struct {
	Port          int
	DiscoveryPort int
	DataDir       string
	AutoScan      bool
	WebFS         fs.FS // Rooted at web/ contents (e.g. fs.Sub(embedded, "web"))
	AssetsFS      fs.FS // Rooted at assets/ contents (e.g. fs.Sub(embedded, "assets"))
}

// Server encapsulates the HTTP, WebSocket, and UDP discovery services.
type Server struct {
	Store     *store.Store
	Library   *library.Indexer
	Online    *online.Engine
	Player    *player.Engine
	WSHub     *ws.Hub
	Discovery *discovery.Responder

	httpServer    *http.Server
	listener      net.Listener
	boundPort     int
	discoveryPort int
	webFS         fs.FS
	assetsFS      fs.FS
	closeOnce     sync.Once
}

// Start creates and starts the Lirava Desktop server.
func Start(opts Options) (*Server, error) {
	if opts.Port < 0 {
		opts.Port = DefaultHTTPPort
	}
	if opts.DiscoveryPort == 0 {
		opts.DiscoveryPort = discovery.DiscoveryPort()
	}

	st, err := store.New(opts.DataDir)
	if err != nil {
		return nil, fmt.Errorf("init store: %w", err)
	}
	lib, err := library.NewIndexer(st.DataDir())
	if err != nil {
		return nil, fmt.Errorf("init library: %w", err)
	}
	onl := online.NewEngine()

	srv := &Server{
		Store:         st,
		Library:       lib,
		Online:        onl,
		discoveryPort: opts.DiscoveryPort,
		webFS:         opts.WebFS,
		assetsFS:      opts.AssetsFS,
	}

	srv.WSHub = ws.NewHub(
		srv.authorizeRequest,
		func(c *ws.Client) {
			pin := ""
			if c.Kind == "desktop" {
				pin = srv.Store.Pin()
			}
			_ = c.SendJSON(map[string]any{
				"type":            "state",
				"playback":        srv.Player.State(),
				"connectedPhones": srv.WSHub.ListConnectedPhones(),
				"lanAddresses":    discovery.ListLanAddresses(),
				"pin":             pin,
			})
			if c.Kind == "phone" {
				srv.WSHub.BroadcastJSON(map[string]any{
					"type":            "devices",
					"connectedPhones": srv.WSHub.ListConnectedPhones(),
				}, func(cl *ws.Client) bool { return cl.Kind == "desktop" })
			}
		},
		func(c *ws.Client, msg map[string]any) {
			msgType, _ := msg["type"].(string)
			if msgType == "client_tick" && c.Kind == "desktop" {
				pos := int64FromAny(msg["positionMs"])
				dur := int64FromAny(msg["durationMs"])
				playing, _ := msg["isPlaying"].(bool)
				srv.Player.SyncClientTick(pos, dur, playing)
			}
		},
		func(c *ws.Client) {
			if c.Kind == "phone" {
				srv.WSHub.BroadcastJSON(map[string]any{
					"type":            "devices",
					"connectedPhones": srv.WSHub.ListConnectedPhones(),
				}, func(cl *ws.Client) bool { return cl.Kind == "desktop" })
			}
		},
	)

	srv.Player = player.NewEngine(
		st,
		onl,
		func(pb model.PlaybackState) {
			srv.WSHub.BroadcastJSON(map[string]any{
				"type":     "state",
				"playback": pb,
			}, nil)
		},
		func(pos, dur int64, isPlaying bool, idx int) {
			srv.WSHub.BroadcastJSON(map[string]any{
				"type":         "tick",
				"positionMs":   pos,
				"durationMs":   dur,
				"isPlaying":    isPlaying,
				"currentIndex": idx,
			}, nil)
		},
	)

	ln, err := net.Listen("tcp", fmt.Sprintf("0.0.0.0:%d", opts.Port))
	if err != nil {
		return nil, fmt.Errorf("listen port %d: %w", opts.Port, err)
	}
	srv.listener = ln
	srv.boundPort = ln.Addr().(*net.TCPAddr).Port

	srv.httpServer = &http.Server{
		Handler:           srv,
		ReadHeaderTimeout: 15 * time.Second,
	}

	go func() {
		_ = srv.httpServer.Serve(ln)
	}()

	if opts.DiscoveryPort > 0 {
		srv.Discovery = discovery.StartUdpDiscovery(srv.boundPort, st.DeviceName, AppVersion, opts.DiscoveryPort)
	}

	if opts.AutoScan {
		go func() {
			tracks := lib.ScanFolders(st.MusicFolders())
			srv.WSHub.BroadcastJSON(map[string]any{
				"type":        "library_updated",
				"tracksCount": len(tracks),
			}, nil)
		}()
	}

	return srv, nil
}

// Port returns the bound TCP port.
func (s *Server) Port() int {
	return s.boundPort
}

// Close gracefully shuts down UDP discovery, mpv, WebSocket clients, and the HTTP server.
func (s *Server) Close() {
	s.closeOnce.Do(func() {
		if s.Discovery != nil {
			s.Discovery.Close()
		}
		if s.Player != nil {
			s.Player.Dispose()
		}
		if s.WSHub != nil {
			s.WSHub.CloseAll()
		}
		if s.httpServer != nil {
			ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
			defer cancel()
			_ = s.httpServer.Shutdown(ctx)
		}
	})
}

func isLoopbackReq(r *http.Request) bool {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	ip := net.ParseIP(strings.Trim(host, "[]"))
	if ip == nil || !ip.IsLoopback() {
		return false
	}
	if strings.EqualFold(strings.TrimSpace(r.Header.Get("X-Lirava-Client")), "phone") {
		return false
	}
	if strings.TrimSpace(r.Header.Get("X-Lirava-Token")) != "" {
		return false
	}
	if strings.TrimSpace(r.URL.Query().Get("token")) != "" {
		return false
	}
	return true
}

func (s *Server) authorizeRequest(r *http.Request) ws.AuthResult {
	token := strings.TrimSpace(r.Header.Get("X-Lirava-Token"))
	if token == "" {
		token = strings.TrimSpace(r.URL.Query().Get("token"))
	}
	if token != "" {
		if paired := s.Store.VerifyToken(token); paired != nil {
			name := strings.TrimSpace(r.URL.Query().Get("name"))
			if name == "" {
				name = paired.DeviceName
			}
			return ws.AuthResult{
				OK:         true,
				Kind:       "phone",
				DeviceName: name,
				Token:      paired.Token,
			}
		}
		return ws.AuthResult{OK: false}
	}
	if isLoopbackReq(r) {
		return ws.AuthResult{
			OK:         true,
			Kind:       "desktop",
			DeviceName: "Desktop UI",
		}
	}
	return ws.AuthResult{OK: false}
}

func (s *Server) buildFullState(includePin bool) model.FullState {
	pin := ""
	if includePin {
		pin = s.Store.Pin()
	}
	return model.FullState{
		App:             "Lirava",
		Version:         AppVersion,
		Platform:        runtime.GOOS,
		Hostname:        s.Store.DeviceName(),
		Port:            s.boundPort,
		DiscoveryPort:   s.discoveryPort,
		LanAddresses:    discovery.ListLanAddresses(),
		Pin:             pin,
		PairedDevices:   s.Store.PairedDevices(includePin),
		ConnectedPhones: s.WSHub.ListConnectedPhones(),
		Playback:        s.Player.State(),
		LibraryCount:    s.Library.TrackCount(),
		Favorites:       s.Store.Favorites(),
		Playlists:       s.Store.Playlists(),
		History:         s.Store.History(),
		MusicFolders:    s.Store.MusicFolders(),
		SyncDir:         s.Store.SyncDir(),
		Settings:        s.Store.Settings(),
	}
}

// ServeHTTP dispatches all HTTP and WebSocket routes.
func (s *Server) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	path := r.URL.Path
	method := r.Method

	if path == "/ws" {
		s.WSHub.ServeHTTP(w, r)
		return
	}

	if method == http.MethodOptions {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type, X-Lirava-Token, X-Lirava-Client, X-Track-Filename, X-Track-Title, X-Track-Artist, X-Track-Album")
		w.WriteHeader(http.StatusNoContent)
		return
	}

	// Unauthenticated public endpoints
	if method == http.MethodGet && path == "/api/health" {
		sendJSON(w, http.StatusOK, map[string]any{
			"ok":       true,
			"app":      "Lirava",
			"version":  AppVersion,
			"hostname": s.Store.DeviceName(),
			"port":     s.boundPort,
		})
		return
	}

	if method == http.MethodGet && path == "/api/sync/info" {
		name := s.Store.DeviceName()
		sendJSON(w, http.StatusOK, map[string]any{
			"magic":    discovery.DiscoverMagicHost,
			"app":      "Lirava",
			"version":  AppVersion,
			"platform": runtime.GOOS,
			"name":     name,
			"hostname": name,
			"port":     s.boundPort,
		})
		return
	}

	if method == http.MethodPost && path == "/api/sync/pair" {
		var body struct {
			Pin        string `json:"pin"`
			DeviceName string `json:"deviceName"`
		}
		if err := readJSONBody(r, &body, 1*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		entry := s.Store.PairDevice(body.Pin, body.DeviceName)
		if entry == nil {
			sendJSON(w, http.StatusForbidden, map[string]any{"ok": false, "error": "Invalid or expired PIN"})
			return
		}
		s.WSHub.BroadcastJSON(map[string]any{
			"type":  "devices",
			"state": s.buildFullState(true),
		}, func(c *ws.Client) bool { return c.Kind == "desktop" })

		sendJSON(w, http.StatusOK, map[string]any{
			"ok":       true,
			"token":    entry.Token,
			"hostname": s.Store.DeviceName(),
			"port":     s.boundPort,
			"version":  AppVersion,
		})
		return
	}

	// Auth gate for all other /api/* endpoints
	if strings.HasPrefix(path, "/api/") {
		auth := s.authorizeRequest(r)
		if !auth.OK {
			sendJSON(w, http.StatusUnauthorized, map[string]any{"ok": false, "error": "Unauthorized: pair device first"})
			return
		}
		s.handleAPI(w, r, auth)
		return
	}

	// Static assets (/fonts/*, /assets/*, and web/*)
	if method == http.MethodGet || method == http.MethodHead {
		if s.serveStatic(w, r, path) {
			return
		}
	}

	http.NotFound(w, r)
}

func (s *Server) handleAPI(w http.ResponseWriter, r *http.Request, auth ws.AuthResult) {
	path := r.URL.Path
	method := r.Method
	isDesktop := auth.Kind == "desktop"

	switch {
	case method == http.MethodGet && path == "/api/state":
		sendJSON(w, http.StatusOK, s.buildFullState(isDesktop))

	case method == http.MethodPost && path == "/api/sync/pin/rotate":
		if !isDesktop {
			sendJSON(w, http.StatusForbidden, map[string]any{"ok": false, "error": "Desktop only"})
			return
		}
		pin := s.Store.RotatePin()
		s.WSHub.BroadcastJSON(map[string]any{
			"type":  "state",
			"state": s.buildFullState(true),
		}, func(c *ws.Client) bool { return c.Kind == "desktop" })
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "pin": pin})

	case method == http.MethodDelete && strings.HasPrefix(path, "/api/sync/devices/"):
		if !isDesktop {
			sendJSON(w, http.StatusForbidden, map[string]any{"ok": false, "error": "Desktop only"})
			return
		}
		token, _ := url.PathUnescape(strings.TrimPrefix(path, "/api/sync/devices/"))
		removed := s.Store.UnpairDevice(token)
		s.WSHub.CloseToken(token)
		s.WSHub.BroadcastJSON(map[string]any{
			"type":  "state",
			"state": s.buildFullState(true),
		}, func(c *ws.Client) bool { return c.Kind == "desktop" })
		sendJSON(w, http.StatusOK, map[string]any{"ok": removed})

	case method == http.MethodPost && path == "/api/sync/library":
		var body struct {
			Favorites []model.Track        `json:"favorites"`
			Playlists []model.UserPlaylist `json:"playlists"`
			History   []model.Track        `json:"history"`
		}
		if err := readJSONBody(r, &body, 16*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		merged := s.Store.MergeLibrary(body.Favorites, body.Playlists, body.History)
		s.WSHub.BroadcastJSON(map[string]any{
			"type":      "library_synced",
			"favorites": merged.Favorites,
			"playlists": merged.Playlists,
			"history":   merged.History,
		}, nil)
		sendJSON(w, http.StatusOK, map[string]any{
			"ok":                     true,
			"favorites":              merged.Favorites,
			"playlists":              merged.Playlists,
			"history":                merged.History,
			"favoritesAddedOnLaptop": merged.FavoritesAddedOnLaptop,
			"playlistsAddedOnLaptop": merged.PlaylistsAddedOnLaptop,
		})

	case method == http.MethodPost && path == "/api/sync/handoff":
		var body struct {
			Track              *model.Track      `json:"track"`
			Queue              []model.Track     `json:"queue"`
			CurrentIndex       int               `json:"currentIndex"`
			PositionMs         int64             `json:"positionMs"`
			IsPlaying          *bool             `json:"isPlaying"`
			ResolvedStreamURL  string            `json:"resolvedStreamUrl"`
			Headers            map[string]string `json:"headers"`
			SyncedLocalTrackID string            `json:"syncedLocalTrackId"`
		}
		if err := readJSONBody(r, &body, 8*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		queue := body.Queue
		if len(queue) == 0 && body.Track != nil {
			queue = []model.Track{*body.Track}
		}
		idx := body.CurrentIndex
		if idx < 0 {
			idx = 0
		}
		if len(queue) > 0 && idx >= len(queue) {
			idx = len(queue) - 1
		}
		if len(queue) > 0 && body.SyncedLocalTrackID != "" {
			if localTr, _, ok := s.Library.LookupByID(body.SyncedLocalTrackID); ok {
				queue[idx] = localTr
			}
		}
		autoPlay := true
		if body.IsPlaying != nil {
			autoPlay = *body.IsPlaying
		}
		pb := s.Player.PlayTracks(queue, idx, body.PositionMs, autoPlay, body.ResolvedStreamURL, body.Headers)
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "playback": pb})

	case method == http.MethodPost && path == "/api/sync/handoff-to-phone":
		phones := s.WSHub.ListConnectedPhones()
		if len(phones) == 0 {
			sendJSON(w, http.StatusConflict, map[string]any{"ok": false, "error": "No Android phone connected via WebSocket"})
			return
		}
		pb := s.Player.State()
		if pb.CurrentTrack == nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "No track currently playing on desktop"})
			return
		}
		s.Player.Pause()
		s.WSHub.BroadcastJSON(map[string]any{
			"type":         "handoff_to_phone",
			"track":        pb.CurrentTrack,
			"queue":        pb.Queue,
			"currentIndex": pb.CurrentIndex,
			"positionMs":   pb.PositionMs,
			"isPlaying":    true,
		}, func(c *ws.Client) bool { return c.Kind == "phone" })
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "sentTo": len(phones)})

	case method == http.MethodPost && path == "/api/sync/upload-track":
		s.handleUploadTrack(w, r)

	case method == http.MethodPost && path == "/api/sync/remote":
		var body struct {
			Action string `json:"action"`
			Value  any    `json:"value"`
		}
		if err := readJSONBody(r, &body, 1*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		var pb model.PlaybackState
		switch body.Action {
		case "toggle":
			pb = s.Player.TogglePlayPause()
		case "play":
			pb = s.Player.Play()
		case "pause":
			pb = s.Player.Pause()
		case "next":
			pb = s.Player.Next()
		case "prev":
			pb = s.Player.Previous()
		case "seek":
			pb = s.Player.SeekMs(int64FromAny(body.Value))
		case "volume":
			v := 85
			if body.Value != nil {
				v = int(int64FromAny(body.Value))
			}
			pb = s.Player.SetVolume(v)
		case "pure_direct":
			enabled, _ := body.Value.(bool)
			pb = s.Player.SetPureDirect(enabled)
		default:
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Unknown remote action"})
			return
		}
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "playback": pb})

	// Library & Folders
	case method == http.MethodGet && path == "/api/library":
		sendJSON(w, http.StatusOK, map[string]any{
			"tracks":  s.Library.Tracks(),
			"folders": s.Store.MusicFolders(),
			"syncDir": s.Store.SyncDir(),
		})

	case method == http.MethodPost && (path == "/api/rescan" || path == "/api/library/scan"):
		tracks := s.Library.ScanFolders(s.Store.MusicFolders())
		s.WSHub.BroadcastJSON(map[string]any{
			"type":        "library_updated",
			"tracksCount": len(tracks),
		}, nil)
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "count": len(tracks), "tracks": tracks})

	case method == http.MethodGet && (path == "/api/folders" || path == "/api/library/folders"):
		sendJSON(w, http.StatusOK, map[string]any{
			"folders": s.Store.MusicFolders(),
			"syncDir": s.Store.SyncDir(),
		})

	case method == http.MethodPost && (path == "/api/folders" || path == "/api/library/folders"):
		var body struct {
			FolderPath string `json:"folderPath"`
		}
		if err := readJSONBody(r, &body, 1*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		if !s.Store.AddMusicFolder(body.FolderPath) {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Folder does not exist on this system"})
			return
		}
		tracks := s.Library.ScanFolders(s.Store.MusicFolders())
		s.WSHub.BroadcastJSON(map[string]any{
			"type":        "library_updated",
			"tracksCount": len(tracks),
		}, nil)
		sendJSON(w, http.StatusOK, map[string]any{
			"ok":      true,
			"folders": s.Store.MusicFolders(),
			"count":   len(tracks),
		})

	case method == http.MethodDelete && (path == "/api/folders" || path == "/api/library/folders"):
		var body struct {
			FolderPath string `json:"folderPath"`
		}
		if err := readJSONBody(r, &body, 1*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		s.Store.RemoveMusicFolder(body.FolderPath)
		tracks := s.Library.ScanFolders(s.Store.MusicFolders())
		s.WSHub.BroadcastJSON(map[string]any{
			"type":        "library_updated",
			"tracksCount": len(tracks),
		}, nil)
		sendJSON(w, http.StatusOK, map[string]any{
			"ok":      true,
			"folders": s.Store.MusicFolders(),
			"count":   len(tracks),
		})

	case method == http.MethodGet && strings.HasPrefix(path, "/api/art/proxy/"):
		encoded := strings.TrimPrefix(path, "/api/art/proxy/")
		s.Online.ServeArtProxy(w, r, encoded, s.Library.ArtCacheDir())

	case method == http.MethodGet && strings.HasPrefix(path, "/api/art/"):
		trackID, _ := url.PathUnescape(strings.TrimPrefix(path, "/api/art/"))
		artPath, mimeType := s.Library.GetCoverArtPath(trackID)
		if artPath == "" {
			http.NotFound(w, r)
			return
		}
		f, err := os.Open(artPath)
		if err != nil {
			http.NotFound(w, r)
			return
		}
		defer f.Close()
		st, err := f.Stat()
		if err != nil {
			http.NotFound(w, r)
			return
		}
		if mimeType != "" {
			w.Header().Set("Content-Type", mimeType)
		}
		w.Header().Set("Cache-Control", "public, max-age=86400")
		http.ServeContent(w, r, filepath.Base(artPath), st.ModTime(), f)

	case method == http.MethodGet && strings.HasPrefix(path, "/api/stream/"):
		trackID, _ := url.PathUnescape(strings.TrimPrefix(path, "/api/stream/"))
		tr, filePath, ok := s.Library.LookupByID(trackID)
		if !ok || filePath == "" {
			http.NotFound(w, r)
			return
		}
		f, err := os.Open(filePath)
		if err != nil {
			http.NotFound(w, r)
			return
		}
		defer f.Close()
		st, err := f.Stat()
		if err != nil {
			http.NotFound(w, r)
			return
		}
		if tr.MimeType != nil && *tr.MimeType != "" {
			w.Header().Set("Content-Type", *tr.MimeType)
		}
		w.Header().Set("Accept-Ranges", "bytes")
		http.ServeContent(w, r, filepath.Base(filePath), st.ModTime(), f)

	// Online Catalog & Synced Lyrics
	case method == http.MethodGet && path == "/api/online/home":
		sendJSON(w, http.StatusOK, s.Online.FetchHomeCatalog(r.Context()))

	case method == http.MethodGet && path == "/api/online/new":
		sendJSON(w, http.StatusOK, s.Online.FetchNewCatalog(r.Context()))

	case method == http.MethodGet && path == "/api/online/radio":
		sendJSON(w, http.StatusOK, map[string]any{
			"stations": s.Online.FetchRadioStations(r.Context()),
		})

	case method == http.MethodGet && path == "/api/online/search":
		q := r.URL.Query().Get("q")
		sendJSON(w, http.StatusOK, s.Online.SearchAll(r.Context(), q))

	case method == http.MethodGet && path == "/api/online/detail":
		q := r.URL.Query()
		detail, err := s.Online.FetchDetail(r.Context(), q.Get("id"), q.Get("source"), q.Get("kind"))
		if err != nil {
			sendJSON(w, http.StatusBadGateway, map[string]any{"ok": false, "error": err.Error()})
			return
		}
		sendJSON(w, http.StatusOK, detail)

	case method == http.MethodGet && path == "/api/online/stream":
		q := r.URL.Query()
		id := q.Get("id")
		source := q.Get("source")
		if q.Get("raw") == "1" {
			s.Online.ProxyAudioStream(w, r, id, source)
			return
		}
		res, err := s.Online.ResolveStream(r.Context(), id, source)
		if err != nil {
			sendJSON(w, http.StatusBadGateway, map[string]any{"ok": false, "error": err.Error()})
			return
		}
		sendJSON(w, http.StatusOK, res)

	case method == http.MethodGet && path == "/api/lyrics":
		q := r.URL.Query()
		durMs, _ := strconv.ParseInt(q.Get("durationMs"), 10, 64)
		sendJSON(w, http.StatusOK, s.Online.FetchSyncedLyrics(r.Context(), q.Get("title"), q.Get("artist"), durMs))

	// Favorites & Playlists
	case method == http.MethodGet && path == "/api/favorites":
		sendJSON(w, http.StatusOK, map[string]any{"favorites": s.Store.Favorites()})

	case method == http.MethodPost && path == "/api/favorites/toggle":
		var body struct {
			Track model.Track `json:"track"`
		}
		if err := readJSONBody(r, &body, 1*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		added, favs := s.Store.ToggleFavorite(body.Track)
		s.WSHub.BroadcastJSON(map[string]any{
			"type":      "library_synced",
			"favorites": favs,
			"playlists": s.Store.Playlists(),
			"history":   s.Store.History(),
		}, nil)
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "added": added, "favorites": favs})

	case method == http.MethodGet && path == "/api/playlists":
		sendJSON(w, http.StatusOK, map[string]any{"playlists": s.Store.Playlists()})

	case method == http.MethodPost && path == "/api/playlists":
		var body struct {
			Name   string        `json:"name"`
			Tracks []model.Track `json:"tracks"`
		}
		if err := readJSONBody(r, &body, 4*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		pl, pls := s.Store.CreatePlaylist(body.Name, body.Tracks)
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "playlist": pl, "playlists": pls})

	case method == http.MethodPost && strings.HasPrefix(path, "/api/playlists/") && strings.HasSuffix(path, "/tracks"):
		idRaw := strings.TrimSuffix(strings.TrimPrefix(path, "/api/playlists/"), "/tracks")
		id, _ := url.PathUnescape(idRaw)
		var body struct {
			Track model.Track `json:"track"`
		}
		if err := readJSONBody(r, &body, 1*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		pl, pls := s.Store.AddTrackToPlaylist(id, body.Track)
		if pl == nil {
			sendJSON(w, http.StatusNotFound, map[string]any{"ok": false, "error": "Playlist not found"})
			return
		}
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "playlist": pl, "playlists": pls})

	case method == http.MethodDelete && strings.HasPrefix(path, "/api/playlists/") && strings.Contains(path, "/tracks/"):
		rest := strings.TrimPrefix(path, "/api/playlists/")
		parts := strings.SplitN(rest, "/tracks/", 2)
		if len(parts) != 2 {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid playlist track path"})
			return
		}
		pid, _ := url.PathUnescape(parts[0])
		tid, _ := url.PathUnescape(parts[1])
		pl, pls := s.Store.RemoveTrackFromPlaylist(pid, tid)
		if pl == nil {
			sendJSON(w, http.StatusNotFound, map[string]any{"ok": false, "error": "Playlist not found"})
			return
		}
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "playlist": pl, "playlists": pls})

	case method == http.MethodDelete && strings.HasPrefix(path, "/api/playlists/"):
		id, _ := url.PathUnescape(strings.TrimPrefix(path, "/api/playlists/"))
		ok, pls := s.Store.DeletePlaylist(id)
		sendJSON(w, http.StatusOK, map[string]any{"ok": ok, "playlists": pls})

	// Settings & Player Controls
	case method == http.MethodPost && path == "/api/settings":
		var patch store.SettingsPatch
		if err := readJSONBody(r, &patch, 1*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		settings := s.Store.UpdateSettings(patch)
		if patch.EngineMode != nil {
			s.Player.EnsureEngineMode()
		}
		if patch.PureDirect != nil || patch.EqEnabled != nil || patch.EqBands != nil || patch.Speed != nil || patch.Volume != nil {
			s.Player.EnsureEngineMode()
		}
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "settings": settings, "playback": s.Player.State()})

	case method == http.MethodPost && path == "/api/player/play":
		var body struct {
			Tracks  []model.Track `json:"tracks"`
			Index   int           `json:"index"`
			StartMs int64         `json:"startMs"`
		}
		if err := readJSONBody(r, &body, 8*1024*1024); err != nil {
			sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Invalid JSON body"})
			return
		}
		pb := s.Player.PlayTracks(body.Tracks, body.Index, body.StartMs, true, "", nil)
		sendJSON(w, http.StatusOK, map[string]any{"ok": true, "playback": pb})

	case method == http.MethodPost && path == "/api/player/toggle":
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.TogglePlayPause()})

	case method == http.MethodPost && path == "/api/player/next":
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.Next()})

	case method == http.MethodPost && path == "/api/player/prev":
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.Previous()})

	case method == http.MethodPost && path == "/api/player/seek":
		var body struct {
			PositionMs int64 `json:"positionMs"`
		}
		_ = readJSONBody(r, &body, 1*1024*1024)
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.SeekMs(body.PositionMs)})

	case method == http.MethodPost && path == "/api/player/volume":
		var body struct {
			Volume int `json:"volume"`
		}
		_ = readJSONBody(r, &body, 1*1024*1024)
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.SetVolume(body.Volume)})

	case method == http.MethodPost && path == "/api/player/speed":
		var body struct {
			Speed float64 `json:"speed"`
		}
		_ = readJSONBody(r, &body, 1*1024*1024)
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.SetSpeed(body.Speed)})

	case method == http.MethodPost && path == "/api/player/pure-direct":
		var body struct {
			Enabled bool `json:"enabled"`
		}
		_ = readJSONBody(r, &body, 1*1024*1024)
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.SetPureDirect(body.Enabled)})

	case method == http.MethodPost && path == "/api/player/eq":
		var body struct {
			Enabled bool      `json:"enabled"`
			Bands   []float64 `json:"bands"`
		}
		_ = readJSONBody(r, &body, 1*1024*1024)
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.SetEq(body.Enabled, body.Bands)})

	case method == http.MethodPost && path == "/api/player/repeat":
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.CycleRepeatMode()})

	case method == http.MethodPost && path == "/api/player/shuffle":
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.ToggleShuffle()})

	case method == http.MethodPost && path == "/api/player/queue/add":
		var body struct {
			Track model.Track `json:"track"`
		}
		_ = readJSONBody(r, &body, 1*1024*1024)
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.AddToQueue(body.Track)})

	case method == http.MethodPost && path == "/api/player/queue/next":
		var body struct {
			Track model.Track `json:"track"`
		}
		_ = readJSONBody(r, &body, 1*1024*1024)
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.PlayNext(body.Track)})

	case method == http.MethodPost && path == "/api/player/queue/remove":
		var body struct {
			Index int `json:"index"`
		}
		body.Index = -1
		_ = readJSONBody(r, &body, 1*1024*1024)
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.RemoveFromQueue(body.Index)})

	case method == http.MethodPost && path == "/api/player/queue/reorder":
		var body struct {
			FromIndex int `json:"fromIndex"`
			ToIndex   int `json:"toIndex"`
		}
		_ = readJSONBody(r, &body, 1*1024*1024)
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.ReorderQueue(body.FromIndex, body.ToIndex)})

	case method == http.MethodPost && path == "/api/player/queue/clear":
		sendJSON(w, http.StatusOK, map[string]any{"playback": s.Player.ClearQueue()})

	default:
		sendJSON(w, http.StatusNotFound, map[string]any{"ok": false, "error": "Endpoint not found"})
	}
}

func (s *Server) handleUploadTrack(w http.ResponseWriter, r *http.Request) {
	rawName := decodeHeaderValue(r.Header.Get("X-Track-Filename"))
	if rawName == "" {
		rawName = "synced_audio.mp3"
	}
	safeName := sanitizeUploadFilename(rawName)
	syncDir := s.Store.SyncDir()
	if err := os.MkdirAll(syncDir, 0o755); err != nil {
		sendJSON(w, http.StatusInternalServerError, map[string]any{"ok": false, "error": "Failed to prepare sync directory"})
		return
	}
	destPath := filepath.Join(syncDir, safeName)
	tmpPath := fmt.Sprintf("%s.tmp.%d", destPath, time.Now().UnixNano())

	outFile, err := os.Create(tmpPath)
	if err != nil {
		sendJSON(w, http.StatusInternalServerError, map[string]any{"ok": false, "error": "Failed to write uploaded file"})
		return
	}

	written, copyErr := io.Copy(outFile, io.LimitReader(r.Body, MaxUploadBytes+1))
	closeErr := outFile.Close()
	if copyErr != nil || closeErr != nil {
		_ = os.Remove(tmpPath)
		sendJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "Upload stream interrupted"})
		return
	}
	if written > MaxUploadBytes {
		_ = os.Remove(tmpPath)
		sendJSON(w, http.StatusRequestEntityTooLarge, map[string]any{"ok": false, "error": "File exceeds 250MB limit"})
		return
	}
	if err := os.Rename(tmpPath, destPath); err != nil {
		_ = os.Remove(tmpPath)
		sendJSON(w, http.StatusInternalServerError, map[string]any{"ok": false, "error": "Failed to finalize uploaded file"})
		return
	}

	title := decodeHeaderValue(r.Header.Get("X-Track-Title"))
	artist := decodeHeaderValue(r.Header.Get("X-Track-Artist"))
	album := decodeHeaderValue(r.Header.Get("X-Track-Album"))

	track, err := s.Library.IndexSingleFile(destPath, title, artist, album)
	if err != nil {
		sendJSON(w, http.StatusInternalServerError, map[string]any{"ok": false, "error": err.Error()})
		return
	}
	s.WSHub.BroadcastJSON(map[string]any{
		"type":        "library_updated",
		"tracksCount": s.Library.TrackCount(),
		"latestTrack": track,
	}, nil)
	sendJSON(w, http.StatusOK, map[string]any{
		"ok":        true,
		"localPath": destPath,
		"track":     track,
	})
}

func sanitizeUploadFilename(rawName string) string {
	normalized := strings.ReplaceAll(rawName, "\\", "/")
	base := filepath.Base(normalized)
	var b strings.Builder
	for _, r := range base {
		if (r >= 'A' && r <= 'Z') || (r >= 'a' && r <= 'z') || (r >= '0' && r <= '9') || r == '.' || r == '_' || r == '-' || r == ' ' {
			b.WriteRune(r)
		} else {
			b.WriteByte('_')
		}
	}
	clean := strings.TrimLeft(b.String(), ".")
	if clean == "" || clean == "." || clean == ".." {
		return fmt.Sprintf("track_%d.mp3", time.Now().UnixMilli())
	}
	return clean
}

func decodeHeaderValue(raw string) string {
	if raw == "" {
		return ""
	}
	if unescaped, err := url.QueryUnescape(raw); err == nil {
		return unescaped
	}
	return raw
}

func (s *Server) serveStatic(w http.ResponseWriter, r *http.Request, reqPath string) bool {
	clean := strings.TrimPrefix(reqPath, "/")
	if clean == "" {
		clean = "index.html"
	}

	// Serve /fonts/* and /assets/* from embedded assetsFS first, then fallback to webFS
	if strings.HasPrefix(clean, "fonts/") && s.assetsFS != nil {
		name := filepath.Base(clean)
		if serveFromFS(w, r, s.assetsFS, name, true) {
			return true
		}
	}
	if strings.HasPrefix(clean, "assets/") && s.assetsFS != nil {
		name := strings.TrimPrefix(clean, "assets/")
		if serveFromFS(w, r, s.assetsFS, name, true) {
			return true
		}
	}
	if s.webFS != nil {
		if serveFromFS(w, r, s.webFS, clean, false) {
			return true
		}
	}
	return false
}

func serveFromFS(w http.ResponseWriter, r *http.Request, fsys fs.FS, name string, cacheLong bool) bool {
	if name == "" || strings.Contains(name, "..") {
		return false
	}
	f, err := fsys.Open(name)
	if err != nil {
		return false
	}
	defer f.Close()
	info, err := f.Stat()
	if err != nil || info.IsDir() {
		return false
	}

	ext := strings.ToLower(filepath.Ext(name))
	if ctype := staticMimeType(ext); ctype != "" {
		w.Header().Set("Content-Type", ctype)
	}
	if cacheLong {
		w.Header().Set("Cache-Control", "public, max-age=604800")
	} else {
		w.Header().Set("Cache-Control", "no-cache")
	}

	if rs, ok := f.(io.ReadSeeker); ok {
		http.ServeContent(w, r, name, info.ModTime(), rs)
		return true
	}
	data, err := io.ReadAll(f)
	if err != nil {
		return false
	}
	w.Header().Set("Content-Length", strconv.Itoa(len(data)))
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(data)
	return true
}

func staticMimeType(ext string) string {
	switch ext {
	case ".html":
		return "text/html; charset=utf-8"
	case ".css":
		return "text/css; charset=utf-8"
	case ".js", ".mjs":
		return "application/javascript; charset=utf-8"
	case ".svg":
		return "image/svg+xml"
	case ".png":
		return "image/png"
	case ".jpg", ".jpeg":
		return "image/jpeg"
	case ".ttf":
		return "font/ttf"
	case ".woff2":
		return "font/woff2"
	case ".json":
		return "application/json; charset=utf-8"
	default:
		return mime.TypeByExtension(ext)
	}
}

func readJSONBody(r *http.Request, dst any, maxBytes int64) error {
	defer r.Body.Close()
	data, err := io.ReadAll(io.LimitReader(r.Body, maxBytes))
	if err != nil {
		return err
	}
	trimmed := strings.TrimSpace(string(data))
	if trimmed == "" {
		return nil
	}
	return json.Unmarshal([]byte(trimmed), dst)
}

func sendJSON(w http.ResponseWriter, status int, data any) {
	payload, err := json.Marshal(data)
	if err != nil {
		http.Error(w, "JSON encode error", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Content-Length", strconv.Itoa(len(payload)))
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	_, _ = w.Write(payload)
}

func int64FromAny(v any) int64 {
	switch n := v.(type) {
	case float64:
		return int64(n)
	case int:
		return int64(n)
	case int64:
		return n
	case string:
		p, _ := strconv.ParseInt(n, 10, 64)
		return p
	}
	return 0
}
