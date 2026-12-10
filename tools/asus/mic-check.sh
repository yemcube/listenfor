#!/usr/bin/env bash
# Inject a knock over gRPC while the app records, and report whether the app heard it.
#   mic-check.sh <worker> [wav]    exit 0 if the app's peak is above -40 dBFS
. "$(dirname "$(readlink -f "$0")")/env.sh"
here=$(dirname "$(readlink -f "$0")")
w=${1:?usage: mic-check.sh <worker> [wav]}
wav=${2:-$HOME/lf-evidence/sounds/knock.wav}
out=$(mktemp)
timeout 60 "$here/mic-probe.sh" "$w" 10 >"$out" 2>&1 &
probe=$!
timeout 5 tail -f /dev/null
"$here/inject.sh" "$w" "$wav" >/dev/null 2>&1
wait "$probe"
peak=$(sed -n 's/^probe: max peak \(-\?[0-9.]*\) dBFS.*/\1/p' "$out")
echo "app max peak: ${peak:-none} dBFS"
awk -v p="${peak:--999}" 'BEGIN{exit !(p > -40)}'
