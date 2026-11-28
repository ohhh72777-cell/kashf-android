#!/usr/bin/env bash
# Release (minified, R8) APK on a device/emulator: static checks + the built-in device check.
# Usage: bash tests/release_smoke.sh <release.apk>
set -u
APK=$1; PKG=com.alborai.classroom; OUT=report; mkdir -p "$OUT"; R="$OUT/release.md"; FAIL=0
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
ok() { echo "| $1 | ✅ | $2 |" >> "$R"; }
bad() { echo "| $1 | ❌ | $2 |" >> "$R"; FAIL=$((FAIL+1)); }
{ echo "## فحص نسخة الإصدار (Release / R8)"; echo; echo "| الفحص | النتيجة | التفاصيل |"; echo "|---|---|---|"; } > "$R"

# ---- static checks on the APK
SIG=$("$BT/apksigner" verify --verbose --print-certs "$APK" 2>&1)
if echo "$SIG" | grep -q "Verified using v2 scheme (APK Signature Scheme v2): true"; then ok "التوقيع" "$(echo "$SIG" | grep -m1 'certificate DN' | sed 's/.*DN: //') — v2: true"; else bad "التوقيع" "التوقيع غير صالح"; fi
BADGING=$("$BT/aapt2" dump badging "$APK")
if echo "$BADGING" | grep -q "android.permission.INTERNET"; then bad "الإنترنت" "يطلب صلاحية INTERNET"; else ok "الإنترنت" "لا يطلب صلاحية INTERNET"; fi
PERMS=$(echo "$BADGING" | grep "uses-permission" | sed "s/uses-permission: name='\(.*\)'/\1/" | tr '\n' ' ')
ok "الصلاحيات" "${PERMS:-لا شيء}"
XML=$("$BT/aapt2" dump xmltree --file AndroidManifest.xml "$APK")
if echo "$XML" | grep -q "debuggable(0x0101000f)=(type 0x12)0xffffffff"; then bad "قابلية التصحيح" "النسخة debuggable"; else ok "قابلية التصحيح" "غير قابلة للتصحيح (debuggable=false)"; fi
if echo "$XML" | grep -q "allowBackup(0x01010280)=(type 0x12)0x0"; then ok "نسخ adb الاحتياطي" "allowBackup=false (لا يمكن سحب البيانات عبر adb backup)"; else bad "نسخ adb الاحتياطي" "allowBackup ليس false"; fi
EXPORTED=$(echo "$XML" | grep -B3 "exported(0x01010010)=(type 0x12)0xffffffff" | grep -oE 'name\(0x01010003\)="[^"]+"' | sed 's/.*="//;s/"//' | tr '\n' ' ')
ok "المكونات المكشوفة للتطبيقات الأخرى" "${EXPORTED:-لا شيء}"
SIZE=$(( $(stat -c %s "$APK") / 1024 / 1024 ))
ok "حجم الملف" "$SIZE MB"

# ---- on device: replace the debug build by the release build
adb uninstall $PKG >/dev/null 2>&1; adb uninstall $PKG.test >/dev/null 2>&1
if adb install -r "$APK" | grep -q Success; then ok "التثبيت" "تم تثبيت نسخة الإصدار"; else bad "التثبيت" "فشل التثبيت"; fi
adb logcat -c
# Release builds must ignore the test-only "open lesson by id" extra (other apps cannot drive the presenter).
adb shell am start -W -n $PKG/.MainActivity --el lesson_id 1 >/dev/null 2>&1; sleep 4
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/release-home.xml" >/dev/null 2>&1
if grep -q 'resource-id="open_file"' "$OUT/release-home.xml" 2>/dev/null; then ok "تشغيل الواجهة" "الشاشة الرئيسية ظهرت، والأمر الخارجي lesson_id تم تجاهله"; else bad "تشغيل الواجهة" "لم تظهر الشاشة الرئيسية"; fi
adb shell screencap -p /sdcard/release-home.png; adb pull /sdcard/release-home.png "$OUT/" >/dev/null 2>&1
adb shell am force-stop $PKG
# Built-in device check (PPTX engine, PDF + PdfBox search under R8, storage, backup, memory).
adb shell am start -n $PKG/.MainActivity --ez self_test true >/dev/null
for _ in $(seq 1 90); do adb logcat -d -s AlBoraiSelfTest | grep -q "SELFTEST RESULT" && break; sleep 2; done
adb logcat -d -s AlBoraiSelfTest AndroidRuntime > "$OUT/release-selftest.log"
adb shell screencap -p /sdcard/release-selftest.png; adb pull /sdcard/release-selftest.png "$OUT/" >/dev/null 2>&1
RES=$(grep -o "SELFTEST RESULT.*" "$OUT/release-selftest.log" | tail -1)
if [ -z "$RES" ]; then bad "فحص الجهاز داخل نسخة الإصدار" "لم يكتمل (انظر release-selftest.log)"; grep -A15 "FATAL EXCEPTION" "$OUT/release-selftest.log" | head -30
elif echo "$RES" | grep -q "fail=0"; then ok "فحص الجهاز داخل نسخة الإصدار" "$RES"
else bad "فحص الجهاز داخل نسخة الإصدار" "$RES"; fi
grep -E "PASS \||WARN \||FAIL \||INFO \|" "$OUT/release-selftest.log" | sed -E 's/^.*AlBoraiSelfTest[^:]*: //' | while IFS='|' read -r st name detail; do echo "|  ↳ ${name} | ${st} | ${detail} |" >> "$R"; done
echo >> "$R"; echo "failures=$FAIL" | tee -a "$R"
cat "$R"
exit $FAIL
