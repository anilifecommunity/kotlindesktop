#!/usr/bin/env bash
# Run under a fresh Xvfb display. The input AppImage and managed fixtures are read-only.
set -euo pipefail
[[ $(uname -sm) == "Linux x86_64" ]]
cd "$(dirname "$0")/.."
image=$(realpath "${1:-dist/AniLife-x86_64.AppImage}")
fixtures=$(realpath "${ANILIFE_LINUX_FIXTURES:-app/build/linux-fixtures}")
test -x "$image"
test -x "$fixtures/ffmpeg/ffmpeg"
test -s "$fixtures/mpv/libmpv.so.2"
test -x "$fixtures/bin/yt-dlp"

profile=$(mktemp -d /tmp/anilife-smoke.XXXXXXXX)
cleanup() {
    if [[ -n ${pid:-} ]]; then
        kill "$pid" 2>/dev/null || true
        wait "$pid" 2>/dev/null || true
    fi
    rm -rf -- "$profile"
}
trap cleanup EXIT

mkdir -p "$profile/.anilife"
ln -s "$fixtures" "$profile/.anilife/runtime"
# Test a copy. Even the staging hard link must never reference a user's live install.
cp -- "$image" "$profile/AniLife.AppImage"
chmod +x "$profile/AniLife.AppImage"
"$fixtures/ffmpeg/ffmpeg" -nostdin -hide_banner -loglevel error \
    -f lavfi -i testsrc2=size=320x180:rate=24 -f lavfi -i anullsrc=r=48000:cl=stereo \
    -t 8 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac "$profile/sample.mp4"

unset APPDATA LOCALAPPDATA ANILIFE_MPV_LIBRARY ANILIFE_SKIP_SETUP ANILIFE_GLASS_SHOWCASE
export JAVA_TOOL_OPTIONS="-Duser.home=$profile -Danilife.appImageSmoke=true"
export ANILIFE_ALLOW_MULTIPLE=1
timeout -k 10s 100s "$profile/AniLife.AppImage" --appimage-extract-and-run >"$profile/run.log" 2>&1 &
pid=$!
visible=false
while kill -0 "$pid" 2>/dev/null; do
    if xdotool search --onlyvisible --name '^AniLife$' >/dev/null; then
        visible=true
        break
    fi
    sleep 0.1
done
status=0
wait "$pid" || status=$?
pid=
cat "$profile/run.log"
[[ $status == 0 && $visible == true ]]
grep -Fxq 'AniLife smoke: staging ready' "$profile/run.log"
grep -Fxq 'AniLife smoke: playback ready' "$profile/run.log"
if compgen -G "$profile/.anilife-update-*" >/dev/null; then
    echo 'The AppImage updater left a staging directory behind.' >&2
    exit 1
fi
