#!/bin/sh
# Installs the released file and checks that it starts and stays open.
set -e
APP=io.github.loque036.mirilla
adb install mirilla.apk
adb logcat -c || true
adb shell am start -W -n $APP/.MainActivity
sleep 20
adb exec-out screencap -p > start.png
adb logcat -d -s AndroidRuntime:E
adb shell pidof $APP
adb shell dumpsys package $APP | grep -E "versionName|versionCode"
! adb logcat -d -s AndroidRuntime:E | grep -q "Process: $APP"
