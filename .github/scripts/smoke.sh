#!/usr/bin/env bash
# Emulator smoke test for the signed (R8-minified) release APK: installs it, opens a web page
# through a VIEW intent and checks that Drift did not crash, is in front and finished loading.
set -u
APK=$(ls out/*x86_64.apk | head -1)
PKG=com.jackderganove.drift

echo "APK: $APK ($(stat -c %s "$APK") bytes)"
adb install -r "$APK" || exit 1
adb logcat -c
adb shell am start -W -a android.intent.action.VIEW -d https://example.com/ -n "$PKG/.MainActivity" | tee start.txt

loaded=0
for i in $(seq 1 30); do
  if adb logcat -d -s DriftPage:I | grep -q "stop success=true"; then loaded=1; break; fi
  sleep 3
done
sleep 5
adb exec-out screencap -p > page.png
adb logcat -d > logcat.txt
adb shell dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity" | tee activity.txt

status=0
if grep -E "FATAL EXCEPTION|AndroidRuntime: Process: $PKG" logcat.txt | grep -q .; then
  grep -A25 'FATAL EXCEPTION' logcat.txt | head -50
  echo "::error::Drift crashed"; status=1
fi
if ! grep -q "$PKG" activity.txt; then
  echo "::error::Drift is not in the foreground"; status=1
fi
if [ "$loaded" != 1 ]; then
  echo "::error::No page finished loading within 90 s"; status=1
fi
grep -E "DriftExtensions|uBlock0@raymondhill.net.*(installed|Install)" logcat.txt | head -5 || true
[ "$status" = 0 ] && echo "Smoke OK: release APK starts and loads a page"
exit $status
