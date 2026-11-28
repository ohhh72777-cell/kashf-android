package com.alborai.classroom.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.alborai.classroom.ink.InkKind
import com.alborai.classroom.ink.InkPage
import com.alborai.classroom.ui.board.BoardView
import com.alborai.classroom.ui.board.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** Drives the real board view with touch events (page 1600x900 px => 1.6 px per page unit). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class BoardViewTest {
    private lateinit var v: BoardView
    private var changes = 0
    private var swipes = mutableListOf<Boolean>()

    @Before fun setUp() {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        v = BoardView(activity, null)
        v.measure(View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1600, 900)
        val bmp = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        v.setPage(bmp, 16f / 9f, InkPage(), false)
        v.listener = object : BoardView.Listener {
            override fun onInkChanged() { changes++ }
            override fun onSwipe(next: Boolean) { swipes += next }
        }
    }

    private fun ev(action: Int, t: Long, xs: FloatArray, ys: FloatArray, down: Long): MotionEvent {
        val props = Array(xs.size) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(xs.size) { MotionEvent.PointerCoords().apply { x = xs[it]; y = ys[it]; pressure = 1f; size = 0.05f; touchMajor = 10f } }
        return MotionEvent.obtain(down, t, action, xs.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    private fun drag(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 30) {
        val down = SystemClock.uptimeMillis()
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, down, floatArrayOf(x0), floatArrayOf(y0), down))
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            v.onTouchEvent(ev(MotionEvent.ACTION_MOVE, down + i * 8, floatArrayOf(x0 + (x1 - x0) * t), floatArrayOf(y0 + (y1 - y0) * t), down))
        }
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, down + steps * 8 + 8, floatArrayOf(x1), floatArrayOf(y1), down))
    }

    @Test fun penDrawsVectorStrokeInPageUnits() {
        v.tool = Tool.PEN
        drag(160f, 450f, 1440f, 450f)
        assertEquals(1, v.ink.items.size)
        val it = v.ink.items[0]
        assertEquals(InkKind.PEN, it.kind)
        assertEquals(100f, it.pts[0], 1f); assertEquals(900f, it.pts[it.pts.size - 2], 1f) // 1600 px wide page = 1000 units
        assertTrue(changes >= 1)
    }

    @Test fun partialEraserCutsAndUndoRestores() {
        v.tool = Tool.PEN; drag(160f, 450f, 1440f, 450f)
        v.tool = Tool.ERASER; v.eraserRadius = 10f
        drag(800f, 300f, 800f, 600f)
        assertEquals(2, v.ink.items.size)
        v.undo(); assertEquals(1, v.ink.items.size)
        v.redo(); assertEquals(2, v.ink.items.size)
        v.tool = Tool.STROKE_ERASER
        drag(400f, 420f, 400f, 480f)
        assertEquals(1, v.ink.items.size)
    }

    @Test fun shapesAndSmartShapes() {
        v.tool = Tool.RECT; drag(200f, 200f, 600f, 500f)
        assertEquals(InkKind.SHAPE, v.ink.items.last().kind)
        assertEquals(8, v.ink.items.last().pts.size)
        v.tool = Tool.PEN; v.smartShapes = true
        // Hand-drawn circle
        val down = SystemClock.uptimeMillis()
        val cx = 1100f; val cy = 450f; val r = 200f
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, down, floatArrayOf(cx + r), floatArrayOf(cy), down))
        for (i in 1..72) { val a = i / 70.0 * 2 * Math.PI; v.onTouchEvent(ev(MotionEvent.ACTION_MOVE, down + i * 8, floatArrayOf(cx + r * Math.cos(a).toFloat()), floatArrayOf(cy + r * Math.sin(a).toFloat()), down)) }
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, down + 700, floatArrayOf(cx + r), floatArrayOf(cy + 3), down))
        assertEquals(InkKind.SHAPE, v.ink.items.last().kind)
        v.undo() // "keep my handwriting"
        assertEquals(InkKind.PEN, v.ink.items.last().kind)
    }

    @Test fun rulerSnapsStrokeToStraightLine() {
        v.rulerVisible = true
        v.ruler.cx = 500f; v.ruler.cy = 300f; v.ruler.angle = 0f // edge at y = 300 - 28 = 272 units
        v.tool = Tool.PEN
        // Wobbly stroke just above the edge (y ~ 268 units => 428.8 px)
        val down = SystemClock.uptimeMillis()
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, down, floatArrayOf(500f), floatArrayOf(428f), down))
        for (i in 1..30) v.onTouchEvent(ev(MotionEvent.ACTION_MOVE, down + i * 8, floatArrayOf(500f + i * 20f), floatArrayOf(428f + if (i % 2 == 0) 6f else -6f), down))
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, down + 300, floatArrayOf(1100f), floatArrayOf(428f), down))
        val it = v.ink.items.single()
        assertEquals(InkKind.SHAPE, it.kind); assertEquals(4, it.pts.size)
        assertEquals(it.pts[1], it.pts[3], 0.01f) // perfectly horizontal
    }

    @Test fun twoWritersWhenMultiWriterIsOn() {
        v.tool = Tool.PEN; v.multiWriter = true
        val d = SystemClock.uptimeMillis()
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, d, floatArrayOf(200f), floatArrayOf(200f), d))
        for (i in 1..20) v.onTouchEvent(ev(MotionEvent.ACTION_MOVE, d + i * 8, floatArrayOf(200f + i * 10), floatArrayOf(200f), d))
        v.onTouchEvent(ev(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), d + 300, floatArrayOf(400f, 300f), floatArrayOf(200f, 600f), d))
        for (i in 1..20) v.onTouchEvent(ev(MotionEvent.ACTION_MOVE, d + 300 + i * 8, floatArrayOf(400f + i * 5, 300f + i * 10), floatArrayOf(200f, 600f), d))
        v.onTouchEvent(ev(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), d + 600, floatArrayOf(500f, 500f), floatArrayOf(200f, 600f), d))
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, d + 620, floatArrayOf(500f), floatArrayOf(200f), d))
        assertEquals(2, v.ink.items.size)
    }

    @Test fun swipeInViewModeChangesSlide() {
        v.tool = Tool.VIEW
        drag(1200f, 450f, 400f, 460f, steps = 10)
        drag(400f, 450f, 1200f, 460f, steps = 10)
        assertEquals(listOf(true, false), swipes)
        assertTrue(v.ink.items.isEmpty()) // navigating never draws
    }

    @Test fun lassoMovesSelection() {
        v.tool = Tool.PEN; drag(300f, 300f, 500f, 300f)
        val before = v.ink.items[0].pts[0]
        v.tool = Tool.LASSO
        val d = SystemClock.uptimeMillis()
        val lasso = listOf(250f to 250f, 550f to 250f, 550f to 350f, 250f to 350f, 250f to 255f)
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, d, floatArrayOf(250f), floatArrayOf(250f), d))
        lasso.forEachIndexed { i, p -> v.onTouchEvent(ev(MotionEvent.ACTION_MOVE, d + i * 10 + 10, floatArrayOf(p.first), floatArrayOf(p.second), d)) }
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, d + 100, floatArrayOf(250f), floatArrayOf(255f), d))
        assertEquals(1, v.selectionCount)
        drag(400f, 300f, 560f, 300f) // move by 160 px = 100 units
        assertEquals(before + 100f, v.ink.items[0].pts[0], 1.5f)
    }

    @Test fun maskHidesUntilRevealed() {
        v.tool = Tool.MASK; drag(200f, 200f, 600f, 400f)
        assertEquals(InkKind.MASK, v.ink.items.single().kind)
        v.tool = Tool.REVEAL
        val d = SystemClock.uptimeMillis()
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, d, floatArrayOf(400f), floatArrayOf(300f), d))
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, d + 50, floatArrayOf(400f), floatArrayOf(300f), d))
        assertTrue(v.revealed.contains(v.ink.items.single().id))
    }

    @Test fun rendersWithOverlaysWithoutCrashing() {
        v.tool = Tool.PEN; drag(160f, 450f, 1440f, 450f)
        v.rulerVisible = true; v.protractorVisible = true
        v.ruler.cy = 150f
        File("build/render").mkdirs()
        val tools = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(tools))
        FileOutputStream("build/render/boardview-tools.png").use { tools.compress(Bitmap.CompressFormat.PNG, 100, it) }
        v.curtainOn = true
        v.tool = Tool.SPOTLIGHT
        val bmp = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        FileOutputStream("build/render/boardview.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        v.commitProtractorAngle(Color.RED)
        assertTrue(v.ink.items.size >= 5)
    }
}
