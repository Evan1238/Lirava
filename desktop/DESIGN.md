# Lirava Desktop Design & Architecture Specification

**Target Platform:** Lirava Desktop v2.1.0 (Linux & Windows native webview shell, Go 1.27 embedded server)
**Design Language:** 1:1 macOS Sequoia / Tahoe Apple Music Desktop UI (Dark & Light Themes)
**Copy Policy:** 100% Pure English UI copy everywhere. Zero Indonesian strings, zero decorative emojis in headings or controls, zero AI marketing buzzwords.
**Design Read:** Reading this as a high-craft native desktop music player for audiophiles and everyday listeners, in a macOS Sequoia / Tahoe Apple Music visual language, `Dial: ENERGY 2 / RHYTHM 2 / MOTION 2`.

---

## 1. Antislop Compliance & Purpose-Gate Decisions

Every visual technique in Lirava Desktop serves an explicit functional, ergonomic, or brand-identity purpose (R-01 to R-40, C-1 to C-5):

- **Palette Purpose (R-01, R-29):** Three neutral architectural surfaces (`#1F1F1F` canvas, `#1C1C1E` chrome, `#000000` depth/fullscreen) paired with one deliberate signature accent (`#FA233B` crimson). Neutral greys carry all structural density so `#FA233B` lands strictly on active playback state, primary CTAs, active navigation indicators, and scrubber progress.
- **Glassmorphism Dose Cap (R-10):** `backdrop-filter: blur(28px) saturate(180%)` is restricted to at most **two chrome layers** simultaneously: the `52px` top transport bar and the `260px` translucent left sidebar (or slide-over inspector drawer when open). Content cards, track rows, tables, and settings modals use solid opaque or flat tinted surfaces so foreground media never blurs into the chrome.
- **Glow Dose Cap (R-13):** Soft ambient mesh glow is permitted **exclusively** inside the Fullscreen Ambient Mesh Lyrics mode (driven by extracted album artwork dominant colors). Standard workspace cards, buttons, badges, and sidebar rows remain matte.
- **Shadow Hierarchy (R-12):** Track rows and grid containers sit flat. Elevation shadows appear strictly on: (1) hero/detail album covers (`--shadow-cover`) to anchor artwork above the canvas, and (2) floating popovers/context menus/modals (`--shadow-popover`) to separate transient overlays from scrolling content.
- **Radius Scale (R-11):** Deliberate hierarchy (`4px` badges/micro controls, `6px` sidebar items & buttons, `8px` track thumbnails & search input, `10px` LCD capsule & album cards, `12px` editorial hero cards & modals, `9999px` circular play/pause & transport icon buttons).
- **Typography Rationale (R-06):** Uses local bundled `Inter` (`inter_variable.ttf`) paired with native macOS `SF Pro Display` / `SF Pro Text` fallback stack (`-apple-system, BlinkMacSystemFont, "SF Pro Display", "SF Pro Text", "LiravaInter", system-ui, sans-serif`). Display optical sizing (`-0.022em` tracking, weights 600 to 700) differentiates editorial headers from dense track tables (`-0.004em` tracking, `font-variant-numeric: tabular-nums` for aligned durations, track numbers, and sample rates).
- **Icons Rationale (R-04):** Bespoke 1.6px-stroke Apple SF Symbols-inspired inline SVGs with `aria-hidden="true"` inside labeled controls, matched strictly to music domain semantics (shuffle, repeat, waveform/EQ, lossless glyph, quote-bubble lyrics, queue list, device link).
- **No Fake Metrics or Dead Controls (R-17, R-24, R-26, R-38):** Every sidebar destination, transport button, modal tab, and table column maps to a real endpoint or WebAudio/mpv state. Track counts, sample rates, bit depths, and paired device badges display live data or explicit empty/loading/error states.
- **Motion Discipline (R-19, R-39):** Transitions serve spatial continuity only (`160ms cubic-bezier(0.2, 0.8, 0.2, 1)` hover/focus, `240ms` inspector slide-over, `420ms` active lyric line focus). No idle pulsing dots or looping bounces. All animations halt under `@media (prefers-reduced-motion: reduce)`.

---

## 2. Color Tokens & WCAG AA Contrast (Dark & Light)

Both Dark (`data-theme="dark"`, default) and Light (`data-theme="light"`) themes are first-class, persisted in `localStorage` (`lirava_theme`) and synced via `POST /api/settings`.

