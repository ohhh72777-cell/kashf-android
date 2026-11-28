package com.alborai.classroom.doc.pptx

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.util.LruCache
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws a slide of a [PptxDocument] onto a canvas, in pixels.
 * Thread confinement: one renderer instance is used by one thread at a time.
 */
class PptxRenderer(private val doc: PptxDocument, private val fonts: FontProvider) {

    private val images = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    companion object {
        const val MAX_GROUP_DEPTH = 32
        const val MAX_IMAGE_SIDE = 4096
        const val MAX_IMAGE_PIXELS = 16L * 1024 * 1024
    }

    /** Linear EMU -> EMU transform for nested groups (x' = ax*x + bx). */
    private data class Xf(val ax: Float, val bx: Float, val ay: Float, val by: Float)

    private class Ctx(
        val slide: SlideInfo,
        /** Part whose relationships resolve r:embed of the shapes being drawn. */
        val part: String,
        val level: Level,
        val xf: Xf,
        val scale: Float,
        val hidden: Set<String>,
        val depth: Int = 0,
        /** Elements left to draw on this slide (shared by all nested contexts). */
        val budget: IntArray = intArrayOf(PptxDocument.MAX_ELEMENTS_PER_SLIDE),
    )
    enum class Level { MASTER, LAYOUT, SLIDE }

    fun render(slide: SlideInfo, c: Canvas, widthPx: Int, step: Int) {
        val scale = widthPx.toFloat() / doc.slideCx
        val hidden = hiddenAt(slide, step)
        drawBackground(slide, c, widthPx.toFloat(), doc.slideCy * scale, scale)
        val base = Xf(1f, 0f, 1f, 0f)
        val showMaster = slide.xml.attr("showMasterSp") != "0" && slide.layout?.attr("showMasterSp") != "0"
        if (showMaster) slide.master?.find("spTree")?.let { drawTree(it, Ctx(slide, slide.masterPath!!, Level.MASTER, base, scale, emptySet()), c) }
        if (slide.xml.attr("showMasterSp") != "0") slide.layout?.find("spTree")?.let { drawTree(it, Ctx(slide, slide.layoutPath!!, Level.LAYOUT, base, scale, emptySet()), c) }
        slide.xml.find("spTree")?.let { drawTree(it, Ctx(slide, slide.path, Level.SLIDE, base, scale, hidden), c) }
    }

    private fun hiddenAt(s: SlideInfo, step: Int): Set<String> {
        if (step == Int.MAX_VALUE) return s.exitStep.keys // final state: exits applied
        val h = HashSet<String>()
        for ((id, st) in s.appearStep) if (st > step) h += id
        for ((id, st) in s.exitStep) if (st <= step) h += id
        return h
    }

    // ---------------------------------------------------------------- background

    private fun drawBackground(s: SlideInfo, c: Canvas, w: Float, h: Float, scale: Float) {
        val bgSources = listOf(s.xml to s.path, (s.layout to s.layoutPath), (s.master to s.masterPath))
        for ((x, part) in bgSources) {
            val bg = x?.child("cSld")?.child("bg") ?: continue
            val pr = bg.child("bgPr")
            val rect = RectF(0f, 0f, w, h)
            if (pr != null) {
                c.drawColor(Color.WHITE)
                if (paintFill(pr, rect, Path().apply { addRect(rect, Path.Direction.CW) }, c, s, part!!, null)) return
            }
            bg.child("bgRef")?.let { ref ->
                val col = s.colors.color(ref) ?: Color.WHITE
                val idx = ref.int("idx") ?: 0
                c.drawColor(Color.WHITE)
                // idx 1001+ refers to bgFillStyleLst; draw it with the ref colour as phClr.
                val style = if (idx > 1000) s.theme.bgFillStyles.getOrNull(idx - 1001) else s.theme.fillStyles.getOrNull(idx - 1)
                if (style != null) {
                    val holder = XNode("bgPr", emptyMap(), listOf(style), "")
                    if (paintFill(holder, rect, Path().apply { addRect(rect, Path.Direction.CW) }, c, s, part!!, col)) return
                }
                c.drawColor(col); return
            }
        }
        c.drawColor(Color.WHITE)
    }

    // ---------------------------------------------------------------- tree

    private fun drawTree(tree: XNode, ctx: Ctx, c: Canvas) {
        for (n in tree.children) drawElement(n, ctx, c)
    }

