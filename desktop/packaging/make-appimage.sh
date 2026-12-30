#!/usr/bin/env bash
# 把 Compose createDistributable 的便携目录打成 AppImage（x86_64）。
# 用法：make-appimage.sh <DSH-Desktop 目录> <版本> <输出 .AppImage>
set -euo pipefail
SRC="$1"; V="$2"; OUT="$3"
WORK=$(mktemp -d)
APPDIR="$WORK/DSH-Desktop.AppDir"
mkdir -p "$APPDIR/usr/lib"
cp -a "$SRC" "$APPDIR/usr/lib/DSH-Desktop"
cat > "$APPDIR/AppRun" <<'RUN'
#!/bin/sh
HERE="$(dirname "$(readlink -f "$0")")"
exec "$HERE/usr/lib/DSH-Desktop/bin/DSH-Desktop" "$@"
RUN
chmod +x "$APPDIR/AppRun"
cat > "$APPDIR/dsh-desktop.desktop" <<DESK
[Desktop Entry]
Type=Application
Name=DSH Desktop
Name[zh_CN]=DSH 桌面版
Comment=DSH desktop client
Exec=AppRun %U
Icon=dsh-desktop
Categories=Development;
Terminal=false
X-AppImage-Version=$V
DESK
cp "$(dirname "$0")/../icons/dsh.png" "$APPDIR/dsh-desktop.png"
TOOL="$WORK/appimagetool"
curl -fsSL -o "$TOOL" https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-x86_64.AppImage
chmod +x "$TOOL"
ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$TOOL" --no-appstream "$APPDIR" "$OUT"
rm -rf "$WORK"
ls -la "$OUT"
