#!/usr/bin/env bash
# Monkey runs restricted to the app, with crashes, ANRs and StrictMode lines kept per seed.
#   monkey.sh <worker> <out dir> [events] [seed...]
set -uo pipefail
. "$(dirname "$(readlink -f "$0")")/env.sh"
w=$1; out=$2; events=${3:-20000}; shift $(( $# < 3 ? $# : 3 ))
export ANDROID_SERIAL=$(lf_serial "$w")
mkdir -p "$out"
for seed in "${@:-1 2 3}"; do
  adb logcat -c
  adb shell monkey -p "$LF_PKG" -s "$seed" --throttle 15 --pct-syskeys 0 --monitor-native-crashes -v "$events" >"$out/monkey-$seed.log" 2>&1
  adb logcat -d >"$out/logcat-$seed.txt"
  echo "seed $seed: $(grep -oE 'Events injected: [0-9]+' "$out/monkey-$seed.log" | tail -1)" \
    "crashes=$(grep -c '// CRASH:' "$out/monkey-$seed.log") anrs=$(grep -c '// NOT RESPONDING' "$out/monkey-$seed.log")" \
    "fatal=$(grep -c 'FATAL EXCEPTION' "$out/logcat-$seed.txt") strictmode=$(grep -c 'StrictMode policy violation' "$out/logcat-$seed.txt")"
done
