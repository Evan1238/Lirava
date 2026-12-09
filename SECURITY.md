# Security Policy

## Credential Storage & Encryption

- Spotify OAuth access tokens, YouTube Music session cookies, Lirava Link desktop pairing tokens, and add-on configuration payloads (including self-hosted server credentials) are encrypted at rest via `SecretVault` (`AES/GCM/NoPadding`, 256-bit key stored in `AndroidKeyStore`).
- `android:allowBackup` is explicitly set to `false` in `AndroidManifest.xml` so encrypted preferences and cookies are excluded from ADB and cloud device backups.

## Network & WebView Hardening

- External streaming, lyrics, catalog metadata, GitHub release update checks, and login domains enforce strict TLS (`cleartextTrafficPermitted="false"`) in `res/xml/network_security_config.xml`.
- Plaintext HTTP/WebSocket traffic is limited to explicit local LAN / USB ADB Lirava Link pairing and self-hosted LAN OpenSubsonic servers.
- The embedded YouTube Music sign-in WebView disables local file/content URI access, blocks mixed HTTP/HTTPS content, restricts navigation to allowlisted Google and YouTube authentication HTTPS domains, and clears session state cleanly on close.

## In-App Update Verification

- In-app update checks query the public GitHub Releases API (`https://api.github.com/repos/Evan1238/Lirava/releases/latest`), ignore draft and pre-release tags, require HTTPS links under `github.com` or `githubusercontent.com`, and verify APK updates through Android's standard package installer signature check.

## Reporting a Vulnerability

If you discover a security or privacy issue, please open a private security advisory on GitHub rather than filing a public issue with exploit details.
