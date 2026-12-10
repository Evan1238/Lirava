package library

import (
	"bytes"
	"crypto/sha1"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"io"
	"os"
	"path/filepath"
	"strings"

	"github.com/Evan1238/Lirava/desktop/internal/model"
	"github.com/dhowden/tag"
)

type techInfo struct {
	DurationMs   int64
	SampleRateHz int
	BitDepth     int
	BitrateKbps  int
	ChannelCount int
	MimeType     string
}

type probeResult struct {
	Track      model.Track
	FilePath   string
	MtimeMs    int64
	Size       int64
	Picture    []byte
	PictureExt string
}

var extToMime = map[string]string{
	".flac": "audio/flac",
	".wav":  "audio/wav",
	".alac": "audio/alac",
	".m4a":  "audio/mp4",
	".mp3":  "audio/mpeg",
	".ogg":  "audio/ogg",
	".opus": "audio/opus",
	".aac":  "audio/aac",
	".aiff": "audio/aiff",
	".wv":   "audio/x-wavpack",
}

func isSupportedAudioExt(ext string) bool {
	_, ok := extToMime[strings.ToLower(ext)]
	return ok
}

func trackIDForPath(filePath string) string {
	sum := sha1.Sum([]byte(filePath))
	return "linux:" + hex.EncodeToString(sum[:])[:16]
}

func sanitizeTrackTitleFromFilename(filePath string) string {
	base := filepath.Base(filePath)
	ext := filepath.Ext(base)
	stem := strings.TrimSuffix(base, ext)
	stem = strings.ReplaceAll(stem, "_", " ")
	stem = strings.TrimSpace(stem)
	if stem == "" {
		return "Unknown Track"
	}
	return stem
}

func fileURI(filePath string) string {
	slashed := filepath.ToSlash(filePath)
	if !strings.HasPrefix(slashed, "/") {
		slashed = "/" + slashed
	}
	return "file://" + slashed
}

// ProbeFile extracts metadata, audio format specs, and optional embedded cover art purely in Go.
func ProbeFile(filePath string, extractArt bool) (probeResult, error) {
	info, err := os.Stat(filePath)
	if err != nil {
		return probeResult{}, err
	}
	ext := strings.ToLower(filepath.Ext(filePath))
	id := trackIDForPath(filePath)
	folderName := filepath.Base(filepath.Dir(filePath))
	if folderName == "" || folderName == "." || folderName == string(filepath.Separator) {
		folderName = "Music"
	}

	mime := extToMime[ext]
	if mime == "" {
		mime = "audio/mpeg"
	}

	title := sanitizeTrackTitleFromFilename(filePath)
	artist := "Unknown Artist"
	album := folderName
	var genre string
	var picBytes []byte
	var picExt string

	f, err := os.Open(filePath)
	if err != nil {
		return probeResult{}, err
	}
	defer f.Close()

	if meta, tagErr := tag.ReadFrom(f); tagErr == nil && meta != nil {
		if t := strings.TrimSpace(meta.Title()); t != "" {
			title = t
		}
		if a := strings.TrimSpace(meta.Artist()); a != "" {
			artist = a
		} else if aa := strings.TrimSpace(meta.AlbumArtist()); aa != "" {
			artist = aa
		}
		if al := strings.TrimSpace(meta.Album()); al != "" {
			album = al
		}
		if g := strings.TrimSpace(meta.Genre()); g != "" {
			genre = g
		}
		if extractArt {
			if p := meta.Picture(); p != nil && len(p.Data) > 64 {
				picBytes = p.Data
				picExt = detectImageExt(p.Data, p.Ext)
			}
		}
	}

	tech := probeTech(f, ext, info.Size())
	if tech.MimeType != "" {
		mime = tech.MimeType
	}
	if tech.BitrateKbps <= 0 && tech.DurationMs > 0 && info.Size() > 0 {
		tech.BitrateKbps = int((info.Size() * 8) / tech.DurationMs)
	}
	if tech.ChannelCount <= 0 {
		tech.ChannelCount = 2
	}

	if extractArt && len(picBytes) == 0 && (ext == ".opus" || ext == ".ogg") {
		if rawPic := extractOggPicture(f); len(rawPic) > 64 {
			picBytes = rawPic
			picExt = detectImageExt(rawPic, "")
		}
	}

	if extractArt && len(picBytes) == 0 && ext == ".flac" {
		if rawPic := extractFlacPicture(f); len(rawPic) > 64 {
			picBytes = rawPic
			picExt = detectImageExt(rawPic, "")
		}
	}

	artURI := "/api/art/" + urlPathEscape(id)
	tr := model.Track{
		ID:           id,
		Title:        title,
		Artist:       artist,
		Album:        album,
		AlbumID:      0,
		DurationMs:   tech.DurationMs,
		ContentURI:   fileURI(filePath),
		ArtworkURI:   &artURI,
		MimeType:     &mime,
		ChannelCount: tech.ChannelCount,
		FolderName:   folderName,
		DateAddedSec: info.ModTime().Unix(),
		Source:       model.TrackSourceLocal,
	}
	if tech.BitrateKbps > 0 {
		v := tech.BitrateKbps
		tr.BitrateKbps = &v
	}
	if tech.SampleRateHz > 0 {
		v := tech.SampleRateHz
		tr.SampleRateHz = &v
	}
	if tech.BitDepth > 0 {
		v := tech.BitDepth
		tr.BitDepth = &v
	}
	if genre != "" {
		tr.Genre = &genre
	}

	return probeResult{
		Track:      tr,
		FilePath:   filePath,
		MtimeMs:    info.ModTime().UnixMilli(),
		Size:       info.Size(),
		Picture:    picBytes,
		PictureExt: picExt,
	}, nil
}

