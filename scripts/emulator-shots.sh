#!/usr/bin/env bash
# Installs the debug APK on the emulator, walks language -> glade -> games portal -> back -> chat,
# and saves screenshots and logs to shots/. Coordinates are for pixel_6 in landscape (2400x1080).
set -u
mkdir -p shots
APK=$(ls apk/*.apk | head -1)
adb install -r -g "$APK"
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put global hide_error_dialogs 1
sleep 45   # let the freshly booted system settle before the app starts
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
adb logcat -c
shot() { adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1; sleep 1; adb exec-out screencap -p > "shots/$1.png"; }

adb shell am start -n com.aiqcha.bear/com.aiqcha.kid.MainActivity
sleep 12; shot 01_language
adb shell input tap 1980 556          # Русский
sleep 10; shot 02_glade
sleep 8;  shot 03_glade_later
adb shell input swipe 2360 44 2360 44 1500   # long press on the parents corner
sleep 6;  shot 03b_parents
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap 348 508           # games portal
sleep 8;  shot 04_games
adb shell input keyevent KEYCODE_BACK
sleep 5;  shot 05_after_back
adb shell input keyevent KEYCODE_BACK  # second back on the glade must keep the app open
sleep 3
adb shell input tap 1200 820          # tap the bear -> chat
sleep 12; shot 06_chat
sleep 15; shot 07_chat_later

adb logcat -d -b crash > shots/crash.txt
adb logcat -d | grep -E " (E|W) .*(aiqcha|AndroidRuntime)|com\.aiqcha" | grep -v AppsFilter | tail -300 > shots/app_log.txt
exit 0
