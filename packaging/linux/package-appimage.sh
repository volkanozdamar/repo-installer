#!/bin/bash
set -euo pipefail

if [ "$#" -lt 3 ]; then
  echo "Usage: $0 <version> <binary-path> <output-appimage>" >&2
  exit 1
fi

VERSION="$1"
BINARY_PATH="$2"
OUTPUT_APPIMAGE="$3"

if [ ! -f "$BINARY_PATH" ]; then
  echo "Error: Binary not found at $BINARY_PATH" >&2
  exit 1
fi

APPIMAGETOOL="${APPIMAGETOOL:-$(command -v appimagetool || true)}"
if [ -z "$APPIMAGETOOL" ]; then
  echo "Error: appimagetool not found in PATH (or set APPIMAGETOOL env var)." >&2
  exit 1
fi

WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/release-installer-appimage.XXXXXX")"
trap 'rm -rf "$WORK_DIR"' EXIT

APPDIR="$WORK_DIR/ReleaseInstaller.AppDir"
mkdir -p "$APPDIR/usr/bin"

cp "$BINARY_PATH" "$APPDIR/usr/bin/release-installer"
chmod +x "$APPDIR/usr/bin/release-installer"

cat > "$APPDIR/AppRun" <<'EOF'
#!/bin/bash
set -euo pipefail
HERE="$(dirname "$(readlink -f "$0")")"
exec "$HERE/usr/bin/release-installer" "$@"
EOF
chmod +x "$APPDIR/AppRun"

cat > "$APPDIR/release-installer.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=Release Installer
Comment=GitHub and GitLab Release Installer & Updater (${VERSION})
Exec=release-installer
Icon=release-installer
Terminal=true
Categories=Utility;
EOF

cat > "$APPDIR/release-installer.svg" <<'EOF'
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 128 128">
  <rect width="128" height="128" rx="24" fill="#1e293b"/>
  <path d="M64 26v50m0 0l-20-20m20 20l20-20" stroke="#38bdf8" stroke-width="10" stroke-linecap="round" stroke-linejoin="round" fill="none"/>
  <path d="M28 96h72" stroke="#e2e8f0" stroke-width="10" stroke-linecap="round"/>
</svg>
EOF

mkdir -p "$(dirname "$OUTPUT_APPIMAGE")"
rm -f "$OUTPUT_APPIMAGE"

ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$APPIMAGETOOL" --no-appstream "$APPDIR" "$OUTPUT_APPIMAGE"
chmod +x "$OUTPUT_APPIMAGE"

echo "Created Linux AppImage: $OUTPUT_APPIMAGE"
