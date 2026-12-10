#!/usr/bin/env bash
# 50,000 random events per seed. Stops at the first crash or ANR, so a finished run had none.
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
# The screenshot editor crashes on its own under random input and ends the run.
adb shell pm disable-user --user 0 com.google.android.markup >/dev/null
for seed in "$@"; do
  adb shell rm -rf /data/data/com.littyl.listenfor/files/crashes
  adb logcat -c
  adb logcat -v time > ~/lf-evidence/w1-monkey-$label-$seed.log &
  cat_pid=$!
  start=$(date +%s)
  adb shell monkey -p com.littyl.listenfor -s "$seed" --throttle 15 --pct-syskeys 0 --pct-appswitch 3 \
    --monitor-native-crashes -v 50000 > ~/lf-evidence/w1-monkey-$label-$seed.txt 2>&1
  code=$?
  kill $cat_pid 2>/dev/null
  log=~/lf-evidence/w1-monkey-$label-$seed.log
  printf '%s seed=%s exit=%s events=%s seconds=%s java_crashes=%s native_crashes=%s anrs=%s stalls=%s app_strictmode=%s leaks=%s reports=%s\n' \
    "$label" "$seed" "$code" "$(grep -oE 'Events injected: [0-9]+' ~/lf-evidence/w1-monkey-$label-$seed.txt | grep -oE '[0-9]+')" "$(($(date +%s) - start))" \
    "$(grep -c 'FATAL EXCEPTION' $log)" "$(grep -c 'Fatal signal' $log)" "$(grep -c 'ANR in com.littyl' $log)" \
    "$(grep -c 'main thread stalled' $log)" "$(python3 $out/strictmode.py $log --count)" \
    "$(grep -cE '[1-9][0-9]* APPLICATION LEAKS' $log)" "$(adb shell ls /data/data/com.littyl.listenfor/files/crashes 2>/dev/null | grep -cv events.log)"
done
adb shell cmd statusbar send-disable-flag none
adb shell pm enable com.google.android.markup >/dev/null
