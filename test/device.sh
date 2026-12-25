#!/bin/sh
# Installs the app on the running emulator and tries everything in it.
set -e
adb install -g app-debug.apk
adb install -g app-debug-androidTest.apk
adb shell settings put system screen_off_timeout 600000
# Android explains full screen the first time, over the app.
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell mkdir -p /data/local/tmp/shots
adb logcat -c || true
# The test asks for the sensor of the emulator to be covered, as in a pocket.
adb logcat -v raw -s MirillaTest:E | while read -r what; do
  case "$what" in
    cover) adb emu sensor set proximity 0 </dev/null ;;
    uncover) adb emu sensor set proximity 1 </dev/null ;;
  esac
done > covers.txt 2>&1 &
result=0
timeout 480 adb shell am instrument -w -e class "io.github.loque036.mirilla.AppTest#${1:-everything}" -e doorbell "$(cat door.txt)" io.github.loque036.mirilla.debug.test/androidx.test.runner.AndroidJUnitRunner | tee result.txt || result=1
mkdir -p shots
cp covers.txt shots/ || true
adb pull /data/local/tmp/shots . || true
adb logcat -d -s MirillaTest:E AndroidRuntime:E ExoPlayerImplInternal:E TestRunner:E > shots/log.txt || true
docker logs mirilla 2>&1 | tail -15
echo "the doorbell heard $(cat heard.txt 2>/dev/null || echo 0) bytes"
grep -q "^OK (" result.txt && [ "$result" = 0 ] || exit 1
[ "${1:-everything}" != everything ] || [ "$(cat heard.txt)" -gt 30000 ]
