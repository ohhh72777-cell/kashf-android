package com.alborai.classroom.ui.selftest

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.StatFs
import android.util.Log
import android.view.WindowManager
import com.alborai.classroom.App
import com.alborai.classroom.BuildConfig
import com.alborai.classroom.doc.PdfPageSource
import com.alborai.classroom.doc.PdfTextSearch
import com.alborai.classroom.doc.pptx.PptxPageSource
import com.alborai.classroom.ink.InkIds
import com.alborai.classroom.ink.InkItem
import com.alborai.classroom.ink.InkKind
import kotlinx.coroutines.runBlocking
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Automatic checks that run on the real board. Every check measures something real on this
 * device; thresholds are what a class needs (a slide must appear in well under half a second).
 * Each result is also written to logcat (tag AlBoraiSelfTest) so a release build can be checked
 * from a computer with adb.
 */
object SelfTest {
    enum class Status(val mark: String) { PASS("✅"), WARN("⚠️"), FAIL("❌"), INFO("ℹ️") }
    data class Check(val name: String, val status: Status, val detail: String)

    const val TAG = "AlBoraiSelfTest"
    /** Lesson id used only by the storage check; its rows are deleted afterwards. */
    private const val TEST_LESSON = -4242L

    fun run(app: App, onProgress: (String) -> Unit = {}): List<Check> {
        val out = ArrayList<Check>()
        fun add(c: Check) { out += c; Log.i(TAG, "${c.status} | ${c.name} | ${c.detail}") }
        fun step(name: String, block: () -> Check) {
            onProgress(name)
            add(try { block() } catch (t: Throwable) { Log.e(TAG, name, t); Check(name, Status.FAIL, "${t.javaClass.simpleName}: ${t.message}") })
        }
        val (sw, sh) = screenSize(app)
        val width = maxOf(sw, sh).coerceAtMost(3840)

        step("الجهاز") { device(app, sw, sh) }
        step("مساحة التخزين") {
            val free = StatFs(app.filesDir.path).availableBytes / 1048576
            Check("مساحة التخزين", when { free < 200 -> Status.FAIL; free < 1024 -> Status.WARN; else -> Status.PASS }, "المتاح $free ميجابايت")
        }
        step("الذاكرة") { memory(app, width) }
        step("عرض PowerPoint") { pptx(app, width) }
        step("عرض PDF والبحث") { pdf(app, width) }
        step("الحفظ الدائم للكتابة") { storage(app) }
        step("النسخ الاحتياطي") { backup(app) }
        step("دون إنترنت") {
            val perms = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.toList() ?: emptyList()
            if (android.Manifest.permission.INTERNET in perms) Check("دون إنترنت", Status.FAIL, "التطبيق يطلب صلاحية الإنترنت")
            else Check("دون إنترنت", Status.PASS, "التطبيق لا يطلب صلاحية الإنترنت؛ لا يمكنه إرسال أي بيانات")
        }
        val p = out.count { it.status == Status.PASS }; val w = out.count { it.status == Status.WARN }; val f = out.count { it.status == Status.FAIL }
        Log.i(TAG, "SELFTEST RESULT pass=$p warn=$w fail=$f")
        return out
    }

