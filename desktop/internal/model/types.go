package model

// TrackSource identifies where a track originates.
type TrackSource string

const (
	TrackSourceLocal        TrackSource = "LOCAL"
	TrackSourceYouTubeMusic TrackSource = "YOUTUBE_MUSIC"
	TrackSourceHiResOnline  TrackSource = "HIRES_ONLINE"
)

// Track mirrors Android's com.lirava.music.model.Track and TrackJsonCodec schema.
type Track struct {
	ID           string      `json:"id"`
	Title        string      `json:"title"`
	Artist       string      `json:"artist"`
	Album        string      `json:"album"`
	AlbumID      int64       `json:"albumId"`
	DurationMs   int64       `json:"durationMs"`
	ContentURI   string      `json:"contentUri"`
	ArtworkURI   *string     `json:"artworkUri,omitempty"`
	MimeType     *string     `json:"mimeType,omitempty"`
	BitrateKbps  *int        `json:"bitrateKbps,omitempty"`
	SampleRateHz *int        `json:"sampleRateHz,omitempty"`
	BitDepth     *int        `json:"bitDepth,omitempty"`
	ChannelCount int         `json:"channelCount"`
	FolderName   string      `json:"folderName"`
	DateAddedSec int64       `json:"dateAddedSec"`
	Source       TrackSource `json:"source"`
	Genre        *string     `json:"genre,omitempty"`
}

// UserPlaylist mirrors Android's UserPlaylist JSON schema.
type UserPlaylist struct {
	ID          string  `json:"id"`
	Name        string  `json:"name"`
	Tracks      []Track `json:"tracks"`
	CreatedAtMs int64   `json:"createdAtMs"`
}

// PairedDevice represents a paired Android Lirava Link client.
type PairedDevice struct {
	Token      string `json:"token,omitempty"`
	DeviceName string `json:"deviceName"`
	PairedAtMs int64  `json:"pairedAtMs"`
	LastSeenMs int64  `json:"lastSeenMs"`
}

// ConnectedPhone represents an active WebSocket phone client.
type ConnectedPhone struct {
	ID         string `json:"id"`
	DeviceName string `json:"deviceName"`
	Token      string `json:"token,omitempty"`
}

// LanAddress represents an IPv4 network interface address on the host.
type LanAddress struct {
	Interface string `json:"interface"`
	Address   string `json:"address"`
}

// Settings holds persistent desktop playback and UI preferences.
type Settings struct {
	Theme            string    `json:"theme"`
	Language         string    `json:"language"`
	PureDirect       bool      `json:"pureDirect"`
	Volume           int       `json:"volume"`
	EqEnabled        bool      `json:"eqEnabled"`
	EqBands          []float64 `json:"eqBands"`
	Speed            float64   `json:"speed"`
	RepeatMode       string    `json:"repeatMode"`
	Shuffle          bool      `json:"shuffle"`
	EngineMode       string    `json:"engineMode"`
	VocalAttenuation int       `json:"vocalAttenuation"`
	CrossfadeSec     int       `json:"crossfadeSec"`
}

// SignalInfo describes the active audio signal path and format.
type SignalInfo struct {
	SourceLabel  string `json:"sourceLabel"`
	Codec        string `json:"codec"`
	SampleRateHz int    `json:"sampleRateHz"`
	BitDepth     *int   `json:"bitDepth"`
	BitrateKbps  *int   `json:"bitrateKbps"`
	ChannelCount int    `json:"channelCount"`
	DspChain     string `json:"dspChain"`
	OutputTarget string `json:"outputTarget"`
	IsLossless   bool   `json:"isLossless"`
	IsHiRes      bool   `json:"isHiRes"`
}

// PlaybackState represents the full synchronized player state.
type PlaybackState struct {
	CurrentTrack     *Track      `json:"currentTrack"`
	Queue            []Track     `json:"queue"`
	CurrentIndex     int         `json:"currentIndex"`
	IsPlaying        bool        `json:"isPlaying"`
	PositionMs       int64       `json:"positionMs"`
	DurationMs       int64       `json:"durationMs"`
	Volume           int         `json:"volume"`
	PureDirect       bool        `json:"pureDirect"`
	EqEnabled        bool        `json:"eqEnabled"`
	EqBands          []float64   `json:"eqBands"`
	Speed            float64     `json:"speed"`
	RepeatMode       string      `json:"repeatMode"`
	Shuffle          bool        `json:"shuffle"`
	EngineMode       string      `json:"engineMode"`
	VocalAttenuation int         `json:"vocalAttenuation"`
	MpvAvailable     bool        `json:"mpvAvailable"`
	SignalInfo       *SignalInfo `json:"signalInfo"`
}

// FullState represents the complete desktop state payload returned by /api/state and WS init.
type FullState struct {
	App             string           `json:"app"`
	Version         string           `json:"version"`
	Platform        string           `json:"platform"`
	Hostname        string           `json:"hostname"`
	Port            int              `json:"port"`
	DiscoveryPort   int              `json:"discoveryPort"`
	LanAddresses    []LanAddress     `json:"lanAddresses"`
	Pin             string           `json:"pin,omitempty"`
	PairedDevices   []PairedDevice   `json:"pairedDevices"`
	ConnectedPhones []ConnectedPhone `json:"connectedPhones"`
	Playback        PlaybackState    `json:"playback"`
	LibraryCount    int              `json:"libraryCount"`
	Favorites       []Track          `json:"favorites"`
	Playlists       []UserPlaylist   `json:"playlists"`
	History         []Track          `json:"history"`
	MusicFolders    []string         `json:"musicFolders"`
	SyncDir         string           `json:"syncDir"`
	Settings        Settings         `json:"settings"`
}