| Token | Dark Mode Value | Light Mode Value | Semantic Role & WCAG AA Contrast Note |
| :--- | :--- | :--- | :--- |
| `--bg-canvas` | `#1F1F1F` | `#FFFFFF` | Main scrollable content background |
| `--bg-sidebar` | `rgba(28, 28, 30, 0.78)` | `rgba(245, 245, 247, 0.82)` | 260px left translucent sidebar (`backdrop-filter: blur(28px) saturate(180%)`) |
| `--bg-topbar` | `rgba(28, 28, 30, 0.82)` | `rgba(255, 255, 255, 0.84)` | 52px top transport bar (`backdrop-filter: blur(28px) saturate(180%)`) |
| `--bg-inspector` | `#1C1C1E` | `#F5F5F7` | 320px right Playing Next / Synced Lyrics slide-over drawer |
| `--bg-fullscreen` | `#000000` | `#000000` | Fullscreen Ambient Mesh Lyrics base canvas |
| `--bg-lcd` | `#2B2B2E` | `#F5F5F7` | 480px central LCD Now Playing capsule |
| `--bg-card` | `#262629` | `#F5F5F7` | Solid card & modal surface |
| `--bg-card-hover` | `#303034` | `#EAEAEF` | Card hover surface |
| `--bg-row-alt` | `rgba(255, 255, 255, 0.024)` | `#FAFAFC` | Alternating table row stripe in Songs & Detail views |
| `--bg-row-hover` | `rgba(255, 255, 255, 0.065)` | `rgba(0, 0, 0, 0.045)` | Table & queue row hover background |
| `--bg-row-active` | `rgba(250, 35, 59, 0.14)` | `rgba(250, 35, 59, 0.10)` | Currently playing row highlight |
| `--bg-input` | `rgba(255, 255, 255, 0.08)` | `rgba(0, 0, 0, 0.055)` | Search input & form field background |
| `--sidebar-active` | `rgba(255, 255, 255, 0.11)` | `rgba(0, 0, 0, 0.075)` | Active sidebar item pill |
| `--text-primary` | `#FFFFFF` | `#1D1D1F` | Primary headings, track titles (16.5:1 dark, 16.8:1 light) |
| `--text-secondary` | `#A1A1A6` | `#59595E` | Artist names, durations, metadata (6.6:1 dark, 7.0:1 light) |
| `--text-tertiary` | `#7A7A80` | `#6E6E73` | Section labels, column headers (4.5:1+ on canvas) |
| `--accent` | `#FA233B` | `#FA233B` | Signature Apple Music Crimson (icons, active indicators, focus bars, large headings) |
| `--accent-fill` | `#D60017` | `#D60017` | Solid button fill behind `#FFFFFF` text (5.43:1 WCAG AA contrast) |
| `--accent-fill-hover` | `#B80014` | `#B80014` | Primary button hover state |
| `--accent-text` | `#FF4D63` | `#D60017` | Inline clickable crimson links (5.2:1 dark, 5.43:1 light) |
| `--border-subtle` | `rgba(255, 255, 255, 0.08)` | `rgba(0, 0, 0, 0.08)` | Hairline dividers between sidebar, topbar, rows |
| `--border-strong` | `rgba(255, 255, 255, 0.16)` | `rgba(0, 0, 0, 0.16)` | LCD capsule border, modal frame, input focus border |
| `--badge-lossless-bg` | `rgba(212, 184, 134, 0.15)` | `rgba(122, 92, 41, 0.11)` | Lossless / Hi-Res Lossless pill fill |
| `--badge-lossless-ink` | `#D4B886` | `#7A5C29` | Lossless / Hi-Res badge text (7.9:1 dark, 6.2:1 light) |
| `--status-green` | `#34C759` | `#1C7C38` | Connected phone & active sync status dot (marks live connection only, no pulse) |
| `--scrub-track` | `rgba(255, 255, 255, 0.18)` | `rgba(0, 0, 0, 0.14)` | Progress scrubber unfilled track |
| `--scrub-fill` | `#FA233B` | `#FA233B` | Progress scrubber active elapsed bar (or `#B5B5BC` neutral when paused) |
| `--shadow-cover` | `0 14px 36px rgba(0, 0, 0, 0.45)` | `0 12px 28px rgba(0, 0, 0, 0.16)` | Album & hero cover art elevation |
| `--shadow-popover` | `0 16px 40px rgba(0, 0, 0, 0.56)` | `0 14px 32px rgba(0, 0, 0, 0.18)` | Context menus, modals, MiniPlayer frame |

---

## 3. Typography, Spacing & Elevation Scale

### Font Family Stack
```css
--font-display: -apple-system, BlinkMacSystemFont, "SF Pro Display", "LiravaInter", system-ui, sans-serif;
--font-text: -apple-system, BlinkMacSystemFont, "SF Pro Text", "LiravaInter", system-ui, sans-serif;
--font-mono: ui-monospace, "SF Mono", Menlo, Consolas, monospace;
```
Local bundled assets served from `/fonts/inter_variable.ttf` (`@font-face` `LiravaInter`, weights 100..900) and `/fonts/ios_emoji.ttf` ensure identical rendering on Linux and Windows without external CDN requests.

