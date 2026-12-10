#!/usr/bin/env bash
# Record a worker's emulator screen to an mp4 (no audio).
#
#   record.sh <worker> <out.mp4> [seconds]
#
# screenrecord stops at 180 s, so longer takes are recorded in segments and joined.
# LF_BITRATE overrides the bit rate (default 2000000, about 15 MB per minute).
set -euo pipefail
. "$(dirname "$(readlink -f "$0")")/env.sh"

w=${1:?usage: record.sh <worker> <out.mp4> [seconds]}
out=${2:?output mp4}
secs=${3:-30}
serial=$(lf_serial "$w")
rate=${LF_BITRATE:-2000000}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

n=0; left=$secs
while [ "$left" -gt 0 ]; do
  part=$((left > 180 ? 180 : left))
  remote="/sdcard/lf-rec-$n.mp4"
  adb -s "$serial" shell screenrecord --bit-rate "$rate" --time-limit "$part" "$remote"
  adb -s "$serial" pull "$remote" "$tmp/$n.mp4" >/dev/null
  adb -s "$serial" shell rm -f "$remote"
  echo "file '$tmp/$n.mp4'" >>"$tmp/list"
  n=$((n + 1)); left=$((left - part))
done
mkdir -p "$(dirname "$out")"
if [ "$n" = 1 ]; then cp "$tmp/0.mp4" "$out"
else ffmpeg -v error -y -f concat -safe 0 -i "$tmp/list" -c copy "$out"
fi
ls -l "$out"
