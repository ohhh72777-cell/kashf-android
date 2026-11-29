package com.alborai.classroom.ui.board

import android.view.Choreographer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Bounded sample store with average / percentile / max (thread-safe). */
class Samples(private val cap: Int = 20_000) {
    private val v = DoubleArray(cap)
    private var n = 0
    @Synchronized fun add(x: Double) { v[n % cap] = x; n++ }
    @Synchronized fun clear() { n = 0 }
    val count: Int @Synchronized get() = minOf(n, cap)
    @Synchronized fun avg(): Double { val c = count; if (c == 0) return Double.NaN; var s = 0.0; for (i in 0 until c) s += v[i]; return s / c }
    @Synchronized fun countAbove(limit: Double): Int { var c = 0; for (i in 0 until count) if (v[i] > limit) c++; return c }
    @Synchronized fun max(): Double { val c = count; if (c == 0) return Double.NaN; var m = v[0]; for (i in 1 until c) m = max(m, v[i]); return m }
    /** Nearest-rank percentile, q in 0..1. */
    @Synchronized fun pct(q: Double): Double {
        val c = count; if (c == 0) return Double.NaN
        val s = v.copyOf(c); s.sort()
        return s[(ceil(q * c).toInt() - 1).coerceIn(0, c - 1)]
    }
}

/**
 * What the app can measure about the pen on the device itself. Times come from the system's own
 * input timestamps (MotionEvent.eventTime, set by Android when the touch report arrives from the
 * driver), so they include Android's input delivery and the app's work, but NOT the time the
 * board's touch frame needs to detect the pen (before Android) nor the display scan-out (after).
 */
class PenMetrics {
    /** Android timestamp of the touch report -> the app receives the event (ms). */
    val delivery = Samples()
    /** Android timestamp of the newest point -> its drawing is handed to the GPU/display (ms). */
    val draw = Samples()
    /** Time between consecutive touch points inside a stroke (ms). */
    val interval = Samples()
    @Volatile var points = 0; private set
    @Volatile var strokes = 0; private set
    private var strokeMs = 0.0
    private var strokeFirst = 0L; private var strokeLast = 0L; private var lastPointT = 0L
    @Volatile var frames = 0; private set
    @Volatile var droppedFrames = 0; private set
    @Volatile var maxFrameGapMs = 0.0; private set
    var vsyncMs = 1000.0 / 60

    fun reset() {
        delivery.clear(); draw.clear(); interval.clear()
        points = 0; strokes = 0; strokeMs = 0.0; frames = 0; droppedFrames = 0; maxFrameGapMs = 0.0
    }

    fun strokeStart(t: Long) { strokeFirst = t; strokeLast = t; lastPointT = t; points++; strokes++ }
    fun point(t: Long) {
        if (lastPointT != 0L && t >= lastPointT) interval.add((t - lastPointT).toDouble())
        lastPointT = t; strokeLast = t; points++
    }
    fun strokeEnd() { strokeMs += (strokeLast - strokeFirst).toDouble(); lastPointT = 0L }

    // ------------------------------------------------------------ frame pacing during strokes
    private var frameActive = false
    private var lastFrameNs = 0L
    private val frameCb = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            if (!frameActive) { lastFrameNs = 0L; return }
            if (lastFrameNs != 0L) {
                val gap = (t - lastFrameNs) / 1e6
                frames++
                maxFrameGapMs = max(maxFrameGapMs, gap)
                if (gap > vsyncMs * 1.5) droppedFrames += (gap / vsyncMs).roundToInt() - 1
            }
            lastFrameNs = t
            Choreographer.getInstance().postFrameCallback(this)
        }
    }
    /** Main thread only. Counts display frames the UI thread missed while the pen is down. */
    fun framesWhileDrawing(on: Boolean) {
        if (on == frameActive) return
        frameActive = on
        if (on) { lastFrameNs = 0L; runCatching { Choreographer.getInstance().postFrameCallback(frameCb) } }
    }

    data class Snapshot(
        val strokes: Int, val points: Int, val pointsPerSec: Double,
        val deliveryAvg: Double, val deliveryP95: Double, val deliveryMax: Double,
        val drawAvg: Double, val drawP95: Double, val drawMax: Double, val drawSamples: Int,
        val intervalMedian: Double, val intervalP95: Double, val intervalMax: Double,
        /** Intervals > 3x the median: likely points the touch frame did not report. */
        val gaps: Int,
        val frames: Int, val droppedFrames: Int, val maxFrameGapMs: Double,
    ) {
        val droppedPct get() = if (frames + droppedFrames == 0) 0.0 else 100.0 * droppedFrames / (frames + droppedFrames)
    }

    fun snapshot(): Snapshot {
        val med = interval.pct(0.5)
        val sec = strokeMs / 1000.0
        return Snapshot(
            strokes, points, if (sec > 0) points / sec else Double.NaN,
            delivery.avg(), delivery.pct(0.95), delivery.max(),
            draw.avg(), draw.pct(0.95), draw.max(), draw.count,
            med, interval.pct(0.95), interval.max(), if (med.isNaN()) 0 else interval.countAbove(med * 3),
            frames, droppedFrames, maxFrameGapMs,
        )
    }
}