func detectImageExt(data []byte, hint string) string {
	if len(data) >= 8 && bytes.Equal(data[:8], []byte{0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a}) {
		return "png"
	}
	if len(data) >= 3 && data[0] == 0xff && data[1] == 0xd8 && data[2] == 0xff {
		return "jpg"
	}
	if len(data) >= 12 && bytes.Equal(data[:4], []byte("RIFF")) && bytes.Equal(data[8:12], []byte("WEBP")) {
		return "webp"
	}
	h := strings.ToLower(strings.TrimPrefix(hint, "."))
	if h == "png" || h == "webp" || h == "jpg" || h == "jpeg" {
		if h == "jpeg" {
			return "jpg"
		}
		return h
	}
	return "jpg"
}

func probeTech(f *os.File, ext string, fileSize int64) techInfo {
	_, _ = f.Seek(0, io.SeekStart)
	switch ext {
	case ".flac":
		return probeFLAC(f)
	case ".wav":
		return probeWAV(f)
	case ".mp3":
		return probeMP3(f, fileSize)
	case ".m4a", ".alac":
		return probeMP4(f, ext)
	case ".aac":
		// Some .aac files are MP4 containers; check header
		var hdr [8]byte
		if _, err := io.ReadFull(f, hdr[:]); err == nil && bytes.Equal(hdr[4:8], []byte("ftyp")) {
			_, _ = f.Seek(0, io.SeekStart)
			return probeMP4(f, ext)
		}
		_, _ = f.Seek(0, io.SeekStart)
		return probeAAC(f, fileSize)
	case ".ogg", ".opus":
		return probeOgg(f, ext)
	default:
		return techInfo{ChannelCount: 2, MimeType: extToMime[ext]}
	}
}

func probeFLAC(f *os.File) techInfo {
	var hdr [4]byte
	if _, err := io.ReadFull(f, hdr[:]); err != nil || !bytes.Equal(hdr[:], []byte("fLaC")) {
		return techInfo{MimeType: "audio/flac", ChannelCount: 2, BitDepth: 16}
	}
	for i := 0; i < 16; i++ {
		var bh [4]byte
		if _, err := io.ReadFull(f, bh[:]); err != nil {
			break
		}
		isLast := (bh[0] & 0x80) != 0
		blockType := bh[0] & 0x7f
		blockLen := int(bh[1])<<16 | int(bh[2])<<8 | int(bh[3])
		if blockType == 0 && blockLen >= 34 {
			buf := make([]byte, 34)
			if _, err := io.ReadFull(f, buf); err == nil {
				// Bytes 10..17 contain sampleRate(20b), channels-1(3b), bps-1(5b), totalSamples(36b)
				val := binary.BigEndian.Uint64(buf[10:18])
				sampleRate := int((val >> 44) & 0xfffff)
				channels := int((val>>41)&0x7) + 1
				bps := int((val>>36)&0x1f) + 1
				totalSamples := int64(val & 0xfffffffff)
				var durationMs int64
				if sampleRate > 0 && totalSamples > 0 {
					durationMs = (totalSamples * 1000) / int64(sampleRate)
				}
				return techInfo{
					DurationMs:   durationMs,
					SampleRateHz: sampleRate,
					BitDepth:     bps,
					ChannelCount: channels,
					MimeType:     "audio/flac",
				}
			}
			break
		}
		if isLast {
			break
		}
		if _, err := f.Seek(int64(blockLen), io.SeekCurrent); err != nil {
			break
		}
	}
	return techInfo{MimeType: "audio/flac", ChannelCount: 2, BitDepth: 16}
}