    private fun drawElement(n: XNode, ctx: Ctx, c: Canvas) {
        if (ctx.budget[0] <= 0) return
        ctx.budget[0]--
        try {
            when (n.name) {
                "sp", "cxnSp" -> drawShape(n, ctx, c)
                "pic" -> drawPicture(n, ctx, c)
                "grpSp" -> drawGroup(n, ctx, c)
                "graphicFrame" -> drawFrame(n, ctx, c)
                "AlternateContent" -> {
                    val pick = n.child("Fallback") ?: n.child("Choice")
                    pick?.children?.forEach { drawElement(it, ctx, c) }
                }
            }
        } catch (e: Exception) {
            // One broken element must never stop the slide from rendering.
            android.util.Log.w("PptxRenderer", "element ${n.name} failed", e)
        }
    }

    private fun shapeId(n: XNode): String? = n.children.firstOrNull { it.name.startsWith("nv") }?.child("cNvPr")?.attr("id")

    private fun drawGroup(g: XNode, ctx: Ctx, c: Canvas) {
        if (shapeId(g) in ctx.hidden) return
        if (ctx.depth >= MAX_GROUP_DEPTH) return // real decks nest a handful of levels
        val x = g.child("grpSpPr")?.child("xfrm")
        val off = x?.child("off"); val ext = x?.child("ext"); val chOff = x?.child("chOff"); val chExt = x?.child("chExt")
        var xf = ctx.xf
        if (off != null && ext != null && chOff != null && chExt != null) {
            val sx = (ext.long("cx") ?: 1L).toFloat() / max(1L, chExt.long("cx") ?: 1L)
            val sy = (ext.long("cy") ?: 1L).toFloat() / max(1L, chExt.long("cy") ?: 1L)
            val gx = (off.long("x") ?: 0L).toFloat(); val gy = (off.long("y") ?: 0L).toFloat()
            val cx = (chOff.long("x") ?: 0L).toFloat(); val cy = (chOff.long("y") ?: 0L).toFloat()
            xf = Xf(ctx.xf.ax * sx, ctx.xf.ax * (gx - cx * sx) + ctx.xf.bx, ctx.xf.ay * sy, ctx.xf.ay * (gy - cy * sy) + ctx.xf.by)
        }
        val rot = (x?.long("rot") ?: 0L) / 60000f
        c.save()
        if (rot != 0f && off != null && ext != null) {
            val r = boxPx(off, ext, ctx)
            c.rotate(rot, r.centerX(), r.centerY())
        }
        val inner = Ctx(ctx.slide, ctx.part, ctx.level, xf, ctx.scale, ctx.hidden, ctx.depth + 1, ctx.budget)
        for (ch in g.children) drawElement(ch, inner, c)
        c.restore()
    }

    private fun boxPx(off: XNode, ext: XNode, ctx: Ctx): RectF {
        val x = (off.long("x") ?: 0L).toFloat(); val y = (off.long("y") ?: 0L).toFloat()
        val w = (ext.long("cx") ?: 0L).toFloat(); val h = (ext.long("cy") ?: 0L).toFloat()
        val l = (ctx.xf.ax * x + ctx.xf.bx) * ctx.scale
        val t = (ctx.xf.ay * y + ctx.xf.by) * ctx.scale
        return RectF(l, t, l + ctx.xf.ax * w * ctx.scale, t + ctx.xf.ay * h * ctx.scale)
    }

    // ---------------------------------------------------------------- placeholders

    private class Ph(val type: String?, val idx: String?)

    private fun phOf(sp: XNode): Ph? {
        val nv = sp.children.firstOrNull { it.name.startsWith("nv") } ?: return null
        val ph = nv.child("nvPr")?.child("ph") ?: return null
        return Ph(ph.attr("type"), ph.attr("idx"))
    }

    private fun findPh(tree: XNode?, ph: Ph, byIdxFirst: Boolean): XNode? {
        val shapes = tree?.find("spTree")?.children?.filter { it.name == "sp" } ?: return null
        if (byIdxFirst && ph.idx != null) shapes.firstOrNull { phOf(it)?.idx == ph.idx }?.let { return it }
        val t = ph.type ?: "body"
        shapes.firstOrNull { (phOf(it)?.type ?: "body") == t }?.let { return it }
        val norm = normType(ph.type)
        return shapes.firstOrNull { normType(phOf(it)?.type) == norm }
    }

    private fun normType(t: String?) = when (t) {
        "ctrTitle", "title" -> "title"
        null, "body", "subTitle", "obj", "tbl", "chart", "dgm", "media", "clipArt", "pic" -> "body"
        else -> t
    }