### Optical Typography Scale
| Role | Font Stack | Size | Weight | Line Height | Letter Spacing | Notes |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| Page Title (`h1`) | `--font-display` | `28px` | `700` | `1.18` | `-0.022em` | View headers (Home, New, Radio, Albums) |
| Detail / Hero Title | `--font-display` | `24px` | `700` | `1.20` | `-0.020em` | Album / Playlist detail & Editorial hero |
| Shelf Section Title (`h2`) | `--font-display` | `19px` | `700` | `1.24` | `-0.016em` | Horizontal shelf headings (`Top Picks`, `Recently Played`) |
| Fullscreen Lyric Active | `--font-display` | `30px` | `700` | `1.28` | `-0.018em` | Active synced lyric line |
| Fullscreen Lyric Inactive | `--font-display` | `26px` | `600` | `1.32` | `-0.014em` | Upcoming/past lines (opacity 0.36, 0px blur on active) |
| Body / Track Title | `--font-text` | `13px` | `500` | `1.38` | `-0.005em` | Table rows, cards, sidebar items |
| Secondary / Subtitle | `--font-text` | `12px` | `400` | `1.35` | `0em` | Artist names, album captions, LCD subtitle |
| Section Group Label | `--font-text` | `11px` | `600` | `1.20` | `+0.040em` | Sidebar group headers (`Apple Music`, `Library`, `Playlists`, `Devices`) |
| Micro Badge / Timecode | `--font-text` | `11px` | `600` | `1.15` | `+0.020em` | `tabular-nums`, Lossless pill, track index, LCD elapsed/remaining |
| PIN / IP Readout | `--font-mono` | `24px` | `700` | `1.10` | `+0.160em` | Lirava Link 6-digit pairing PIN (`user-select: text`) |

### Spacing Scale & Radii
- **Spacing tokens:** `4px` (`--sp-1`), `8px` (`--sp-2`), `12px` (`--sp-3`), `16px` (`--sp-4`), `20px` (`--sp-5`), `24px` (`--sp-6`), `32px` (`--sp-8`).
- **Canvas horizontal padding:** `32px` desktop (`>= 1024px`), `20px` compact (`< 1024px`).
- **Shelf gap:** `16px` horizontal gap between square album cards (`168px` to `184px` card width on 1440px viewport).

---

## 4. Three-Zone Window Shell Architecture

```
+-----------------------------------------------------------------------------------+
| [Traffic Lights Safe 76px]  [Shuffle Prev Play Next Repeat]  [480px LCD Capsule]  | 52px Top Transport Bar
|                                                               [Vol][Lyr][Q][MP][⚙]| (bottom 2px scrubber)
+--------------------+---------------------------------------------+----------------+
| Search Input       |                                             | Playing Next / |
|                    |                                             | Synced Lyrics  |
| APPLE MUSIC        |                                             | Slide-Over     |
|  Home              |       Scrollable Main Content Canvas        | Drawer         |
|  New               |       (padding: 24px 32px 48px)             | (optional,     |
|  Radio             |                                             |  320px wide)   |
|                    |                                             |                |
| LIBRARY            |                                             |                |
|  Recently Added    |                                             |                |
|  Artists           |                                             |                |
|  Albums            |                                             |                |
|  Songs             |                                             |                |
|  Favorites         |                                             |                |
|                    |                                             |                |
| PLAYLISTS      [+] |                                             |                |
|  (User Playlists)  |                                             |                |
|                    |                                             |                |
| DEVICES            |                                             |                |
|  Lirava Link       |                                             |                |
+--------------------+---------------------------------------------+----------------+
| 260px Left Sidebar |                 flex: 1 min-w: 0            | 320px Drawer   |
```

### 4.1 Left Sidebar (`260px` Fixed Width, Translucent)
- **Top Safe Area:** `14px` top padding, `14px` horizontal padding.
- **Brand Header Row:** Lirava crimson rounded-square icon (`20x20px`) + `Lirava Music` label + optional sidebar collapse toggle (`aria-expanded`). On viewports `< 840px`, sidebar collapses into a slide-in sheet triggered from the top bar with `Escape` close and focus restoration (R-03, R-26).
- **Search Input (`32px` height, `8px` radius):** Leading magnifying glass glyph, placeholder `Search`, clears with `Escape`, focuses on `Cmd/Ctrl+F`, debounced `220ms` navigation to the unified Search view (`GET /api/online/search` + local track filter).
- **Grouped Navigation (`11px` quiet group labels, `32px` row height, `6px` radius, `14px` horizontal hit area):**
  - **Apple Music:** `Home`, `New`, `Radio`
  - **Library:** `Recently Added`, `Artists`, `Albums`, `Songs` (live count badge), `Favorites`
  - **Playlists:** Dynamic list of user playlists + inline `+ New Playlist` CTA button opening a keyboard-accessible creation modal (`Escape` to cancel).
  - **Devices:** `Lirava Link` with live status indicator (solid `#34C759` dot only when a phone is connected over WebSocket, paired count label otherwise).
- **Active State:** `--sidebar-active` background pill + `--accent` (`#FA233B`) icon stroke + `600` weight primary text.
- **Sidebar Footer:** Compact two-action bar: Theme toggle (`Light Mode` / `Dark Mode`) + `Rescan Library` trigger (`POST /api/rescan`).

### 4.2 Top Transport Bar (`52px` Height, Frosted Chrome)
Spans full window width (`grid-column: 1 / -1` or integrated top header above main + sidebar with `z-index: 30`), `border-bottom: 1px solid var(--border-subtle)`:
- **Left Transport Cluster (`min-width: 240px`):**
  - `76px` macOS traffic-light safe inset padding on macOS-style frameless windows (gracefully compact on Linux/Windows native titlebars, or provides window drag region via `-webkit-app-region: drag` with `no-drag` on all buttons/inputs).
  - Transport controls (`32px x 32px` hit targets, `6px` radius hover): `Shuffle`, `Previous`, `Play / Pause` (`34px` prominent button), `Next`, `Repeat` (cycles `OFF` -> `ALL` -> `ONE`).
