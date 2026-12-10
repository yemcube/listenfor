#!/usr/bin/env bash
# CPU of the listening app over a window, with a check that audio is arriving at real-time speed.
#   cpu.sh <worker> [seconds]      the app must already be listening
. "$(dirname "$(readlink -f "$0")")/env.sh"
export ANDROID_SERIAL=$(lf_serial "${1:?usage: cpu.sh <worker> [seconds]}")
secs=${2:-60}
pid=$(adb shell pidof "$LF_PKG" | tr -d '\r')
ticks() { adb shell cat "/proc/$pid/stat" | awk '{print $14+$15}'; }
rows() { adb shell "run-as $LF_PKG sh -c 'cat files/field-test/session-*.jsonl'" | grep -c '"motion"'; }
a=$(ticks); r1=$(rows); t1=$(date +%s.%N)
sleep "$secs"
b=$(ticks); r2=$(rows); t2=$(date +%s.%N)
# One motion row covers 50 ms of audio, so 20 rows per second is real time.
awk -v a="$a" -v b="$b" -v r1="$r1" -v r2="$r2" -v t1="$t1" -v t2="$t2" 'BEGIN {
  s = t2 - t1; printf "cpu %.1f%% of one core, audio %.2fx real time, over %.0f s\n", (b - a) / s, (r2 - r1) / 20 / s, s }'
