package com.alborai.classroom.ink

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object InkGeometry {

    fun distToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-6f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    /** True when the circle (x,y,r) touches the item's drawn outline (or its area for masks / text / filled). */
    fun hits(item: InkItem, x: Float, y: Float, r: Float): Boolean {
        val b = item.bounds()
        if (x < b[0] - r || x > b[2] + r || y < b[1] - r || y > b[3] + r) return false
        when (item.kind) {
            InkKind.TEXT, InkKind.MASK -> return true
            else -> {}
        }
        if (item.flags and InkFlags.FILLED != 0 && pointInPolygon(item.pts, x, y)) return true
        val p = item.pts
        val reach = r + item.width / 2
        if (p.size == 2) return hypot(x - p[0], y - p[1]) <= reach
        var i = 0
        while (i + 3 < p.size) {
            if (distToSegment(x, y, p[i], p[i + 1], p[i + 2], p[i + 3]) <= reach) return true
            i += 2
        }
        if (item.flags and InkFlags.CLOSED != 0 && p.size >= 6) {
            if (distToSegment(x, y, p[p.size - 2], p[p.size - 1], p[0], p[1]) <= reach) return true
        }
        return false
    }

    fun pointInPolygon(poly: FloatArray, x: Float, y: Float): Boolean {
        var inside = false
        val n = poly.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val xi = poly[2 * i]; val yi = poly[2 * i + 1]
            val xj = poly[2 * j]; val yj = poly[2 * j + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi + 1e-9f) + xi) inside = !inside
            j = i
        }
        return inside
    }

    /**
     * Partial eraser: removes the parts of a PEN/HIGHLIGHTER stroke within radius [r] of (x,y).
     * Returns null when untouched, else the remaining pieces (possibly empty).
     * Shapes, text and masks are erased whole (splitting an exact shape is not useful).
     */
    fun eraseAt(item: InkItem, x: Float, y: Float, r: Float): List<InkItem>? {
        if (!hits(item, x, y, r)) return null
        if (item.kind != InkKind.PEN && item.kind != InkKind.HIGHLIGHTER) return emptyList()
        val p = densify(item.pts, max(1f, r / 3))
        val pieces = ArrayList<InkItem>()
        var cur = FloatArrayBuilder()
        val reach = r + item.width / 2
        var i = 0
        while (i < p.size) {
            val inside = hypot(p[i] - x, p[i + 1] - y) <= reach
            if (inside) {
                if (cur.size >= 4) pieces += item.withPoints(InkIds.next(), cur.toArray())
                cur = FloatArrayBuilder()
            } else cur.add(p[i], p[i + 1])
            i += 2
        }
        if (cur.size >= 4) pieces += item.withPoints(InkIds.next(), cur.toArray())
        return pieces
    }

    /** Inserts points so consecutive points are at most [step] apart (needed for precise partial erase). */
    fun densify(p: FloatArray, step: Float): FloatArray {
        if (p.size < 4) return p
        val out = FloatArrayBuilder(p.size)
        out.add(p[0], p[1])
        var i = 2
        while (i < p.size) {
            val ax = p[i - 2]; val ay = p[i - 1]; val bx = p[i]; val by = p[i + 1]
            val d = hypot(bx - ax, by - ay)
            val n = (d / step).toInt()
            for (k in 1..n) { val t = k / (n + 1f); out.add(ax + (bx - ax) * t, ay + (by - ay) * t) }
            out.add(bx, by)
            i += 2
        }
        return out.toArray()
    }

    /** Item is selected by lasso when most of its points are inside the lasso polygon. */
    fun inLasso(item: InkItem, lasso: FloatArray): Boolean {
        if (lasso.size < 6) return false
        if (item.kind == InkKind.TEXT || item.kind == InkKind.MASK) {
            val b = item.bounds()
            return pointInPolygon(lasso, (b[0] + b[2]) / 2, (b[1] + b[3]) / 2)
        }
        val n = item.pointCount
        if (n == 0) return false
        var inside = 0
        for (i in 0 until n) if (pointInPolygon(lasso, item.pts[2 * i], item.pts[2 * i + 1])) inside++
        return inside * 2 > n || (n <= 2 && inside > 0)
    }

    fun unionBounds(items: Collection<InkItem>): FloatArray? {
        if (items.isEmpty()) return null
        val r = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (it in items) {
            val b = it.bounds()
            r[0] = min(r[0], b[0]); r[1] = min(r[1], b[1]); r[2] = max(r[2], b[2]); r[3] = max(r[3], b[3])
        }
        return r
    }

    /** Ramer–Douglas–Peucker simplification; keeps stroke shape, cuts stored points. */
    fun simplify(p: FloatArray, eps: Float): FloatArray {
        val n = p.size / 2
        if (n < 3) return p
        val keep = BooleanArray(n); keep[0] = true; keep[n - 1] = true
        val stack = ArrayDeque<IntArray>(); stack.addLast(intArrayOf(0, n - 1))
        while (stack.isNotEmpty()) {
            val (s, e) = stack.removeLast().let { it[0] to it[1] }
            var maxD = 0f; var idx = -1
            for (i in s + 1 until e) {
                val d = distToSegment(p[2 * i], p[2 * i + 1], p[2 * s], p[2 * s + 1], p[2 * e], p[2 * e + 1])
                if (d > maxD) { maxD = d; idx = i }
            }
            if (idx >= 0 && maxD > eps) { keep[idx] = true; stack.addLast(intArrayOf(s, idx)); stack.addLast(intArrayOf(idx, e)) }
        }
        val out = FloatArrayBuilder(n)
        for (i in 0 until n) if (keep[i]) out.add(p[2 * i], p[2 * i + 1])
        return out.toArray()
    }

    fun ellipsePoints(cx: Float, cy: Float, rx: Float, ry: Float, rot: Float = 0f, segments: Int = 96): FloatArray {
        val out = FloatArray(segments * 2)
        val c = cos(rot); val s = sin(rot)
        for (i in 0 until segments) {
            val a = 2 * PI * i / segments
            val x = rx * cos(a).toFloat(); val y = ry * sin(a).toFloat()
            out[2 * i] = cx + x * c - y * s; out[2 * i + 1] = cy + x * s + y * c
        }
        return out
    }

    fun arcPoints(cx: Float, cy: Float, r: Float, startRad: Float, sweepRad: Float): FloatArray {
        val segs = max(8, (abs(sweepRad) / (2 * PI) * 128).toInt())
        val out = FloatArray((segs + 1) * 2)
        for (i in 0..segs) {
            val a = startRad + sweepRad * i / segs
            out[2 * i] = cx + r * cos(a); out[2 * i + 1] = cy + r * sin(a)
        }
        return out
    }

    fun angleDeg(cx: Float, cy: Float, x: Float, y: Float) = Math.toDegrees(atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat()
}

