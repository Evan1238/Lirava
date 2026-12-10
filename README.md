<div align="center">
  <img src="desktop/assets/lirava-icon.svg" width="80" height="80" alt="Lirava logo" />
  <h1>Lirava</h1>
  <p>A music player for Android, Windows, and Linux built around lossless local playback, online catalog streaming, time-synced lyrics, and direct phone-to-desktop sync.</p>

  <p>
    <a href="https://github.com/Evan1238/Lirava/releases/latest">
      <img src="https://img.shields.io/github/v/release/Evan1238/Lirava?label=Latest%20Release&color=FA233B&style=flat-square" alt="Latest Release" />
    </a>
    <a href="https://github.com/Evan1238/Lirava/releases/latest">
      <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8+" />
    </a>
    <a href="https://github.com/Evan1238/Lirava/releases/latest">
      <img src="https://img.shields.io/badge/Windows-x64-0078D6?style=flat-square&logo=windows&logoColor=white" alt="Windows x64" />
    </a>
    <a href="https://github.com/Evan1238/Lirava/releases/latest">
      <img src="https://img.shields.io/badge/Linux-x64-FCC624?style=flat-square&logo=linux&logoColor=black" alt="Linux x64" />
    </a>
    <a href="LICENSE">
      <img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="MIT License" />
    </a>
  </p>
</div>

## Platform Downloads

