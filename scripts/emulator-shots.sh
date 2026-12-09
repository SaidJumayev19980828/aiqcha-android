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
adb shell input keyevent KEYCODE_BACK  # back to the glade
sleep 4
adb shell input tap 2050 508          # "why" portal
sleep 10; shot 08_why_tiles
adb shell input tap 288 454           # first picture-question: the sun story
sleep 10; shot 09_why_story
sleep 12; shot 10_why_story_later
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap 2050 508          # "why" again: a tile the app has no story for comes from the server
sleep 10
adb shell input tap 2112 454          # fourth picture-question
sleep 25; shot 11_why_second

adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap 348 508           # games portal -> game picker
sleep 8;  shot 12_games_picker
adb shell input tap 456 454           # bazaar
sleep 14; shot 13_bazaar_bunny
for x in 480 1200 1920; do adb shell input tap $x 659; sleep 3; done   # one of the plates is right
sleep 8;  shot 14_bazaar_hedgehog
for x in 792 1032 1272; do adb shell input tap $x 695; sleep 2; done   # three breads
sleep 10; shot 15_bazaar_duck
for i in 0 1 2; do adb shell input tap $((1008 + 227 * i)) 695; sleep 2; done   # count three coins
sleep 8;  shot 16_bazaar_digits
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap 348 508
sleep 6
adb shell input tap 1200 216          # dress-up
sleep 12; shot 17_dress
adb shell input tap 1200 175          # middle hat
sleep 4;  shot 18_dress_hat
sleep 25; shot 19_dress_hint
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap 348 508
sleep 6
adb shell input tap 1944 454          # moves with the bear
sleep 15; shot 20_moves
sleep 15; shot 21_moves_later

adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap 912 508           # cartoons portal
sleep 4;  shot 22_cartoons_title
sleep 14; shot 23_cartoons_video
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap 1488 508          # lessons portal
sleep 14; shot 24_lessons
adb shell input tap 987 607           # first tile (kitten is right)
sleep 8;  shot 25_lessons_next

# program mode: a sample lesson without the server
adb shell am force-stop com.aiqcha.bear
sleep 2
adb shell am start -n com.aiqcha.bear/com.aiqcha.kid.MainActivity --ez plandemo true
sleep 10; shot 26_plan_say
sleep 10; shot 27_plan_warmup
sleep 14; shot 28_plan_lesson
adb shell input tap 1523 700          # middle card (3 apples)
sleep 12; shot 29_plan_story
sleep 14; shot 30_plan_story_digit
sleep 14; shot 31_plan_check
sleep 30; shot 32_plan_calm

# demo limit: empty the honey pot and relaunch
adb shell am force-stop com.aiqcha.bear
sleep 2
adb shell am start -n com.aiqcha.bear/com.aiqcha.kid.MainActivity --ez honeyempty true
sleep 12
adb shell input tap 1980 556          # Русский
sleep 10; shot 33_honey

adb logcat -d -b crash > shots/crash.txt
adb logcat -d | grep -E " (E|W) .*(aiqcha|AndroidRuntime)|com\.aiqcha" | grep -v AppsFilter | tail -300 > shots/app_log.txt
exit 0