class FloatArrayBuilder(cap: Int = 64) {
    private var a = FloatArray(max(4, cap))
    var size = 0; private set
    fun add(x: Float, y: Float) {
        if (size + 2 > a.size) a = a.copyOf(a.size * 2)
        a[size++] = x; a[size++] = y
    }
    fun lastX() = a[size - 2]
    fun lastY() = a[size - 1]
    /** Direct read, no copy (the pen path reads the last few points on every sample). */
    operator fun get(i: Int): Float = a[i]
    fun toArray(): FloatArray = a.copyOf(size)
    fun clear() { size = 0 }
}

/**
 * Smart Shapes: recognises a single freehand stroke as a line, circle/ellipse, triangle,
 * rectangle/square or general polygon. Returns null when the stroke is not clearly a shape,
 * so normal handwriting is never converted by accident.
 */
object ShapeRecognizer {

    data class Result(val name: String, val pts: FloatArray, val closed: Boolean)

    fun recognize(raw: FloatArray): Result? {
        val n = raw.size / 2
        if (n < 4) return null
        val b = bounds(raw)
        val w = b[2] - b[0]; val h = b[3] - b[1]
        val diag = hypot(w, h)
        if (diag < 25f) return null // too small: probably a letter or dot
        val pathLen = pathLength(raw)

        // Line: endpoints far apart and every point close to the chord.
        val sx = raw[0]; val sy = raw[1]; val ex = raw[raw.size - 2]; val ey = raw[raw.size - 1]
        val chord = hypot(ex - sx, ey - sy)
        if (chord > 0.85f * pathLen && chord > 30f) {
            var maxDev = 0f
            for (i in 0 until n) maxDev = max(maxDev, InkGeometry.distToSegment(raw[2 * i], raw[2 * i + 1], sx, sy, ex, ey))
            if (maxDev < 0.06f * chord + 3f) return Result("line", floatArrayOf(sx, sy, ex, ey), false)
        }

        // Closed shapes need the stroke to end near where it started.
        val closeGap = hypot(ex - sx, ey - sy)
        if (closeGap > 0.25f * diag) return null

        // Ellipse test: normalised radial deviation from the fitted ellipse is small.
        val cx = (b[0] + b[2]) / 2; val cy = (b[1] + b[3]) / 2
        val rx = w / 2; val ry = h / 2
        if (rx > 5 && ry > 5) {
            var err = 0f
            for (i in 0 until n) {
                val dx = (raw[2 * i] - cx) / rx; val dy = (raw[2 * i + 1] - cy) / ry
                err += abs(sqrt(dx * dx + dy * dy) - 1f)
            }
            err /= n
            val corners = cornerCount(raw, diag)
            if (err < 0.10f && corners <= 2) {
                val ratio = min(rx, ry) / max(rx, ry)
                return if (ratio > 0.88f) {
                    val r = (rx + ry) / 2
                    Result("circle", InkGeometry.ellipsePoints(cx, cy, r, r), true)
                } else Result("ellipse", InkGeometry.ellipsePoints(cx, cy, rx, ry), true)
            }
        }

        // Polygon: simplify, then count vertices.
        val closedPts = raw.copyOf()
        val simp = InkGeometry.simplify(closedPts, 0.06f * diag)
        var verts = simp
        // Drop the closing duplicate if the last vertex sits on the first.
        if (verts.size >= 4 && hypot(verts[0] - verts[verts.size - 2], verts[1] - verts[verts.size - 1]) < 0.2f * diag)
            verts = verts.copyOf(verts.size - 2)
        val k = verts.size / 2
        return when (k) {
            3 -> Result("triangle", verts, true)
            4 -> {
                if (isAxisAlignedRect(verts, diag)) {
                    val r = floatArrayOf(b[0], b[1], b[2], b[1], b[2], b[3], b[0], b[3])
                    if (abs(w - h) < 0.1f * max(w, h)) {
                        val s = (w + h) / 2
                        Result("square", floatArrayOf(b[0], b[1], b[0] + s, b[1], b[0] + s, b[1] + s, b[0], b[1] + s), true)
                    } else Result("rectangle", r, true)
                } else Result("quadrilateral", verts, true)
            }
            5, 6 -> Result("polygon", verts, true)
            else -> null
        }
    }