    /** Placeholder sources for a slide-level shape: [layout ph, master ph]. */
    private fun inherited(sp: XNode, ctx: Ctx): Pair<XNode?, XNode?> {
        val ph = phOf(sp) ?: return null to null
        return when (ctx.level) {
            Level.SLIDE -> findPh(ctx.slide.layout, ph, true) to findPh(ctx.slide.master, Ph(phOf(findPh(ctx.slide.layout, ph, true) ?: sp)?.type ?: ph.type, null), false)
            Level.LAYOUT -> null to findPh(ctx.slide.master, ph, false)
            Level.MASTER -> null to null
        }
    }

    // ---------------------------------------------------------------- shapes

    private fun drawShape(sp: XNode, ctx: Ctx, c: Canvas) {
        if (shapeId(sp) in ctx.hidden) return
        val ph = phOf(sp)
        // Placeholders on layouts/masters are templates, not content.
        if (ph != null && ctx.level != Level.SLIDE) return
        val (lph, mph) = inherited(sp, ctx)
        val spPr = sp.child("spPr")
        val xfrm = spPr?.child("xfrm") ?: lph?.child("spPr")?.child("xfrm") ?: mph?.child("spPr")?.child("xfrm") ?: return
        val off = xfrm.child("off") ?: return; val ext = xfrm.child("ext") ?: return
        val box = boxPx(off, ext, ctx)
        val rot = (xfrm.long("rot") ?: 0L) / 60000f
        val flipH = xfrm.bool("flipH") == true; val flipV = xfrm.bool("flipV") == true
        val style = sp.child("style")
        val geomSrc = listOf(spPr, lph?.child("spPr"), mph?.child("spPr")).firstOrNull { it?.child("prstGeom") != null || it?.child("custGeom") != null }
        val prst = geomSrc?.child("prstGeom")
        val geomName = prst?.attr("prst") ?: if (geomSrc?.child("custGeom") != null) "custom" else "rect"
        val adj = prst?.child("avLst")?.all("gd")?.associate { (it.attr("name") ?: "") to (it.attr("fmla")?.removePrefix("val ")?.trim()?.toLongOrNull() ?: 0L) } ?: emptyMap()

        val w = abs(box.width()); val h = abs(box.height())
        var open = false
        val local: Path = when (geomName) {
            "custom" -> PresetGeometry.custom(geomSrc!!.child("custGeom")!!, w, h) ?: Path().apply { addRect(0f, 0f, w, h, Path.Direction.CW) }
            else -> {
                val g = PresetGeometry.build(geomName, w, h, adj)
                if (g == null) Path().apply { addRect(0f, 0f, w, h, Path.Direction.CW) } else { open = g.open; g.path }
            }
        }
        c.save()
        if (rot != 0f) c.rotate(rot, box.centerX(), box.centerY())
        // Geometry flips apply to the outline only; text is never mirrored.
        val m = Matrix()
        if (flipH || flipV) m.setScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f, w / 2, h / 2)
        m.postTranslate(box.left, box.top)
        val path = Path(local).apply { transform(m) }

        // Fill
        if (!open) {
            val fillHolder = listOf(spPr, lph?.child("spPr"), mph?.child("spPr")).firstOrNull { it != null && hasFill(it) }
            if (fillHolder != null) paintFill(fillHolder, RectF(box.left, box.top, box.left + w, box.top + h), path, c, ctx.slide, ctx.part, null)
            else style?.child("fillRef")?.let { ref ->
                val idx = ref.int("idx") ?: 0
                val col = ctx.slide.colors.color(ref)
                if (idx > 0 && col != null) {
                    val st = ctx.slide.theme.fillStyles.getOrNull(idx - 1)
                    val drawn = st != null && st.name != "solidFill" && paintFill(XNode("x", emptyMap(), listOf(st), ""), RectF(box.left, box.top, box.left + w, box.top + h), path, c, ctx.slide, ctx.part, col)
                    if (!drawn) { fill.shader = null; fill.color = col; c.drawPath(path, fill) }
                }
            }
        }
        // Outline
        val ln = listOf(spPr, lph?.child("spPr"), mph?.child("spPr")).firstNotNullOfOrNull { it?.child("ln") }
        strokeLine(ln, style?.child("lnRef"), path, c, ctx, open, local, m)
        c.restore()

