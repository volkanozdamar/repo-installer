#!/bin/bash
set -euo pipefail

if [ "$#" -lt 4 ]; then
  echo "Usage: $0 <version> <arch> <binary-path> <output-dmg>" >&2
  exit 1
fi

VERSION="$1"
ARCH="$2"
BINARY_PATH="$3"
OUTPUT_DMG="$4"

if [ ! -f "$BINARY_PATH" ]; then
  echo "Error: Binary not found at $BINARY_PATH" >&2
  exit 1
fi

APP_NAME="Release Installer"
BUNDLE_ID="com.installer.release-installer"
WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/release-installer-dmg.XXXXXX")"
trap 'rm -rf "$WORK_DIR"' EXIT

DMG_ROOT="$WORK_DIR/dmg-root"
APP_BUNDLE="$DMG_ROOT/${APP_NAME}.app"
CONTENTS_DIR="$APP_BUNDLE/Contents"
MACOS_DIR="$CONTENTS_DIR/MacOS"

mkdir -p "$MACOS_DIR"

cp "$BINARY_PATH" "$MACOS_DIR/release-installer"
chmod +x "$MACOS_DIR/release-installer"

cat > "$MACOS_DIR/ReleaseInstallerLauncher" <<'EOF'
#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BINARY="$SCRIPT_DIR/release-installer"

if [ -t 0 ] || [ "$#" -gt 0 ]; then
  exec "$BINARY" "$@"
fi

ESCAPED_BIN="${BINARY//\\/\\\\}"
ESCAPED_BIN="${ESCAPED_BIN//\"/\\\"}"
/usr/bin/osascript \
  -e 'tell application "Terminal"' \
  -e '  activate' \
  -e "  do script \"\\\"$ESCAPED_BIN\\\"\"" \
  -e 'end tell'
EOF
chmod +x "$MACOS_DIR/ReleaseInstallerLauncher"

cat > "$CONTENTS_DIR/Info.plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleDevelopmentRegion</key>
  <string>tr</string>
  <key>CFBundleDisplayName</key>
  <string>${APP_NAME}</string>
  <key>CFBundleExecutable</key>
  <string>ReleaseInstallerLauncher</string>
  <key>CFBundleIdentifier</key>
  <string>${BUNDLE_ID}</string>
  <key>CFBundleInfoDictionaryVersion</key>
  <string>6.0</string>
  <key>CFBundleName</key>
  <string>${APP_NAME}</string>
  <key>CFBundlePackageType</key>
  <string>APPL</string>
  <key>CFBundleShortVersionString</key>
  <string>${VERSION}</string>
  <key>CFBundleVersion</key>
  <string>${VERSION}</string>
  <key>LSMinimumSystemVersion</key>
  <string>12.0</string>
  <key>NSHighResolutionCapable</key>
  <true/>
</dict>
</plist>
EOF

# Ad-hoc sign the app bundle so macOS accepts it cleanly locally
if command -v codesign >/dev/null 2>&1; then
  codesign --force --deep --sign - "$APP_BUNDLE" || true
fi

# Classic macOS drag-to-Applications symlink
ln -s /Applications "$DMG_ROOT/Applications"

mkdir -p "$(dirname "$OUTPUT_DMG")"
rm -f "$OUTPUT_DMG"

hdiutil create \
  -volname "${APP_NAME} ${VERSION} (${ARCH})" \
  -srcfolder "$DMG_ROOT" \
  -ov \
  -format UDZO \
  "$OUTPUT_DMG"

echo "Created macOS DMG: $OUTPUT_DMG"