// SyncMergeResult represents the 2-way library sync merge output.
type SyncMergeResult struct {
	Favorites              []Track        `json:"favorites"`
	Playlists              []UserPlaylist `json:"playlists"`
	History                []Track        `json:"history"`
	FavoritesAddedOnLaptop int            `json:"favoritesAddedOnLaptop"`
	PlaylistsAddedOnLaptop int            `json:"playlistsAddedOnLaptop"`
}

// YtItemKind identifies YouTube Music browse/search item types.
type YtItemKind string

const (
	YtKindSong     YtItemKind = "SONG"
	YtKindAlbum    YtItemKind = "ALBUM"
	YtKindArtist   YtItemKind = "ARTIST"
	YtKindPlaylist YtItemKind = "PLAYLIST"
)

// YtItem represents an item in YouTube Music shelves.
type YtItem struct {
	ID         string     `json:"id"`
	Kind       YtItemKind `json:"kind"`
	Title      string     `json:"title"`
	Subtitle   string     `json:"subtitle"`
	ArtworkURI *string    `json:"artworkUri,omitempty"`
	VideoID    *string    `json:"videoId,omitempty"`
	BrowseID   *string    `json:"browseId,omitempty"`
	DurationMs int64      `json:"durationMs"`
	Artist     string     `json:"artist"`
	Album      string     `json:"album"`
}

// ToTrack converts a playable YouTube Music song item into a Track.
func (item YtItem) ToTrack() *Track {
	if item.VideoID == nil || *item.VideoID == "" {
		return nil
	}
	vid := *item.VideoID
	artist := item.Artist
	if artist == "" {
		artist = "YouTube Music"
	}
	album := item.Album
	if album == "" {
		album = "YouTube Music"
	}
	mime := "audio/webm"
	kbps := 128
	return &Track{
		ID:           "yt:" + vid,
		Title:        item.Title,
		Artist:       artist,
		Album:        album,
		DurationMs:   item.DurationMs,
		ContentURI:   "ytmusic://" + vid,
		ArtworkURI:   item.ArtworkURI,
		MimeType:     &mime,
		BitrateKbps:  &kbps,
		ChannelCount: 2,
		FolderName:   "YouTube Music",
		Source:       TrackSourceYouTubeMusic,
	}
}

// YtShelf represents a horizontal shelf or vertical list from YouTube Music.
type YtShelf struct {
	Title    string   `json:"title"`
	Subtitle *string  `json:"subtitle,omitempty"`
	Items    []YtItem `json:"items"`
}

// YtCollectionDetail represents an album, playlist, or artist detail page.
type YtCollectionDetail struct {
	ID             string     `json:"id"`
	Kind           YtItemKind `json:"kind"`
	Title          string     `json:"title"`
	Subtitle       string     `json:"subtitle"`
	Description    *string    `json:"description,omitempty"`
	ArtworkURI     *string    `json:"artworkUri,omitempty"`
	Tracks         []Track    `json:"tracks"`
	RelatedShelves []YtShelf  `json:"relatedShelves"`
}

// LyricLine represents a single line of synced or plain lyrics.
type LyricLine struct {
	StartMs int64  `json:"startMs"`
	Text    string `json:"text"`
}

// LyricsResponse represents the LRCLIB response returned by /api/lyrics.
type LyricsResponse struct {
	Provider string      `json:"provider,omitempty"`
	SyncKind string      `json:"syncKind"`
	Lines    []LyricLine `json:"lines"`
}

// CatalogCard represents a browseable online album, playlist, artist, or editorial banner card.
type CatalogCard struct {
	ID         string  `json:"id"`
	Kind       string  `json:"kind"`
	Title      string  `json:"title"`
	Subtitle   string  `json:"subtitle"`
	ArtworkURI *string `json:"artworkUri,omitempty"`
	BrowseID   *string `json:"browseId,omitempty"`
	VideoID    *string `json:"videoId,omitempty"`
	Source     string  `json:"source"`
	Badge      string  `json:"badge,omitempty"`
	Track      *Track  `json:"track,omitempty"`
}

// CatalogShelf represents a curated shelf returned by /api/online/home.
type CatalogShelf struct {
	ID    string        `json:"id"`
	Title string        `json:"title"`
	Items []interface{} `json:"items"`
}

// OnlineHomeResponse represents /api/online/home.
type OnlineHomeResponse struct {
	Hero           []CatalogCard  `json:"hero"`
	Shelves        []CatalogShelf `json:"shelves"`
	RadioStations  []Track        `json:"radioStations"`
	JioTrending    []Track        `json:"jioTrending"`
	AudiusTrending []Track        `json:"audiusTrending"`
}

// OnlineNewResponse represents /api/online/new.
type OnlineNewResponse struct {
	Banners     []CatalogCard `json:"banners"`
	Charts      []Track       `json:"charts"`
	NewReleases []CatalogCard `json:"newReleases"`
}

// OnlineSearchResponse represents /api/online/search.
type OnlineSearchResponse struct {
	Tracks  []Track       `json:"tracks"`
	Albums  []CatalogCard `json:"albums"`
	Artists []CatalogCard `json:"artists"`
}

// StreamResolveResponse represents /api/online/stream.
type StreamResolveResponse struct {
	OK          bool              `json:"ok"`
	StreamURL   string            `json:"streamUrl"`
	ProxyURL    string            `json:"proxyUrl,omitempty"`
	MimeType    string            `json:"mimeType"`
	BitrateKbps int               `json:"bitrateKbps"`
	Headers     map[string]string `json:"headers"`
}
