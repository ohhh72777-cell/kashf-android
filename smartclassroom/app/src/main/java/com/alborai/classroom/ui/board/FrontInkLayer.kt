package com.alborai.classroom.ui.board

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.annotation.RequiresApi
import androidx.graphics.lowlatency.LowLatencyCanvasView
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Low-latency display of the stroke being written (Android 10+): its pieces are drawn straight
 * into a "front buffer" that is already on screen, skipping the normal 2–3 frame queue of the
 * View system. Only the DISPLAY of the live stroke uses this layer: every point is still recorded
 * by [BoardView] exactly as before, and the finished stroke is drawn by [BoardView] (vector ink),
 * so nothing can be lost here. At pen-up the layer is cleared in the same frame in which
 * [BoardView] shows the committed stroke.
 */
interface FrontInk {
    /** Draw a piece of the live stroke (view pixels). [eventTime]: newest point it contains. */
    fun draw(path: Path, color: Int, widthPx: Float, eventTime: Long)
    /** Hide and erase everything drawn on the layer (the stroke is now in [BoardView]). */
    fun clear()
    val view: View
    var metrics: PenMetrics?
}

@RequiresApi(Build.VERSION_CODES.Q)
class FrontInkLayer(context: Context) : FrontInk {
    private class Op(val path: Path, val color: Int, val width: Float, val t: Long)
    private val queue = ConcurrentLinkedQueue<Op>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    @Volatile override var metrics: PenMetrics? = null
    @Volatile private var newest = 0L

    private val llv = LowLatencyCanvasView(context).apply {
        setRenderCallback(object : LowLatencyCanvasView.Callback {
            override fun onRedrawRequested(canvas: Canvas, width: Int, height: Int) {
                // The whole scene lives in BoardView; this layer only ever holds the live stroke.
                canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            }
            override fun onDrawFrontBufferedLayer(canvas: Canvas, width: Int, height: Int) {
                while (true) {
                    val op = queue.poll() ?: break
                    paint.color = op.color; paint.strokeWidth = op.width
                    canvas.drawPath(op.path, paint)
                    if (op.t > newest) newest = op.t
                }
            }
            override fun onFrontBufferedLayerRenderComplete(
                frontBufferedLayerSurfaceControl: androidx.graphics.surface.SurfaceControlCompat,
                transaction: androidx.graphics.surface.SurfaceControlCompat.Transaction,
            ) {
                // Pixels are submitted to the compositor now (scan-out follows, outside the app).
                val t = newest
                if (t != 0L) { metrics?.draw?.add((SystemClock.uptimeMillis() - t).toDouble()); newest = 0L }
            }
        })
    }
    override val view: View get() = llv

    override fun draw(path: Path, color: Int, widthPx: Float, eventTime: Long) {
        queue.add(Op(path, color, widthPx, eventTime))
        llv.renderFrontBufferedLayer()
    }

    override fun clear() {
        queue.clear()
        llv.cancel()
        llv.clear()
    }

    companion object {
        /** Null when the device cannot do it (older Android, or the layer fails to start). */
        fun createOrNull(context: Context): FrontInk? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
            if (Build.FINGERPRINT == "robolectric") return null // JVM tests: no SurfaceControl
            return try { FrontInkLayer(context) } catch (e: Throwable) { Log.w("FrontInk", "front buffer not available", e); null }
        }
    }
}
