#!/usr/bin/env bash
# Rebuilds an AppImage with the current static runtime (no libfuse2 needed) and delta-update info.
# Usage: repack-appimage.sh <file.AppImage>
set -euo pipefail

file="$(realpath "$1")"
root="$(cd "$(dirname "$0")/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

curl -fsSL -o "$work/appimagetool" \
  https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-x86_64.AppImage
chmod +x "$work/appimagetool" "$file"

cd "$work"
"$file" --appimage-extract >/dev/null
app="$work/squashfs-root"
# One desktop file, named after the app ID as the AppStream data expects.
desktop="$(find "$app/usr/share/applications" -name '*.desktop' | head -n 1)"
mkdir -p "$app/usr/share/metainfo"
cp -L "$desktop" "$work/dev.stow.desktop.desktop"
rm -f "$app"/*.desktop "$app"/usr/share/applications/*.desktop
cp "$work/dev.stow.desktop.desktop" "$app/usr/share/applications/"
cp "$work/dev.stow.desktop.desktop" "$app/"
cp "$root/desktop-app/src-tauri/linux/dev.stow.desktop.appdata.xml" "$app/usr/share/metainfo/"
chmod -R a+rX "$app"

cd "$(dirname "$file")"
ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$work/appimagetool" \
  -u "gh-releases-zsync|the-geeky-couldron|stow|latest|Stow-*-x86_64.AppImage.zsync" \
  "$app" "$(basename "$file")"
