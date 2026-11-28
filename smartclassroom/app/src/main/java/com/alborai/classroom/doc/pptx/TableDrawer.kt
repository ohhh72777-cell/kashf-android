package com.alborai.classroom.doc.pptx

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.max

/** Draws a:tbl tables: grid, merges, RTL tables, explicit cell formatting and table styles. */
private const val MAX_COLS = 60
private const val MAX_ROWS = 200

internal class TableDrawer(
    private val r: PptxRenderer,
    private val s: SlideInfo,
    private val scale: Float,
    @Suppress("unused") private val fonts: FontProvider,
    private val doc: PptxDocument,
) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.SQUARE }

    fun draw(tbl: XNode, box: RectF, c: Canvas) {
        val tblPr = tbl.child("tblPr")
        val rtl = tblPr?.bool("rtl") == true
        val flag = { n: String -> tblPr?.bool(n) == true }
        val styleId = tblPr?.child("tableStyleId")?.text?.trim()
        val style = styleId?.let { doc.tableStyle(it) ?: BuiltInTableStyles.get(it) }
        // Bounded work: at most MAX_COLS columns, and rows only until the table leaves the slide.
        val cols = tbl.child("tblGrid")?.all("gridCol")?.take(MAX_COLS)?.map { ((it.long("w") ?: 0L) * scale).coerceIn(0f, 100_000f) } ?: return
        val slideBottom = c.height.toFloat().coerceAtLeast(1f) * 2
        val allRows = tbl.all("tr")
        val rows = ArrayList<XNode>()
        run {
            var y = box.top
            for (tr in allRows) {
                if (rows.size >= MAX_ROWS || y > slideBottom) break
                rows += tr; y += (tr.long("h") ?: 0L) * scale
            }
        }
        if (cols.isEmpty() || rows.isEmpty()) return

        // Column x positions (mirrored for RTL tables: first column on the right).
        val colX = FloatArray(cols.size + 1)
        for (i in cols.indices) colX[i + 1] = colX[i] + cols[i]
        fun cellX(ci: Int, span: Int): Pair<Float, Float> {
            val a = colX[ci]; val b = colX[minOf(cols.size, ci + span)]
            return if (rtl) (box.left + colX[cols.size] - b) to (box.left + colX[cols.size] - a) else (box.left + a) to (box.left + b)
        }
        // Row heights grow to fit content (like PowerPoint).
        val rowH = FloatArray(rows.size) { i -> (rows[i].long("h") ?: 0L) * scale }
        for ((ri, tr) in rows.withIndex()) {
            var ci = 0
            for (tc in tr.all("tc")) {
                if (ci >= cols.size) break
                val span = (tc.int("gridSpan") ?: 1).coerceIn(1, cols.size)
                if (tc.bool("hMerge") != true && tc.bool("vMerge") != true && (tc.int("rowSpan") ?: 1) == 1) {
                    val (x0, x1) = cellX(ci.coerceAtMost(cols.size - 1), span)
                    tc.child("txBody")?.let { rowH[ri] = max(rowH[ri], r.measureCell(it, s, scale, x1 - x0, tc.child("tcPr"))) }
                }
                ci += 1
            }
        }
        val rowY = FloatArray(rows.size + 1)
        for (i in rows.indices) rowY[i + 1] = rowY[i] + rowH[i].coerceIn(0f, 100_000f)

        for ((ri, tr) in rows.withIndex()) {
            for ((ci, tc) in tr.all("tc").withIndex()) {
                if (ci >= cols.size) break
                if (tc.bool("hMerge") == true || tc.bool("vMerge") == true) continue
                val span = (tc.int("gridSpan") ?: 1).coerceIn(1, cols.size)
                val rspan = (tc.int("rowSpan") ?: 1).coerceIn(1, rows.size)
                val (x0, x1) = cellX(ci, span)
                val rect = RectF(x0, box.top + rowY[ri], x1, box.top + rowY[minOf(rows.size, ri + rspan)])
                val layers = layersFor(style, ri, ci, rows.size, cols.size, flag)
                val tcPr = tc.child("tcPr")
                // Fill
                val explicit = tcPr?.children?.firstOrNull { it.name == "solidFill" || it.name == "noFill" || it.name == "gradFill" }
                val fillColor: Int? = when {
                    explicit?.name == "noFill" -> null
                    explicit != null -> s.colors.color(if (explicit.name == "gradFill") explicit.find("gs") else explicit)
                    else -> layers.asReversed().firstNotNullOfOrNull { l -> l.child("tcStyle")?.let { styleFill(it) } }
                }
                if (fillColor != null) { fill.color = fillColor; c.drawRect(rect, fill) }
                // Text
                val txStyle = layers.asReversed().firstOrNull { it.child("tcTxStyle") != null }?.child("tcTxStyle")
                val bold = layers.any { it.child("tcTxStyle")?.attr("b") == "on" }
                val txColor = txStyle?.let { s.colors.color(it) ?: it.child("fontRef")?.let { f -> s.colors.color(f) } }
                tc.child("txBody")?.let { r.textInCell(it, s, scale, rect, c, txColor, bold, tcPr) }
                // Borders
                drawBorder(c, tcPr?.child("lnL"), borderFromStyle(layers, if (rtl) "right" else "left", ci == 0, "insideV"), rect.left, rect.top, rect.left, rect.bottom, rtl, true)
                drawBorder(c, tcPr?.child("lnR"), borderFromStyle(layers, if (rtl) "left" else "right", ci + span >= cols.size, "insideV"), rect.right, rect.top, rect.right, rect.bottom, rtl, false)
                drawBorder(c, tcPr?.child("lnT"), borderFromStyle(layers, "top", ri == 0, "insideH"), rect.left, rect.top, rect.right, rect.top, false, false)
                drawBorder(c, tcPr?.child("lnB"), borderFromStyle(layers, "bottom", ri + rspan >= rows.size, "insideH"), rect.left, rect.bottom, rect.right, rect.bottom, false, false)
            }
        }
        if (style == null && styleId == null) {
            // No style at all: thin grid so the table stays readable.
            line.color = Color.argb(120, 0, 0, 0); line.strokeWidth = max(1f, 9525 * scale)
            c.drawRect(box.left, box.top, box.left + colX[cols.size], box.top + rowY[rows.size], line)
        }
    }

    private fun styleFill(tcStyle: XNode): Int? {
        tcStyle.child("fill")?.let { f ->
            if (f.child("noFill") != null) return null
            f.child("solidFill")?.let { return s.colors.color(it) }
        }
        tcStyle.child("fillRef")?.let { return s.colors.color(it) }
        return null
    }

    /** Border line node for one side from style layers. Edge cells use the outer side, inner cells insideH/V. */
    private fun borderFromStyle(layers: List<XNode>, side: String, isEdge: Boolean, inside: String): XNode? {
        val key = if (isEdge) side else inside
        for (l in layers.asReversed()) {
            val b = l.child("tcStyle")?.child("tcBdr")?.child(key) ?: continue
            return b.child("ln") ?: b.child("lnRef")?.let { ref ->
                XNode("ln", mapOf("w" to "12700"), listOf(XNode("solidFill", emptyMap(), ref.children, "")), "")
            }
        }
        return null
    }

    private fun drawBorder(c: Canvas, explicit: XNode?, fromStyle: XNode?, x0: Float, y0: Float, x1: Float, y1: Float, @Suppress("UNUSED_PARAMETER") rtl: Boolean, @Suppress("UNUSED_PARAMETER") left: Boolean) {
        val ln = explicit ?: fromStyle ?: return
        if (ln.child("noFill") != null) return
        val col = ln.child("solidFill")?.let { s.colors.color(it) } ?: return
        line.color = col
        line.strokeWidth = max(1f, (ln.long("w") ?: 12700L) * scale)
        c.drawLine(x0, y0, x1, y1, line)
    }

    private fun layersFor(style: XNode?, ri: Int, ci: Int, nRows: Int, nCols: Int, flag: (String) -> Boolean): List<XNode> {
        if (style == null) return emptyList()
        val out = ArrayList<XNode>()
        style.child("wholeTbl")?.let { out += it }
        if (flag("bandRow")) {
            val idx = ri - if (flag("firstRow")) 1 else 0
            if (idx >= 0) style.child(if (idx % 2 == 0) "band1H" else "band2H")?.let { out += it }
        }
        if (flag("bandCol")) {
            val idx = ci - if (flag("firstCol")) 1 else 0
            if (idx >= 0) style.child(if (idx % 2 == 0) "band1V" else "band2V")?.let { out += it }
        }
        if (flag("lastCol") && ci == nCols - 1) style.child("lastCol")?.let { out += it }
        if (flag("firstCol") && ci == 0) style.child("firstCol")?.let { out += it }
        if (flag("lastRow") && ri == nRows - 1) style.child("lastRow")?.let { out += it }
        if (flag("firstRow") && ri == 0) style.child("firstRow")?.let { out += it }
        return out
    }
}

