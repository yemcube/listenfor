#!/usr/bin/env bash
# Prove two workers' microphones are separate: record on both, inject into one.
#
#   isolation-test.sh <a> <b> <wav>      both emulators booted, debug + androidTest APKs installed
#
# Expects the injected sound on the target's own mic and silence on the other one, both ways.
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
. "$here/env.sh"

a=${1:?usage: isolation-test.sh <a> <b> <wav>}
b=${2:?}
wav=${3:?}
tmp=$(mktemp -d)
fail=0

for target in "$a" "$b"; do
  for w in "$a" "$b"; do "$here/mic-probe.sh" "$w" 12 >"$tmp/$w.txt" & done
  for w in "$a" "$b"; do
    for _ in $(seq 1 300); do grep -q "probe: recording" "$tmp/$w.txt" && break; sleep 0.1; done
  done
  sleep 3   # "recording" is printed a little before the guest is actually reading
  "$here/inject.sh" "$target" "$wav" || { echo "inject into $target failed (exit $?)"; fail=1; }
  wait
  for w in "$a" "$b"; do
    peak=$(sed -n 's/^probe: max peak \(.*\) dBFS/\1/p' "$tmp/$w.txt")
    [ -n "$peak" ] || { echo "no reading from $w" >&2; cat "$tmp/$w.txt" >&2; exit 1; }
    if [ "$w" = "$target" ]; then
      want="signal"; ok=$(awk -v p="$peak" 'BEGIN { print (p > -40) }')
    else
      want="silence"; ok=$(awk -v p="$peak" 'BEGIN { print (p < -70) }')
    fi
    [ "$ok" = 1 ] && verdict=PASS || { verdict=FAIL; fail=1; }
    echo "inject into $target, record on $w: max peak $peak dBFS (expect $want) $verdict"
  done
done
exit $fail
