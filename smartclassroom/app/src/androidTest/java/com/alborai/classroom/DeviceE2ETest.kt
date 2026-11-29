package com.alborai.classroom

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.alborai.classroom.doc.AppFonts
import com.alborai.classroom.doc.Exporter
import com.alborai.classroom.doc.PdfPageSource
import com.alborai.classroom.doc.pptx.PptxPageSource
import com.alborai.classroom.ink.InkIds
import com.alborai.classroom.ink.InkItem
import com.alborai.classroom.ink.InkKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DeviceE2ETest {

    @Test fun t01_worksOfflineByConstruction() {
        val info = T.app.packageManager.getPackageInfo(T.app.packageName, PackageManager.GET_PERMISSIONS)
        val perms = info.requestedPermissions?.toList() ?: emptyList()
        T.log("- t01 الصلاحيات المطلوبة: ${perms.ifEmpty { listOf("لا شيء") }}")
        assertFalse("app must not request INTERNET", perms.contains(android.Manifest.permission.INTERNET))
    }

    @Test fun t02_pptxOpenDrawAutosaveNavigate() {
        val l = T.importFixture("lesson.pptx")
        val t0 = SystemClock.uptimeMillis()
        T.launch(l.id, 1)
        val board = T.waitBoardReady()
        T.log("- t02 فتح PPTX وعرض الشريحة 2: ${SystemClock.uptimeMillis() - t0} ms (يشمل تشغيل الواجهة)")
        T.shot("t02-slide2-open")
        T.click("tool_pen")
        val w = board.width; val h = board.height
        T.device.swipe(arrayOf(Point(w / 4, h / 2), Point(w / 3, h / 2 + 60), Point(w / 2, h / 2 - 40), Point(2 * w / 3, h / 2 + 30)), 12)
        T.device.swipe(w / 4, h * 2 / 3, w * 3 / 4, h * 2 / 3, 25)
        SystemClock.sleep(1200) // autosave fires 0.4 s after the last change
        val saved = T.bg { T.app.inkStore.load(l.id, 1) }
        T.log("- t02 خطوط محفوظة تلقائيًا على الشريحة 2 بدون إغلاق التطبيق: ${saved.size}")
        assertTrue("ink autosaved", saved.size >= 2)
        T.shot("t02-slide2-ink")
        T.click("next")
        SystemClock.sleep(900)
        val s = T.bg { T.app.db.session().getSync() }
        assertEquals(2, s?.page); assertTrue(s!!.active)
        T.shot("t02-slide3")
        T.click("thumbs"); SystemClock.sleep(1500); T.shot("t02-thumbnails"); T.device.pressBack()
        T.click("close")
    }

    @Test fun t03_clickBuildsAndNotes() {
        val l = T.importFixture("lesson.pptx")
        T.launch(l.id, 5)
        T.waitBoardReady()
        T.shot("t03-build-0")
        fun step() = T.bg { T.app.db.session().getSync() }!!.step
        T.click("next"); SystemClock.sleep(800)
        assertEquals(1, step()); assertEquals(5, T.bg { T.app.db.session().getSync() }!!.page)
        T.shot("t03-build-1")
        T.click("next"); SystemClock.sleep(800)
        assertEquals(2, step())
        T.click("next"); SystemClock.sleep(800)
        assertEquals("after the last step, next goes to the next slide", 6, T.bg { T.app.db.session().getSync() }!!.page)
        T.click("prev"); SystemClock.sleep(800)
        val back = T.bg { T.app.db.session().getSync() }!!
        assertEquals(5, back.page); assertEquals(2, back.step)
        T.shot("t03-build-2")
        T.click("notes"); SystemClock.sleep(400)
        assertTrue(T.waitRes("notes_text").text.contains("المميز"))
        T.shot("t03-notes")
        T.log("- t03 حركات الظهور بالنقر: خطوة 1 ثم 2 ثم الشريحة التالية، والرجوع يعيد الشريحة بكامل خطواتها؛ ملاحظات المدرس ظهرت")
        T.click("close")
    }

    @Test fun t04_largePdf() {
        // Build a 300-page PDF on the device itself.
        val f = File(T.app.cacheDir, "large-300.pdf")
        val doc = PdfDocument(); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f }
        for (i in 1..300) {
            val pg = doc.startPage(PdfDocument.PageInfo.Builder(842, 595, i).create())
            pg.canvas.drawText("Page $i — صفحة $i", 60f, 80f, p)
            for (k in 0 until 40) pg.canvas.drawLine(60f, 120f + k * 11, 780f, 130f + k * 11, p)
            doc.finishPage(pg)
        }
        f.outputStream().use { doc.writeTo(it) }; doc.close()
        val l = T.importFile(f)
        val t0 = SystemClock.uptimeMillis()
        T.launch(l.id, 249)
        T.waitBoardReady()
        T.log("- t04 PDF من 300 صفحة (${f.length() / 1024} KB): فتح مباشرة على الصفحة 250 خلال ${SystemClock.uptimeMillis() - t0} ms")
        T.shot("t04-pdf-page250")
        val times = ArrayList<Long>()
        repeat(10) { val a = SystemClock.uptimeMillis(); T.click("next"); times += SystemClock.uptimeMillis() - a }
        val s = T.bg { T.app.db.session().getSync() }
        assertEquals(259, s?.page)
        T.log("- t04 الانتقال لـ10 صفحات متتالية: متوسط ${times.average().toInt()} ms للنقرة (يشمل انتظار الواجهة 300 ms)")
        T.click("close")
    }

    @Test fun t05_incompatibleFilesExplainNotCrash() {
        for (name in listOf("legacy.ppt", "corrupt.pptx")) {
            val l = T.importFixture(name)
            T.launch(l.id)
            val reason = T.waitRes("error_reason").text
            T.log("- t05 ملف «$name»: ظهرت رسالة «$reason» بدون انهيار")
            T.shot("t05-$name")
            assertTrue(reason.isNotBlank())
            T.click("error_back")
        }
    }

    @Test fun t06_exportAnnotatedCopy() {
        val l = T.importFixture("lesson.pptx")
        T.app.inkStore.schedule(l.id, 0, listOf(InkItem(InkIds.next(), InkKind.PEN, Color.RED, 5f, floatArrayOf(100f, 100f, 500f, 300f, 800f, 120f))))
        T.app.inkStore.flush()
        val src = PptxPageSource(File(l.filePath!!), AppFonts(T.app))
        val out = File(T.app.cacheDir, "export-test.pdf")
        val t0 = SystemClock.uptimeMillis()
        Exporter.exportAnnotated(src, l.id, T.app.inkStore, out)
        val n = ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_ONLY).use { PdfRenderer(it).use { r -> r.pageCount } }
        T.log("- t06 تصدير نسخة بالشرح: $n صفحات، ${out.length() / 1024} KB، خلال ${SystemClock.uptimeMillis() - t0} ms")
        assertEquals(src.pageCount, n)
        // Original untouched
        assertTrue(File(l.filePath!!).length() > 0)
        src.close()
    }

    @Test fun t07_render4K() {
        val l = T.importFixture("lesson.pptx")
        val src = PptxPageSource(File(l.filePath!!), AppFonts(T.app))
        val times = (0 until src.pageCount).map { i -> val a = SystemClock.elapsedRealtimeNanos(); src.render(i, 3840).recycle(); (SystemClock.elapsedRealtimeNanos() - a) / 1_000_000 }
        T.log("- t07 رسم شرائح PPTX بدقة 4K (3840 بكسل): ${times.joinToString()} ms")
        src.close()
        val pdf = T.importFixture("worksheet.pdf")
        val ps = PdfPageSource(File(pdf.filePath!!))
        val pt = (0 until 5).map { i -> val a = SystemClock.elapsedRealtimeNanos(); ps.render(i, 3840).recycle(); (SystemClock.elapsedRealtimeNanos() - a) / 1_000_000 }
        T.log("- t07 رسم صفحات PDF بدقة 4K: ${pt.joinToString()} ms")
        ps.close()
    }

    @Test fun t08_fastWritingLatencyAndNoLostPoints() {
        val l = T.importFixture("lesson.pptx")
        T.launch(l.id, 2)
        val board = T.waitBoardReady()
        T.click("tool_pen")
        val loc = IntArray(2); T.inst.runOnMainSync { board.getLocationOnScreen(loc) }
        val ua = T.inst.uiAutomation
        val down = SystemClock.uptimeMillis()
        val x0 = loc[0] + board.width * 0.1f; val y0 = loc[1] + board.height * 0.5f
        fun e(action: Int, t: Long, x: Float, y: Float) = MotionEvent.obtain(down, t, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        ua.injectInputEvent(e(MotionEvent.ACTION_DOWN, down, x0, y0), true)
        // A very fast zig-zag stroke: 240 samples, 4 ms apart (≈1 s of quick handwriting).
        for (i in 1..240) {
            val t = SystemClock.uptimeMillis()
            ua.injectInputEvent(e(MotionEvent.ACTION_MOVE, t, x0 + i * board.width * 0.0033f, y0 + (if (i % 20 < 10) i % 10 else 10 - i % 10) * 14f), true)
        }
        ua.injectInputEvent(e(MotionEvent.ACTION_UP, SystemClock.uptimeMillis(), x0 + 240 * board.width * 0.0033f, y0), true)
        SystemClock.sleep(1200)
        val stats = board.latencyStats()
        val items = T.bg { T.app.inkStore.load(l.id, 2) }
        T.log("- t08 كتابة سريعة جدًا (240 نقطة خلال ~1 ثانية): خط محفوظ = ${items.size}، نقاط بعد التبسيط = ${items.lastOrNull()?.pointCount}، تأخير داخل التطبيق: متوسط ${stats?.first?.let { "%.1f".format(it) }} / أقصى ${stats?.second} ms (محاكي بدون GPU)")
        T.shot("t08-fast-stroke")
        assertEquals(1, items.size)
        // Zig-zag corners must survive (not a straight line): at least ~20 vertices kept.
        assertTrue((items[0].pointCount) >= 20)
        T.click("close")
    }

    @Test fun t09_twoFingerZoom() {
        val l = T.importFixture("lesson.pptx")
        T.launch(l.id, 1)
        val board = T.waitBoardReady()
        T.click("tool_view")
        val before = T.bg { T.app.inkStore.load(l.id, 1) }.size
        val loc = IntArray(2); T.inst.runOnMainSync { board.getLocationOnScreen(loc) }
        val cx = loc[0] + board.width / 2f; val cy = loc[1] + board.height / 2f
        val ua = T.inst.uiAutomation
        val down = SystemClock.uptimeMillis()
        fun ev(action: Int, t: Long, d: Float, n: Int): MotionEvent {
            val props = Array(n) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(n) { k -> MotionEvent.PointerCoords().apply { x = cx + (if (k == 0) -d else d); y = cy; pressure = 1f; size = 1f } }
            return MotionEvent.obtain(down, t, action, n, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        }
        ua.injectInputEvent(ev(MotionEvent.ACTION_DOWN, down, 100f, 1), true)
        ua.injectInputEvent(ev(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), down + 10, 100f, 2), true)
        for (i in 1..20) ua.injectInputEvent(ev(MotionEvent.ACTION_MOVE, down + 10 + i * 10, 100f + i * 15f, 2), true)
        ua.injectInputEvent(ev(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), down + 250, 400f, 2), true)
        ua.injectInputEvent(ev(MotionEvent.ACTION_UP, down + 260, 400f, 1), true)
        SystemClock.sleep(800)
        val z = board.zoom
        val drawn = T.bg { T.app.inkStore.load(l.id, 1) }.size - before
        T.log("- t09 تكبير بإصبعين في وضع العرض: معامل التكبير = ${"%.2f".format(z)}، خطوط حبر نتجت عن الإيماءة = $drawn")
        assertEquals(0, drawn)
        T.shot("t09-zoomed")
        assertTrue("zoomed in", z > 1.5f)
        T.click("close")
    }

    @Test fun t10_whiteboardAndMathTools() {
        val l = kotlinx.coroutines.runBlocking { T.app.library.createBoard("سبورة اختبار", "axes", null) }
        T.launch(l.id)
        val board = T.waitBoardReady()
        T.click("tool_ruler"); T.click("tool_protractor")
        T.click("tool_shapes"); T.click("shape_ELLIPSE")
        val w = board.width; val h = board.height
        T.device.swipe(w / 8, h / 8, w / 4, h / 3, 20)
        SystemClock.sleep(900)
        T.shot("t10-board-tools")
        val items = T.bg { T.app.inkStore.load(l.id, 0) }
        T.log("- t10 سبورة رياضيات + مسطرة + منقلة + رسم دائرة: عناصر محفوظة = ${items.size}")
        assertTrue(items.any { it.kind == InkKind.SHAPE })
        T.click("add_page"); SystemClock.sleep(800)
        assertNotNull(T.device.findObject(By.text("2 من 2")))
        T.click("close")
    }

    @Test fun t11_builtInDeviceCheckPasses() {
        val checks = com.alborai.classroom.ui.selftest.SelfTest.run(T.app)
        for (c in checks) T.log("- t11 فحص الجهاز: ${c.status.mark} ${c.name}: ${c.detail}")
        val failed = checks.filter { it.status == com.alborai.classroom.ui.selftest.SelfTest.Status.FAIL }
        assertTrue("failed checks: $failed", failed.isEmpty())
    }

    @Test fun t12_selfTestScreenAndTouchProbe() {
        // Same entry the release build supports (adb ... --ez self_test true): runs the check at once.
        val i = android.content.Intent(T.inst.targetContext, MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(MainActivity.EXTRA_SELF_TEST, true)
        T.inst.targetContext.startActivity(i)
        assertNotNull("device check finished", T.device.wait(androidx.test.uiautomator.Until.findObject(By.res("selftest_verdict")), 90_000))
        val probe = T.device.wait(androidx.test.uiautomator.Until.findObject(By.desc(com.alborai.classroom.ui.selftest.TouchProbeView.DESCRIPTION)), 15_000)
            ?: throw AssertionError("touch probe view not found")
        val r = probe.visibleBounds
        T.device.swipe(r.left + 40, r.centerY(), r.right - 40, r.centerY() + 30, 40)
        SystemClock.sleep(800)
        assertNotNull("touch probe reported", T.device.wait(androidx.test.uiautomator.Until.findObject(By.textContains("معدل نقاط اللمس")), 5_000))
        assertTrue(java.io.File(T.app.library.exportDir, "device-check.md").readText().contains("تقرير فحص الجهاز"))
        T.shot("t12-device-check")
        T.log("- t12 شاشة فحص الجهاز: اكتمل الفحص، وقاس اختبار اللمس الإدخال الحقيقي، وحُفظ التقرير")
        T.click("selftest_close")
    }

    @Suppress("unused") private val keep = Bitmap.Config.ARGB_8888 to Canvas()
}