/**
 * PowerPoint does not store its built-in table styles in the file when they are used, so the most
 * common ones are defined here. Unknown ids fall back to "Medium Style 2" with the matching accent.
 */
internal object BuiltInTableStyles {
    private val accentById = mapOf(
        "{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}" to "accent1", "{21E4AEA4-8DFA-4A89-87EB-49C32662AFE8}" to "accent2",
        "{F5AB1C69-6EDB-4FF4-983F-18BD219EF322}" to "accent3", "{00A15C55-8517-42AA-B614-E9B94910E393}" to "accent4",
        "{7DF18680-E054-41AD-8BC1-D1AEF772440D}" to "accent5", "{93296810-A885-4BE3-A3E7-6D5BEEA58F35}" to "accent6",
        "{073A0DAA-6AF3-43AB-8588-CEC1D06C72B9}" to "dk1",
    )
    private const val NONE = "{2D5ABB26-0587-4C30-8999-92F81FD0307C}" // "No Style, No Grid"

    private fun n(name: String, attrs: Map<String, String> = emptyMap(), vararg ch: XNode) = XNode(name, attrs, ch.toList(), "")
    private fun clr(scheme: String, vararg mods: Pair<String, String>) =
        n("schemeClr", mapOf("val" to scheme), *mods.map { n(it.first, mapOf("val" to it.second)) }.toTypedArray())
    private fun solid(c: XNode) = n("solidFill", emptyMap(), c)
    private fun border(side: String, c: XNode) = n(side, emptyMap(), n("ln", mapOf("w" to "12700"), solid(c)))

