#!/usr/bin/env bash
# The audit's background cases against the installed build. Needs two taught sounds and animations off.
#   run.sh <worker> > results.txt
cd "$(git -C "$(dirname "$(readlink -f "$0")")" rev-parse --show-toplevel)" || exit 1
. tools/asus/env.sh
w=$1
export ANDROID_SERIAL=$(lf_serial "$w")
adb root >/dev/null; adb wait-for-device
case_() { tools/asus/survival.sh "$w" "$@"; }

case_ "incoming call rings 8 s, never answered" \
  'adb emu gsm call 5551234; sleep 4; echo during:; adb shell dumpsys notification --noredact | grep -E "android.title=" | grep -iE "pause|listen|hear"; sleep 4; adb emu gsm cancel 5551234'
case_ "call answered, then ended" \
  'adb emu gsm call 5551234; sleep 3; adb shell input keyevent KEYCODE_CALL; sleep 8; adb shell input keyevent KEYCODE_ENDCALL; adb emu gsm cancel 5551234' 'adb shell input keyevent KEYCODE_HOME'
case_ "second recorder VOICE_COMMUNICATION 8 s" "tools/asus/other-recorder.sh $w 7 8"
case_ "second recorder MIC 8 s" "tools/asus/other-recorder.sh $w 1 8"
case_ "process killed (kill -9)" 'adb shell "kill -9 \$(pidof com.littyl.listenfor)"'
case_ "screen off 60 s" 'adb shell input keyevent KEYCODE_SLEEP; sleep 60' 'adb shell input keyevent KEYCODE_WAKEUP'
case_ "deep Doze forced" 'adb shell input keyevent KEYCODE_SLEEP; adb shell dumpsys battery unplug; adb shell dumpsys deviceidle force-idle deep' \
  'adb shell dumpsys deviceidle unforce; adb shell dumpsys battery reset; adb shell input keyevent KEYCODE_WAKEUP'
case_ "standby bucket restricted" 'adb shell input keyevent KEYCODE_HOME; adb shell am set-standby-bucket com.littyl.listenfor restricted' \
  'adb shell am set-standby-bucket com.littyl.listenfor active'
case_ "battery saver" 'adb shell dumpsys battery unplug; adb shell settings put global low_power 1' \
  'adb shell settings put global low_power 0; adb shell dumpsys battery reset'
case_ "am kill, trim memory, recents swipe" \
  'adb shell input keyevent KEYCODE_HOME; adb shell am kill com.littyl.listenfor; adb shell am send-trim-memory com.littyl.listenfor RUNNING_CRITICAL; adb shell input keyevent KEYCODE_APP_SWITCH; sleep 2; adb shell input swipe 540 1400 540 100 150; adb shell input keyevent KEYCODE_HOME'
case_ "storage filled to the last byte" \
  'adb shell input keyevent KEYCODE_HOME; adb shell "f=\$(df -k /data | tail -1 | awk \"{print \\\$4}\"); fallocate -l \$((f))K /data/local/tmp/lf-fill; dd if=/dev/zero of=/data/local/tmp/lf-fill2 bs=4096 2>/dev/null; df -k /data | tail -1"; sleep 40' \
  'adb shell rm -f /data/local/tmp/lf-fill /data/local/tmp/lf-fill2'
case_ "microphone permission revoked" 'adb shell pm revoke com.littyl.listenfor android.permission.RECORD_AUDIO' \
  'adb shell pm grant com.littyl.listenfor android.permission.RECORD_AUDIO'
case_ "notifications turned off (appop)" 'adb shell appops set com.littyl.listenfor POST_NOTIFICATION ignore; adb shell am start -n com.littyl.listenfor/.MainActivity' \
  'adb shell appops set com.littyl.listenfor POST_NOTIFICATION allow'
echo "== crash reports on the phone"; adb shell ls /data/data/com.littyl.listenfor/files/crashes
adb shell cat /data/data/com.littyl.listenfor/files/crashes/events.log
