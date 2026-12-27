#!/usr/bin/env bash
# CI only. Run in a fresh Xvfb session so a pre-existing window cannot pass this check.
set -euo pipefail
cd "$(dirname "$0")/.."
test -n "$ANILIFE_LINUX_FIXTURES"
profile=$(mktemp -d)
mkdir -p "$profile/.anilife"
ln -s "$ANILIFE_LINUX_FIXTURES" "$profile/.anilife/runtime"
export JAVA_TOOL_OPTIONS="-Duser.home=$profile"
export ANILIFE_ALLOW_MULTIPLE=1
./dist/AniLife-x86_64.AppImage --appimage-extract-and-run &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
timeout 60 xdotool search --sync --onlyvisible --name '^AniLife$'
sleep 5
kill -0 "$pid"
xdotool search --onlyvisible --name '^AniLife$'
