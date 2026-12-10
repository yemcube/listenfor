#!/usr/bin/env bash
# Shut down a worker's emulator (and any virtual audio devices an older emu-start.sh left).
#
#   emu-stop.sh <worker>
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
. "$here/env.sh"

w=${1:?usage: emu-stop.sh <worker>}
serial=$(lf_serial "$w")
dir="$XDG_RUNTIME_DIR/lf/$w"
adb -s "$serial" emu kill >/dev/null 2>&1 || true
if [ -f "$dir/emulator.pid" ]; then
  pid=$(cat "$dir/emulator.pid")
  for _ in $(seq 1 30); do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
  # Still there: end the whole process group we started with setsid.
  kill -0 "$pid" 2>/dev/null && kill -- "-$pid" 2>/dev/null || true
  rm -f "$dir/emulator.pid"
fi
"$here/audio.sh" down "$w"
echo "$serial stopped"