func extractFlacPicture(f *os.File) []byte {
	_, _ = f.Seek(0, io.SeekStart)
	var hdr [4]byte
	if _, err := io.ReadFull(f, hdr[:]); err != nil || !bytes.Equal(hdr[:], []byte("fLaC")) {
		return nil
	}
	for i := 0; i < 32; i++ {
		var bh [4]byte
		if _, err := io.ReadFull(f, bh[:]); err != nil {
			return nil
		}
		isLast := (bh[0] & 0x80) != 0
		blockType := bh[0] & 0x7f
		blockLen := int(bh[1])<<16 | int(bh[2])<<8 | int(bh[3])
		if blockType == 6 && blockLen > 32 && blockLen < 20*1024*1024 {
			buf := make([]byte, blockLen)
			if _, err := io.ReadFull(f, buf); err == nil {
				if pic := parseFlacPictureBlock(buf); len(pic) > 0 {
					return pic
				}
			}
		} else {
			if _, err := f.Seek(int64(blockLen), io.SeekCurrent); err != nil {
				return nil
			}
		}
		if isLast {
			break
		}
	}
	return nil
}

func parseFlacPictureBlock(buf []byte) []byte {
	if len(buf) < 32 {
		return nil
	}
	off := 4 // picture type
	if off+4 > len(buf) {
		return nil
	}
	mimeLen := int(binary.BigEndian.Uint32(buf[off : off+4]))
	off += 4 + mimeLen
	if off+4 > len(buf) {
		return nil
	}
	descLen := int(binary.BigEndian.Uint32(buf[off : off+4]))
	off += 4 + descLen + 16 // width, height, depth, colors
	if off+4 > len(buf) {
		return nil
	}
	dataLen := int(binary.BigEndian.Uint32(buf[off : off+4]))
	off += 4
	if dataLen <= 0 || off+dataLen > len(buf) {
		return nil
	}
	return buf[off : off+dataLen]
}

func probeWAV(f *os.File) techInfo {
	var hdr [12]byte
	if _, err := io.ReadFull(f, hdr[:]); err != nil || !bytes.Equal(hdr[:4], []byte("RIFF")) || !bytes.Equal(hdr[8:12], []byte("WAVE")) {
		return techInfo{MimeType: "audio/wav", ChannelCount: 2}
	}
	var channels, sampleRate, bps, byteRate int
	var dataSize uint32
	for i := 0; i < 32; i++ {
		var ch [8]byte
		if _, err := io.ReadFull(f, ch[:]); err != nil {
			break
		}
		chunkID := string(ch[:4])
		chunkSize := binary.LittleEndian.Uint32(ch[4:8])
		switch chunkID {
		case "fmt ":
			if chunkSize >= 16 && chunkSize < 1024 {
				buf := make([]byte, chunkSize)
				if _, err := io.ReadFull(f, buf); err == nil {
					channels = int(binary.LittleEndian.Uint16(buf[2:4]))
					sampleRate = int(binary.LittleEndian.Uint32(buf[4:8]))
					byteRate = int(binary.LittleEndian.Uint32(buf[8:12]))
					bps = int(binary.LittleEndian.Uint16(buf[14:16]))
				}
			} else {
				_, _ = f.Seek(int64(chunkSize), io.SeekCurrent)
			}
		case "data":
			dataSize = chunkSize
			_, _ = f.Seek(int64(chunkSize), io.SeekCurrent)
		default:
			_, _ = f.Seek(int64(chunkSize), io.SeekCurrent)
		}
		if chunkSize%2 == 1 {
			_, _ = f.Seek(1, io.SeekCurrent)
		}
		if channels > 0 && dataSize > 0 {
			break
		}
	}
	var durationMs int64
	if byteRate > 0 && dataSize > 0 {
		durationMs = (int64(dataSize) * 1000) / int64(byteRate)
	}
	var bitrateKbps int
	if byteRate > 0 {
		bitrateKbps = (byteRate * 8) / 1000
	}
	return techInfo{
		DurationMs:   durationMs,
		SampleRateHz: sampleRate,
		BitDepth:     bps,
		BitrateKbps:  bitrateKbps,
		ChannelCount: channels,
		MimeType:     "audio/wav",
	}
}