- **Central LCD Now Playing Capsule (`480px` max-width, `flex: 0 1 480px`, `40px` height, `10px` radius):**
  - Surface: `--bg-lcd`, `1px solid var(--border-strong)`, recessed crisp border.
  - Left: `32px x 32px` rounded (`4px`) album artwork thumbnail (`aspect-ratio: 1 / 1`, clicking opens Album Detail or toggles Fullscreen Lyrics).
  - Center: Two-line centered/aligned stack:
    - Line 1 (`12.5px`, `600` weight, single-line ellipsis): Track Title (or `Not Playing` empty state).
    - Line 2 (`11px`, `--text-secondary`, single-line ellipsis): `Artist - Album` (using hyphen `-` or middle dot `·`, never em dash).
  - Right inside LCD: Compact `Lossless` / `Hi-Res` pill (`--badge-lossless-bg` / `--badge-lossless-ink`) clickable to inspect audio signal chain popover (`codec`, `sampleRateHz`, `bitDepth`, `Pure Direct` vs `WebAudio DSP`), plus elapsed `-remaining` `tabular-nums` time readout (`10.5px`).
  - **Bottom Edge Progress Scrubber (`2px` resting height -> `5px` on hover, flush at the bottom edge of the LCD capsule):** Full-width interactive range/pointer track (`aria-label="Seek playback position"`). Dragging previews time tooltip and commits `POST /api/player/seek` (or WebAudio seek).
- **Right Utility Cluster (`min-width: 220px`, `gap: 6px`):**
  - **Volume Slider:** Speaker mute toggle button + `78px` linear slider (`0` to `100`, `4px` track, smooth thumb on hover).
  - **Lyrics Quote Bubble Button:** Toggles the 320px slide-over drawer to Synced Lyrics tab (or `Shift+Click` / expand icon inside drawer opens Fullscreen Ambient Mesh Lyrics).
  - **Playing Next Queue Button:** Toggles the 320px slide-over drawer to Queue / History tab.
  - **MiniPlayer / Fullscreen Button:** Enters compact `360px` MiniPlayer bar mode or Fullscreen Ambient Mesh Lyrics.
  - **Settings & EQ Button:** Opens the Settings / 10-Band EQ & Audio Engine modal.

### 4.3 Main Content Canvas (`flex: 1`, `overflow-y: auto`)
- Scrolls independently beneath the frosted top transport bar.
- Every data-backed view implements explicit **Loading** (labeled status + structural placeholder rows/cards matching exact item dimensions), **Empty** (clear explanation + 1 primary action such as `Add Music Folder` or `Browse Radio`), and **Error** (cause + `Retry` button) states (R-27).

### 4.4 Right Slide-Over Inspector Drawer (`320px` Width)
- Slides in on the right edge (`transition: width 240ms, transform 240ms`) pushing or overlaying cleanly at narrower widths (`< 1160px`), closable with `Escape` or header button.
- Segmented tab header (`Playing Next` | `History` | `Lyrics`) with `Clear` queue action and `Expand Fullscreen` button on the Lyrics tab.
- **Playing Next tab:** Shows active track summary, `Up Next` draggable/reorderable queue items with hover `Remove` (`x`) button, and click-to-jump.
- **Synced Lyrics tab:** Time-synced scrolling lines highlighting current line at `100%` opacity and `#FFFFFF` (or `#1D1D1F` in light mode) with click-to-seek on any timed lyric line.

---

## 5. Dedicated Views & Modal Specifications

1. **Home (`data-view="home"`):**
   - `h1` `Home`.
   - **Top Picks for You (Editorial Hero Cards):** Horizontal row of 2 to 3 wide editorial cards (`280px` min-width, `12px` radius, artwork cover with bottom subtle dark scrim solely behind white title/artist text ensuring >= 4.5:1 contrast, `fetchpriority="high"` on first hero artwork).
   - **Recently Played & Curated Shelves:** Varied section rhythm (`RHYTHM 2`): `172px` square album/track cards with hover crimson play overlay button, title (`13px` 600), and artist (`12px` secondary).
   - **Lossless Radio Stations Shelf:** Quick-launch cards for Radio Paradise FLAC streams (`Main Mix`, `Mellow Mix`, `Rock Mix`).
2. **New (`data-view="new"`):**
   - `h1` `New`.
   - **Featured Release Banners:** Wide `2:1` / `16:9` showcase cards for featured releases & curated playlists (`GET /api/online/new`).
   - **Top Charts List:** Compact 2-column numbered chart grid (`1`..`20`) with square `48px` art, title, artist, Lossless indicator, and hover play/add-to-queue actions.
3. **Radio (`data-view="radio"`):**
   - `h1` `Radio`.
   - **Live Lossless Stations:** Large broadcast cards for `Radio Paradise Main Mix (16-bit/44.1 kHz FLAC)`, `Mellow Mix`, `Rock Mix`, plus genre stations from `GET /api/online/radio`, showing live `LIVE` status badge (no pulsing dot).