    fun get(id: String): XNode? {
        if (id == NONE) return n("tblStyle")
        val acc = accentById[id] ?: "accent1"
        val white = clr("lt1")
        val bdr = n("tcBdr", emptyMap(), border("left", white), border("right", white), border("top", white),
            border("bottom", white), border("insideH", white), border("insideV", white))
        return n("tblStyle", mapOf("styleId" to id),
            n("wholeTbl", emptyMap(), n("tcTxStyle", emptyMap(), clr("dk1")),
                n("tcStyle", emptyMap(), bdr, n("fill", emptyMap(), solid(clr(acc, "tint" to "20000"))))),
            n("band1H", emptyMap(), n("tcStyle", emptyMap(), n("fill", emptyMap(), solid(clr(acc, "tint" to "40000"))))),
            n("band1V", emptyMap(), n("tcStyle", emptyMap(), n("fill", emptyMap(), solid(clr(acc, "tint" to "40000"))))),
            n("lastCol", emptyMap(), n("tcTxStyle", mapOf("b" to "on"), clr("lt1")), n("tcStyle", emptyMap(), n("fill", emptyMap(), solid(clr(acc))))),
            n("firstCol", emptyMap(), n("tcTxStyle", mapOf("b" to "on"), clr("lt1")), n("tcStyle", emptyMap(), n("fill", emptyMap(), solid(clr(acc))))),
            n("lastRow", emptyMap(), n("tcTxStyle", mapOf("b" to "on"), clr("lt1")), n("tcStyle", emptyMap(), n("fill", emptyMap(), solid(clr(acc))))),
            n("firstRow", emptyMap(), n("tcTxStyle", mapOf("b" to "on"), clr("lt1")), n("tcStyle", emptyMap(), n("fill", emptyMap(), solid(clr(acc))))),
        )
    }
}