var mp3BitratesV1L3 = [16]int{0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0}
var mp3BitratesV2L3 = [16]int{0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0}
var mp3SampleRates = [4][4]int{
	{11025, 12000, 8000, 0},  // MPEG 2.5 (version 0)
	{0, 0, 0, 0},             // reserved
	{22050, 24000, 16000, 0}, // MPEG 2 (version 2)
	{44100, 48000, 32000, 0}, // MPEG 1 (version 3)
}

func probeMP3(f *os.File, fileSize int64) techInfo {
	var id3Hdr [10]byte
	audioOffset := int64(0)
	if _, err := io.ReadFull(f, id3Hdr[:]); err == nil && bytes.Equal(id3Hdr[:3], []byte("ID3")) {
		sz := int64(id3Hdr[6]&0x7f)<<21 | int64(id3Hdr[7]&0x7f)<<14 | int64(id3Hdr[8]&0x7f)<<7 | int64(id3Hdr[9]&0x7f)
		audioOffset = 10 + sz
	}
	_, _ = f.Seek(audioOffset, io.SeekStart)

	buf := make([]byte, 64*1024)
	n, err := io.ReadFull(f, buf)
	if err != nil && err != io.ErrUnexpectedEOF && n == 0 {
		return techInfo{MimeType: "audio/mpeg", ChannelCount: 2}
	}
	buf = buf[:n]

	for i := 0; i+4 <= len(buf); i++ {
		if buf[i] != 0xff || (buf[i+1]&0xe0) != 0xe0 {
			continue
		}
		h := binary.BigEndian.Uint32(buf[i : i+4])
		version := (h >> 19) & 0x3
		layer := (h >> 17) & 0x3
		brIdx := (h >> 12) & 0xf
		srIdx := (h >> 10) & 0x3
		chMode := (h >> 6) & 0x3
		if version == 1 || layer == 0 || brIdx == 0 || brIdx == 15 || srIdx == 3 {
			continue
		}
		sampleRate := mp3SampleRates[version][srIdx]
		if sampleRate == 0 {
			continue
		}
		var bitrate int
		if version == 3 && layer == 1 {
			bitrate = mp3BitratesV1L3[brIdx]
		} else if layer == 1 {
			bitrate = mp3BitratesV2L3[brIdx]
		} else {
			bitrate = mp3BitratesV1L3[brIdx]
		}
		channels := 2
		if chMode == 3 {
			channels = 1
		}
		samplesPerFrame := 1152
		if version != 3 && layer == 1 {
			samplesPerFrame = 576
		} else if layer == 3 {
			samplesPerFrame = 384
		}

		// Check Xing / Info VBR header
		xingOff := i + 4 + 32
		if version == 3 && channels == 1 {
			xingOff = i + 4 + 17
		} else if version != 3 && channels == 2 {
			xingOff = i + 4 + 17
		} else if version != 3 && channels == 1 {
			xingOff = i + 4 + 9
		}

		var durationMs int64
		if xingOff+12 <= len(buf) && (bytes.Equal(buf[xingOff:xingOff+4], []byte("Xing")) || bytes.Equal(buf[xingOff:xingOff+4], []byte("Info"))) {
			flags := binary.BigEndian.Uint32(buf[xingOff+4 : xingOff+8])
			if (flags&0x1) != 0 && xingOff+12 <= len(buf) {
				frames := int64(binary.BigEndian.Uint32(buf[xingOff+8 : xingOff+12]))
				if frames > 0 {
					durationMs = (frames * int64(samplesPerFrame) * 1000) / int64(sampleRate)
					if durationMs > 0 && fileSize > audioOffset {
						bitrate = int(((fileSize - audioOffset) * 8) / durationMs)
					}
				}
			}
		}

		if durationMs == 0 && bitrate > 0 && fileSize > audioOffset {
			durationMs = ((fileSize - audioOffset) * 8) / int64(bitrate)
		}

		return techInfo{
			DurationMs:   durationMs,
			SampleRateHz: sampleRate,
			BitrateKbps:  bitrate,
			ChannelCount: channels,
			MimeType:     "audio/mpeg",
		}
	}
	return techInfo{MimeType: "audio/mpeg", ChannelCount: 2}
}

