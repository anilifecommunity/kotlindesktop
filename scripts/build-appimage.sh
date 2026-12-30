#!/usr/bin/env bash
# Run after :app:createDistributable on Linux x86-64.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ $(uname -sm) == "Linux x86_64" ]]
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
image="$PWD/dist/AniLife-x86_64.AppImage"
mkdir -p dist "$work/AppDir/usr"
launcher=$(find app/build/compose/binaries/main/app -mindepth 3 -maxdepth 3 -type f -ipath '*/bin/anilife' -print -quit)
[[ -n "$launcher" && -x "$launcher" ]]
cp -a "$(dirname "$(dirname "$launcher")")/." "$work/AppDir/usr/"
cp app/src/main/resources/anilife-256.png "$work/AppDir/AniLife.png"
cd "$work"
cat >AppDir/AniLife.desktop <<'DESKTOP'
[Desktop Entry]
Type=Application
Name=AniLife
Exec=AniLife
Icon=AniLife
Terminal=false
Categories=AudioVideo;Video;
DESKTOP
# Keep APPIMAGE, APPDIR and the jpackage launcher intact for safe in-place updates.
cat >AppDir/AppRun <<'LAUNCH'
#!/bin/sh
set -eu
# XWayland tilers may not reparent Java windows. Set the AWT hint before the JVM
# starts, only on known tilers, and keep any explicit user configuration.
if [ -z "${_JAVA_AWT_WM_NONREPARENTING+x}" ]; then
    case "${XDG_CURRENT_DESKTOP:-}:${XDG_SESSION_DESKTOP:-}:${DESKTOP_SESSION:-}" in
        *Hyprland*|*hyprland*|*sway*|*Sway*|*niri*|*bspwm*|*qtile*|*xmonad*)
            export _JAVA_AWT_WM_NONREPARENTING=1 ;;
    esac
    if [ -n "${HYPRLAND_INSTANCE_SIGNATURE:-}${SWAYSOCK:-}" ]; then
        export _JAVA_AWT_WM_NONREPARENTING=1
    fi
fi
exec "$APPDIR/usr/bin/AniLife" "$@"
LAUNCH
if [[ ! -x AppDir/usr/bin/AniLife ]]; then
    ln -s "$(basename "$launcher")" AppDir/usr/bin/AniLife
fi
chmod +x AppDir/AppRun
download() {
    curl -fsSL --retry 3 --proto '=https' --max-time 180 "$1" -o "$2"
    printf '%s  %s\n' "$3" "$2" | sha256sum -c -
}
download https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-x86_64.AppImage \
    appimagetool e8c1169c4af66c3184d7ee110713d4be04befe671fa358e2c1591ee840553b03
download https://github.com/AppImage/type2-runtime/releases/download/continuous/runtime-x86_64 \
    runtime 617aa77314d57c8b8e4fae9c3f0b35af7b30d5529cb69e98f64f92510ed98a46
chmod +x appimagetool runtime
ARCH=x86_64 ./appimagetool --appimage-extract-and-run --runtime-file "$work/runtime" AppDir "$image"
chmod +x "$image"
"$image" --appimage-extract >/dev/null
test -x squashfs-root/AppRun
test -x squashfs-root/usr/bin/AniLife
test -f squashfs-root/usr/lib/runtime/lib/server/libjvm.so
sha256sum "$image"
