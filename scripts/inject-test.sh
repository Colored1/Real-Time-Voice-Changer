#!/usr/bin/env bash
# End to end check of game mode on an emulator. `adb shell` is the same user
# that Shizuku gives the app on a real phone.
set -euo pipefail
PKG=com.capji.voicechanger
./gradlew installDebug installDebugAndroidTest
APK=$(adb shell pm path $PKG | head -1 | cut -d: -f2 | tr -d '\r')
adb shell "CLASSPATH=$APK app_process -Djava.library.path=$(dirname "$APK")/lib/x86_64 /system/bin $PKG.inject.Probe 120" > probe.log 2>&1 &
for _ in $(seq 40); do grep -q "PROBE READY" probe.log && break; sleep 1; done
cat probe.log
adb logcat -d | grep -E "AudioTrack|AudioFlinger|AudioPolicy|APM_|Attribution|audioserver| AppOps|ServiceUtilities" | tail -60 || true
grep -q "PROBE mic start: ''" probe.log
grep -q "PROBE READY" probe.log
OUT=$(adb shell am instrument -w -e injection 1 -e class $PKG.InjectionTest $PKG.test/androidx.test.runner.AndroidJUnitRunner)
echo "$OUT"
echo "$OUT" | grep -q "OK (1 test)"