func probeMP4(f *os.File, ext string) techInfo {
	info := techInfo{ChannelCount: 2, MimeType: extToMime[ext]}
	st, err := f.Stat()
	if err != nil {
		return info
	}
	walkMP4Boxes(f, 0, st.Size(), &info)
	if info.MimeType == "" {
		info.MimeType = "audio/mp4"
	}
	return info
}

func walkMP4Boxes(f *os.File, start, end int64, info *techInfo) {
	pos := start
	var hdr [8]byte
	for pos+8 <= end {
		if _, err := f.Seek(pos, io.SeekStart); err != nil {
			return
		}
		if _, err := io.ReadFull(f, hdr[:]); err != nil {
			return
		}
		size := int64(binary.BigEndian.Uint32(hdr[0:4]))
		boxType := string(hdr[4:8])
		hdrSize := int64(8)
		if size == 1 {
			var extSize [8]byte
			if _, err := io.ReadFull(f, extSize[:]); err != nil {
				return
			}
			size = int64(binary.BigEndian.Uint64(extSize[:]))
			hdrSize = 16
		} else if size == 0 {
			size = end - pos
		}
		if size < hdrSize || pos+size > end {
			return
		}
		bodyStart := pos + hdrSize
		bodyEnd := pos + size

		switch boxType {
		case "moov", "trak", "mdia", "minf", "stbl":
			walkMP4Boxes(f, bodyStart, bodyEnd, info)
		case "mvhd":
			if bodyEnd-bodyStart >= 24 {
				buf := make([]byte, 32)
				n, _ := io.ReadAtLeast(f, buf, 20)
				if n >= 20 {
					version := buf[0]
					if version == 0 {
						ts := binary.BigEndian.Uint32(buf[12:16])
						dur := binary.BigEndian.Uint32(buf[16:20])
						if ts > 0 && dur > 0 {
							info.DurationMs = (int64(dur) * 1000) / int64(ts)
						}
					} else if version == 1 && n >= 32 {
						ts := binary.BigEndian.Uint32(buf[20:24])
						dur := binary.BigEndian.Uint64(buf[24:32])
						if ts > 0 && dur > 0 {
							info.DurationMs = int64((dur * 1000) / uint64(ts))
						}
					}
				}
			}
		case "stsd":
			if bodyEnd-bodyStart >= 36 {
				buf := make([]byte, minInt64(bodyEnd-bodyStart, 256))
				if _, err := io.ReadFull(f, buf); err == nil && len(buf) >= 36 {
					// version(4) + count(4) + entrySize(4) + codec(4)
					codec := string(buf[12:16])
					if codec == "alac" {
						info.MimeType = "audio/alac"
						info.BitDepth = 16
						if len(buf) >= 60 {
							// Check ALAC specific box if present
							idx := bytes.Index(buf[16:], []byte("alac"))
							if idx >= 0 && 16+idx+28 <= len(buf) {
								alacBox := buf[16+idx:]
								if len(alacBox) >= 28 {
									bitDepth := int(alacBox[9])
									channels := int(alacBox[13])
									sr := int(binary.BigEndian.Uint32(alacBox[24:28]))
									if bitDepth > 0 {
										info.BitDepth = bitDepth
									}
									if channels > 0 {
										info.ChannelCount = channels
									}
									if sr > 0 {
										info.SampleRateHz = sr
									}
								}
							}
						}
					} else if codec == "mp4a" {
						info.MimeType = "audio/mp4"
					}
					if info.ChannelCount == 0 || info.SampleRateHz == 0 {
						// Standard AudioSampleEntry: offset 8+16 = 24 from entry start (buf[8:]) -> buf[32:34]=channels, buf[40:42]=sr
						if len(buf) >= 44 {
							ch := int(binary.BigEndian.Uint16(buf[32:34]))
							sr := int(binary.BigEndian.Uint16(buf[40:42]))
							if ch > 0 && ch <= 8 && info.ChannelCount == 0 {
								info.ChannelCount = ch
							}
							if sr > 0 && info.SampleRateHz == 0 {
								info.SampleRateHz = sr
							}
						}
					}
				}
			}
		}
		pos = bodyEnd
	}
}

