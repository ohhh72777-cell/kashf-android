package com.alborai.classroom.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import com.alborai.classroom.ink.InkPage
import com.alborai.classroom.ui.board.BoardView
import com.alborai.classroom.ui.board.Tool
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.sin

/**
 * CPU cost of the pen path on the JVM (Robolectric + real Skia, software canvas): one long
 * handwriting stroke, one MotionEvent per sample, one frame drawn per event (worst case).
 * The 0.1.1 drawing code is still inside BoardView (InkPath.COMPAT_011, for the on-board A/B test),
 * so both are measured in the same run, 3 times each (median). The cost of drawing an empty frame
 * (page image) is measured too and subtracted, leaving the live stroke's own cost. It reports
 * numbers; it does not assert on time (machines differ). These are NOT board latencies.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class PenBenchmarkTest {

    private fun ev(action: Int, t: Long, x: Float, y: Float, down: Long): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 0.05f; touchMajor = 10f })
        return MotionEvent.obtain(down, t, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    private data class Run(val points: Int, val inputUsPerEvent: Double, val inputLastUs: Double, val drawUsPerFrame: Double, val drawLastUs: Double, val baseUs: Double)

    private fun run(points: Int, path: BoardView.InkPath): Run {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val v = BoardView(activity, null)
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 1080)
        v.setPage(Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }, 16f / 9f, InkPage(), false)
        v.tool = Tool.PEN
        v.inkPath = path
        val frame = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frame)
        // Empty frame (page image only): the fixed part of every frame.
        repeat(5) { v.draw(Canvas(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))) }
        val b0 = System.nanoTime(); repeat(20) { v.draw(Canvas(frame)) }; val baseUs = (System.nanoTime() - b0) / 1e3 / 20
        val down = 1_000L
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, down, 100f, 540f, down))
        var inputNs = 0L; var drawNs = 0L
        var lastInput = 0L; var lastDraw = 0L
        val tail = points / 10 // the last 10 % of the stroke shows the cost at full length
        for (i in 1..points) {
            // A long, wavy line of "handwriting" across the board, ~4 ms per sample.
            val x = 100f + i * (1700f / points); val y = 540f + 180f * sin(i / 9f)
            val e = ev(MotionEvent.ACTION_MOVE, down + i * 4L, x, y, down)
            val a = System.nanoTime(); v.onTouchEvent(e); val b = System.nanoTime()
            v.draw(canvas); val c = System.nanoTime()
            e.recycle()
            inputNs += b - a; drawNs += c - b
            if (i > points - tail) { lastInput += b - a; lastDraw += c - b }
        }
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, down + points * 4L + 4, 1800f, 540f, down))
        assertEquals(1, v.ink.items.size)
        return Run(points, inputNs / 1e3 / points, lastInput / 1e3 / tail, drawNs / 1e3 / points, lastDraw / 1e3 / tail, baseUs)
    }

    private fun median(rs: List<Run>, f: (Run) -> Double) = rs.map(f).sorted()[rs.size / 2]

    @Test fun longStrokeCost() {
        run(300, BoardView.InkPath.OPTIMIZED); run(300, BoardView.InkPath.COMPAT_011) // warm-up (JIT, Skia)
        val out = StringBuilder("mode | points | input µs/event (avg / last 10%) | stroke draw µs/frame above empty frame (avg / last 10%) | empty frame µs\n")
        for (n in listOf(300, 1000, 3000)) for (m in listOf(BoardView.InkPath.COMPAT_011, BoardView.InkPath.OPTIMIZED)) {
            val rs = (1..3).map { run(n, m) }
            val base = median(rs) { it.baseUs }
            out.append("%s | %d | %.1f / %.1f | %.0f / %.0f | %.0f\n".format(
                if (m == BoardView.InkPath.COMPAT_011) "0.1.1" else "0.1.2", n,
                median(rs) { it.inputUsPerEvent }, median(rs) { it.inputLastUs },
                median(rs) { it.drawUsPerFrame } - base, median(rs) { it.drawLastUs } - base, base))
        }
        println(out)
        File("build/pen-benchmark.txt").apply { parentFile?.mkdirs() }.writeText(out.toString())
    }
}
