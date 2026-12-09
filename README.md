# Lirava

A native Android Hi-Res music player built with Kotlin, Jetpack Compose, and Media3 ExoPlayer. Lirava combines local lossless playback, YouTube Music catalog streaming, time-synced word-level lyrics, 3D acrylic Story Poster exports, bidirectional Linux desktop sync, and signed in-app updates from public GitHub Releases.

<p align="left">
  <a href="https://github.com/Evan1238/Lirava/releases/latest">
    <img src="https://img.shields.io/badge/Download-Latest%20Release%20APK-FA2D48?style=for-the-badge&logo=android" alt="Download Latest Release APK" />
  </a>
</p>

## Previews

All screenshots below were captured directly from Lirava running on a Pixel 4 emulator (`Android 14`, `1080×2280`):

| Home | Now Playing | New Releases |
| :---: | :---: | :---: |
| ![Lirava Home](docs/screenshots/home.png) | ![Lirava Now Playing](docs/screenshots/player.png) | ![Lirava New Releases](docs/screenshots/new.png) |

| Library | Search | Settings & Audio DSP |
| :---: | :---: | :---: |
| ![Lirava Library](docs/screenshots/library.png) | ![Lirava Search](docs/screenshots/search.png) | ![Lirava Settings](docs/screenshots/settings.png) |

## Key Features

### Playback & Audio Engine
- **Media3 ExoPlayer & Float32 PCM DSP**: 10-band graphic equalizer (`EqualizerAudioProcessor`), SoundCheck volume normalization, stereo channel balance, stereo width control, bass boost, vocal attenuation for sing-along mode, gapless playback, crossfade, and silence skipping.
- **Bit-Perfect USB DAC Routing**: Automatic USB external DAC detection and sample-rate-aware routing (`UsbDacController`), plus per-device saved audio profiles (`DeviceAudioProfileStore`).
- **AutoPlay & Continue Playing**: Radio queue builder (`UpNextQueueBuilder`) with artist spacing limits, duplicate/cover filtering, and queue generation guards.
- **Offline Batch Downloads**: Concurrent playlist and album downloader (`TrackDownloader`) with progress tracking and storage breakdown controls.

### UI, Lyrics & Story Poster Studio
- **Liquid Glass Navigation & Themes**: Morphing dock navigation (`AppleLiquidBottomDock`), Liquid Dark, Liquid Light, Frosted Lite, and Solid Classic themes with SF Pro optical typography.
- **Time-Synced & Word-Level Lyrics**: Smooth cubic-bezier lyric scrolling (`SyncedLyricsPanel`), syllable/word highlight animation, instrumental interlude indicators, lyric offset stepper, multi-language translation overlay, and PNG quote card sharing.
- **Story Poster Studio**: 9-tab poster editor (`Photo`, `Cards`, `Card Style`, `Background`, `Effects`, `Text`, `Stickers`, `Audio`, `Export`) with ML Kit subject cutout segmentation, 1–5 3D glass song cards, BitChord-style Best Part hook detection (`BestPartDetector`), QHD PNG rendering, 1080p 30fps GPU MP4 export (`PosterVideoExporter`), and direct Android MediaStore Gallery saving.

### Sync & In-App Updates
- **Playlist Import & Export**: Connect via YouTube Music sign-in or import/export `.m3u8`, `.csv`, and `.json` tracklists (`ServiceSyncManager`, `PlaylistTransferCodec`).
- **Lirava Link (Phone ↔ Linux Desktop)**: LAN/USB pairing (`DesktopSyncManager`) with two-way Favorites/Playlists merge, exact-position playback handoff, WebSocket remote control, and direct audio file transfers.
- **Automatic In-App Update Checks**: Checks `https://api.github.com/repos/Evan1238/Lirava/releases/latest` on startup and manually from **Settings → Check for Updates**, displaying release notes and installing downloaded release APKs through Android's `FileProvider`.

## Security & Privacy

- **Encrypted Credential Storage**: OAuth tokens, YouTube Music cookies, Lirava Link pairing tokens, and add-on server credentials are encrypted at rest via `SecretVault` using Android Keystore `AES/GCM/NoPadding` (256-bit).
- **Backup Protection**: `android:allowBackup="false"` prevents encrypted credentials and local app databases from being extracted through ADB or cloud device backups.
- **Transport & WebView Hardening**: Strict HTTPS enforcement (`network_security_config.xml`) for all external streaming, lyrics, metadata, GitHub update, and login hosts; plaintext HTTP/WebSocket traffic is scoped strictly to LAN/USB desktop pairing and user-configured self-hosted servers. The embedded Google login WebView disables local file/content access, blocks mixed content, and restricts navigation to allowlisted Google/YouTube HTTPS origins.
- **Open-Source Hygiene**: No analytics SDKs, no crash trackers, and stream resolver logs are gated behind `BuildConfig.DEBUG`.

See [SECURITY.md](SECURITY.md) for architecture details and vulnerability reporting.

## Installation

1. Open [Releases](https://github.com/Evan1238/Lirava/releases/latest) on your Android device.
2. Download the signed production `Lirava-v*-release.apk` asset (do not use unsigned or debug builds).
3. Install the APK (`minSdk 26`, Android 8.0 or newer). Future updates can be installed directly inside the app via the update dialog or **Settings → Check for Updates**.

## Building from Source

Requirements: JDK 17 and Android SDK (`compileSdk 36 / 37.1`).

```bash
git clone https://github.com/Evan1238/Lirava.git
cd Lirava
```

Set `sdk.dir` in `local.properties`, then run the unit test suite and build:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

To create a signed release build locally, place your keystore details in an untracked `keystore.properties` file (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) at the repository root and run:

```bash
./gradlew :app:assembleRelease
```

## Tech Stack

- **Language & UI**: Kotlin, Jetpack Compose, Material 3, Coil 3
- **Media & Audio**: AndroidX Media3 (`exoplayer`, `session`, `datasource-okhttp`), custom PCM `AudioProcessor` DSP
- **Poster Pipeline & ML**: MediaCodec + OpenGL ES / EGL GPU compositor, Google ML Kit Selfie Segmentation
- **Networking & Storage**: OkHttp, Ktor Client, Kotlinx Serialization, SQLite, DataStore Preferences
- **Testing**: JUnit 4 (28 test files, 125 unit tests)

## License

Licensed under the [MIT License](LICENSE). Copyright (c) 2026 vanxx.