    private fun isAxisAlignedRect(v: FloatArray, diag: Float): Boolean {
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            val dx = abs(v[2 * j] - v[2 * i]); val dy = abs(v[2 * j + 1] - v[2 * i + 1])
            if (min(dx, dy) > 0.12f * max(dx, dy) + 0.02f * diag) return false
        }
        return true
    }

    private fun cornerCount(p: FloatArray, diag: Float): Int {
        val s = InkGeometry.simplify(p, 0.08f * diag)
        var c = 0
        val n = s.size / 2
        for (i in 1 until n - 1) {
            val a1 = atan2(s[2 * i + 1] - s[2 * i - 1], s[2 * i] - s[2 * i - 2])
            val a2 = atan2(s[2 * i + 3] - s[2 * i + 1], s[2 * i + 2] - s[2 * i])
            var d = abs(a2 - a1); if (d > PI) d = (2 * PI - d).toFloat()
            if (d > PI / 3) c++
        }
        return c
    }

    fun bounds(p: FloatArray): FloatArray {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var i = 0
        while (i < p.size) { l = min(l, p[i]); r = max(r, p[i]); t = min(t, p[i + 1]); b = max(b, p[i + 1]); i += 2 }
        return floatArrayOf(l, t, r, b)
    }

    fun pathLength(p: FloatArray): Float {
        var s = 0f; var i = 2
        while (i < p.size) { s += hypot(p[i] - p[i - 2], p[i + 1] - p[i - 1]); i += 2 }
        return s
    }
}