    private fun screenSize(c: Context): Pair<Int, Int> {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds.let { it.width() to it.height() }
        else @Suppress("DEPRECATION") android.util.DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels }
    }

    private fun device(app: App, sw: Int, sh: Int): Check {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val dm = app.resources.displayMetrics
        @Suppress("DEPRECATION") val hz = (app.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.refreshRate
        val multi = when {
            app.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN_MULTITOUCH_JAZZHAND) -> "5+ نقاط"
            app.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN_MULTITOUCH_DISTINCT) -> "نقطتان أو أكثر"
            app.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN_MULTITOUCH) -> "نقطتان"
            else -> "نقطة واحدة"
        }
        val d = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · شاشة ${sw}×${sh} بكسل، كثافة ${dm.densityDpi}dpi، ${"%.0f".format(hz)} هرتز · ذاكرة ${mi.totalMem / 1048576} ميجابايت (حد التطبيق ${am.largeMemoryClass} ميجابايت) · المعالجات ${Build.SUPPORTED_ABIS.joinToString()} · اللمس المتعدد: $multi · التطبيق ${BuildConfig.VERSION_NAME}"
        val st = when { Build.VERSION.SDK_INT < 29 -> Status.WARN; else -> Status.INFO }
        return Check("الجهاز", st, d + if (Build.VERSION.SDK_INT < 29) " — أقل من Android 10: تخزين الحبر على GPU غير متاح (يعمل بطريقة أبطأ)" else "")
    }

    private fun memory(app: App, width: Int): Check {
        val h = width * 9 / 16
        val list = ArrayList<Bitmap>()
        return try {
            repeat(4) { list += Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888) }
            val rt = Runtime.getRuntime()
            Check("الذاكرة", Status.PASS, "حجز 4 صفحات بدقة ${width}×$h نجح؛ المستخدم ${(rt.totalMemory() - rt.freeMemory()) / 1048576} من ${rt.maxMemory() / 1048576} ميجابايت")
        } catch (e: OutOfMemoryError) {
            Check("الذاكرة", Status.FAIL, "لا تكفي الذاكرة لـ4 صفحات بدقة ${width}×$h")
        } finally { list.forEach { it.recycle() } }
    }

    private fun pptx(app: App, width: Int): Check {
        val f = File(app.cacheDir, "selftest-sample.pptx")
        app.assets.open("sample/lesson.pptx").use { i -> f.outputStream().use { i.copyTo(it) } }
        val t0 = System.nanoTime()
        val src = PptxPageSource(f, app.fonts)
        val openMs = (System.nanoTime() - t0) / 1_000_000
        val times = try {
            (0 until src.pageCount).map { i -> val a = System.nanoTime(); src.render(i, width).recycle(); (System.nanoTime() - a) / 1_000_000 }
        } finally { src.close(); f.delete() }
        val worst = times.maxOrNull() ?: 0
        val st = when { worst < 400 -> Status.PASS; worst < 1000 -> Status.WARN; else -> Status.FAIL }
        return Check("عرض PowerPoint", st, "فتح ${openMs} ms؛ رسم ${times.size} شرائح عربية بعرض $width بكسل: ${times.joinToString()} ms (الأسوأ $worst ms، المطلوب < 400)")
    }

    private fun pdf(app: App, width: Int): Check {
        val f = File(app.cacheDir, "selftest.pdf")
        val doc = PdfDocument(); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f }
        for (i in 1..12) {
            val pg = doc.startPage(PdfDocument.PageInfo.Builder(842, 595, i).create())
            pg.canvas.drawText("Self test page $i  discriminant${if (i == 9) " marker" else ""}", 50f, 80f, p)
            for (k in 0 until 30) pg.canvas.drawLine(50f, 110f + k * 15, 790f, 112f + k * 15, p)
            doc.finishPage(pg)
        }
        f.outputStream().use { doc.writeTo(it) }; doc.close()
        val src = PdfPageSource(f)
        val times = try { (0 until 5).map { i -> val a = System.nanoTime(); src.render(i, width).recycle(); (System.nanoTime() - a) / 1_000_000 } } finally { src.close() }
        val t1 = System.nanoTime()
        val hits = PdfTextSearch(app, f).search("marker")
        val searchMs = (System.nanoTime() - t1) / 1_000_000
        f.delete()
        val worst = times.maxOrNull() ?: 0
        val searchOk = hits.map { it.page } == listOf(8)
        val st = when { !searchOk -> Status.FAIL; worst < 300 -> Status.PASS; worst < 800 -> Status.WARN; else -> Status.FAIL }
        return Check("عرض PDF والبحث", st, "رسم 5 صفحات: ${times.joinToString()} ms؛ البحث في 12 صفحة ${searchMs} ms — ${if (searchOk) "وجد الكلمة في الصفحة الصحيحة" else "لم يجد الكلمة (خلل في البحث)"}")
    }

    private fun storage(app: App): Check {
        val store = app.inkStore
        val items = List(300) { k -> InkItem(InkIds.next(), InkKind.PEN, -16777216, 3f, FloatArray(80) { (it * 3 + k).toFloat() }) }
        val t0 = System.nanoTime()
        store.schedule(TEST_LESSON, 0, items, 0); store.flush()
        val saveMs = (System.nanoTime() - t0) / 1_000_000
        val back = store.load(TEST_LESSON, 0)
        val same = back.size == items.size && back.zip(items).all { (a, b) -> a.id == b.id && a.pts.contentEquals(b.pts) }
        runBlocking { app.db.ink().deleteLesson(TEST_LESSON) }
        val st = when { !same -> Status.FAIL; saveMs < 250 -> Status.PASS; else -> Status.WARN }
        return Check("الحفظ الدائم للكتابة", st, "حفظ 300 خط (12 ألف نقطة) على القرص مع مزامنة كاملة: $saveMs ms؛ القراءة ${if (same) "مطابقة تمامًا" else "غير مطابقة!"}")
    }

    private fun backup(app: App): Check {
        val f = File(app.cacheDir, "selftest-snapshot.db")
        val t0 = System.nanoTime()
        app.backups.snapshotDb(app.db, f)
        val ms = (System.nanoTime() - t0) / 1_000_000
        val head = f.inputStream().use { s -> ByteArray(15).also { s.read(it) } }
        val ok = String(head, Charsets.US_ASCII) == "SQLite format 3"
        val size = f.length() / 1024; f.delete()
        val auto = app.backups.lastAutoBackup()?.name ?: "لا يوجد بعد"
        return Check("النسخ الاحتياطي", if (ok) Status.PASS else Status.FAIL, "نسخة متسقة من قاعدة البيانات ($size KB) خلال $ms ms؛ آخر نسخة تلقائية: $auto")
    }

    fun report(checks: List<Check>, touch: List<String>): String {
        val now = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date())
        val sb = StringBuilder("# تقرير فحص الجهاز — Al Borai Smart Classroom ${BuildConfig.VERSION_NAME}\n\nالتاريخ: $now\n\n| الفحص | النتيجة | التفاصيل |\n|---|---|---|\n")
        for (c in checks) sb.append("| ${c.name} | ${c.status.mark} | ${c.detail.replace("|", "/")} |\n")
        sb.append("\n## اختبار اللمس والقلم\n\n")
        if (touch.isEmpty()) sb.append("لم يُجرَ (ارسم في مساحة الاختبار ثم أعد حفظ التقرير).\n") else touch.forEach { sb.append("- ").append(it).append('\n') }
        return sb.toString()
    }
}