        // Text (rotated with the shape, never flipped)
        val tx = sp.child("txBody") ?: return
        if (tx.all("p").none { p -> p.children.any { it.name == "r" || it.name == "fld" } }) return
        c.save()
        if (rot != 0f) c.rotate(rot, box.centerX(), box.centerY())
        drawText(tx, sp, lph, mph, ctx, c, textRect(geomName, RectF(box.left, box.top, box.left + w, box.top + h)), style)
        c.restore()
    }

    /** Text rectangle of a preset (DrawingML "rect" guide): where PowerPoint lays out shape text. */
    private fun textRect(geom: String, b: RectF): RectF {
        val w = b.width(); val h = b.height()
        return when (geom) {
            "triangle", "flowChartExtract" -> RectF(b.left + w / 4, b.top + h / 2, b.right - w / 4, b.bottom)
            "rtTriangle" -> RectF(b.left + w / 12, b.top + h * 7 / 12, b.left + w * 7 / 12, b.bottom - h / 12)
            "ellipse", "flowChartConnector", "donut" -> RectF(b.left + w * 0.1464f, b.top + h * 0.1464f, b.right - w * 0.1464f, b.bottom - h * 0.1464f)
            "diamond", "flowChartDecision" -> RectF(b.left + w / 4, b.top + h / 4, b.right - w / 4, b.bottom - h / 4)
            "pentagon", "hexagon", "octagon" -> RectF(b.left + w * 0.1f, b.top + h * 0.1f, b.right - w * 0.1f, b.bottom - h * 0.1f)
            else -> b
        }
    }

    private fun hasFill(spPr: XNode) = spPr.children.any { it.name in setOf("solidFill", "gradFill", "blipFill", "pattFill", "noFill", "grpFill") }

    /** Returns true when something (including an explicit noFill) was decided. */
    private fun paintFill(holder: XNode, box: RectF, path: Path, c: Canvas, s: SlideInfo, part: String, phClr: Int?): Boolean {
        for (f in holder.children) {
            when (f.name) {
                "noFill" -> return true
                "solidFill" -> {
                    val col = s.colors.color(f, phClr) ?: continue
                    fill.shader = null; fill.color = col; c.drawPath(path, fill); return true
                }
                "gradFill" -> {
                    val stops = f.child("gsLst")?.all("gs")?.sortedBy { it.int("pos") ?: 0 } ?: continue
                    if (stops.isEmpty()) continue
                    val cols = stops.map { s.colors.color(it, phClr) ?: Color.GRAY }.toIntArray()
                    val pos = stops.map { (it.int("pos") ?: 0) / 100000f }.toFloatArray()
                    if (cols.size == 1) { fill.shader = null; fill.color = cols[0]; c.drawPath(path, fill); return true }
                    val shader: Shader = if (f.child("path") != null) {
                        RadialGradient(box.centerX(), box.centerY(), max(1f, hypot(box.width(), box.height()) / 2), cols, pos, Shader.TileMode.CLAMP)
                    } else {
                        val ang = Math.toRadians(((f.child("lin")?.long("ang") ?: 0L) / 60000.0))
                        val cx = box.centerX(); val cy = box.centerY()
                        val half = (abs(box.width() * cos(ang)) + abs(box.height() * sin(ang))).toFloat() / 2
                        LinearGradient(cx - half * cos(ang).toFloat(), cy - half * sin(ang).toFloat(), cx + half * cos(ang).toFloat(), cy + half * sin(ang).toFloat(), cols, pos, Shader.TileMode.CLAMP)
                    }
                    fill.shader = shader; fill.color = Color.BLACK; c.drawPath(path, fill); fill.shader = null
                    return true
                }
                "pattFill" -> {
                    val col = s.colors.color(f.child("fgClr"), phClr) ?: s.colors.color(f.child("bgClr"), phClr) ?: continue
                    fill.shader = null; fill.color = col; c.drawPath(path, fill); return true
                }
                "blipFill" -> {
                    val bmp = blip(f, part, box.width().toInt(), box.height().toInt(), s) ?: return true
                    c.save(); c.clipPath(path)
                    c.drawBitmap(bmp, srcRect(f, bmp), box, bmpPaint)
                    c.restore(); return true
                }
            }
        }
        return false
    }

    private fun strokeLine(ln: XNode?, lnRef: XNode?, path: Path, c: Canvas, ctx: Ctx, open: Boolean, local: Path, m: Matrix) {
        if (ln?.child("noFill") != null) return
        var color: Int? = ln?.child("solidFill")?.let { ctx.slide.colors.color(it) }
            ?: ln?.child("gradFill")?.find("gs")?.let { ctx.slide.colors.color(it) }
        var wEmu = ln?.long("w")
        if (color == null && lnRef != null && (lnRef.int("idx") ?: 0) > 0) {
            color = ctx.slide.colors.color(lnRef)
            if (wEmu == null) wEmu = ctx.slide.theme.lineWidths.getOrNull((lnRef.int("idx") ?: 1) - 1) ?: 9525L
        }
        if (color == null) return
        val wPx = max(1f, (wEmu ?: 9525L) * ctx.scale * ctx.xf.ax)
        line.color = color; line.strokeWidth = wPx; line.shader = null
        line.strokeCap = when (ln?.attr("cap")) { "rnd" -> Paint.Cap.ROUND; "sq" -> Paint.Cap.SQUARE; else -> Paint.Cap.BUTT }
        line.strokeJoin = Paint.Join.ROUND
        line.pathEffect = when (ln?.child("prstDash")?.attr("val")) {
            "dash", "sysDash" -> DashPathEffect(floatArrayOf(wPx * 4, wPx * 3), 0f)
            "dot", "sysDot" -> DashPathEffect(floatArrayOf(wPx, wPx * 2), 0f)
            "lgDash" -> DashPathEffect(floatArrayOf(wPx * 8, wPx * 3), 0f)
            "dashDot", "sysDashDot" -> DashPathEffect(floatArrayOf(wPx * 4, wPx * 2, wPx, wPx * 2), 0f)
            else -> null
        }
        c.drawPath(path, line)
        line.pathEffect = null
        if (open && ln != null) {
            // Arrow heads on lines: compute from the transformed path ends.
            val pm = android.graphics.PathMeasure(path, false)
            val len = pm.length
            if (len > 1) {
                val a = FloatArray(2); val b = FloatArray(2)
                ln.child("tailEnd")?.takeIf { (it.attr("type") ?: "none") != "none" }?.let { e ->
                    pm.getPosTan(len, a, null); pm.getPosTan(max(0f, len - wPx * 3), b, null)
                    arrowHead(c, b[0], b[1], a[0], a[1], wPx, color, e)
                }
                ln.child("headEnd")?.takeIf { (it.attr("type") ?: "none") != "none" }?.let { e ->
                    pm.getPosTan(0f, a, null); pm.getPosTan(min(len, wPx * 3), b, null)
                    arrowHead(c, b[0], b[1], a[0], a[1], wPx, color, e)
                }
            }
        }
    }

    private fun arrowHead(c: Canvas, fx: Float, fy: Float, tx: Float, ty: Float, w: Float, color: Int, e: XNode) {
        val k = { s: String? -> when (s) { "sm" -> 2f; "lg" -> 5f; else -> 3f } }
        val len = w * k(e.attr("len")) + 4; val wid = w * k(e.attr("w")) / 2 + 2
        val ang = atan2(ty - fy, tx - fx)
        val p = Path()
        when (e.attr("type")) {
            "oval" -> { fill.color = color; fill.shader = null; c.drawCircle(tx, ty, wid, fill); return }
            "diamond" -> {
                p.moveTo(tx + len / 2 * cos(ang), ty + len / 2 * sin(ang))
                p.lineTo(tx + wid * cos(ang + 1.5708f), ty + wid * sin(ang + 1.5708f))
                p.lineTo(tx - len / 2 * cos(ang), ty - len / 2 * sin(ang))
                p.lineTo(tx + wid * cos(ang - 1.5708f), ty + wid * sin(ang - 1.5708f)); p.close()
            }
            else -> {
                p.moveTo(tx, ty)
                p.lineTo(tx - len * cos(ang) + wid * cos(ang + 1.5708f), ty - len * sin(ang) + wid * sin(ang + 1.5708f))
                if (e.attr("type") == "stealth") p.lineTo(tx - len * 0.6f * cos(ang), ty - len * 0.6f * sin(ang))
                p.lineTo(tx - len * cos(ang) + wid * cos(ang - 1.5708f), ty - len * sin(ang) + wid * sin(ang - 1.5708f)); p.close()
            }
        }
        if (e.attr("type") == "arrow") {
            line.color = color; line.pathEffect = null; c.drawPath(p, line)
        } else { fill.shader = null; fill.color = color; c.drawPath(p, fill) }
    }

    // ---------------------------------------------------------------- text

    private fun drawText(tx: XNode, sp: XNode, lph: XNode?, mph: XNode?, ctx: Ctx, c: Canvas, box: RectF, style: XNode?) {
        val ph = phOf(sp)
        val masterStyles = ctx.slide.master?.child("txStyles")
        val levelStyle: XNode? = when {
            ph == null -> doc.defaultTextStyle
            normType(ph.type) == "title" -> masterStyles?.child("titleStyle")
            ph.type in setOf("dt", "ftr", "sldNum", "hdr") -> masterStyles?.child("otherStyle")
            else -> masterStyles?.child("bodyStyle")
        }
        val fontRefNode = style?.child("fontRef")
        // Theme font colour of a styled shape (e.g. white text on an accent fill) outranks the
        // presentation's default text style but not the shape's own list style or run formatting.
        val fontRefLevel = fontRefNode?.takeIf { it.children.isNotEmpty() }?.let {
            XNode("lvl", emptyMap(), listOf(XNode("defRPr", emptyMap(), listOf(XNode("solidFill", emptyMap(), it.children, "")), "")), "")
        }
        val chainFor: (Int) -> List<XNode?> = { lvl ->
            val k = "lvl${lvl}pPr"
            listOf(
                tx.child("lstStyle")?.child(k),
                if (ph == null) fontRefLevel else null,
                lph?.child("txBody")?.child("lstStyle")?.child(k),
                mph?.child("txBody")?.child("lstStyle")?.child(k),
                levelStyle?.child(k),
                if (ph == null) ctx.slide.master?.child("txStyles")?.child("otherStyle")?.child(k) else null,
            )
        }
        val fontRef = style?.child("fontRef")
        val tctx = TextContext(
            ctx.slide.colors, fonts, ctx.slide.theme, ctx.scale, ctx.slide.index + 1, chainFor,
            fontRef?.let { ctx.slide.colors.color(it) },
            when (fontRef?.attr("idx")) { "major" -> ctx.slide.theme.majorLatin; "minor" -> ctx.slide.theme.minorLatin; else -> null },
        )
        val bodyPr = BodyProps.resolve(listOf(tx.child("bodyPr"), lph?.child("txBody")?.child("bodyPr"), mph?.child("txBody")?.child("bodyPr")), ctx.scale)
        val vertical = bodyPr.vert == "vert" || bodyPr.vert == "eaVert" || bodyPr.vert == "vert270"
        if (vertical) {
            c.save()
            val deg = if (bodyPr.vert == "vert270") -90f else 90f
            c.rotate(deg, box.centerX(), box.centerY())
            val r = RectF(box.centerX() - box.height() / 2, box.centerY() - box.width() / 2, box.centerX() + box.height() / 2, box.centerY() + box.width() / 2)
            val laid = TextLayoutEngine.layout(tx, tctx, r.width(), bodyPr)
            TextLayoutEngine.draw(c, laid, r.left, r.top, r.width(), r.height(), bodyPr)
            c.restore()
        } else {
            val laid = TextLayoutEngine.layout(tx, tctx, box.width(), bodyPr)
            TextLayoutEngine.draw(c, laid, box.left, box.top, box.width(), box.height(), bodyPr)
        }
    }

    // ---------------------------------------------------------------- pictures

    private fun drawPicture(pic: XNode, ctx: Ctx, c: Canvas) {
        if (shapeId(pic) in ctx.hidden) return
        val ph = phOf(pic)
        val (lph, mph) = if (ph != null) inherited(pic, ctx) else null to null
        val spPr = pic.child("spPr")
        val xfrm = spPr?.child("xfrm") ?: lph?.child("spPr")?.child("xfrm") ?: mph?.child("spPr")?.child("xfrm") ?: return
        val box = boxPx(xfrm.child("off") ?: return, xfrm.child("ext") ?: return, ctx)
        val rot = (xfrm.long("rot") ?: 0L) / 60000f
        val bf = pic.child("blipFill") ?: return
        c.save()
        if (rot != 0f) c.rotate(rot, box.centerX(), box.centerY())
        if (xfrm.bool("flipH") == true || xfrm.bool("flipV") == true)
            c.scale(if (xfrm.bool("flipH") == true) -1f else 1f, if (xfrm.bool("flipV") == true) -1f else 1f, box.centerX(), box.centerY())
        val prst = spPr?.child("prstGeom")?.attr("prst")
        val clip = if (prst != null && prst != "rect") PresetGeometry.build(prst, box.width(), box.height(), emptyMap())?.path?.apply { offset(box.left, box.top) } else null
        val bmp = blip(bf, ctx.part, box.width().toInt(), box.height().toInt(), ctx.slide)
        if (bmp != null) {
            val alpha = bf.child("blip")?.child("alphaModFix")?.int("amt")
            bmpPaint.alpha = if (alpha != null) (alpha / 100000f * 255).toInt().coerceIn(0, 255) else 255
            if (clip != null) { c.save(); c.clipPath(clip) }
            c.drawBitmap(bmp, srcRect(bf, bmp), box, bmpPaint)
            if (clip != null) c.restore()
            bmpPaint.alpha = 255
        } else unsupportedBox(c, box, unsupportedImageLabel(bf, ctx.part))
        val ln = spPr?.child("ln")
        if (ln != null) strokeLine(ln, null, clip ?: Path().apply { addRect(box, Path.Direction.CW) }, c, ctx, false, Path(), Matrix())
        c.restore()
    }

    private fun unsupportedImageLabel(bf: XNode, part: String): String {
        val t = bf.child("blip")?.attr("r:embed")?.let { doc.pkg.rels(part)[it]?.target } ?: ""
        return if (t.endsWith(".emf", true) || t.endsWith(".wmf", true)) "صورة EMF/WMF غير مدعومة" else "صورة غير متاحة"
    }

    private fun srcRect(bf: XNode, bmp: Bitmap): Rect {
        val sr = bf.child("srcRect") ?: return Rect(0, 0, bmp.width, bmp.height)
        val l = (sr.int("l") ?: 0) / 100000f; val t = (sr.int("t") ?: 0) / 100000f
        val r = (sr.int("r") ?: 0) / 100000f; val b = (sr.int("b") ?: 0) / 100000f
        return Rect((bmp.width * l).toInt(), (bmp.height * t).toInt(), (bmp.width * (1 - r)).toInt().coerceAtLeast(1), (bmp.height * (1 - b)).toInt().coerceAtLeast(1))
    }

    private fun blip(bf: XNode, part: String, wantW: Int, wantH: Int, s: SlideInfo): Bitmap? {
        val id = bf.child("blip")?.attr("r:embed") ?: return null
        val target = doc.pkg.rels(part)[id]?.target ?: return null
        if (target.endsWith(".emf", true) || target.endsWith(".wmf", true) || target.endsWith(".svg", true)) return null
        if (doc.pkg.rels(part)[id]?.external == true) return null // never fetch linked (remote) images
        val bytes = doc.pkg.bytes(target) ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        // The target box can be absurd in a hostile file: never decode more than 4096 px per side
        // nor more than 16 M pixels, whatever the box or the declared image size.
        val tw = wantW.coerceIn(1, MAX_IMAGE_SIDE); val th = wantH.coerceIn(1, MAX_IMAGE_SIDE)
        var sample = 1
        while (o.outWidth / (sample * 2) >= tw && o.outHeight / (sample * 2) >= th) sample *= 2
        while ((o.outWidth.toLong() / sample) * (o.outHeight.toLong() / sample) > MAX_IMAGE_PIXELS ||
            o.outWidth / sample > MAX_IMAGE_SIDE || o.outHeight / sample > MAX_IMAGE_SIDE) sample *= 2
        val key = "$target@$sample"
        images.get(key)?.let { return it }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        images.put(key, bmp)
        return bmp
    }

    private fun unsupportedBox(c: Canvas, box: RectF, label: String) {
        fill.shader = null; fill.color = Color.argb(28, 120, 120, 140); c.drawRect(box, fill)
        line.color = Color.argb(110, 120, 120, 140); line.strokeWidth = max(1f, box.width() / 300f)
        line.pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f); c.drawRect(box, line); line.pathEffect = null
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 90, 90, 110); textSize = max(10f, min(box.height() / 6, box.width() / 14))
            textAlign = Paint.Align.CENTER; typeface = fonts.typeface(null, false, false, true)
        }
        c.drawText(label, box.centerX(), box.centerY() + tp.textSize / 3, tp)
    }

    // ---------------------------------------------------------------- frames (tables, charts, SmartArt)

    private fun drawFrame(gf: XNode, ctx: Ctx, c: Canvas) {
        if (shapeId(gf) in ctx.hidden) return
        val xfrm = gf.child("xfrm") ?: return
        val off = xfrm.child("off") ?: return; val ext = xfrm.child("ext") ?: return
        val box = boxPx(off, ext, ctx)
        val data = gf.child("graphic")?.child("graphicData") ?: return
        val uri = data.attr("uri") ?: ""
        when {
            data.child("tbl") != null -> TableDrawer(this, ctx.slide, ctx.scale * ctx.xf.ax, fonts, doc).draw(data.child("tbl")!!, box, c)
            uri.endsWith("/diagram") -> if (!drawSmartArt(data, ctx, c, off)) unsupportedBox(c, box, "SmartArt غير متاح")
            uri.endsWith("/chart") || uri.contains("chartex") -> unsupportedBox(c, box, "مخطط بياني — غير مدعوم")
            uri.endsWith("/ole") -> {
                val pic = data.find("pic")
                if (pic != null) {
                    // The OLE fallback picture carries its own xfrm; draw it in the frame box.
                    val bmp = pic.child("blipFill")?.let { blip(it, ctx.part, box.width().toInt(), box.height().toInt(), ctx.slide) }
                    if (bmp != null) c.drawBitmap(bmp, null, box, bmpPaint) else unsupportedBox(c, box, "كائن مضمن")
                } else unsupportedBox(c, box, "كائن مضمن")
            }
            else -> unsupportedBox(c, box, "عنصر غير مدعوم")
        }
    }

    private fun drawSmartArt(data: XNode, ctx: Ctx, c: Canvas, off: XNode): Boolean {
        val dmId = data.child("relIds")?.attr("r:dm") ?: return false
        val rels = doc.pkg.rels(ctx.part)
        val dmPath = rels[dmId]?.target ?: return false
        val dm = doc.pkg.xml(dmPath) ?: return false
        val drawingRelId = dm.find("dataModelExt")?.attr("relId")
        val drawingPath = drawingRelId?.let { rels[it]?.target } ?: rels.values.firstOrNull { it.type.endsWith("/diagramDrawing") }?.target ?: return false
        val drawing = doc.pkg.xml(drawingPath) ?: return false
        val tree = drawing.find("spTree") ?: return false
        // Drawing coordinates are relative to the graphic frame's origin.
        val ox = (off.long("x") ?: 0L).toFloat(); val oy = (off.long("y") ?: 0L).toFloat()
        val xf = Xf(ctx.xf.ax, ctx.xf.ax * ox + ctx.xf.bx, ctx.xf.ay, ctx.xf.ay * oy + ctx.xf.by)
        drawTree(tree, Ctx(ctx.slide, drawingPath, Level.SLIDE, xf, ctx.scale, emptySet()), c)
        return true
    }

    internal fun textInCell(tx: XNode, s: SlideInfo, scale: Float, box: RectF, c: Canvas, overrideColor: Int?, bold: Boolean, tcPr: XNode?) {
        val styleLevel = overrideColor?.let { c ->
            val hex = "%06X".format(c and 0xFFFFFF)
            XNode("lvl", emptyMap(), listOf(XNode("defRPr", emptyMap(), listOf(XNode("solidFill", emptyMap(), listOf(XNode("srgbClr", mapOf("val" to hex), emptyList(), "")), "")), "")), "")
        }
        val tctx = TextContext(s.colors, fonts, s.theme, scale, s.index + 1, { lvl ->
            listOf(tx.child("lstStyle")?.child("lvl${lvl}pPr"), styleLevel, doc.defaultTextStyle?.child("lvl${lvl}pPr"))
        }, overrideColor, null)
        fun ins(n: String, def: Long) = (tcPr?.long(n) ?: def) * scale
        val bp = BodyProps.resolve(listOf(tx.child("bodyPr")), scale)
        val cellBp = BodyProps(ins("marL", 91440), ins("marT", 45720), ins("marR", 91440), ins("marB", 45720),
            when (tcPr?.attr("anchor")) { "ctr" -> "ctr"; "b" -> "b"; else -> "t" }, true, bp.fontScale, bp.lnSpcReduction, null)
        val boldTx = if (bold) addBold(tx) else tx
        val laid = TextLayoutEngine.layout(boldTx, tctx, box.width(), cellBp)
        TextLayoutEngine.draw(c, laid, box.left, box.top, box.width(), box.height(), cellBp)
    }

    internal fun measureCell(tx: XNode, s: SlideInfo, scale: Float, width: Float, tcPr: XNode?): Float {
        val tctx = TextContext(s.colors, fonts, s.theme, scale, s.index + 1, { lvl ->
            listOf(tx.child("lstStyle")?.child("lvl${lvl}pPr"), doc.defaultTextStyle?.child("lvl${lvl}pPr"))
        }, null, null)
        fun ins(n: String, def: Long) = (tcPr?.long(n) ?: def) * scale
        val bp = BodyProps(ins("marL", 91440), ins("marT", 45720), ins("marR", 91440), ins("marB", 45720), "t", true, 1f, 0f, null)
        return TextLayoutEngine.layout(tx, tctx, width, bp).height + bp.tIns + bp.bIns
    }

    /** Table-style bold: add b="1" to runs that do not set b explicitly. */
    private fun addBold(tx: XNode): XNode = XNode(tx.name, tx.attrs, tx.children.map { p ->
        if (p.name != "p") p else XNode(p.name, p.attrs, p.children.map { r ->
            if (r.name != "r") r else {
                val rPr = r.child("rPr")
                val newRPr = if (rPr == null) XNode("rPr", mapOf("b" to "1"), emptyList(), "")
                else if (rPr.attr("b") == null) XNode("rPr", rPr.attrs + ("b" to "1"), rPr.children, rPr.text) else rPr
                XNode(r.name, r.attrs, listOf(newRPr) + r.children.filter { it.name != "rPr" }, r.text)
            }
        }, p.text)
    }, tx.text)

    internal fun colorOf(holder: XNode?, s: SlideInfo) = s.colors.color(holder)
}
