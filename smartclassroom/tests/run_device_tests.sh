#!/usr/bin/env bash
# Runs the on-device suite on an emulator/board connected through adb and writes report/device.md.
# Usage: bash tests/run_device_tests.sh <app.apk> <androidTest.apk>
set -u
APP_APK=$1; TEST_APK=$2
PKG=com.alborai.classroom
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
OUT=report; mkdir -p "$OUT"
LOG="$OUT/device-instrument.log"; : > "$LOG"
FAILS=0

wait_boot() {
  adb wait-for-device
  for _ in $(seq 1 120); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 2; done
  adb shell input keyevent 82 >/dev/null 2>&1 || true
  sleep 5
}

run() { # $1 = -e class value, $2 = label
  echo "### $2" >> "$LOG"
  local o; o=$(adb shell am instrument -w -e class "$1" "$RUNNER" 2>&1); echo "$o" >> "$LOG"
  if echo "$o" | grep -q "^OK ("; then echo "PASS: $2" | tee -a "$OUT/summary.txt"; else echo "FAIL: $2" | tee -a "$OUT/summary.txt"; FAILS=$((FAILS+1)); echo "$o" | sed -n '/^There w/,$p' | grep -vE "^\s+at (org\.junit|androidx\.test|java\.|jdk\.|android\.app\.Instrumentation|kotlin\.)" | head -60; fi
}

wait_boot
adb install -r -g "$APP_APK" && adb install -r -g "$TEST_APK"
# Simulate the board's 75" 4K panel.
adb shell wm size 3840x2160; adb shell wm density 320
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0
adb shell rm -rf /sdcard/Android/data/$PKG/files/report
adb shell settings put secure immersive_mode_confirmations confirmed

run "$PKG.DeviceE2ETest" "DeviceE2ETest (فتح، كتابة، حفظ، PDF، ملفات غير متوافقة، تصدير، 4K، كتابة سريعة، تكبير، سبورة)"

# Kill test: the instrumentation ends (process killed) + explicit force-stop, then verify.
run "$PKG.KillRecoveryTest#phaseA_drawAndLeave" "إغلاق قسري — المرحلة أ"
adb shell am force-stop $PKG; sleep 2
run "$PKG.KillRecoveryTest#phaseB_verifyRestored" "إغلاق قسري — المرحلة ب"

# Reboot test (closest thing to a power cut on an emulator).
run "$PKG.KillRecoveryTest#phaseA_drawAndLeave" "إعادة تشغيل الجهاز — المرحلة أ"
adb reboot; wait_boot
adb shell wm size 3840x2160; adb shell wm density 320
run "$PKG.KillRecoveryTest#phaseB_verifyRestored" "إعادة تشغيل الجهاز — المرحلة ب"

adb pull /sdcard/Android/data/$PKG/files/report "$OUT/device" >/dev/null 2>&1 || true
adb logcat -d -s AlBoraiTest AndroidRuntime > "$OUT/logcat.txt" 2>/dev/null || true
echo "---- crashes in logcat ----"; grep -A12 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -40 || true
{
  echo "## اختبارات الجهاز (محاكي Android 14، دقة 3840×2160)"
  echo
  grep -E "^(PASS|FAIL)" "$OUT/summary.txt" 2>/dev/null || true
  echo
  cat "$OUT/device/device-report.md" 2>/dev/null || echo "(لا يوجد تقرير من الجهاز)"
} > "$OUT/device.md"
echo "failures=$FAILS"
exit $FAILS
