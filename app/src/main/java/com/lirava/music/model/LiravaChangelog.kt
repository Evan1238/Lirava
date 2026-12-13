package com.lirava.music.model

import androidx.compose.runtime.Immutable

@Immutable
data class ChangelogRelease(
    val version: String,
    val date: String,
    val headline: String,
    val highlights: List<String>,
)

object LiravaChangelog {
    val releases: List<ChangelogRelease> = listOf(
        ChangelogRelease(
            version = "v2.5.0",
            date = "2026-12-13",
            headline = "ONNX Neural Poster Studio (MODNet + Real-ESRGAN) & Editor Fixes",
            highlights = listOf(
                "Upgraded Poster AI backend to on-device ONNX Runtime with MODNet Portrait Matting (Fast 384px & Precise 512px) for natural hair-strand cutouts on both photos and videos, with automatic ML Kit fallback.",
                "Added on-device Real-ESRGAN 4x tiled photo enhancement (Off, Enhance, HD 4x) plus Portrait Depth Bokeh blurring behind sharp foreground subjects.",
                "Fixed Poster Editor gestures: accurate rotated/mirrored drag tracking for cards, stickers, and measured text overlays; direct canvas pan/pinch for backdrops; full video backdrop transforms; and fixed photo zoom slider clamping.",
                "Added full Bahasa Indonesia & English localization across Poster Studio while keeping signature Lirava multi-song cards, BitChord Best Part detection, 2-minute audio clips, and automatic Gallery saving.",
            ),
        ),
        ChangelogRelease(
            version = "v2.4.0",
            date = "2026-12-13",
            headline = "Seamless AutoMix, Studio Poster Cutout & Apple Music Settings Polish",
            highlights = listOf(
                "Smoother AutoMix transitions with zero-click dual-deck handover, 60 Hz Perlin smootherstep curves, 12 dB/oct outgoing bass-swap sweep, and complementary incoming bass ducking.",
                "Studio-grade Poster background cutout using 768px segmentation, morphological noise cleanup, high-resolution edge-aware guided matting, and anti-halo color decontamination.",
                "Higher Poster export fidelity with sharper 1440px cover & sticker assets, 720px frosted-glass refraction, 18 Mbps 1080p H.264 video, and 320 kbps AAC audio.",
                "Unified iOS 26 Song Transitions selector (Off, AutoMix, Crossfade), clean Apple-style About sheet, and a redesigned What's New in Lirava experience.",
            ),
        ),
        ChangelogRelease(
            version = "v2.3.0",
            date = "2026-12-12",
            headline = "True Dual-Deck AutoMix DJ & Resilient Chunked Offline Downloads",
            highlights = listOf(
                "True Overlapping Dual-Deck AutoMix DJ (`CrossfadeController`, `AutomixOutgoingAudioProcessor`, `LiravaPlaybackService`): Pre-cues outgoing tracks onto a dedicated secondary transition deck with equal-power gain blending, smoothstep high-pass bass-swap sweep (40 Hz -> 480 Hz), subtle BPM tempo-match gliding, and zero buffering gaps on online streams.",
                "Live AutoMix Controls & Mixing Pill (`NowPlayingSheet`, `SettingsScreen`): Tapping the AutoMix pill in Up Next directly toggles AutoMix DJ, the scrubber displays a live Mixing badge during active transitions, and Playback Controls includes a quick AutoMix DJ card.",
                "Resilient Chunked & Resumable Track Downloader (`TrackDownloader`, `YtStreamResolver`): Downloads audio in bounded 512 KB HTTP Range chunks with per-chunk resume retries, automatic InnerTube client rotation on 403/410/429/EOF, StreamQualityRouter fallback, strict file-size integrity verification, and race-free job tracking.",
                "Offline Playback & Storage Hygiene (`DownloadStore`, `StreamQualityRouter`): Automatically cleans stale temporary files, respects user download quality presets, supports direct online Hi-Res add-on downloads, and surfaces concise error feedback if retries exhaust.",
            ),
        ),
        ChangelogRelease(
            version = "v2.2.0",
            date = "2026-12-10",
            headline = "Bahasa Indonesia Localization & Silky-Smooth Synced Lyrics Engine",
            highlights = listOf(
                "Full Bahasa Indonesia & English Support (`AppLanguage`, Android `values-id`/`values-in`, Desktop `i18n.js`): Switch between System Default, English, and Bahasa Indonesia live in Settings across mobile and desktop.",
                "Jitter-Free Synced Lyrics (`SyncedLyricsPanel` & Desktop Lyrics): Isolates active word highlights on a throttled drift-corrected frame clock, removes layout reflow and heavy blur overhead, and uses critically damped spring/rAF cubic-out scrolling.",
                "Lirava Desktop Light Mode, Playlist UI & `mpv` Playback Fixes: Fixed playlist header/table contrast in light mode, resolved audio playback edge cases, and rebuilt Linux & Windows x64 packages.",
                "Automated Localization & Binary-Search Verification (`AppLocalizationAndLyricsTest`): Added unit tests covering locale resolution and O(log n) lyric line lookup boundaries.",
            ),
        ),
        ChangelogRelease(
            version = "v2.1.0",
            date = "2026-12-09",
            headline = "Open-Source Security Hardening, In-App Auto-Updater & 100% English UI",
            highlights = listOf(
                "In-App GitHub Release Auto-Updater (`AppUpdateManager`, `LiravaUpdateDialog`): Checks public GitHub Releases on launch and manually from Settings, showing release notes, HTTPS download progress, and one-tap APK install via FileProvider.",
                "At-Rest Credential Encryption (`SecretVault`): Encrypts Spotify tokens, YouTube Music session cookies, Lirava Link pairing tokens, and add-on credentials with Android Keystore AES-256-GCM while migrating legacy values automatically.",
                "Network & WebView Hardening (`network_security_config`, `ConnectServicesScreen`, `AndroidManifest`): Disables cloud app backups (`allowBackup=\"false\"`), enforces HTTPS on external music, metadata, update, and auth domains, restricts Google sign-in WebView navigation to allowlisted HTTPS origins, and gates stream logs to debug builds.",
                "100% Pure-English Localization Pass: Standardized all screens, dialogs, Story Poster Studio tabs, Lirava Link messages, About sheet, and release documentation into consistent English.",
            ),
        ),
        ChangelogRelease(
            version = "v2.0.1",
            date = "2026-12-09",
            headline = "Continue Playing & AutoPlay Radio Reliability Fix",
            highlights = listOf(
                "Single-Song Radio Seeding (`SearchScreen`, `HomeScreen`, `NewScreen`): Tapping an individual song from Search results, Home quick shelves, Recently Played, or Explore now seeds Continue Playing radio directly from that song instead of queuing identically titled search results or carousel neighbors",
                "Duplicate Cover & Variant Filtering (`UpNextQueueBuilder`): Rejects same-title covers by different artists, slowed/karaoke/nightcore/type-beat uploads, and short clips (`< 45s`) automatically before songs enter AutoPlay",
                "Queue Generation Guards & Auto-Reload on Clear (`PlayerController`): Prevents stale background radio fetches from overwriting newer plays, stops duplicate fetch cancellation on track transition, searches all YouTube Music shelves when resolving non-YT seeds, and reloads fresh AutoPlay tracks immediately after Clear",
                "Multi-Mix Radio Fallback (`YtMusicClient`): Falls back to standard `RDAMVM` and `RD` radio mixes automatically if parameterized automix returns fewer than 2 candidates",
            ),
        ),
        ChangelogRelease(
            version = "v2.0.0",
            date = "2026-12-09",
            headline = "Apple Music iOS 26/27 Complete Edition — Launch & Onboarding, SF Pro Optical Fonts, Silky Lyrics DSP & Batch Playlist Downloads",
            highlights = listOf(
                "Branded Launch Splash & First-Launch Onboarding (`AppleLaunchOnboarding`): Crimson squircle launch splash (`580ms`) followed by an Apple Music Welcome card (`Welcome to Lirava`) with Synced Lyrics & Sing, Liquid Glass Design, and Offline Library highlights plus 3 appearance preset chips",
                "SF Pro Optical Display & Text Font Engine (`LiravaEmojiFonts`, `Type.kt`, `LiravaTheme`): Dual variable font axes (`'opsz' 32` for headings/lyrics and `'opsz' 16` for body copy) unlocked on API 29+ with full `400..900` weight registration",
                "Silky Time-Synced Lyrics & Fixed Apple Music Sing DSP (`SyncedLyricsPanel`): `520ms` cubic-bezier pixel scrolling to the `28%` viewport line, subtle active-word lift (`BaselineShift`) + warm glow, staggered `InstrumentalDots` scale pulse, and accurate `-1f..0f` vocal attenuation mapping",
                "One-Tap Batch Playlist & Album Downloads (`TrackDownloader`, `DetailScreen`): Concurrent 2-worker batch downloading with live progress ring, cancellation, DownloadDone state, scrolling glass title pill, `+ Add Music` row, and `AnimatedContent` track cover morphing",
            ),
        ),
        ChangelogRelease(
            version = "v1.9.0",
            date = "2026-12-08",
            headline = "Apple Music 1:1 iPhone Polish — SF Symbols, Synchronized Liquid Glass, Live Equalizer & Borderless Lyrics",
            highlights = listOf(
                "Custom Apple SF Symbols Vector Pack (`AppleSfIcons`): 15 custom iOS icons covering Play/Pause/Backward/Forward, AirPlay Audio, Quote-Bubble Lyrics, List Queue, IosShare, ChevronLeft, Home/New/Library navbar glyphs, Lossless Waveform, Sing Mic, and AutoMix circles",
                "100% Theme-Synchronized Liquid Glass Material (`appleOverlayChrome`): Context menus, player Star/More orbs, scrubber status pills, Library quick-action pills, Queue pills, and Detail collection dialogs all switch uniformly between Full Liquid Glass, Frosted Lite, and Solid Classic",
                "Borderless 2-Orb Lyrics & Active Track Animations: 30sp SF Pro Display lyrics with progressive GPU blur, spring vertical float, single Translate orb + Apple Music Sing Mic vocal slider, plus animated `AppleEqualizerBars` and spring Play/Pause icon morphs",
                "1:1 Playlist, Album & Artist Detail Pages: Live AGSL `LiquidGlassSurface` top toolbar, Latest Release frosted card on Artist pages, Lossless waveform metadata on Albums, and song count + duration summary (`formatCollectionDurationSummary`)",
            ),
        ),
        ChangelogRelease(
            version = "v1.8.0",
            date = "2026-12-08",
            headline = "Apple Music iOS 26 Morphing Liquid Navbar, Full-Bleed Player & Depth-of-Field Lyrics",
            highlights = listOf(
                "Morphing Liquid Glass Navbar (AppleLiquidBottomDock): Scrolling upward glides the floating mini player capsule smoothly into the bottom bar beside the collapsed active-tab orb and detached Search orb, expanding smoothly back on scroll-down or orb tap",
                "1:1 Full-Bleed Apple Music Player (NowPlayingSheet): Edge-to-edge melting album artwork (tap to toggle classic cover), clean 3-button centered transport, Paused/Lossless scrubber status pill, and pure 3-icon bottom bar (Lyrics, Audio Output, Playing Next)",
                "Depth-of-Field Synced Lyrics & Apple Music Sing Slider (SyncedLyricsPanel): Borderless transparent lyrics canvas with top/bottom feather fade, progressive GPU blur that clears automatically while scrolling, floating Translate/Card/Sync orbs, and vertical Sing vocal attenuation fader",
                "Unified Floating 2-Part Track & Collection Context Menus: Frosted glass entrance animation, built-in Song Credits dialog, Story Poster Studio / Playback Controls / Cover Style shortcuts, and unified top-right Share + More pill on all Detail pages",
            ),
        ),
        ChangelogRelease(
            version = "v1.7.0",
            date = "2026-12-08",
            headline = "Apple Music iOS 26 / iOS 27 Liquid Glass UI Redesign",
            highlights = listOf(
                "Apple Music iOS 26 / iOS 27 Liquid Glass Navigation: Floating capsule mini player above the 60dp capsule bottom tab bar with detached Search orb",
                "Editorial Home & Crimson Library: Full-bleed 216x286dp Top Picks editorial hero cards with bottom gradient scrim, trailing section chevrons, and floating 2-part track context menu",
                "Color-Accented Detail Screens & Continue Playing: WCAG high-contrast dynamic album/artist/playlist header themes with floating glass toolbar, 4-pill queue bar, Star favorites, and 25sp synced lyrics typography",
            ),
        ),
        ChangelogRelease(
            version = "v1.6.1",
            date = "2026-12-08",
            headline = "Line-Spacing Fix in Settings & Dialogs, Hidden UI/Crash Hardening & Major APK Size Reduction",
            highlights = listOf(
                "Fixed excessive vertical line spacing on wrapped multi-line subtitles and long descriptions in Settings, About, Changelog, Option pickers, and across screens by disabling legacy font padding (`includeFontPadding = false`) and pairing `lineHeight` cleanly with overridden font sizes.",
                "Polished hidden UI rough edges: fixed Share Lyric Card button squeezing on compact widths, added scroll safety & Sleep Timer preset highlight in Settings pickers, removed false chevrons on static About rows, and matched exported photo-sticker cutouts 1:1 with the preview stage.",
                "Eliminated potential null-pointer (`!!`) crashes across `DesktopSyncManager`, `PosterRenderer`, `PosterVideoExporter`, `BestPartDetector`, and `LiravaApp` NowPlaying transition morphs.",
                "Optimized release/benchmark APK size (~118 MB down to ~47 MB) via compressed native JNI packaging, ARM ABI filtering (`arm64-v8a` & `armeabi-v7a`), en/in/id locale filtering, Java resource trimming, and tightened R8 ProGuard rules with full obfuscation enabled.",
            ),
        ),
        ChangelogRelease(
            version = "v1.6.0",
            date = "2026-12-07",
            headline = "Auvalys 1:1 Poster Studio Design, 3D Glass Physics, 9-Tab Dark Editor & Custom Text/Sticker Overlays",
            highlights = listOf(
                "Redesigned Story Poster Studio 1:1 after Auvalys: dark studio top bar (`Song Poster · Undo · Redo · Randomize · Save`) and 9-tab editor (`Photo`, `Cards`, `Card Style`, `Background`, `Effects`, `Text`, `Stickers`, `Audio`, `Export`).",
                "Upgraded glass player cards to exact 2:3 (`440×660`) geometry with Auvalys typography (`#FFF5F7FA` / `#FFC3C9D4` / `#FFA3AAB7`), 7-slice extruded acrylic thickness, directional cover-tinted shadows, internal cover glow, diagonal reflection, rounded double-chevrons, and dual-arc speaker glyphs.",
                "Added 6 Auvalys arrangement presets (`Collage`, `Fan`, `Orbit`, `Single Large`, `Row`, `Column`), 6 aspect ratios (`9:16`, `4:5`, `1:1`, `3:4`, `2:3`, `16:9`), 4 glass presets (`Clear Glass`, `Frosted Milk`, `Smoked Glass`, `Dark`), 4 background styles (`Original`, `Blurred Cover`, `Gradient`, `Plain`), 5 color grades, and studio lighting effects (Key Light, Rim, Sparkle, Lens Streak, Glow, Grain).",
                "Added interactive draggable/pinchable/rotatable custom Texts (5 styles + editorial color swatches) and cutout Stickers (`Sparkle`, `Bird`, `Photo`) while retaining Lirava multi-song audio picking, 2-minute clips, BitChord Most Replayed Best Part, 30fps GPU MP4 export, and automatic Gallery save.",
            ),
        ),
        ChangelogRelease(
            version = "v1.5.4",
            date = "2026-12-07",
            headline = "Multi-Song Poster Audio Picker, 2-Minute (120s) Export, BitChord Most Replayed Best Part & Turbo Export",
            highlights = listOf(
                "Added per-card poster song selector (`Poster Audio Track`) when a poster contains 2–5 song cards so you can choose which song plays, see the active title clearly, and auto-detect Best Part on switch.",
                "Extended Poster Video & Live Photo song audio durations up to 2 minutes (`10s / 15s / 20s / 30s / 45s / 1m / 1m 30s / 2m`) with 64 MB audio buffering and 2-second H.264 GOPs.",
                "Fused BitChord-style YouTube 'Most Replayed' listener heatmap analysis (`heatMarkerRenderer` & `macroMarkersListEntity`) with synced lyrics chorus snapping and fast 16-point RMS probing for near-instant Best Part detection.",
                "Accelerated MP4 poster export up to 4–6x with GPU multi-layer static background/cutout/watermark caching, shader radial vignette & Ken Burns UVs, tight dirty-sub-rectangle card compositing, zero-alloc `CardDrawScratch`, and zero-copy local audio reads.",
            ),
        ),
        ChangelogRelease(
            version = "v1.5.3",
            date = "2026-12-07",
            headline = "Silky 30fps Video & Live Photo Posters, Extended 60s Duration, Auto Best Part & About",
            highlights = listOf(
                "Eliminated stuttering in Poster Studio Video & Live Photo previews and exports via hardware GPU OES sequential video decoding (`30fps` CFR locked MP4), hardware `TextureView` center-crop preview, zero-recomposition `graphicsLayer` floating card animations, and C∞-continuous loop transitions.",
                "Extended Story Poster Video & Live Photo duration options up to `45s` and `60s` (`10s / 15s / 20s / 30s / 45s / 60s`) with enlarged 42 MB audio buffering and full-clip scrubber progression.",
                "Added automatic Best Part detector (`BestPartDetector`) combining stride-probed audio RMS peak/drop analysis with synced lyrics chorus repetition snapping and 1-tap preview in Poster Studio.",
                "Added an Apple-minimalist About Lirava sheet in Settings crediting developer `vanxx` alongside audio engine and sync specs.",
            ),
        ),
        ChangelogRelease(
            version = "v1.5.2",
            date = "2026-12-07",
            headline = "Automatic Gallery Save for Story Posters, Motion Videos & Lyric Cards",
            highlights = listOf(
                "Both Save and Share in Story Poster Studio and Lyric Quote Cards now automatically save exports directly into your Android Gallery (`Pictures/Lirava Posters` for PNG, `Movies/Lirava Posters` for MP4).",
                "Added full MediaStore indexing (`VOLUME_EXTERNAL_PRIMARY`, `DATE_TAKEN`, `WIDTH`, `HEIGHT`, `DURATION`, `IS_PENDING` 1->0) plus legacy `WRITE_EXTERNAL_STORAGE` (maxSdkVersion 28) permission flow so posters appear immediately at the top of Gallery / Google Photos on Android 8–15+.",
            ),
        ),
        ChangelogRelease(
            version = "v1.5.1",
            date = "2026-12-07",
            headline = "Poster Studio Extractor Fix, 1:1 Apple Music UI Refinement & Audio Quality Boost",
            highlights = listOf(
                "Fixed 'Failed to instantiate extractor' in Story Poster Studio by validating audio magic headers before extraction, removing unsafe EGL termination across exports, enforcing monotonic muxer PTS, verifying finalized MP4s via compatibility fallback, and upgrading MP4 exports to 14 Mbps H.264 + 256 kbps AAC-LC.",
                "Upgraded Hi-Res playback quality on Android (25s–90s buffer, preferred extension decoders, spatialization behavior, Wi-Fi lock, 320k JioSaavn direct export route) and Linux (mpv float PCM with 28-bit SoX resampler).",
                "Refined Android & Linux UIs closer to 1:1 Apple Music: iOS Library root list + 2-column Recently Added covers, Apple Music portrait editorial cards, borderless tactile Now Playing controls with centered Lossless scrubber pill, and animated playing equalizer on Linux.",
            ),
        ),
        ChangelogRelease(
            version = "v1.5.0",
            date = "2026-12-06",
            headline = "Lirava Linux Desktop Edition & Bidirectional HP ↔ Laptop Sync (Lirava Link)",
            highlights = listOf(
                "Launched native Lirava Linux desktop app (`Lirava-Linux`) featuring PipeWire/ALSA `mpv` Pure Direct Hi-Res playback, 10-band EQ, local FLAC/WAV `ffprobe` scanner, online Hi-Res sources, synced lyrics, and Liquid Glass desktop window.",
                "Added Lirava Link bidirectional Phone ↔ Laptop synchronization over Wi-Fi LAN (UDP discovery + 6-digit PIN / QR URI pairing) and USB ADB (`adb reverse tcp:48731 tcp:48731`).",
                "Added 2-way Favorites, Playlists & History merge, millisecond-accurate playback Handoff (Phone -> Laptop and Laptop -> Phone), live Laptop Remote Control from Android, local audio transfer to `~/Music/Lirava Sync/`, and HTTP Range LAN audio streaming.",
            ),
        ),
        ChangelogRelease(
            version = "v1.4.1",
            date = "2026-12-06",
            headline = "Ultra-Crisp QHD/1080p Story Poster Studio, Audio Hook Preview & Hidden Bug Fixes",
            highlights = listOf(
                "Upgraded Story Poster export to crisp QHD PNG (1440px, high-res 1080px covers & alpha-transferred AI cutout) and 1080p pre-baked 24/30fps MP4 with bounded video frame caching and 1 MB keyframe muxing.",
                "Fixed 96/192 kHz Hi-Res FLAC AAC transcoding failures via safe <= 48 kHz PCM decimation, plus a live Audio Start Hook Preview player and fixed <27s short-track crashes.",
                "Fixed Queue 'Add to Queue' insertion to land before AutoPlay radio suggestions, keep move arrows within their section, and refresh next-track prefetch immediately.",
                "Fixed Wi-Fi <-> Mobile Data quality cache keying, Mini Player downward drag handling, Hero Morph overlay suppression, and Lyrics selection auto-scroll pausing.",
            ),
        ),
        ChangelogRelease(
            version = "v1.4.0",
            date = "2026-12-06",
            headline = "BitChord-Grade Up Next, Zero-Buffer Pre-Fetch, Hero Morph & Audio Story Poster v2",
            highlights = listOf(
                "Upgraded Up Next & AutoPlay with studio-audio preference over video duplicates, cross-ID recording deduplication, artist caps, collapsible History, AutoPlay section toggle, and Start Radio.",
                "Added background Zero-Buffer Pre-Fetch for the next upcoming song respecting active Wi-Fi vs Mobile Data streaming quality rules.",
                "Added Hero Morph shared artwork animation from Mini Player to Now Playing, upward drag expansion, and peeking next/previous covers when swiping.",
                "Upgraded Live Photo & Video Story Posters to include original track audio with customizable 10s–30s duration and chorus/hook start trimmer.",
            ),
        ),
        ChangelogRelease(
            version = "v1.3.0",
            date = "2026-12-06",
            headline = "iOS 26.4 Emoji System, Network-Aware Hi-Res Router & Word-Synced Lyrics to Poster",
            highlights = listOf(
                "Bundled Android-native iOS 26.4 CBDT color emojis + Inter typography across Compose UI, Lyrics, Story Posters, and Lyric Quote Cards (toggleable in Settings).",
                "Enforced real Wi-Fi vs Mobile Data streaming quality across YouTube Music, JioSaavn 320k/96k AAC, Audius 320k/Lossless, Archive FLAC, and OpenSubsonic raw FLAC.",
                "Added strict title/artist/duration source matching to auto-upgrade tracks when online lossless or 320k editions match on Wi-Fi/High Quality.",
                "Upgraded Synced Lyrics with smooth Apple Music Sing-style word glow plus Long-Press multi-line selection directly to Story Poster or Lyric Card.",
            ),
        ),
        ChangelogRelease(
            version = "v1.2.1",
            date = "2026-12-06",
            headline = "Native YouTube Music Autoplay Radio & Clean Playing Next Header",
            highlights = listOf(
                "Replaced heuristic smart-queue mixing with true native YouTube Music neural RDAMVM Up Next sequence (with wrapper renderer, automix preview, and radio continuation support).",
                "Replaced cluttered 'Auto: ...' and '+ Similar Songs' chips with a single infinity (∞) Autoplay toggle in the Playing Next header.",
                "Simplified Settings -> Playback from 6 auto-next sub-modes down to one clean Autoplay switch matching YouTube Music / Spotify / Apple Music.",
            ),
        ),
        ChangelogRelease(
            version = "v1.2.0",
            date = "2026-12-06",
            headline = "1000% Genuine Real-Time Hi-Res Core, Ultrasonic Proof Analyzer, Per-Device EQ & Source Hot-Swap",
            highlights = listOf(
                "Real-Time PCM Authenticity & Ultrasonic Analyzer (10–32 kHz) measuring True Peak dBFS, Dynamic Range, and distinguishing authentic Hi-Res from upsampled fakes.",
                "Native 24-bit & 32-bit PCM support with Pure Direct bit-transparent byte pass-through and Android 14+ USB DAC hardware sample-rate clock locking.",
                "Per-Device Audio Profile Memory: automatically switches Pure Direct, 10-band EQ (plus Harman IEM & Warm Analog targets), Bass, and Spatial settings per connected DAC/headphone.",
                "Real-time Bass-Preserving Vocal & Instrument Focus (Karaoke <-> Vocal+) inside Playback Controls & Equalizer.",
                "Live Mid-Song 'Upgrade Source Quality': hot-swap from lossy streaming directly to Local/Online FLAC or 320 kbps editions at your exact playback timestamp.",
            ),
        ),
        ChangelogRelease(
            version = "v1.1.0",
            date = "2026-12-06",
            headline = "Auvalys Optical Glass Cards, JioSaavn/Audius/FLAC Add-ons, Beginner Sync & Smart Radio",
            highlights = listOf(
                "Removed unwanted <30s clips, game/system OGG SFX, and non-music directories from local scanning and Listen Again, and put real songs above radio streams on Home.",
                "Added JioSaavn HD (320 kbps), Audius Hi-Fi (320 kbps), and Internet Archive 16/24-bit FLAC built-in add-ons for Home & Search.",
                "Refined Story Poster floating Liquid Frost cards with aligned backdrop blur refraction in preview & export, acrylic bevels, elapsed/remaining timestamps, and 28° corner star flares.",
                "Beginner-friendly playlist sync: Share -> Lirava from Spotify/YT Music, 1-tap Clipboard Paste, line-by-line text list importer, and in-app YouTube Music Google login.",
                "Rebuilt Smart Auto-Next to filter same-title covers/remixes/slowed/instrumental noise and use YouTube Music's neural RDAMVM radio graph across all track sources.",
            ),
        ),
        ChangelogRelease(
            version = "v1.0.0",
            date = "2026-12-06",
            headline = "Auvalys Liquid-Frost 3D Posters, Playlist Import/Export, Spotify & YT Music Sync + New Icon",
            highlights = listOf(
                "Liquid Frost 3D Glass Poster Studio with blurred-backdrop refraction inside cards, inward 3D Y-tilt, miniature volume bars, hairline art borders, and 26° thin-ray corner star glints.",
                "Playlist Import & Export supporting M3U8, JSON, CSV, and plain-text tracklists with automatic track matching against local & Hi-Res libraries.",
                "Connect Spotify (public links + OAuth token library sync) and YouTube Music (playlist URLs + SAPISIDHASH cookie library & personalized Home sync).",
                "Upgraded Lirava music app icon featuring a frosted glass lens ring, obsidian-crimson studio canvas, double-beamed note pearl emblem, and monochrome icon.",
            ),
        ),
        ChangelogRelease(
            version = "v0.9.1",
            date = "2026-12-06",
            headline = "Poster Image-Pick Crash Fix, OLED Dark Text Contrast & Card Styles",
            highlights = listOf(
                "Fixed force-close when picking large camera photos in Poster Studio via bounded EXIF-rotated decoding and crash-safe ML Kit AI cutout + R8 keep rules.",
                "Fixed dark-theme invisible text/icons across Poster Studio, Add-ons Hub, dialogs, and text fields via explicit theme-aware LocalContentColor & contrast colors.",
                "Upgraded Poster Studio with 3 card styles (Glass Player, Vinyl Peek, Clean Pill), 2-finger pinch/rotate/drag gestures, live Palette glass tinting, and tapered corner flares.",
            ),
        ),
        ChangelogRelease(
            version = "v0.9.0",
            date = "2026-12-05",
            headline = "3D Depth Poster Studio (Photo, Live Photo & Video MP4) & Smart Genre Auto-Next",
            highlights = listOf(
                "Auvalys+ 3D Depth Poster Studio with offline ML Kit AI person segmentation so tilted floating glass player cards tuck behind subjects cleanly.",
                "Interactive canvas gestures: drag, tilt (±35°), scale (0.55x–1.45x), reorder Behind/Front depth for up to 5 song cards, plus 4 Auto-Arrange presets.",
                "Supports Photo (PNG), Live Photo (Ken Burns + floating MP4), and Video MP4 export plus Auto-Polish color grading & specular corner gleams.",
                "Smart Auto-Next Queue Engine matching Genre, Similar Artist, Hi-Res First, or Fresh Discovery across local library, favorites, Hi-Res, and YouTube Music.",
                "UI & bug fixes: LIVE badge on radio streams, Hi-Res tags in track rows, Upcoming-only queue reorder guards, and masked secret inputs in Add-ons.",
            ),
        ),
        ChangelogRelease(
            version = "v0.8.0",
            date = "2026-12-05",
            headline = "Story Poster Studio, Hi-Res Online FLAC & Modular Add-ons Hub",
            highlights = listOf(
                "Removed bouncing spectrum visualizer bars from Now Playing for a cleaner Apple-inspired artwork presentation.",
                "Added Auvalys-style Story Poster Studio: combine up to 5 songs with a personal gallery photo, blur/dim controls, 4 layouts (9:16, 4:5, 1:1), Save to Gallery & Share PNG.",
                "Added Hi-Res Online Streaming: 16/24-bit FLAC online radio stations, OpenSubsonic / Navidrome integration with Auto Hi-Res upgrade, direct stream URL player, and live ExoPlayer signal readout.",
                "Added Add-ons & Plugins Hub: toggle, configure, and test OpenSubsonic, SponsorBlock auto-skip, ListenBrainz, Webhooks, or install custom JSON/URL plugins.",
            ),
        ),
        ChangelogRelease(
            version = "v0.7.0",
            date = "2026-12-05",
            headline = "Custom Posters, 12 Power Features, UI Audit & Hidden Bug Fixes",
            highlights = listOf(
                "Custom Song & Playlist Posters: upload any image as 900×900 poster art across Home, Library, Detail, Mini Player, and Now Playing.",
                "UI Overlap & Clipping Fixes across Library header, Sleep Timer, Now Playing signal strip, Lyrics footer, Equalizer bands, and Playlist Picker.",
                "Hidden Bug Fixes: Android 8–10 SQLite compatibility in recordPlay, download temp-file cleanup, stale signal codec/rate updates, and artwork swipe reset.",
                "16-Band Real-Time Spectrum Visualizer, 80 Hz Sub-Bass Boost, Spatial Soundstage Width, Mono Audio toggle, and Drive Mode overlay.",
                "A-B Loop Repeat, SQLite Track Timestamp Bookmarks, Pin to Home, Smart Auto-Mixes, Queue Filter & Save as Playlist, -10s/+10s Skip, USB/BT Auto-Play, and Temporary Cache Manager.",
            ),
        ),
        ChangelogRelease(
            version = "v0.6.0",
            date = "2026-12-05",
            headline = "Up Next Fix, Lyric Cards, Home Widget & Library Backup",
            highlights = listOf(
                "Fixed the Now Playing bottom bar so \"Up Next\" stays crisp on a single line across all screen widths.",
                "Added horizontal artwork swipe-to-skip, Now Playing ⋯ quick menu, Audio Signal Copy Specs, and 1080×1350 Lyric Quote Card PNG sharing.",
                "Added frosted-glass Home Screen Mini Player Widget with live track & Play/Pause/Next/Previous sync.",
                "Added Playlist Rename & track removal, Library Sort Order, Export/Import JSON Library Backup, and persistent Search History.",
            ),
        ),
        ChangelogRelease(
            version = "v0.5.0",
            date = "2026-12-05",
            headline = "Phase 5 · Automix DJ, Sleep Timer, Speed/Balance & Insights",
            highlights = listOf(
                "Real-time PCM BPM & low-energy outro Automix DJ engine with 8-beat phrase crossfades and bass-sweep transitions.",
                "Sleep Timer (5–60 min & End of track) with 5-second gentle fade-out and live pill indicator in Now Playing.",
                "Playback Speed (0.5x–2.0x) and Stereo L/R Balance DSP controls plus inline Up Next queue reordering/removal.",
                "Persistent SQLite Listening Insights dashboard showing listen hours, top artists, and most played tracks.",
            ),
        ),
        ChangelogRelease(
            version = "v0.4.0",
            date = "2026-12-05",
            headline = "Phase 4 · Offline Downloads, 10-Band EQ, USB DAC & Solid/Gradient UI",
            highlights = listOf(
                "Removed all neon colors across the UI and introduced cohesive solid & muted gradient surfaces (brushed silver, champagne bronze, graphite).",
                "Offline Downloads for YouTube Music tracks with SQLite index, Library Downloads tab, storage counter, and seamless offline playback.",
                "64-bit 10-Band Equalizer (31 Hz–16 kHz) with Bezier curve visualizer, presets, and adaptive Sound Check loudness leveling.",
                "True 0–12s equal-power Crossfade and Android 14+ Bit-Perfect USB DAC mixer routing surfaced in Audio Signal Path.",
            ),
        ),
        ChangelogRelease(
            version = "v0.3.1",
            date = "2026-12-05",
            headline = "Synced Lyrics Motion & Auto-Scroll Fix",
            highlights = listOf(
                "Fixed synced lyrics staying frozen by reading frame clock and offset reactively inside derivedStateOf.",
                "Fixed auto-scroll locking itself out during programmatic scrolling and added smooth manual drag cooldown.",
                "Kept Media3 position ticker active across buffering transitions and isolated sheet drag from lyrics scrolling.",
            ),
        ),
        ChangelogRelease(
            version = "v0.3.0",
            date = "2026-12-05",
            headline = "Phase 3 · Word-Synced Lyrics & Translation",
            highlights = listOf(
                "Multi-provider synced lyrics (LyricsPlus, BetterLyrics TTML, LRCLIB) with disk & memory caching.",
                "60/120fps word-by-word highlight sweep, duet alignment, instrumental interludes, and tap-to-seek.",
                "Dual-layer on-demand lyrics translation beneath each original line.",
                "Per-track lyrics timing offset (-0.25s / +0.25s) and in-app Changelog viewer.",
            ),
        ),
        ChangelogRelease(
            version = "v0.2.0",
            date = "2026-12-05",
            headline = "Phase 2 · YouTube Music Streaming & SQLite Library",
            highlights = listOf(
                "Live YouTube Music Home, New/Explore, Search with suggestions & filters, and Radio Autoplay.",
                "InnerTubeX + Media3 ResolvingDataSource audio streaming with live codec/bitrate Audio Signal Pill.",
                "Apple Music-style Album, Artist & Playlist detail screen.",
                "Persistent SQLite Library for Favorites, Custom Playlists, and Listening History.",
            ),
        ),
        ChangelogRelease(
            version = "v0.1.0",
            date = "2026-12-05",
            headline = "Phase 1 · Liquid Glass Foundation & Local Audio",
            highlights = listOf(
                "Live AGSL refractive Liquid Glass bars, 120fps Mesh Gradient backdrop, and 1:1 Now Playing gesture sheet.",
                "Monochrome Glass default theme alongside Apple Crimson and Adaptive Cover accents.",
                "On-device MediaStore scanner, MediaExtractor probing, and Media3 background playback.",
            ),
        ),
    )
}
