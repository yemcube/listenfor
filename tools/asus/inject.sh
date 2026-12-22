#!/usr/bin/env bash
# Play a sound file into a worker's emulator microphone.
#
#   inject.sh <worker> <audio file> [gain_db]
#
# The sound goes through the emulator's own gRPC injectAudio (port = console port + 3000), so it
# reaches only that worker's guest. Returns when the file has been consumed; fails if nothing in
# the guest is recording.
set -euo pipefail
. "$(dirname "$(readlink -f "$0")")/env.sh"
here=$(dirname "$(readlink -f "$0")")

w=${1:?usage: inject.sh <worker> <file> [gain_db]}
file=${2:?usage: inject.sh <worker> <file> [gain_db]}
gain=${3:-0}
secs=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$file")
limit=$(awk -v s="$secs" 'BEGIN{printf "%d", s + 15}')
ffmpeg -v error -i "$file" -af "volume=${gain}dB" -ac 1 -ar 48000 -f s16le - |
  timeout "$limit" "$HOME/tools/lf-venv/bin/python" "$here/grpc_inject.py" "$(lf_grpc "$w")" || {
  rc=$?
  echo "inject.sh: injectAudio did not finish (exit $rc). Is anything in the guest recording on $w?" >&2
  exit "$rc"
}