4. **Recently Added (`data-view="recent"`):**
   - `h1` `Recently Added`.
   - Grouped by date bucket (`Today`, `This Week`, `Earlier`) in a responsive square album grid (`minmax(164px, 1fr)`, `gap: 20px`), clicking opens Album Detail.
5. **Artists (`data-view="artists"`):**
   - Two-pane split view (`240px` alphabetical artist list with circular `36px` monogram/art avatar on left, `flex: 1` artist discography + top tracks on right).
   - Right pane shows artist banner header, `Play All` / `Shuffle` crimson CTAs, album shelves, and track list.
6. **Albums (`data-view="albums"`):**
   - `h1` `Albums` with sort dropdown (`Title`, `Artist`, `Recently Added`) and filter input.
   - Square `10px`-radius cover art grid with `--shadow-cover` hover lift (`translateY(-2px)`), album title, and artist.
7. **Songs (`data-view="songs"`):**
   - `h1` `Songs` + track count + `Play All` / `Shuffle` buttons.
   - Full-width sortable table (`Title`, `Artist`, `Album`, `Format / Quality`, `Time`) with clickable column headers (ascending/descending indicator), alternating `--bg-row-alt` zebra stripes, `40px` row height, hover Play icon replacing `#` track number, Favorite heart toggle, and `...` context menu (`Play Next`, `Add to Queue`, `Add to Playlist`, `Toggle Favorite`, `Show Track Info`).
8. **Favorites (`data-view="favorites"`):**
   - `h1` `Favorite Songs` reusing the sortable table with instant favorite removal and 2-way Lirava Link sync badge.
9. **Album / Playlist Detail (`data-view="detail"`):**
   - Top header row: `220px x 220px` square cover art (`12px` radius, `--shadow-cover`), title (`24px` bold), artist/curator link (`--accent-text`), metadata line (`Genre · Year · N Songs · Duration · Lossless`), and primary crimson `Play` (`#D60017` fill, `#FFFFFF` label) + secondary `Shuffle` buttons (plus `Delete Playlist` / `Sync to Phone` when applicable).
   - Tracklist table below with numbered rows, explicit track durations, and row actions.
10. **Search (`data-view="search"`):**
    - Unified results split into **Your Library** (instant local filter) and **Online Catalog** (`GET /api/online/search`: Archive FLAC, JioSaavn 320k, Audius Hi-Fi, YouTube Music) with category chips (`All`, `Local`, `Lossless`, `Online`) and loading/empty states.
11. **Fullscreen Ambient Mesh Lyrics & Apple Music Sing:**
    - `position: fixed; inset: 0; z-index: 100`, `#000000` base with slow-drifting 3-radial-gradient color mesh sampled from current album cover art (paused if `prefers-reduced-motion: reduce`).
    - **Left Column (`42%`):** Large `360px` album artwork with `--shadow-cover`, track title, artist, Lossless pill, compact scrubber + transport controls, and **Apple Music Sing Vocal Attenuation Slider** (`0%` Original -> `100%` Instrumental).
      - *WebAudio Sing Engine:* Mid-Side (`L+R` / `L-R`) matrix node + bandpass vocal-formant notch (`300 Hz` to `3400 Hz`) attenuating center-panned lead vocals smoothly in real time when WebAudio engine is active (shows clear tooltip `Switch to WebAudio DSP to use Sing` if `mpv Pure Direct` is locked).
    - **Right Column (`58%`):** Large optical-scale synced lyrics (`30px` active, `26px` inactive) with smooth auto-centering scroll, click-to-seek per line, and `Close (Esc)` button top-right.
12. **MiniPlayer Compact Bar Mode:**
    - Toggles window/UI into a compact `360px x 88px` floating player card (or resizes native desktop window / centers compact HUD in browser mode) displaying `56px` cover art, title/artist, `Prev` / `Play-Pause` / `Next` controls, bottom `3px` progress bar, and `Expand` button returning to full 3-zone shell.
13. **Lirava Link (`data-view="sync"`):**
    - Two-column desktop layout:
      - **Pairing Card:** Live 6-digit PIN (`--font-mono`, `Rotate PIN` button), crisp high-contrast SVG QR code encoding `lirava://pair?host=<lanIp>&port=48731&pin=<pin>&name=<hostname>`, selectable LAN IPv4 address list, and ADB USB reverse hint (`adb reverse tcp:48731 tcp:48731`).
      - **Connected Phones & Handoff Card:** Live WebSocket-connected Android devices (`Unpair` button), `Send Current Playback to Phone` (`POST /api/sync/handoff-to-phone`), and real-time remote status indicator.
14. **Settings & 10-Band Equalizer Modal (`Escape` to close):**
    - Tabbed dialog (`Playback & Audio`, `10-Band Equalizer`, `Library Folders`):
      - **Playback & Audio:** Theme selector (`Dark` / `Light`), Audio Engine mode (`WebAudio DSP` vs `mpv Pure Direct`), `Pure Direct` bit-transparent toggle, Playback Speed (`0.5x` to `2.0x`), Gapless / Crossfade duration (`0s` to `8s`).
      - **10-Band Equalizer:** Enable toggle + Preset selector (`Flat`, `Acoustic`, `Bass Boost`, `Electronic`, `Jazz`, `Rock`, `Vocal`) + 10 vertical `-12 dB` to `+12 dB` sliders (`31Hz`, `62Hz`, `125Hz`, `250Hz`, `500Hz`, `1kHz`, `2kHz`, `4kHz`, `8kHz`, `16kHz`) wired directly to WebAudio `BiquadFilterNode` peaking chain AND `POST /api/player/eq` for mpv parity.
      - **Library Folders:** Configured folder list (with `~/Music/Lirava Sync` protected), `Add Folder` input/picker, `Remove` button, and `Rescan All` CTA.

