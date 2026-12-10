#!/usr/bin/env bash
# CPU time of a listening app on a worker emulator.
# W1's script (claude/m6-reliability-e2280d), plus VISIBLE=1 to leave the listening screen up and a
# count of the frames the app drew during the window.
#   measure.sh <worker> <debug.apk> <apk-to-measure> <label> [seconds]
# NOISE=<file longer than the window> plays that into the microphone meanwhile; without it the input is silent.
# The debug apk seeds two taught sounds (it needs run-as); the measured apk is installed over it.
set -euo pipefail
root=$(git -C "$(dirname "$(readlink -f "$0")")" rev-parse --show-toplevel)
. "$root/tools/asus/env.sh"
w=$1 debug=$2 apk=$3 label=$4 secs=${5:-180}
export ANDROID_SERIAL=$(lf_serial "$w")
s=$HOME/lf-evidence/sounds
adb root >/dev/null; adb wait-for-device
adb uninstall "$LF_PKG" >/dev/null 2>&1 || true
adb install -g "$debug" >/dev/null
"$root/tools/asus/seed-profile.sh" "$w" knock "$s"/teach_knock_{1,2,3}.wav chime "$s"/teach_chime_{1,2,3}.wav >/dev/null 2>&1
adb install -r -g "$apk" >/dev/null
adb shell cmd package compile -m speed -f "$LF_PKG" >/dev/null
adb shell am start -W -n "$LF_PKG"/.MainActivity >/dev/null
sleep 6
"$root/tools/asus/ui.py" "$w" tap "Start listening" >/dev/null
sleep 5
if [ -n "${VISIBLE:-}" ]; then
  adb shell svc power stayon true
else
  adb shell input keyevent KEYCODE_HOME
fi
sleep 40
pid=$(adb shell pidof "$LF_PKG")
ticks() { adb shell "cat /proc/$pid/stat" | sed 's/.*) //' | awk '{print $12 + $13}'; }
threads() { adb shell "for t in /proc/$pid/task/*; do cat \$t/stat; done" | sed 's/^[0-9]* (\(.*\)) /\1|/' | awk -F'|' '{split($2,f," "); n[$1]+=f[12]+f[13]} END {for (k in n) print n[k] "\t" k}'; }
# The emulator's microphone can run fast, which inflates CPU: count the frames the guest actually captured.
noise=
if [ -n "${NOISE:-}" ]; then
  "$root/tools/asus/inject.sh" "$w" "$NOISE" >/dev/null 2>&1 &
  noise=$!
  sleep 3
fi
frames() { adb shell dumpsys media.audio_flinger | awk '/^ *Frames read:/{n+=$3} END{print n+0}'; }
adb shell dumpsys gfxinfo "$LF_PKG" reset >/dev/null
threads | sort -k2 >${TMPDIR:-/tmp}/lf-threads-a.$$
f0=$(frames)
a=$(ticks); t0=$(date +%s.%N)
sleep "$secs"
b=$(ticks); t1=$(date +%s.%N)
f1=$(frames)
if [ -n "$noise" ]; then
  kill -0 "$noise" 2>/dev/null || echo "  warning: the noise stopped before the window ended"
  pkill -P "$noise" 2>/dev/null || true; kill "$noise" 2>/dev/null || true
fi
threads | sort -k2 >${TMPDIR:-/tmp}/lf-threads-b.$$
drawn=$(adb shell dumpsys gfxinfo "$LF_PKG" | awk -F': ' '/^Total frames rendered/{print $2; exit}')
running=$(adb shell dumpsys activity services "$LF_PKG"/.SessionService | grep -c isForeground=true || true)
awk -v f0="$f0" -v f1="$f1" -v a="$a" -v b="$b" -v t0="$t0" -v t1="$t1" -v l="$label" -v r="$running" 'BEGIN {
  s = (b - a) / 100; w = t1 - t0
  printf "%s: %.2f CPU s in %.1f s = %.0f CPU s per listening hour (service foreground: %s, audio %.2fx real time)\n", l, s, w, 3600 * s / w, r, (f1 - f0) / 48000 / w }'
echo "  frames drawn: $drawn"
echo "  busiest threads (CPU s over the window):"
join -t "$(printf '\t')" -1 2 -2 2 <(sed 's/ /_/g' ${TMPDIR:-/tmp}/lf-threads-a.$$ | sort -k2) <(sed 's/ /_/g' ${TMPDIR:-/tmp}/lf-threads-b.$$ | sort -k2) |
  awk -F'\t' '$3-$2>0 {printf "    %7.2f  %s\n", ($3-$2)/100, $1}' | sort -rn | head -8
rm -f ${TMPDIR:-/tmp}/lf-threads-?.$$
adb shell am force-stop "$LF_PKG"