Download the latest release packages from [GitHub Releases](https://github.com/Evan1238/Lirava/releases/latest).

| Platform | Package | Requirements | Notes |
| :--- | :--- | :--- | :--- |
| Android | [`Lirava-v2.1.0-release.apk`](https://github.com/Evan1238/Lirava/releases/latest) | Android 8.0+ (`minSdk 26`, `arm64-v8a` / `armeabi-v7a`) | Signed production APK with in-app GitHub Release updates |
| Windows x64 | [`Lirava-Desktop-v2.1.0-windows-x64.zip`](https://github.com/Evan1238/Lirava/releases/latest) | Windows 10/11 64-bit | Single `Lirava-Desktop.exe` using Edge WebView2 or default browser |
| Linux x64 | [`Lirava-Desktop-v2.1.0-linux-x64.tar.gz`](https://github.com/Evan1238/Lirava/releases/latest) | 64-bit Linux (`x86_64`) | Static `lirava-desktop` binary plus optional GTK3/WebKit2GTK window and `install-desktop.sh` |

## Desktop Preview

Captured from the Linux desktop build at `1440x900` in dark and light modes.

| Home (Dark) | Fullscreen Synced Lyrics |
| :---: | :---: |
| ![Lirava Desktop Home](docs/screenshots/desktop-home.png) | ![Lirava Desktop Synced Lyrics](docs/screenshots/desktop-lyrics.png) |

| Songs Library | Home (Light) |
| :---: | :---: |
| ![Lirava Desktop Songs Library](docs/screenshots/desktop-library.png) | ![Lirava Desktop Home Light](docs/screenshots/desktop-light.png) |

## Mobile Preview

Captured on a Pixel 4 emulator running Android 14 (`1080x2280`).

| Home | Now Playing | New Releases |
| :---: | :---: | :---: |
| ![Lirava Android Home](docs/screenshots/home.png) | ![Lirava Android Now Playing](docs/screenshots/player.png) | ![Lirava Android New Releases](docs/screenshots/new.png) |

| Library | Search | Settings & Audio DSP |
| :---: | :---: | :---: |
| ![Lirava Android Library](docs/screenshots/library.png) | ![Lirava Android Search](docs/screenshots/search.png) | ![Lirava Android Settings](docs/screenshots/settings.png) |

## Architecture

- **Android app (`app/`)**: Built with Kotlin, Jetpack Compose, Material 3, and AndroidX Media3 (`exoplayer`, `session`, `datasource-okhttp`). Audio processing runs on a custom Float32/24-bit/32-bit PCM `AudioProcessor` with a 10-band equalizer, SoundCheck normalization, stereo width, bass shelf, vocal attenuation, and USB DAC clock routing (`UsbDacController`). The Story Poster Studio uses ML Kit Selfie Segmentation and an OpenGL ES/EGL GPU compositor (`PosterVideoExporter`) to export PNGs and 1080p 30fps MP4 clips to Gallery.
- **Desktop app (`desktop/`)**: Written in Go 1.27 with the HTML/CSS/JS interface and SF/Inter/emoji fonts compiled directly into the executable via `go:embed`. It scans local `.flac`, `.alac`, `.wav`, `.mp3`, `.m4a`, `.aac`, `.ogg`, and `.opus` tags without external runtime dependencies, plays audio through WebAudio (with a 10-band EQ and center-vocal Sing attenuation) or optional `mpv` IPC, and resolves YouTube Music catalogs, Radio Paradise FLAC, JioSaavn 320k, Audius Hi-Fi, Archive FLAC, and LRCLIB synced lyrics.

## Lirava Link Sync

Phone and desktop pair directly over local Wi-Fi or USB ADB with no cloud relay:

1. **Discovery**: The desktop server listens on TCP port `48731` (HTTP and WebSocket) and broadcasts on UDP port `48732`. USB connections can reach it at `127.0.0.1:48731` over `adb reverse`.
2. **Pairing**: Scan the `lirava://pair` QR code from Android or enter the 6-digit PIN shown in Desktop Lirava Link to exchange an `X-Lirava-Token`.
3. **Sync and handoff**: Paired devices merge favorites and playlists, hand off playback at the exact track position between phone and desktop, control playback over WebSocket (`/ws`), stream desktop library tracks over HTTP Range (`/api/stream/:id`), and upload local audio files from phone into `~/Music/Lirava Sync`.

## Security and Privacy

- Spotify OAuth tokens, YouTube Music session cookies, Lirava Link pairing tokens, and add-on server credentials are encrypted on Android via `SecretVault` using Android Keystore `AES/GCM/NoPadding` (256-bit).
- `android:allowBackup="false"` excludes local databases and encrypted credentials from ADB and cloud backups.
- `network_security_config.xml` requires TLS for external streaming, metadata, lyrics, update, and login hosts while limiting plaintext HTTP/WebSocket traffic to LAN/USB Lirava Link pairing and user-configured OpenSubsonic servers. The embedded Google sign-in WebView blocks file access and mixed content and restricts navigation to allowlisted Google and YouTube HTTPS origins.
- The app includes no analytics SDKs or crash trackers, and stream resolver debug logs are gated behind `BuildConfig.DEBUG`.

See [SECURITY.md](SECURITY.md) for the security policy and vulnerability reporting instructions.

## Building from Source

### Android

Requirements: JDK 17 and Android SDK (`compileSdk 37.1`, `minSdk 26`).

```bash
git clone https://github.com/Evan1238/Lirava.git
cd Lirava
```

Set `sdk.dir` in `local.properties`, then run tests and build a debug APK:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

To build a signed release APK locally, place your keystore values (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) in an untracked `keystore.properties` file at the repository root and run:

```bash
./gradlew :app:assembleRelease
```

### Windows and Linux Desktop

Requirements: Go 1.27+ (and `gcc` with `gtk+-3.0` + `webkit2gtk-4.1` or `4.0` dev headers if building the optional Linux native window wrapper).

```bash
cd desktop
go test -count=1 ./...
bash packaging/build-all.sh
```

`packaging/build-all.sh` outputs `Lirava-Desktop-v2.1.0-linux-x64.tar.gz` and `Lirava-Desktop-v2.1.0-windows-x64.zip` inside `desktop/dist/`. To run directly from source in headless server mode:

```bash
cd desktop
go run ./cmd/lirava-desktop --headless
```

## License

Licensed under the [MIT License](LICENSE). Copyright (c) 2026 vanxx.