---

## 6. Canonical Track & State Schemas (100% Android Compatible)

Matches `com.lirava.music.model.Track` and `TrackJsonCodec.kt` field-for-field:

```json
{
  "id": "linux:a1b2c3d4e5f60718",
  "title": "Midnight City",
  "artist": "M83",
  "album": "Hurry Up, We're Dreaming",
  "albumId": 0,
  "durationMs": 243000,
  "contentUri": "file:///home/user/Music/M83/02_Midnight_City.flac",
  "artworkUri": "/api/art/linux%3Aa1b2c3d4e5f60718",
  "mimeType": "audio/flac",
  "bitrateKbps": 982,
  "sampleRateHz": 44100,
  "bitDepth": 16,
  "channelCount": 2,
  "folderName": "M83",
  "dateAddedSec": 1733800000,
  "source": "LOCAL",
  "genre": "Electronic"
}
```
- `source` enum: `"LOCAL"` | `"YOUTUBE_MUSIC"` | `"HIRES_ONLINE"`.
- `UserPlaylist`: `{ "id": "<uuid>", "name": "<string>", "tracks": [Track], "createdAtMs": 1733800000000 }`.
- `PlaybackState`:
```json
{
  "currentTrack": Track | null,
  "queue": [Track],
  "currentIndex": 0,
  "isPlaying": false,
  "positionMs": 0,
  "durationMs": 243000,
  "volume": 85,
  "pureDirect": true,
  "eqEnabled": false,
  "eqBands": [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  "speed": 1.0,
  "repeatMode": "OFF",
  "shuffle": false,
  "engineMode": "webaudio",
  "vocalAttenuation": 0,
  "signalInfo": {
    "sourceLabel": "Music",
    "codec": "FLAC",
    "sampleRateHz": 44100,
    "bitDepth": 16,
    "bitrateKbps": 982,
    "channelCount": 2,
    "dspChain": "Pure Direct · Bit-Transparent",
    "outputTarget": "Linux PipeWire / ALSA",
    "isLossless": true,
    "isHiRes": false
  }
}
```

---

## 7. Complete REST, WebSocket & UDP Discovery API Contract

**Default Ports:** HTTP + WebSocket on `48731` (`0.0.0.0:48731`), UDP Discovery on `48732`.
**Auth Gate:**
- `GET /api/health`, `GET /api/sync/info`, `POST /api/sync/pair`, static web assets, and `/fonts/*` are unauthenticated.
- All other `/api/*` and `/ws` connections require either:
  1. Loopback Desktop UI origin (`127.0.0.1` / `::1` without `X-Lirava-Client: phone` or `X-Lirava-Token`), OR
  2. Valid paired device token via `X-Lirava-Token` header or `?token=` query parameter (used by Android `DesktopSyncManager.kt`).

### 7.1 UDP Discovery (`48732`)
- **Incoming datagram:** `"LIRAVA_DISCOVER_V1"`
- **Reply JSON:** `{ "magic": "LIRAVA_HOST_V1", "name": "<hostname>", "hostname": "<hostname>", "port": 48731, "version": "2.1.0", "platform": "linux" }` (`"windows"` on Windows).

### 7.2 Health, State & Library Endpoints
| Method & Path | Request Body / Query | Response JSON | Notes |
| :--- | :--- | :--- | :--- |
| `GET /api/health` | none | `{ "ok": true, "app": "Lirava", "version": "2.1.0", "hostname": "...", "port": 48731 }` | Always public |
| `GET /api/state` | none | Full state (`app`, `version`, `platform`, `hostname`, `port`, `lanAddresses`, `pin`, `pairedDevices`, `connectedPhones`, `playback`, `libraryCount`, `favorites`, `playlists`, `history`, `musicFolders`, `syncDir`, `settings`) | `pin` & tokens desktop-only |
| `GET /api/library` | none | `{ "tracks": [Track], "folders": [string], "syncDir": string }` | Android fetches on pair/WS connect |
| `POST /api/rescan` | `{}` | `{ "ok": true, "count": int, "tracks": [Track] }` | Alias: `POST /api/library/scan` |
| `GET /api/folders` | none | `{ "folders": [string], "syncDir": string }` | Alias: `GET /api/library/folders` |
| `POST /api/folders` | `{ "folderPath": string }` | `{ "ok": true, "folders": [string], "count": int }` | Alias: `POST /api/library/folders` |
| `DELETE /api/folders` | `{ "folderPath": string }` | `{ "ok": true, "folders": [string], "count": int }` | Alias: `DELETE /api/library/folders` |
| `GET /api/stream/:id` | `?token=` optional | Audio file bytes (`200` or `206 Partial Content`, `Accept-Ranges: bytes`) | Serves local library files to WebAudio & Android |
| `GET /api/art/:id` | `?token=` optional | Embedded cover image (`image/jpeg` or `image/png`, `404` if none) | Cached on disk in dataDir |