func minInt64(a, b int64) int {
	if a < b {
		return int(a)
	}
	return int(b)
}

var aacSampleRates = [16]int{96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350}

func probeAAC(f *os.File, fileSize int64) techInfo {
	var hdr [7]byte
	if _, err := io.ReadFull(f, hdr[:]); err == nil && hdr[0] == 0xff && (hdr[1]&0xf0) == 0xf0 {
		srIdx := (hdr[2] >> 2) & 0xf
		chCfg := ((hdr[2] & 0x1) << 2) | ((hdr[3] >> 6) & 0x3)
		sr := aacSampleRates[srIdx]
		ch := int(chCfg)
		if ch == 0 {
			ch = 2
		}
		frameLen := ((int(hdr[3]&0x3) << 11) | (int(hdr[4]) << 3) | (int(hdr[5]>>5) & 0x7))
		var bitrate int
		var durMs int64
		if frameLen > 0 && sr > 0 {
			bitrate = (frameLen * 8 * sr) / (1024 * 1000)
			if bitrate > 0 {
				durMs = (fileSize * 8) / int64(bitrate)
			}
		}
		return techInfo{
			DurationMs:   durMs,
			SampleRateHz: sr,
			BitrateKbps:  bitrate,
			ChannelCount: ch,
			MimeType:     "audio/aac",
		}
	}
	return techInfo{MimeType: "audio/aac", ChannelCount: 2}
}

func probeOgg(f *os.File, ext string) techInfo {
	info := techInfo{ChannelCount: 2, MimeType: extToMime[ext]}
	head := make([]byte, 4096)
	n, _ := io.ReadFull(f, head)
	head = head[:n]

	sampleRate := 0
	preSkip := uint64(0)
	if idx := bytes.Index(head, []byte("OpusHead")); idx >= 0 && idx+16 <= len(head) {
		info.MimeType = "audio/opus"
		info.ChannelCount = int(head[idx+9])
		preSkip = uint64(binary.LittleEndian.Uint16(head[idx+10 : idx+12]))
		sampleRate = 48000
		info.SampleRateHz = 48000
	} else if idx := bytes.Index(head, []byte("\x01vorbis")); idx >= 0 && idx+16 <= len(head) {
		info.MimeType = "audio/ogg"
		info.ChannelCount = int(head[idx+11])
		sampleRate = int(binary.LittleEndian.Uint32(head[idx+12 : idx+16]))
		info.SampleRateHz = sampleRate
	}

	if sampleRate > 0 {
		if st, err := f.Stat(); err == nil && st.Size() > 32 {
			tailSize := int64(65536)
			if st.Size() < tailSize {
				tailSize = st.Size()
			}
			tail := make([]byte, tailSize)
			if _, err := f.ReadAt(tail, st.Size()-tailSize); err == nil {
				for i := len(tail) - 27; i >= 0; i-- {
					if bytes.Equal(tail[i:i+4], []byte("OggS")) {
						granule := binary.LittleEndian.Uint64(tail[i+6 : i+14])
						if granule > preSkip && granule != ^uint64(0) {
							samples := granule - preSkip
							info.DurationMs = int64((samples * 1000) / uint64(sampleRate))
							break
						}
					}
				}
			}
		}
	}
	return info
}

func extractOggPicture(f *os.File) []byte {
	_, _ = f.Seek(0, io.SeekStart)
	buf := make([]byte, 512*1024)
	n, _ := io.ReadFull(f, buf)
	buf = buf[:n]
	marker := []byte("METADATA_BLOCK_PICTURE=")
	idx := bytes.Index(buf, marker)
	if idx < 0 {
		return nil
	}
	// Vorbis comment is preceded by 4-byte LE length
	if idx >= 4 {
		commentLen := int(binary.LittleEndian.Uint32(buf[idx-4 : idx]))
		start := idx + len(marker)
		end := idx + commentLen
		if end > len(buf) {
			end = len(buf)
		}
		if end > start {
			raw, err := base64.StdEncoding.DecodeString(string(buf[start:end]))
			if err == nil {
				return parseFlacPictureBlock(raw)
			}
		}
	}
	return nil
}
