package library_test

import (
	"bytes"
	"encoding/binary"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/Evan1238/Lirava/desktop/internal/library"
)

func buildTestWAV(sampleRate, channels, bps, numSamples int) []byte {
	dataBytes := numSamples * channels * (bps / 8)
	byteRate := sampleRate * channels * (bps / 8)
	blockAlign := channels * (bps / 8)

	var buf bytes.Buffer
	buf.WriteString("RIFF")
	_ = binary.Write(&buf, binary.LittleEndian, uint32(36+dataBytes))
	buf.WriteString("WAVE")
	buf.WriteString("fmt ")
	_ = binary.Write(&buf, binary.LittleEndian, uint32(16))
	_ = binary.Write(&buf, binary.LittleEndian, uint16(1)) // PCM
	_ = binary.Write(&buf, binary.LittleEndian, uint16(channels))
	_ = binary.Write(&buf, binary.LittleEndian, uint32(sampleRate))
	_ = binary.Write(&buf, binary.LittleEndian, uint32(byteRate))
	_ = binary.Write(&buf, binary.LittleEndian, uint16(blockAlign))
	_ = binary.Write(&buf, binary.LittleEndian, uint16(bps))
	buf.WriteString("data")
	_ = binary.Write(&buf, binary.LittleEndian, uint32(dataBytes))
	buf.Write(make([]byte, dataBytes))
	return buf.Bytes()
}

func buildTestFLACWithTagsAndArt() []byte {
	var buf bytes.Buffer
	buf.WriteString("fLaC")

	// STREAMINFO (type 0, 34 bytes): 44100 Hz, 2 ch, 16 bps, 44100 samples (1000ms)
	buf.WriteByte(0x00)
	buf.Write([]byte{0x00, 0x00, 34})
	si := make([]byte, 34)
	val := (uint64(44100) << 44) | (uint64(1) << 41) | (uint64(15) << 36) | uint64(44100)
	binary.BigEndian.PutUint64(si[10:18], val)
	buf.Write(si)

	// VORBIS_COMMENT (type 4)
	var vc bytes.Buffer
	vendor := "LiravaTest"
	_ = binary.Write(&vc, binary.LittleEndian, uint32(len(vendor)))
	vc.WriteString(vendor)
	comments := []string{"TITLE=Neon Pulse", "ARTIST=Synth Echo", "ALBUM=Night Drive", "GENRE=Synthwave"}
	_ = binary.Write(&vc, binary.LittleEndian, uint32(len(comments)))
	for _, c := range comments {
		_ = binary.Write(&vc, binary.LittleEndian, uint32(len(c)))
		vc.WriteString(c)
	}
	buf.WriteByte(0x04)
	vcLen := vc.Len()
	buf.Write([]byte{byte(vcLen >> 16), byte(vcLen >> 8), byte(vcLen)})
	buf.Write(vc.Bytes())

	// PICTURE (type 6, last block 0x86) with minimal valid JPEG bytes (>64 bytes)
	var pic bytes.Buffer
	_ = binary.Write(&pic, binary.BigEndian, uint32(3))
	mime := "image/jpeg"
	_ = binary.Write(&pic, binary.BigEndian, uint32(len(mime)))
	pic.WriteString(mime)
	_ = binary.Write(&pic, binary.BigEndian, uint32(0)) // desc
	_ = binary.Write(&pic, binary.BigEndian, uint32(100))
	_ = binary.Write(&pic, binary.BigEndian, uint32(100))
	_ = binary.Write(&pic, binary.BigEndian, uint32(24))
	_ = binary.Write(&pic, binary.BigEndian, uint32(0))
	fakeJpg := append([]byte{0xff, 0xd8, 0xff, 0xe0}, bytes.Repeat([]byte{0x42}, 96)...)
	_ = binary.Write(&pic, binary.BigEndian, uint32(len(fakeJpg)))
	pic.Write(fakeJpg)

	buf.WriteByte(0x86)
	picLen := pic.Len()
	buf.Write([]byte{byte(picLen >> 16), byte(picLen >> 8), byte(picLen)})
	buf.Write(pic.Bytes())

	return buf.Bytes()
}

func TestScanFoldersAndArtExtraction(t *testing.T) {
	tmp := t.TempDir()
	musicDir := filepath.Join(tmp, "Music")
	dataDir := filepath.Join(tmp, "Data")
	if err := os.MkdirAll(musicDir, 0o755); err != nil {
		t.Fatal(err)
	}

	wavPath := filepath.Join(musicDir, "01_Test_Tone.wav")
	if err := os.WriteFile(wavPath, buildTestWAV(48000, 2, 24, 96000), 0o644); err != nil {
		t.Fatal(err)
	}
	flacPath := filepath.Join(musicDir, "neon.flac")
	if err := os.WriteFile(flacPath, buildTestFLACWithTagsAndArt(), 0o644); err != nil {
		t.Fatal(err)
	}

	idx, err := library.NewIndexer(dataDir)
	if err != nil {
		t.Fatal(err)
	}
	tracks := idx.ScanFolders([]string{musicDir})
	if len(tracks) != 2 {
		t.Fatalf("expected 2 tracks, got %d", len(tracks))
	}

	var foundFlac, foundWav bool
	for _, tr := range tracks {
		if !strings.HasPrefix(tr.ID, "linux:") {
			t.Fatalf("expected linux: ID prefix for Android sync compatibility, got %s", tr.ID)
		}
		if strings.HasSuffix(tr.ContentURI, "neon.flac") {
			foundFlac = true
			if tr.Title != "Neon Pulse" || tr.Artist != "Synth Echo" || tr.Album != "Night Drive" {
				t.Fatalf("unexpected FLAC tags: %+v", tr)
			}
			if tr.DurationMs != 1000 || tr.SampleRateHz == nil || *tr.SampleRateHz != 44100 || tr.BitDepth == nil || *tr.BitDepth != 16 {
				t.Fatalf("unexpected FLAC specs: %+v", tr)
			}
			artPath, mime := idx.GetCoverArtPath(tr.ID)
			if artPath == "" || mime != "image/jpeg" {
				t.Fatalf("expected extracted JPEG art, got path=%q mime=%q", artPath, mime)
			}
		}
		if strings.HasSuffix(tr.ContentURI, "01_Test_Tone.wav") {
			foundWav = true
			if tr.DurationMs != 2000 || tr.SampleRateHz == nil || *tr.SampleRateHz != 48000 || tr.BitDepth == nil || *tr.BitDepth != 24 {
				t.Fatalf("unexpected WAV specs: %+v", tr)
			}
		}
	}
	if !foundFlac || !foundWav {
		t.Fatalf("missing expected tracks: flac=%v wav=%v", foundFlac, foundWav)
	}
}
