#!/usr/bin/env bash
# 50,000 random events per seed. Random input also crashes system apps (screenshot, keyboard), so the monkey
# carries on past crashes and the app's own are counted apart from everyone else's.
#   run.sh <worker> <apk> <label> <seed>...
cd "$(git -C "$(dirname "$(readlink -f "$0")")" rev-parse --show-toplevel)" || exit 1
. tools/asus/env.sh
w=$1 apk=$2 label=$3; shift 3
export ANDROID_SERIAL=$(lf_serial "$w")
out=review/M6/W1/monkey
adb root >/dev/null; adb wait-for-device
adb uninstall com.littyl.listenfor >/dev/null 2>&1
adb install -g "$(ls -d app/build/outputs/apk/debug/app-debug.apk)" >/dev/null
tools/asus/seed-profile.sh "$w" knock ~/lf-evidence/sounds/teach_knock_{1,2,3}.wav chime ~/lf-evidence/sounds/teach_chime_{1,2,3}.wav >/dev/null 2>&1
adb install -r -g "$apk" >/dev/null
# Keep the random taps out of the quick settings, which would switch the emulator's radios off.
adb shell cmd statusbar send-disable-flag statusbar-expansion
for seed in "$@"; do
  adb shell rm -rf /data/data/com.littyl.listenfor/files/crashes
  adb logcat -c
  adb logcat -v time > ~/lf-evidence/w1-monkey-$label-$seed.log &
  cat_pid=$!
  start=$(date +%s)
  adb shell monkey -p com.littyl.listenfor -s "$seed" --throttle 15 --pct-syskeys 0 --pct-appswitch 3 \
    --monitor-native-crashes --ignore-crashes --ignore-native-crashes --ignore-timeouts -v 50000 > ~/lf-evidence/w1-monkey-$label-$seed.txt 2>&1
  code=$?
  kill $cat_pid 2>/dev/null
  log=~/lf-evidence/w1-monkey-$label-$seed.log
  txt=~/lf-evidence/w1-monkey-$label-$seed.txt
  printf '%s seed=%s exit=%s events=%s seconds=%s java_crashes=%s native_crashes=%s anrs=%s stalls=%s app_strictmode=%s leaks=%s reports=%s other_process_crashes=%s\n' \
    "$label" "$seed" "$code" "$(grep -oE 'Events injected: [0-9]+' $txt | grep -oE '[0-9]+')" "$(($(date +%s) - start))" \
    "$(grep -c 'Process: com.littyl.listenfor' $log)" "$(grep -cE 'Fatal signal.*listenfor' $log)" "$(grep -c 'ANR in com.littyl' $log)" \
    "$(grep -c 'main thread stalled' $log)" "$(python3 $out/strictmode.py $log --count)" \
    "$(grep -cE '[1-9][0-9]* APPLICATION LEAKS' $log)" "$(adb shell ls /data/data/com.littyl.listenfor/files/crashes 2>/dev/null | grep -cv events.log)" \
    "$(grep -E '// CRASH: ' $txt | grep -vc 'CRASH: com.littyl')"
  grep -E '// CRASH: ' $txt | sed -E 's/.*CRASH: ([^ ]+).*/    \1/' | sort | uniq -c
done
adb shell cmd statusbar send-disable-flag none
