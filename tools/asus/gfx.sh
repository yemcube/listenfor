#!/usr/bin/env bash
# Frame timing for whatever a command does on screen.
#   gfx.sh <worker> <label> <out.txt> -- <command...>
# Resets gfxinfo, runs the command, saves the full dump to out.txt and prints one summary line.
set -euo pipefail
. "$(dirname "$(readlink -f "$0")")/env.sh"
w=$1; label=$2; out=$3; shift 4
serial=$(lf_serial "$w")
adb -s "$serial" shell dumpsys gfxinfo "$LF_PKG" reset >/dev/null
"$@" >/dev/null 2>&1 || true
sleep 1
adb -s "$serial" shell dumpsys gfxinfo "$LF_PKG" framestats >"$out"
awk -v l="$label" -F': ' '
  /^Total frames rendered/ && !f { f=$2 }
  /^Janky frames:/ && !j { j=$2 }
  /^50th percentile/ && !p50 { p50=$2 }
  /^90th percentile/ && !p90 { p90=$2 }
  /^99th percentile/ && !p99 { p99=$2 }
  END { printf "%s | frames %s | janky %s | p50 %s | p90 %s | p99 %s\n", l, f, j, p50, p90, p99 }' "$out"
