#!/usr/bin/env bash
set -euo pipefail

VERSION="${LIRAVA_VERSION:-2.3.0}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DESKTOP_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
DIST_DIR="$DESKTOP_DIR/dist"
STAGE_DIR="$(mktemp -d)"

cleanup() {
  rm -rf "$STAGE_DIR"
}
trap cleanup EXIT

mkdir -p "$DIST_DIR"

echo "==> Running Go unit tests..."
(cd "$DESKTOP_DIR" && go test ./...)

echo "==> Building Linux amd64 binary (lirava-desktop)..."
LINUX_STAGE="$STAGE_DIR/Lirava-Desktop-v${VERSION}-linux-x64"
mkdir -p "$LINUX_STAGE/assets"
(cd "$DESKTOP_DIR" && CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -trimpath -ldflags="-s -w" -o "$LINUX_STAGE/lirava-desktop" ./cmd/lirava-desktop)

WEBKIT_PKG=""
if pkg-config --exists gtk+-3.0 webkit2gtk-4.1 2>/dev/null; then
  WEBKIT_PKG="webkit2gtk-4.1"
elif pkg-config --exists gtk+-3.0 webkit2gtk-4.0 2>/dev/null; then
  WEBKIT_PKG="webkit2gtk-4.0"
fi

if [[ -n "$WEBKIT_PKG" ]] && command -v gcc >/dev/null 2>&1; then
  echo "==> Building native GTK3/WebKit2GTK window ($WEBKIT_PKG)..."
  gcc -O2 -Wall -Wextra \
    "$DESKTOP_DIR/native/linux/lirava_window.c" \
    -o "$LINUX_STAGE/lirava-window" \
    $(pkg-config --cflags --libs gtk+-3.0 "$WEBKIT_PKG")
else
  echo "==> Skipping lirava-window (GTK3/WebKit2GTK headers not detected; runtime will fallback to xdg-open)"
fi

if [[ -f "$DESKTOP_DIR/assets/lirava-icon.svg" ]]; then
  cp "$DESKTOP_DIR/assets/lirava-icon.svg" "$LINUX_STAGE/assets/lirava-icon.svg"
fi

cat > "$LINUX_STAGE/install-desktop.sh" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BIN_DIR="${HOME}/.local/bin"
APPS_DIR="${HOME}/.local/share/applications"
ICON_DIR="${HOME}/.local/share/icons/hicolor/scalable/apps"

mkdir -p "$BIN_DIR" "$APPS_DIR" "$ICON_DIR"
ln -sf "$APP_DIR/lirava-desktop" "$BIN_DIR/lirava-desktop"
if [[ -f "$APP_DIR/assets/lirava-icon.svg" ]]; then
  cp "$APP_DIR/assets/lirava-icon.svg" "$ICON_DIR/lirava-music.svg"
fi

cat > "$APPS_DIR/lirava-music.desktop" <<DESK
[Desktop Entry]
Name=Lirava Music
Comment=Hi-Res Local & Online Music Player with Android Lirava Link
Exec=${APP_DIR}/lirava-desktop
Icon=lirava-music
Terminal=false
Type=Application
Categories=AudioVideo;Audio;Music;Player;
StartupWMClass=Lirava Music
DESK

echo "Installed Lirava Desktop shortcut to $APPS_DIR/lirava-music.desktop"
EOF
chmod +x "$LINUX_STAGE/install-desktop.sh"

LINUX_ARCHIVE="$DIST_DIR/Lirava-Desktop-v${VERSION}-linux-x64.tar.gz"
tar -C "$STAGE_DIR" -czf "$LINUX_ARCHIVE" "Lirava-Desktop-v${VERSION}-linux-x64"
echo "==> Created $LINUX_ARCHIVE"

echo "==> Cross-compiling Windows amd64 binary (lirava-desktop.exe)..."
WIN_STAGE="$STAGE_DIR/Lirava-Desktop-v${VERSION}-windows-x64"
mkdir -p "$WIN_STAGE"
(cd "$DESKTOP_DIR" && CGO_ENABLED=0 GOOS=windows GOARCH=amd64 go build -trimpath -ldflags="-s -w -H=windowsgui" -o "$WIN_STAGE/Lirava-Desktop.exe" ./cmd/lirava-desktop)

cat > "$WIN_STAGE/README.txt" <<EOF
Lirava Desktop v${VERSION} (Windows x64)
========================================

Double-click Lirava-Desktop.exe to start Lirava Music.
It launches an embedded local server (port 48731) and opens a chromeless Microsoft Edge WebView2 app window (or your default browser if Edge is unavailable).

Android Lirava Link Sync:
- HTTP / WebSocket Port: 48731 (TCP)
- LAN Discovery Port: 48732 (UDP)
- Synced tracks folder: %USERPROFILE%\Music\Lirava Sync
EOF

WIN_ARCHIVE="$DIST_DIR/Lirava-Desktop-v${VERSION}-windows-x64.zip"
rm -f "$WIN_ARCHIVE"
if command -v zip >/dev/null 2>&1; then
  (cd "$STAGE_DIR" && zip -qr "$WIN_ARCHIVE" "Lirava-Desktop-v${VERSION}-windows-x64")
else
  python3 -c '
import os, sys, zipfile
src_root = sys.argv[1]
folder_name = sys.argv[2]
out_zip = sys.argv[3]
folder_path = os.path.join(src_root, folder_name)
with zipfile.ZipFile(out_zip, "w", zipfile.ZIP_DEFLATED) as zf:
    for root, _, files in os.walk(folder_path):
        for fn in files:
            full = os.path.join(root, fn)
            rel = os.path.relpath(full, src_root)
            zf.write(full, rel)
' "$STAGE_DIR" "Lirava-Desktop-v${VERSION}-windows-x64" "$WIN_ARCHIVE"
fi
echo "==> Created $WIN_ARCHIVE"
ls -lh "$LINUX_ARCHIVE" "$WIN_ARCHIVE"
