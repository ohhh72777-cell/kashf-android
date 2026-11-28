# Al Borai Smart Classroom — البرعي للفصل الذكي

تطبيق Android أصلي (Kotlin) للتدريس اليومي على السبورة الذكية Hikvision DS-D5A75RB/A3 (75 بوصة، 4K):
عرض PowerPoint وPDF، كتابة بالقلم فوق الشرائح، أدوات رياضيات وهندسة، حفظ تلقائي واستعادة الحصة.
يعمل **بالكامل دون إنترنت** — التطبيق لا يطلب صلاحية الإنترنت أصلًا.

> هذا المشروع مستقل تمامًا عن تطبيق «كشف الغياب» الموجود في نفس المستودع، وله Workflow خاص:
> `.github/workflows/smartclassroom.yml`.

## التثبيت على السبورة
1. انسخ ملف `AlBorai-SmartClassroom-<الإصدار>.apk` على فلاشة، أو نزّله من صفحة GitHub Actions (artifact: `apk`).
2. على السبورة: افتح مدير الملفات ← الفلاشة ← اضغط على الملف.
3. إذا ظهرت رسالة «تثبيت تطبيقات غير معروفة»: اسمح لمدير الملفات من الإعدادات ثم ارجع واضغط «تثبيت».
4. افتح التطبيق من قائمة التطبيقات باسم **Al Borai Smart Classroom**.

**التحديث:** ثبّت النسخة الجديدة فوق القديمة؛ الدروس والكتابة المحفوظة تبقى كما هي، **بشرط** أن تكون النسختان موقّعتين بنفس المفتاح.

## مفتاح التوقيع
- `signing/alborai-release.p12` ملف مشفّر (PKCS12) لا يفتح إلا بكلمة السر.
- يجب حفظ كلمة السر كـ GitHub Secret باسم `AB_KEYSTORE_PASSWORD` (Settings ← Secrets and variables ← Actions)
  لكي تخرج نسخ CI موقّعة بنفس المفتاح. بدونها يبني CI نسخة اختبار بمفتاح Debug (لا تُثبَّت فوق النسخة الرسمية).
- **إذا ضاعت كلمة السر لا يمكن تحديث التطبيق فوق النسخة المثبتة.**

## البناء
```bash
cd smartclassroom
./gradlew :app:testDebugUnitTest        # اختبارات JVM/Robolectric (رسم حقيقي، تخزين، لمس)
./gradlew :app:assembleRelease          # APK (مع AB_KEYSTORE_PASSWORD للتوقيع الرسمي)
bash tests/run_device_tests.sh app/build/outputs/apk/debug/app-debug.apk \
     app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk   # على محاكي أو السبورة عبر adb
```
`tools/make_fixtures.py` يولّد ملفات الاختبار (عرض عربي فيه جداول وأشكال ومعادلة وحركات، PDF، ملف PPT قديم، ملف تالف).

## التوثيق
| الملف | المحتوى |
|---|---|
| `docs/TECHNICAL_REPORT.md` | التقرير التقني: المقارنة بين محركات العرض، المعمارية، المخاطر، التكلفة |
| `docs/USER_GUIDE_AR.md` | دليل الاستخدام المختصر |
| `docs/FEATURES.md` | ما تم تنفيذه فعلًا، وما لم يُنفّذ وأسبابه، وحدود العرض والكتابة |
| `docs/TEST_REPORT.md` | تقرير الاختبارات بالنتائج الفعلية |

## المعمارية باختصار
```
app/src/main/java/com/alborai/classroom/
  doc/        PageSource: PDF (PdfRenderer) | PPTX (محرك داخلي doc/pptx) | سبورة — تصدير وبحث
  ink/        نموذج الحبر Vector، الترميز الثنائي، التراجع، الممحاة الجزئية، التعرف على الأشكال
  data/       Room (WAL + synchronous=FULL): الدروس، المجلدات، الحبر لكل صفحة، الجلسة
  ui/board/   BoardView: الصفحة + الحبر + الأدوات، إدخال منخفض التأخير
  ui/present/ شاشة العرض والتحكم
  ui/home/    المكتبة والمجلدات والإعدادات
```