### 7.3 Playlists & Favorites
| Method & Path | Request Body | Response JSON |
| :--- | :--- | :--- |
| `GET /api/playlists` | none | `{ "playlists": [UserPlaylist] }` |
| `POST /api/playlists` | `{ "name": string, "tracks": [Track] }` | `{ "ok": true, "playlist": UserPlaylist, "playlists": [UserPlaylist] }` |
| `POST /api/playlists/:id/tracks` | `{ "track": Track }` | `{ "ok": true, "playlist": UserPlaylist, "playlists": [UserPlaylist] }` |
| `DELETE /api/playlists/:id/tracks/:trackId` | none | `{ "ok": true, "playlist": UserPlaylist, "playlists": [UserPlaylist] }` |
| `DELETE /api/playlists/:id` | none | `{ "ok": true, "playlists": [UserPlaylist] }` |
| `GET /api/favorites` | none | `{ "favorites": [Track] }` |
| `POST /api/favorites/toggle` | `{ "track": Track }` | `{ "ok": true, "added": bool, "favorites": [Track] }` |

### 7.4 Online Catalog & Synced Lyrics (100% Pure English Responses)
| Method & Path | Query Params | Response JSON |
| :--- | :--- | :--- |
| `GET /api/online/home` | none | `{ "hero": [CatalogCard], "shelves": [{ "id", "title", "items": [Track\|CatalogCard] }], "radioStations": [Track], "jioTrending": [Track], "audiusTrending": [Track] }` |
| `GET /api/online/new` | none | `{ "banners": [CatalogCard], "charts": [Track], "newReleases": [CatalogCard] }` |
| `GET /api/online/radio` | none | `{ "stations": [Track] }` (Radio Paradise FLAC + curated lossless stations) |
| `GET /api/online/search` | `?q=<query>` | `{ "tracks": [Track], "albums": [CatalogCard], "artists": [CatalogCard] }` |
| `GET /api/online/detail` | `?id=<id>&source=<source>&kind=<album\|playlist\|artist>` | `{ "id": string, "kind": string, "title": string, "subtitle": string, "artworkUri": string, "tracks": [Track] }` |
| `GET /api/online/stream` | `?id=<id>&source=<source>` | `{ "ok": true, "streamUrl": string, "mimeType": string, "bitrateKbps": int, "headers": {} }` (or HTTP 302 / audio proxy for CORS-clean WebAudio playback) |
| `GET /api/lyrics` | `?title=&artist=&album=&durationMs=` | `{ "provider": "LRCLIB", "syncKind": "LINE"\|"PLAIN"\|"NONE", "lines": [{ "startMs": int, "text": string }] }` |

### 7.5 Lirava Link (Android Sync & Handoff Endpoints)
| Method & Path | Request | Response JSON |
| :--- | :--- | :--- |
| `GET /api/sync/info` | none | `{ "magic": "LIRAVA_HOST_V1", "app": "Lirava", "version": "2.1.0", "platform": "linux"\|"windows", "name": string, "hostname": string, "port": 48731 }` |
| `POST /api/sync/pair` | `{ "pin": "123456", "deviceName": "Pixel 8" }` | `{ "ok": true, "token": "<hex>", "hostname": string, "port": 48731, "version": "2.1.0" }` (`403` `{ "ok": false, "error": "Invalid or expired PIN" }`) |
| `POST /api/sync/pin/rotate` | `{}` (desktop-only) | `{ "ok": true, "pin": "<6-digit>" }` |
| `DELETE /api/sync/devices/:token` | none (desktop-only) | `{ "ok": true }` (closes any active phone WS using `:token`) |
| `POST /api/sync/library` | `{ "favorites": [Track], "playlists": [UserPlaylist], "history": [Track] }` | `{ "ok": true, "favorites": [Track], "playlists": [UserPlaylist], "history": [Track], "favoritesAddedOnLaptop": int, "playlistsAddedOnLaptop": int }` |
| `POST /api/sync/handoff` | `{ "track": Track, "queue": [Track], "currentIndex": int, "positionMs": int64, "isPlaying": bool, "resolvedStreamUrl": string?, "headers": {}?, "syncedLocalTrackId": string? }` | `{ "ok": true, "playback": PlaybackState }` |
| `POST /api/sync/handoff-to-phone` | `{}` | `{ "ok": true, "sentTo": int }` (`409` if no phone WS connected, `400` if nothing playing) |
| `POST /api/sync/remote` | `{ "action": "toggle"\|"play"\|"pause"\|"next"\|"prev"\|"seek"\|"volume"\|"pure_direct", "value": any? }` | `{ "ok": true, "playback": PlaybackState }` |
| `POST /api/sync/upload-track` | Raw audio bytes + headers `X-Track-Filename`, `X-Track-Title`, `X-Track-Artist`, `X-Track-Album` (max 250MB) | `{ "ok": true, "localPath": string, "track": Track }` |

