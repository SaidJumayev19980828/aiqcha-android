#!/usr/bin/env bash
# Installs the debug APK on the emulator, starts the app, and saves screenshots and the crash log to shots/.
set -u
mkdir -p shots
APK=$(ls apk/*.apk | head -1)
adb install -r -g "$APK"
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
adb logcat -c
adb shell am start -n com.aiqcha.bear/com.aiqcha.kid.MainActivity
for t in 5 15 30; do
  sleep $([ "$t" = 5 ] && echo 5 || echo 10)
  adb exec-out screencap -p > "shots/screen_${t}s.png"
done
# tap the middle of the screen (first language card / portal) and look again
adb shell input tap 700 540
sleep 8
adb exec-out screencap -p > shots/after_tap.png
adb logcat -d -b crash > shots/crash.txt
adb logcat -d | grep -iE "aiqcha|AndroidRuntime|FATAL" | tail -400 > shots/app_log.txt
exit 0
