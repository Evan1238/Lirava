package store_test

import (
	"os"
	"path/filepath"
	"testing"

	"github.com/Evan1238/Lirava/desktop/internal/model"
	"github.com/Evan1238/Lirava/desktop/internal/store"
)

func newTestStore(t *testing.T) *store.Store {
	t.Helper()
	dataDir := filepath.Join(t.TempDir(), "data")
	syncDir := filepath.Join(t.TempDir(), "sync")
	t.Setenv("LIRAVA_DATA_DIR", dataDir)
	t.Setenv("LIRAVA_SYNC_DIR", syncDir)
	st, err := store.New(dataDir)
	if err != nil {
		t.Fatalf("store.New failed: %v", err)
	}
	return st
}

func sampleTrack(id, title string) model.Track {
	return model.Track{
		ID:         id,
		Title:      title,
		Artist:     "Test Artist",
		Album:      "Test Album",
		DurationMs: 180000,
		ContentURI: "file:///music/" + id + ".flac",
		Source:     model.TrackSourceLocal,
	}
}

func TestPairingAndPinRotation(t *testing.T) {
	st := newTestStore(t)
	pin := st.Pin()
	if len(pin) != 6 {
		t.Fatalf("expected 6-digit pin, got %q", pin)
	}
	if bad := st.PairDevice("000000", "Pixel"); bad != nil && pin != "000000" {
		t.Fatalf("expected nil on wrong pin")
	}
	dev := st.PairDevice(pin, "Pixel 8")
	if dev == nil || len(dev.Token) != 48 {
		t.Fatalf("expected paired device with 48-char token, got %+v", dev)
	}
	if verified := st.VerifyToken(dev.Token); verified == nil || verified.DeviceName != "Pixel 8" {
		t.Fatalf("VerifyToken failed: %+v", verified)
	}
	if !st.UnpairDevice(dev.Token) {
		t.Fatalf("expected UnpairDevice to return true")
	}
	if st.VerifyToken(dev.Token) != nil {
		t.Fatalf("expected token to be invalid after unpair")
	}
	newPin := st.RotatePin()
	if len(newPin) != 6 {
		t.Fatalf("expected rotated 6-digit pin, got %q", newPin)
	}
}

func TestFavoritesPlaylistsAndMerge(t *testing.T) {
	st := newTestStore(t)
	t1 := sampleTrack("linux:1", "One")
	t2 := sampleTrack("linux:2", "Two")
	t3 := sampleTrack("yt:abc", "Three")

	added, favs := st.ToggleFavorite(t1)
	if !added || len(favs) != 1 {
		t.Fatalf("expected favorite added, got added=%v len=%d", added, len(favs))
	}
	pl, _ := st.CreatePlaylist("Roadtrip", []model.Track{t1})
	if pl.Name != "Roadtrip" || len(pl.Tracks) != 1 {
		t.Fatalf("unexpected playlist: %+v", pl)
	}

	incomingPl := model.UserPlaylist{
		ID:          "phone-pl-1",
		Name:        "Phone Mix",
		Tracks:      []model.Track{t2, t2, t3},
		CreatedAtMs: 1700000000000,
	}
	res := st.MergeLibrary([]model.Track{t1, t2}, []model.UserPlaylist{incomingPl}, []model.Track{t3})
	if res.FavoritesAddedOnLaptop != 1 {
		t.Fatalf("expected 1 new favorite added, got %d", res.FavoritesAddedOnLaptop)
	}
	if res.PlaylistsAddedOnLaptop != 1 {
		t.Fatalf("expected 1 new playlist added, got %d", res.PlaylistsAddedOnLaptop)
	}
	if len(res.Favorites) != 2 || len(res.Playlists) != 2 {
		t.Fatalf("unexpected merged counts: favs=%d pls=%d", len(res.Favorites), len(res.Playlists))
	}
	// Verify duplicate tracks in incoming playlist were deduped
	for _, p := range res.Playlists {
		if p.ID == "phone-pl-1" && len(p.Tracks) != 2 {
			t.Fatalf("expected deduped playlist tracks=2, got %d", len(p.Tracks))
		}
	}
}

func TestMusicFoldersAndSettingsClamping(t *testing.T) {
	st := newTestStore(t)
	extra := filepath.Join(t.TempDir(), "extra")
	if err := os.MkdirAll(extra, 0o755); err != nil {
		t.Fatal(err)
	}
	if !st.AddMusicFolder(extra) {
		t.Fatalf("expected AddMusicFolder to succeed")
	}
	if st.RemoveMusicFolder(st.SyncDir()) {
		t.Fatalf("expected syncDir removal to be rejected")
	}
	if !st.RemoveMusicFolder(extra) {
		t.Fatalf("expected extra folder removal to succeed")
	}

	vol := 150
	speed := 3.5
	va := 120
	cf := 12
	mode := "mpv"
	bands := []float64{-20, 0, 5, 18, 0, 0, 0, 0, 0, 0}
	s := st.UpdateSettings(store.SettingsPatch{
		Volume:           &vol,
		Speed:            &speed,
		VocalAttenuation: &va,
		CrossfadeSec:     &cf,
		EngineMode:       &mode,
		EqBands:          &bands,
	})
	if s.Volume != 100 || s.Speed != 2.0 || s.VocalAttenuation != 100 || s.CrossfadeSec != 8 || s.EngineMode != "mpv" {
		t.Fatalf("unexpected clamped settings: %+v", s)
	}
	if s.EqBands[0] != -12 || s.EqBands[3] != 12 {
		t.Fatalf("expected EQ bands clamped to [-12, 12], got %+v", s.EqBands)
	}
}