### 7.6 Player Control & Settings Endpoints (`/api/player/*`)
- `POST /api/settings` `{ theme?, pureDirect?, volume?, eqEnabled?, eqBands?, speed?, repeatMode?, shuffle?, engineMode?, vocalAttenuation? }` -> `{ "ok": true, "settings": {...} }`
- `POST /api/player/play` `{ "tracks": [Track], "index": int, "startMs": int64? }` -> `{ "ok": true, "playback": PlaybackState }`
- `POST /api/player/toggle` `{}` -> `{ "playback": PlaybackState }`
- `POST /api/player/next` `{}` -> `{ "playback": PlaybackState }`
- `POST /api/player/prev` `{}` -> `{ "playback": PlaybackState }`
- `POST /api/player/seek` `{ "positionMs": int64 }` -> `{ "playback": PlaybackState }`
- `POST /api/player/volume` `{ "volume": int }` (`0..100`) -> `{ "playback": PlaybackState }`
- `POST /api/player/speed` `{ "speed": float }` (`0.5..2.0`) -> `{ "playback": PlaybackState }`
- `POST /api/player/pure-direct` `{ "enabled": bool }` -> `{ "playback": PlaybackState }`
- `POST /api/player/eq` `{ "enabled": bool, "bands": [float; 10] }` -> `{ "playback": PlaybackState }`
- `POST /api/player/repeat` `{}` -> `{ "playback": PlaybackState }`
- `POST /api/player/shuffle` `{}` -> `{ "playback": PlaybackState }`
- `POST /api/player/queue/add` `{ "track": Track }` -> `{ "playback": PlaybackState }`
- `POST /api/player/queue/next` `{ "track": Track }` -> `{ "playback": PlaybackState }`
- `POST /api/player/queue/remove` `{ "index": int }` -> `{ "playback": PlaybackState }`
- `POST /api/player/queue/reorder` `{ "fromIndex": int, "toIndex": int }` -> `{ "playback": PlaybackState }`
- `POST /api/player/queue/clear` `{}` -> `{ "playback": PlaybackState }`

### 7.7 WebSocket Protocol (`/ws`)
- **Upgrade:** `GET /ws?token=<token>&name=<deviceName>` (or loopback desktop without token).
- **Server -> Client Frames (JSON):**
  - `state`: `{ "type": "state", "playback": PlaybackState, "connectedPhones": [...], "lanAddresses": [...], "pin": "..." }` (`pin` sent to desktop clients only)
  - `tick`: `{ "type": "tick", "positionMs": int64, "durationMs": int64, "isPlaying": bool, "currentIndex": int }`
  - `devices`: `{ "type": "devices", "connectedPhones": [...], "state"?: ... }` (desktop clients)
  - `library_updated`: `{ "type": "library_updated", "tracksCount": int, "latestTrack"?: Track }`
  - `library_synced`: `{ "type": "library_synced", "favorites": [Track], "playlists": [UserPlaylist], "history": [Track] }`
  - `handoff_to_phone`: `{ "type": "handoff_to_phone", "track": Track, "queue": [Track], "currentIndex": int, "positionMs": int64, "isPlaying": true }` (sent to `phone` clients)
- **Desktop Client -> Server Frames (optional WebAudio sync):**
  - `{ "type": "client_tick", "positionMs": int64, "durationMs": int64, "isPlaying": bool }` so WebAudio playback position mirrors to paired Android remote UI in real time.

---

## 8. Keyboard Shortcuts & Accessibility Contract (R-32, R-39)

| Shortcut | Action | Scope |
| :--- | :--- | :--- |
| `Space` | Play / Pause | Global (ignored inside `<input>`, `<textarea>`, `<select>`) |
| `Cmd/Ctrl + F` | Focus Sidebar Search | Global |
| `ArrowLeft` / `ArrowRight` | Seek `-5s` / `+5s` | Global (outside inputs/sliders) |
| `ArrowUp` / `ArrowDown` | Volume `+5%` / `-5%` | Global (outside inputs/sliders) |
| `L` | Toggle Synced Lyrics Drawer / Fullscreen | Global (outside inputs) |
| `Q` | Toggle Playing Next Drawer | Global (outside inputs) |
| `M` | Toggle MiniPlayer Compact Mode | Global (outside inputs) |
| `Escape` | Close active Modal, Context Menu, Drawer, or Fullscreen Lyrics | Global |

**HTML/CSS Mandates:**
- `<html lang="en" data-theme="dark">`, unique `<title>Lirava Music</title>`, `<meta name="viewport" content="width=device-width, initial-scale=1.0">` (never `user-scalable=no`).
- Semantic landmarks: `<aside aria-label="Sidebar Navigation">`, `<header aria-label="Playback Transport">`, `<main id="main-content">`, `<aside aria-label="Inspector Drawer">`.
- Single `<h1>` per active view; no skipped heading levels.
- `button, a[href], select, summary, [role="button"], [role="tab"] { cursor: pointer; }` and `:disabled { cursor: not-allowed; }`.
- Visible `*:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }`.
- All `<img class="art-img">` declare `width`, `height`, `aspect-ratio: 1 / 1`, `alt`, and fallback SVG music glyph on `onerror`.
