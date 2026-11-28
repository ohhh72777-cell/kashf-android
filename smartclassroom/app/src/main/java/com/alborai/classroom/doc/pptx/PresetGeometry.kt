package com.alborai.classroom.doc.pptx

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * DrawingML preset shapes used in school slides. Coordinates are local to the shape box (0..w, 0..h).
 * Returns null for presets we do not draw, so the caller can report it and fall back to a rectangle.
 * [open] is true for presets that are lines (no fill).
 */
object PresetGeometry {
    class Geo(val path: Path, val open: Boolean = false)

    val lineLike = setOf("line", "straightConnector1", "bentConnector2", "bentConnector3", "bentConnector4", "bentConnector5",
        "curvedConnector2", "curvedConnector3", "curvedConnector4", "curvedConnector5", "arc")

    fun build(name: String, w: Float, h: Float, adj: Map<String, Long>): Geo? {
        val p = Path()
        val ss = min(w, h)
        fun a(key: String, def: Long) = (adj[key] ?: def).toFloat()
        when (name) {
            "rect", "flowChartProcess", "textBox" -> p.addRect(0f, 0f, w, h, Path.Direction.CW)
            "roundRect", "flowChartAlternateProcess" -> {
                val r = ss * a("adj", 16667) / 100000f
                p.addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW)
            }
            "snip1Rect", "round1Rect", "round2SameRect", "snip2SameRect" -> {
                val r = ss * a("adj1", 16667) / 100000f
                p.moveTo(0f, 0f); p.lineTo(w - r, 0f); p.lineTo(w, r); p.lineTo(w, h); p.lineTo(0f, h); p.close()
            }
            "ellipse", "flowChartConnector" -> p.addOval(RectF(0f, 0f, w, h), Path.Direction.CW)
            "triangle", "flowChartExtract" -> {
                val x = w * a("adj", 50000) / 100000f
                p.moveTo(x, 0f); p.lineTo(w, h); p.lineTo(0f, h); p.close()
            }
            "rtTriangle" -> { p.moveTo(0f, 0f); p.lineTo(w, h); p.lineTo(0f, h); p.close() }
            "diamond", "flowChartDecision" -> { p.moveTo(w / 2, 0f); p.lineTo(w, h / 2); p.lineTo(w / 2, h); p.lineTo(0f, h / 2); p.close() }
            "parallelogram", "flowChartInputOutput" -> {
                val x = ss * a("adj", 25000) / 100000f
                p.moveTo(x, 0f); p.lineTo(w, 0f); p.lineTo(w - x, h); p.lineTo(0f, h); p.close()
            }
            "trapezoid" -> {
                val x = ss * a("adj", 25000) / 100000f
                p.moveTo(x, 0f); p.lineTo(w - x, 0f); p.lineTo(w, h); p.lineTo(0f, h); p.close()
            }
            "pentagon", "homePlate" -> if (name == "pentagon") regular(p, w, h, 5) else {
                val x = ss * a("adj", 50000) / 100000f
                p.moveTo(0f, 0f); p.lineTo(w - x, 0f); p.lineTo(w, h / 2); p.lineTo(w - x, h); p.lineTo(0f, h); p.close()
            }
            "hexagon" -> {
                val x = ss * a("adj", 25000) / 100000f
                p.moveTo(x, 0f); p.lineTo(w - x, 0f); p.lineTo(w, h / 2); p.lineTo(w - x, h); p.lineTo(x, h); p.lineTo(0f, h / 2); p.close()
            }
            "heptagon" -> regular(p, w, h, 7)
            "octagon" -> {
                val x = ss * a("adj", 29289) / 100000f
                p.moveTo(x, 0f); p.lineTo(w - x, 0f); p.lineTo(w, x); p.lineTo(w, h - x); p.lineTo(w - x, h)
                p.lineTo(x, h); p.lineTo(0f, h - x); p.lineTo(0f, x); p.close()
            }
            "decagon" -> regular(p, w, h, 10)
            "dodecagon" -> regular(p, w, h, 12)
            "chevron" -> {
                val x = ss * a("adj", 50000) / 100000f
                p.moveTo(0f, 0f); p.lineTo(w - x, 0f); p.lineTo(w, h / 2); p.lineTo(w - x, h); p.lineTo(0f, h); p.lineTo(x, h / 2); p.close()
            }
            "star4", "star5", "star6", "star8", "star10", "star12" -> {
                val n = name.removePrefix("star").toInt()
                val inner = when (n) { 4 -> 0.38f; 5 -> 0.38f; 6 -> 0.5f; else -> 0.6f }
                star(p, w, h, n, inner)
            }
            "plus", "mathPlus" -> {
                val t = ss * a("adj", 25000) / 100000f
                p.moveTo(t, 0f); p.lineTo(w - t, 0f); p.lineTo(w - t, t); p.lineTo(w, t); p.lineTo(w, h - t); p.lineTo(w - t, h - t)
                p.lineTo(w - t, h); p.lineTo(t, h); p.lineTo(t, h - t); p.lineTo(0f, h - t); p.lineTo(0f, t); p.lineTo(t, t); p.close()
            }
            "mathMinus" -> p.addRect(w * 0.12f, h * 0.38f, w * 0.88f, h * 0.62f, Path.Direction.CW)
            "mathEqual" -> { p.addRect(w * 0.12f, h * 0.24f, w * 0.88f, h * 0.43f, Path.Direction.CW); p.addRect(w * 0.12f, h * 0.57f, w * 0.88f, h * 0.76f, Path.Direction.CW) }
            "mathMultiply" -> {
                val t = ss * 0.12f
                p.moveTo(t, 0f); p.lineTo(w / 2, h / 2 - t); p.lineTo(w - t, 0f); p.lineTo(w, t); p.lineTo(w / 2 + t, h / 2); p.lineTo(w, h - t)
                p.lineTo(w - t, h); p.lineTo(w / 2, h / 2 + t); p.lineTo(t, h); p.lineTo(0f, h - t); p.lineTo(w / 2 - t, h / 2); p.lineTo(0f, t); p.close()
            }
            "rightArrow", "leftArrow", "upArrow", "downArrow" -> {
                val shaft = a("adj1", 50000) / 100000f; val head = a("adj2", 50000) / 100000f
                arrow(p, w, h, name, shaft, head * ss)
            }
            "leftRightArrow" -> {
                val sh = h * a("adj1", 50000) / 200000f; val hd = ss * a("adj2", 50000) / 100000f
                p.moveTo(0f, h / 2); p.lineTo(hd, 0f); p.lineTo(hd, h / 2 - sh); p.lineTo(w - hd, h / 2 - sh); p.lineTo(w - hd, 0f)
                p.lineTo(w, h / 2); p.lineTo(w - hd, h); p.lineTo(w - hd, h / 2 + sh); p.lineTo(hd, h / 2 + sh); p.lineTo(hd, h); p.close()
            }
            "donut" -> {
                val t = ss * a("adj", 25000) / 100000f
                p.addOval(RectF(0f, 0f, w, h), Path.Direction.CW)
                p.addOval(RectF(t, t, w - t, h - t), Path.Direction.CCW)
            }
            "frame" -> {
                val t = ss * a("adj1", 12500) / 100000f
                p.addRect(0f, 0f, w, h, Path.Direction.CW); p.addRect(t, t, w - t, h - t, Path.Direction.CCW)
            }
            "can", "flowChartMagneticDisk" -> {
                val e = ss * a("adj", 25000) / 100000f
                p.addOval(RectF(0f, 0f, w, e), Path.Direction.CW)
                p.moveTo(0f, e / 2); p.lineTo(0f, h - e / 2); p.arcTo(RectF(0f, h - e, w, h), 180f, -180f); p.lineTo(w, e / 2)
            }
            "cube" -> {
                val d = ss * a("adj", 25000) / 100000f
                p.moveTo(0f, d); p.lineTo(d, 0f); p.lineTo(w, 0f); p.lineTo(w, h - d); p.lineTo(w - d, h); p.lineTo(0f, h); p.close()
                p.moveTo(0f, d); p.lineTo(w - d, d); p.lineTo(w, 0f); p.moveTo(w - d, d); p.lineTo(w - d, h)
            }
            "heart" -> {
                p.moveTo(w / 2, h * 0.25f)
                p.cubicTo(w * 0.5f, 0f, 0f, -h * 0.05f, 0f, h * 0.3f)
                p.cubicTo(0f, h * 0.6f, w * 0.45f, h * 0.8f, w / 2, h)
                p.cubicTo(w * 0.55f, h * 0.8f, w, h * 0.6f, w, h * 0.3f)
                p.cubicTo(w, -h * 0.05f, w * 0.5f, 0f, w / 2, h * 0.25f); p.close()
            }
            "flowChartTerminator" -> p.addRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, Path.Direction.CW)
            "flowChartDocument" -> {
                p.moveTo(0f, 0f); p.lineTo(w, 0f); p.lineTo(w, h * 0.83f)
                p.cubicTo(w * 0.75f, h * 0.7f, w * 0.5f, h * 1.1f, 0f, h * 0.9f); p.close()
            }
            "wedgeRectCallout", "wedgeRoundRectCallout", "wedgeEllipseCallout", "cloudCallout", "cloud" -> {
                // Callout body without the tail (tail position depends on adj values outside the box).
                if (name == "wedgeEllipseCallout" || name.startsWith("cloud")) p.addOval(RectF(0f, 0f, w, h), Path.Direction.CW)
                else p.addRoundRect(RectF(0f, 0f, w, h), ss * 0.1f, ss * 0.1f, Path.Direction.CW)
            }
            "line", "straightConnector1" -> { p.moveTo(0f, 0f); p.lineTo(w, h); return Geo(p, true) }
            "bentConnector2" -> { p.moveTo(0f, 0f); p.lineTo(w, 0f); p.lineTo(w, h); return Geo(p, true) }
            "bentConnector3", "bentConnector4", "bentConnector5" -> {
                val x = w * a("adj1", 50000) / 100000f
                p.moveTo(0f, 0f); p.lineTo(x, 0f); p.lineTo(x, h); p.lineTo(w, h); return Geo(p, true)
            }
            "curvedConnector2", "curvedConnector3", "curvedConnector4", "curvedConnector5" -> {
                p.moveTo(0f, 0f); p.cubicTo(w / 2, 0f, w / 2, h, w, h); return Geo(p, true)
            }
            "arc" -> {
                val st = a("adj1", 16200000) / 60000f; val en = a("adj2", 0) / 60000f
                var sweep = en - st; if (sweep <= 0) sweep += 360f
                p.arcTo(RectF(0f, 0f, w, h), st, sweep, true); return Geo(p, true)
            }
            "blockArc" -> {
                val st = a("adj1", 10800000) / 60000f; val en = a("adj2", 0) / 60000f; val t = ss * a("adj3", 25000) / 100000f
                var sweep = en - st; if (sweep <= 0) sweep += 360f
                p.arcTo(RectF(0f, 0f, w, h), st, sweep, true)
                p.arcTo(RectF(t, t, w - t, h - t), st + sweep, -sweep); p.close()
            }
            "pie" -> {
                val st = a("adj1", 0) / 60000f; val en = a("adj2", 16200000) / 60000f
                var sweep = en - st; if (sweep <= 0) sweep += 360f
                p.moveTo(w / 2, h / 2); p.arcTo(RectF(0f, 0f, w, h), st, sweep); p.close()
            }
            "chord" -> {
                val st = a("adj1", 2700000) / 60000f; val en = a("adj2", 16200000) / 60000f
                var sweep = en - st; if (sweep <= 0) sweep += 360f
                p.arcTo(RectF(0f, 0f, w, h), st, sweep, true); p.close()
            }
            "leftBracket", "rightBracket", "leftBrace", "rightBrace" -> {
                if (name.startsWith("left")) { p.moveTo(w, 0f); p.quadTo(0f, 0f, 0f, h * 0.1f); p.lineTo(0f, h * 0.9f); p.quadTo(0f, h, w, h) }
                else { p.moveTo(0f, 0f); p.quadTo(w, 0f, w, h * 0.1f); p.lineTo(w, h * 0.9f); p.quadTo(w, h, 0f, h) }
                return Geo(p, true)
            }
            else -> return null
        }
        return Geo(p)
    }

    private fun regular(p: Path, w: Float, h: Float, n: Int) {
        for (i in 0 until n) {
            val ang = -Math.PI / 2 + 2 * Math.PI * i / n
            val x = w / 2 + w / 2 * cos(ang).toFloat(); val y = h / 2 + h / 2 * sin(ang).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun star(p: Path, w: Float, h: Float, n: Int, inner: Float) {
        for (i in 0 until n * 2) {
            val r = if (i % 2 == 0) 1f else inner
            val ang = -Math.PI / 2 + Math.PI * i / n
            val x = w / 2 + w / 2 * r * cos(ang).toFloat(); val y = h / 2 + h / 2 * r * sin(ang).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun arrow(p: Path, w: Float, h: Float, dir: String, shaft: Float, head: Float) {
        when (dir) {
            "rightArrow" -> { val s = h * shaft / 2; val hx = w - head
                p.moveTo(0f, h / 2 - s); p.lineTo(hx, h / 2 - s); p.lineTo(hx, 0f); p.lineTo(w, h / 2); p.lineTo(hx, h); p.lineTo(hx, h / 2 + s); p.lineTo(0f, h / 2 + s) }
            "leftArrow" -> { val s = h * shaft / 2
                p.moveTo(w, h / 2 - s); p.lineTo(head, h / 2 - s); p.lineTo(head, 0f); p.lineTo(0f, h / 2); p.lineTo(head, h); p.lineTo(head, h / 2 + s); p.lineTo(w, h / 2 + s) }
            "upArrow" -> { val s = w * shaft / 2
                p.moveTo(w / 2 - s, h); p.lineTo(w / 2 - s, head); p.lineTo(0f, head); p.lineTo(w / 2, 0f); p.lineTo(w, head); p.lineTo(w / 2 + s, head); p.lineTo(w / 2 + s, h) }
            else -> { val s = w * shaft / 2; val hy = h - head
                p.moveTo(w / 2 - s, 0f); p.lineTo(w / 2 - s, hy); p.lineTo(0f, hy); p.lineTo(w / 2, h); p.lineTo(w, hy); p.lineTo(w / 2 + s, hy); p.lineTo(w / 2 + s, 0f) }
        }
        p.close()
    }

    /** Custom geometry (a:custGeom). Path coordinates are in the path's own w/h space. */
    fun custom(geom: XNode, w: Float, h: Float): Path? {
        val lst = geom.child("pathLst") ?: return null
        val out = Path()
        for (path in lst.all("path")) {
            val pw = (path.long("w") ?: 0L).toFloat(); val ph = (path.long("h") ?: 0L).toFloat()
            val sx = if (pw > 0) w / pw else 1f; val sy = if (ph > 0) h / ph else 1f
            var cx = 0f; var cy = 0f
            fun pt(n: XNode): Pair<Float, Float> = ((n.long("x") ?: 0L) * sx) to ((n.long("y") ?: 0L) * sy)
            for (cmd in path.children) {
                when (cmd.name) {
                    "moveTo" -> cmd.child("pt")?.let { val (x, y) = pt(it); out.moveTo(x, y); cx = x; cy = y }
                    "lnTo" -> cmd.child("pt")?.let { val (x, y) = pt(it); out.lineTo(x, y); cx = x; cy = y }
                    "cubicBezTo" -> {
                        val ps = cmd.all("pt").map { pt(it) }
                        if (ps.size == 3) { out.cubicTo(ps[0].first, ps[0].second, ps[1].first, ps[1].second, ps[2].first, ps[2].second); cx = ps[2].first; cy = ps[2].second }
                    }
                    "quadBezTo" -> {
                        val ps = cmd.all("pt").map { pt(it) }
                        if (ps.size == 2) { out.quadTo(ps[0].first, ps[0].second, ps[1].first, ps[1].second); cx = ps[1].first; cy = ps[1].second }
                    }
                    "arcTo" -> {
                        val wr = (cmd.long("wR") ?: 0L) * sx; val hr = (cmd.long("hR") ?: 0L) * sy
                        val st = (cmd.long("stAng") ?: 0L) / 60000f; val sw = (cmd.long("swAng") ?: 0L) / 60000f
                        // Arc starts at the current point, which lies on the ellipse at angle st.
                        val rad = Math.toRadians(st.toDouble())
                        val ecx = cx - wr * cos(rad).toFloat(); val ecy = cy - hr * sin(rad).toFloat()
                        out.arcTo(RectF(ecx - wr, ecy - hr, ecx + wr, ecy + hr), st, sw)
                        val end = Math.toRadians((st + sw).toDouble())
                        cx = ecx + wr * cos(end).toFloat(); cy = ecy + hr * sin(end).toFloat()
                    }
                    "close" -> out.close()
                }
            }
        }
        return out
    }
}
