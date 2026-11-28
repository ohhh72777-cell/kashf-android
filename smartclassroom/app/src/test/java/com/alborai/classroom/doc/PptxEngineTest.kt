package com.alborai.classroom.doc

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.alborai.classroom.doc.pptx.PptxPageSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** Opens real decks with the PPTX engine and renders them with the real Android graphics stack. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PptxEngineTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private fun fixture(n: String) = File(javaClass.classLoader!!.getResource("fixtures/$n").toURI())
    private val outDir = File("build/render").apply { mkdirs() }

    private fun save(b: Bitmap, name: String) = FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    /** Fraction of pixels that differ clearly from [bg]. */
    private fun inkCoverage(b: Bitmap, bg: Int = Color.WHITE): Float {
        var n = 0; var tot = 0
        for (y in 0 until b.height step 4) for (x in 0 until b.width step 4) {
            tot++
            val p = b.getPixel(x, y)
            if (Math.abs(Color.red(p) - Color.red(bg)) + Math.abs(Color.green(p) - Color.green(bg)) + Math.abs(Color.blue(p) - Color.blue(bg)) > 60) n++
        }
        return n.toFloat() / tot
    }

    @Test fun opensLessonAndRendersEverySlide() {
        val src = PptxPageSource(fixture("lesson.pptx"), AppFonts(ctx))
        assertEquals("hidden slide must be skipped", 7, src.pageCount)
        assertEquals(16f / 9f, src.aspect(0), 0.01f)
        for (i in 0 until src.pageCount) {
            val t0 = System.nanoTime()
            val b = src.render(i, 1920)
            val ms = (System.nanoTime() - t0) / 1e6
            println("slide ${i + 1}: ${b.width}x${b.height} in ${"%.0f".format(ms)} ms, coverage=${inkCoverage(b)}")
            save(b, "slide-${i + 1}.png")
            assertTrue("slide ${i + 1} looks blank", inkCoverage(b) > 0.003f)
        }
        src.close()
    }

    @Test fun clickBuildsRevealInOrder() {
        val src = PptxPageSource(fixture("lesson.pptx"), AppFonts(ctx))
        val slide = 5 // equation slide (0-based)
        assertEquals(2, src.buildSteps(slide))
        val s0 = src.render(slide, 1280, 0); val s1 = src.render(slide, 1280, 1); val s2 = src.render(slide, 1280, 2)
        save(s0, "build-0.png"); save(s1, "build-1.png"); save(s2, "build-2.png")
        val c0 = inkCoverage(s0); val c1 = inkCoverage(s1); val c2 = inkCoverage(s2)
        assertTrue("step 1 adds content ($c0 -> $c1)", c1 > c0)
        assertTrue("step 2 adds content ($c1 -> $c2)", c2 > c1)
        assertNotNull(src.notes(slide))
        assertTrue(src.notes(slide)!!.contains("المميز"))
        src.close()
    }

    @Test fun reportsEquationsAndHiddenSlides() {
        val src = PptxPageSource(fixture("lesson.pptx"), AppFonts(ctx))
        val features = src.issues.map { it.feature }
        assertTrue(features.toString(), "معادلات" in features)
        assertTrue(features.toString(), "شرائح مخفية" in features)
        assertTrue(features.toString(), "الحركات" in features)
        src.close()
    }

    @Test fun regionRenderMatchesFullRender() {
        val src = PptxPageSource(fixture("lesson.pptx"), AppFonts(ctx))
        val full = src.render(2, 1600)
        val part = src.renderRegion(2, 1600, 400, 200, 300, 200)
        var diff = 0
        for (y in 0 until 200 step 5) for (x in 0 until 300 step 5) {
            val a = full.getPixel(400 + x, 200 + y); val b = part.getPixel(x, y)
            if (Math.abs(Color.red(a) - Color.red(b)) > 40) diff++
        }
        assertTrue("region differs from full render at $diff samples", diff < 30)
        src.close()
    }

    @Test fun legacyPptIsRejectedWithAdvice() {
        try { PptxPageSource(fixture("legacy.ppt"), AppFonts(ctx)); fail("should reject") }
        catch (e: UnsupportedFileException) { assertTrue(e.advice.contains("PPTX")) }
    }

    @Test fun corruptFileIsRejectedNotCrash() {
        try { PptxPageSource(fixture("corrupt.pptx"), AppFonts(ctx)); fail("should reject") }
        catch (e: UnsupportedFileException) { assertTrue(e.reason.isNotEmpty()) }
    }
}
