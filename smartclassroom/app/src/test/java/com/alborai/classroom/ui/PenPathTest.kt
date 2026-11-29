package com.alborai.classroom.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.alborai.classroom.ink.InkPage
import com.alborai.classroom.ui.board.BoardView
import com.alborai.classroom.ui.board.FrontInk
import com.alborai.classroom.ui.board.PenMetrics
import com.alborai.classroom.ui.board.Tool
import com.alborai.classroom.ui.present.ToolbarPlacement
import com.alborai.classroom.ui.selftest.PenReport
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.cos
import kotlin.math.sin

/** 0.1.2 pen path: no point is lost or changed by the faster drawing, and the front layer hand-off. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class PenPathTest {
    private fun board(path: BoardView.InkPath, front: FrontInk? = null): BoardView {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val v = BoardView(activity, null)
        v.measure(View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1600, 900)
        v.setPage(Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }, 16f / 9f, InkPage(), false)
        v.tool = Tool.PEN
        v.frontInk = front
        v.inkPath = path
        return v
    }

    private fun ev(action: Int, t: Long, xs: FloatArray, ys: FloatArray, down: Long, hist: List<Pair<Float, Float>> = emptyList()): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
        fun c(x: Float, y: Float) = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 0.05f; touchMajor = 10f })
        val (x0, y0) = hist.firstOrNull() ?: (xs[0] to ys[0])
        val e = MotionEvent.obtain(down, t - hist.size, action, 1, props, c(x0, y0), 0, 0, 1f, 1f, 0, 0, 0, 0)
        for (k in 1 until hist.size) e.addBatch(t - hist.size + k, c(hist[k].first, hist[k].second), 0)
        if (hist.isNotEmpty()) e.addBatch(t, c(xs[0], ys[0]), 0)
        return e
    }

    /** A spiral written fast: several points per MotionEvent (historical samples), 400 points. */
    private fun write(v: BoardView, frames: Boolean = false, onFrame: (Int) -> Unit = {}) {
        val down = 1000L
        fun p(i: Int): Pair<Float, Float> { val a = i / 14f; val r = 40f + i * 0.6f; return 800f + r * cos(a) to 450f + r * sin(a) }
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, down, floatArrayOf(p(0).first), floatArrayOf(p(0).second), down))
        var i = 1; var k = 0
        while (i < 400) {
            val batch = (i until minOf(i + 4, 400)).map { p(it) }
            val last = batch.last()
            v.onTouchEvent(ev(MotionEvent.ACTION_MOVE, down + i * 2L + 8, floatArrayOf(last.first), floatArrayOf(last.second), down, batch.dropLast(1)))
            if (frames) onFrame(k++)
            i += 4
        }
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, down + 900, floatArrayOf(p(399).first), floatArrayOf(p(399).second), down))
    }

    @Test fun everyModeRecordsExactlyTheSamePoints() {
        val ref = board(BoardView.InkPath.COMPAT_011).also { write(it) }.ink.items.single().pts
        val opt = board(BoardView.InkPath.OPTIMIZED).also { write(it) }.ink.items.single().pts
        val fr = board(BoardView.InkPath.FRONT, FakeFront()).also { write(it) }.ink.items.single().pts
        assertArrayEquals("optimised drawing changes nothing in the saved stroke", ref, opt, 0f)
        assertArrayEquals("front-layer drawing changes nothing in the saved stroke", ref, fr, 0f)
        assertTrue(ref.size > 40)
    }

    @Test fun liveStrokeLooksTheSameAsBefore() {
        // Mid-stroke frames of 0.1.1 and 0.1.2 must show the same ink (pieces join without gaps).
        fun shot(path: BoardView.InkPath): IntArray {
            val v = board(path); val bmp = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
            var px = IntArray(0)
            write(v, frames = true) { k -> if (k == 80) { v.draw(Canvas(bmp)); px = IntArray(1600 * 900).also { bmp.getPixels(it, 0, 1600, 0, 0, 1600, 900) } } }
            return px
        }
        val a = shot(BoardView.InkPath.COMPAT_011); val b = shot(BoardView.InkPath.OPTIMIZED)
        var inkA = 0; var diff = 0
        for (i in a.indices) {
            val da = Color.red(a[i]) < 128; val db = Color.red(b[i]) < 128
            if (da) inkA++
            if (da != db) diff++
        }
        assertTrue("stroke visible mid-way ($inkA px)", inkA > 2000)
        assertTrue("0.1.2 live stroke differs from 0.1.1 in $diff of $inkA ink pixels", diff < inkA / 50)
    }

    private class FakeFront : FrontInk {
        val bounds = RectF(); var draws = 0; var clears = 0
        override fun draw(path: Path, color: Int, widthPx: Float, eventTime: Long) {
            val r = RectF(); path.computeBounds(r, true); if (draws == 0) bounds.set(r) else bounds.union(r); draws++
        }
        override fun clear() { clears++ }
        override val view: View get() = throw UnsupportedOperationException()
        override var metrics: PenMetrics? = null
    }

    @Test fun frontLayerGetsTheLiveStrokeAndIsClearedAtPenUp() {
        val f = FakeFront()
        val v = board(BoardView.InkPath.FRONT, f)
        var drawsAtUp = -1
        write(v, frames = true) { if (it == 98) drawsAtUp = f.draws }
        assertTrue("one draw per MotionEvent, not per point (${f.draws})", f.draws in 90..110)
        assertEquals("cleared exactly once, at pen-up", 1, f.clears)
        // The spiral is centred at (800, 450) px with radius up to ~280 px.
        assertTrue(f.bounds.toString(), f.bounds.left > 450 && f.bounds.right < 1150 && f.bounds.top > 100 && f.bounds.bottom < 800)
        assertEquals(1, v.ink.items.size)
        assertTrue(drawsAtUp > 0)
    }

    @Test fun highlighterAndSecondWriterStayOnTheNormalPath() {
        val f = FakeFront()
        val v = board(BoardView.InkPath.FRONT, f)
        v.tool = Tool.HIGHLIGHTER
        write(v)
        assertEquals("translucent highlighter never uses the front layer", 0, f.draws)
        assertEquals(1, v.ink.items.size)
    }

    @Test fun twoFingersRightAwayCancelTheFrontLayer() {
        val f = FakeFront()
        val v = board(BoardView.InkPath.FRONT, f)
        val down = 1000L
        val props = Array(2) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(2) { MotionEvent.PointerCoords().apply { x = 600f + it * 300; y = 400f; pressure = 1f; size = 0.05f } }
        v.onTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0))
        v.onTouchEvent(MotionEvent.obtain(down, down + 30, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0))
        assertEquals("front layer cleared when the gesture becomes a zoom", 1, f.clears)
        assertEquals(0, v.ink.items.size)
    }

    // ------------------------------------------------------------ measurements

    @Test fun metricsPercentilesGapsAndRate() {
        val m = PenMetrics()
        m.strokeStart(0)
        var t = 0L
        repeat(200) { t += if (it == 100) 40 else 4; m.point(t) } // one 40 ms hole in a 250 Hz stream
        m.strokeEnd()
        for (x in 1..100) m.draw.add(x.toDouble())
        val s = m.snapshot()
        assertEquals(201, s.points)
        assertEquals(4.0, s.intervalMedian, 0.0)
        assertEquals(1, s.gaps)
        assertEquals(40.0, s.intervalMax, 0.0)
        assertEquals(95.0, s.drawP95, 0.0)
        assertEquals(50.5, s.drawAvg, 1e-9)
        assertEquals(201 / (t / 1000.0), s.pointsPerSec, 1e-6)
    }

    @Test fun diagnosisBlamesTheTouchFrameWhenItIsSlow() {
        val m = PenMetrics(); m.strokeStart(0); var t = 0L
        repeat(300) { t += 16; m.point(t) } // 62 points per second
        m.strokeEnd(); repeat(50) { m.draw.add(3.0); m.delivery.add(2.0) }
        val d = PenReport.diagnosis(mapOf(BoardView.InkPath.OPTIMIZED to m.snapshot()), 16.7)
        assertTrue(d.joinToString("\n"), d.any { "Touch Frame" in it })
        assertTrue(d.any { "لا تأخير يُذكر" in it })
    }

    @Test fun toolbarSnapsToTheNearestEdgeOrStaysWhereDropped() {
        assertEquals(0f, ToolbarPlacement.snapX(30f, 1500f, 140f), 0f)
        assertEquals(1f, ToolbarPlacement.snapX(1450f, 1500f, 140f), 0f)
        assertEquals(0.5f, ToolbarPlacement.snapX(750f, 1500f, 140f), 1e-6f)
        assertEquals(1f, ToolbarPlacement.snapX(0f, 0f, 140f), 0f)
        assertTrue(ToolbarPlacement.onRight(1f)); assertTrue(!ToolbarPlacement.onRight(0f))
        assertEquals(1f, ToolbarPlacement.clampY(3f), 0f)
    }
}
