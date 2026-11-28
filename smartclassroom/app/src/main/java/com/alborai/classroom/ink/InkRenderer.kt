package com.alborai.classroom.ink

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Draws ink items on a canvas whose matrix already maps page units -> pixels.
 * Paths are cached per item id (items are immutable) so redraws do not rebuild geometry.
 */
class InkRenderer(private val mathTypeface: Typeface? = null) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = mathTypeface
    }
    private val pathCache = object : LinkedHashMap<Long, Path>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Path>?) = size > 4000
    }

    /** [revealedMasks]: ids of masks the teacher has uncovered (drawn as a faint outline only). */
    fun draw(c: Canvas, items: List<InkItem>, revealedMasks: Set<Long> = emptySet(), showMasks: Boolean = true) {
        for (it in items) drawItem(c, it, revealedMasks.contains(it.id), showMasks)
    }

    fun drawItem(c: Canvas, it: InkItem, revealed: Boolean = false, showMasks: Boolean = true) {
        when (it.kind) {
            InkKind.TEXT -> drawText(c, it)
            InkKind.MASK -> if (showMasks) drawMask(c, it, revealed)
            else -> {
                val path = pathCache.getOrPut(it.id) { buildPath(it) }
                if (it.flags and InkFlags.FILLED != 0) {
                    fill.color = it.color
                    c.drawPath(path, fill)
                }
                stroke.color = it.color
                stroke.strokeWidth = it.width
                stroke.strokeCap = if (it.kind == InkKind.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
                stroke.pathEffect = if (it.flags and InkFlags.DASHED != 0) DashPathEffect(floatArrayOf(it.width * 3, it.width * 2.2f), 0f) else null
                if (it.pointCount == 1) {
                    fill.color = it.color
                    c.drawCircle(it.pts[0], it.pts[1], it.width / 2, fill)
                } else c.drawPath(path, stroke)
                if (it.flags and InkFlags.ARROW_END != 0 && it.pointCount >= 2) {
                    val n = it.pts.size
                    arrowHead(c, it.pts[n - 4], it.pts[n - 3], it.pts[n - 2], it.pts[n - 1], it.width, it.color)
                }
                if (it.flags and InkFlags.ARROW_START != 0 && it.pointCount >= 2) {
                    arrowHead(c, it.pts[2], it.pts[3], it.pts[0], it.pts[1], it.width, it.color)
                }
            }
        }
    }

    private fun drawText(c: Canvas, it: InkItem) {
        text.color = it.color
        text.textSize = it.width
        c.drawText(it.text, it.pts[0], it.pts[1], text)
    }

    private fun drawMask(c: Canvas, it: InkItem, revealed: Boolean) {
        if (it.pts.size < 4) return
        val l = minOf(it.pts[0], it.pts[2]); val r = maxOf(it.pts[0], it.pts[2])
        val t = minOf(it.pts[1], it.pts[3]); val b = maxOf(it.pts[1], it.pts[3])
        if (!revealed) {
            fill.color = it.color
            c.drawRoundRect(l, t, r, b, 6f, 6f, fill)
            // Small "tap to reveal" hint dot in the corner, visible to the teacher only as a cue.
            fill.color = Color.argb(140, 255, 255, 255)
            c.drawCircle(r - 14f, t + 14f, 6f, fill)
        } else {
            stroke.pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
            stroke.color = Color.argb(90, 120, 120, 120)
            stroke.strokeWidth = 2f
            c.drawRoundRect(l, t, r, b, 6f, 6f, stroke)
            stroke.pathEffect = null
        }
    }

    private fun arrowHead(c: Canvas, fx: Float, fy: Float, tx: Float, ty: Float, w: Float, color: Int) {
        val a = atan2(ty - fy, tx - fx)
        val len = maxOf(14f, w * 4.5f)
        val spread = 0.45f
        val p = Path().apply {
            moveTo(tx, ty)
            lineTo(tx - len * cos(a - spread), ty - len * sin(a - spread))
            lineTo(tx - len * cos(a + spread), ty - len * sin(a + spread))
            close()
        }
        fill.color = color
        c.drawPath(p, fill)
    }

    companion object {
        /** Smooth freehand strokes with quadratic curves through segment midpoints. */
        fun buildPath(it: InkItem): Path {
            val p = it.pts
            val path = Path()
            if (p.size < 2) return path
            path.moveTo(p[0], p[1])
            if (it.kind == InkKind.SHAPE) {
                var i = 2
                while (i < p.size) { path.lineTo(p[i], p[i + 1]); i += 2 }
                if (it.flags and InkFlags.CLOSED != 0) path.close()
                return path
            }
            appendSmooth(path, p, 0, p.size)
            return path
        }

        /** Appends points [from, to) (indices into the float array) as a smoothed curve. */
        fun appendSmooth(path: Path, p: FloatArray, from: Int, to: Int) {
            val n = (to - from) / 2
            if (n == 1) { path.lineTo(p[from] + 0.01f, p[from + 1]); return }
            if (n == 2) { path.lineTo(p[from + 2], p[from + 3]); return }
            var i = from + 2
            while (i + 2 < to) {
                val mx = (p[i] + p[i + 2]) / 2; val my = (p[i + 1] + p[i + 3]) / 2
                path.quadTo(p[i], p[i + 1], mx, my)
                i += 2
            }
            path.lineTo(p[to - 2], p[to - 1])
        }

        fun length(p: FloatArray): Float {
            var s = 0f; var i = 2
            while (i < p.size) { s += hypot(p[i] - p[i - 2], p[i + 1] - p[i - 1]); i += 2 }
            return s
        }
    }
}
