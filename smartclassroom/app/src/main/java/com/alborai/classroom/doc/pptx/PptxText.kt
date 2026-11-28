package com.alborai.classroom.doc.pptx

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan
import android.text.style.StrikethroughSpan
import android.text.style.UnderlineSpan
import kotlin.math.max
import kotlin.math.roundToInt

/** Maps font names used in slides to Android typefaces (bundled Arabic fonts + system fonts). */
interface FontProvider {
    fun typeface(family: String?, bold: Boolean, italic: Boolean, arabic: Boolean): Typeface
}

/** Ordered list of style sources, highest priority first (paragraph pPr, shape lstStyle, ..., master). */
class StyleChain(private val levels: List<XNode?>) {
    fun pAttr(n: String): String? { for (l in levels) l?.attr(n)?.let { return it }; return null }
    fun pChild(n: String): XNode? { for (l in levels) l?.child(n)?.let { return it }; return null }
    fun rAttr(n: String): String? { for (l in levels) l?.child("defRPr")?.attr(n)?.let { return it }; return null }
    fun rChild(n: String): XNode? { for (l in levels) l?.child("defRPr")?.child(n)?.let { return it }; return null }
    /** First bullet-related element (buNone / buChar / buAutoNum / buBlip) in priority order. */
    fun bullet(): XNode? {
        for (l in levels) l?.children?.firstOrNull { it.name == "buNone" || it.name == "buChar" || it.name == "buAutoNum" || it.name == "buBlip" }?.let { return it }
        return null
    }
}

class TypefaceSpan2(private val tf: Typeface, private val fakeBold: Boolean) : MetricAffectingSpan() {
    override fun updateDrawState(tp: TextPaint) = apply(tp)
    override fun updateMeasureState(tp: TextPaint) = apply(tp)
    private fun apply(p: TextPaint) { p.typeface = tf; p.isFakeBoldText = fakeBold }
}

class BaselineShiftSpan(private val shiftFraction: Float) : MetricAffectingSpan() {
    override fun updateDrawState(tp: TextPaint) { tp.baselineShift -= (tp.textSize * shiftFraction).roundToInt() }
    override fun updateMeasureState(tp: TextPaint) { tp.baselineShift -= (tp.textSize * shiftFraction).roundToInt() }
}

/** Fixed line height like PowerPoint: [heightPx] per line, ascent share kept. */
class FixedLineHeight(private val heightPx: Int) : LineHeightSpan {
    override fun chooseHeight(text: CharSequence?, start: Int, end: Int, spanstartv: Int, lineHeight: Int, fm: Paint.FontMetricsInt) {
        val cur = fm.descent - fm.ascent
        if (cur <= 0 || heightPx <= 0) return
        val ratio = fm.descent.toFloat() / cur
        fm.descent = (heightPx * ratio).roundToInt()
        fm.ascent = fm.descent - heightPx
        fm.top = minOf(fm.top, fm.ascent); fm.bottom = maxOf(fm.bottom, fm.descent)
    }
}

/** Bullet drawn in the paragraph's leading margin; works for RTL (bullet on the right). */
class PptBulletSpan(
    private val marginPx: Int, private val bulletPosPx: Int, private val bullet: String,
    private val paint: TextPaint, private val firstLineMargin: Int,
) : LeadingMarginSpan {
    override fun getLeadingMargin(first: Boolean) = if (first) firstLineMargin else marginPx
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
                                   text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
        if (!first || bullet.isEmpty()) return
        if (text is Spanned && text.getSpanStart(this) != start) return
        val w = paint.measureText(bullet)
        val bx = if (dir > 0) x + bulletPosPx.toFloat() else x - bulletPosPx - w
        c.drawText(bullet, bx, baseline.toFloat(), paint)
    }
}

object ArabicText {
    fun isArabic(ch: Char) = ch in '؀'..'ۿ' || ch in 'ݐ'..'ݿ' || ch in 'ࢠ'..'ࣿ' ||
        ch in 'ﭐ'..'﷿' || ch in 'ﹰ'..'﻿'
    fun hasArabic(s: CharSequence) = s.any { isArabic(it) }
}

/** Formats an auto-number bullet (a:buAutoNum). */
object AutoNumber {
    fun format(scheme: String, n: Int): String {
        val num = when {
            scheme.startsWith("arabic") -> n.toString()
            scheme.startsWith("alphaLc") -> alpha(n).lowercase()
            scheme.startsWith("alphaUc") -> alpha(n)
            scheme.startsWith("romanLc") -> roman(n).lowercase()
            scheme.startsWith("romanUc") -> roman(n)
            scheme.startsWith("hindiNum") -> n.toString().map { if (it.isDigit()) ('٠' + (it - '0')) else it }.joinToString("")
            scheme.startsWith("arabicAlpha") || scheme.startsWith("arabicAbjad") -> abjad(n)
            else -> n.toString()
        }
        return when {
            scheme.endsWith("ParenBoth") -> "($num)"
            scheme.endsWith("ParenR") -> "$num)"
            scheme.endsWith("Period") -> "$num."
            scheme.endsWith("Minus") -> "$num -"
            scheme.endsWith("Plain") -> num
            else -> "$num."
        }
    }
    private fun alpha(n: Int): String { var x = n; val sb = StringBuilder(); while (x > 0) { x--; sb.insert(0, 'A' + x % 26); x /= 26 }; return sb.toString() }
    private fun roman(n0: Int): String {
        var n = n0; val sb = StringBuilder()
        val v = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val s = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        for (i in v.indices) while (n >= v[i]) { sb.append(s[i]); n -= v[i] }
        return sb.toString()
    }
    private val abjadLetters = listOf("أ", "ب", "ج", "د", "هـ", "و", "ز", "ح", "ط", "ي", "ك", "ل", "م", "ن", "س", "ع", "ف", "ص", "ق", "ر", "ش", "ت", "ث", "خ", "ذ", "ض", "ظ", "غ")
    private fun abjad(n: Int) = abjadLetters.getOrElse(n - 1) { n.toString() }
}

/** Inputs for laying out one text body. */
class TextContext(
    val colors: ColorResolver,
    val fonts: FontProvider,
    val theme: PptxTheme,
    /** px per EMU */
    val scale: Float,
    val slideNumber: Int,
    /** Builds the style chain for paragraph level (1..9) — excluding the paragraph's own pPr. */
    val chainFor: (Int) -> List<XNode?>,
    /** Colour from the shape's p:style fontRef (used when nothing higher sets a colour). */
    val fontRefColor: Int?,
    val fontRefFamily: String?,
)

/** Lays out and draws a txBody inside a box (all values in px). */
object TextLayoutEngine {
    private const val EMU_PER_PT = 12700f

    /** Each line block: layout, y offset, x shift (for unwrapped text). */
    class Laid(val layouts: List<Triple<StaticLayout, Float, Float>>, val height: Float)

    fun layout(body: XNode, ctx: TextContext, boxW: Float, bodyPr: BodyProps): Laid {
        val width = max(1f, boxW - bodyPr.lIns - bodyPr.rIns)
        val out = ArrayList<Triple<StaticLayout, Float, Float>>()
        var y = 0f
        val counters = HashMap<Int, Int>() // auto-number counters per level
        var prevSpcAft = 0f
        val paragraphs = body.all("p")
        for ((pi, p) in paragraphs.withIndex()) {
            val pPr = p.child("pPr")
            val lvl = ((pPr?.int("lvl") ?: 0) + 1).coerceIn(1, 9)
            val chain = StyleChain(listOf(pPr) + ctx.chainFor(lvl))
            val built = buildParagraph(p, chain, ctx, bodyPr, lvl, counters)
            val sizePx = built.maxSizePx
            val spcBef = spacing(chain.pChild("spcBef"), sizePx, ctx.scale)
            val spcAft = spacing(chain.pChild("spcAft"), sizePx, ctx.scale)
            if (pi > 0) y += max(prevSpcAft, 0f) + spcBef
            val rtl = chain.pAttr("rtl")?.let { it == "1" }
            val algn = chain.pAttr("algn") ?: "l"
            val align = when (algn) {
                "ctr" -> Layout.Alignment.ALIGN_CENTER
                "r" -> if (rtl == true) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE
                else -> if (rtl == true) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            }
            val layoutW = if (bodyPr.wrap) width.toInt() else max(width.toInt(), (StaticLayout.getDesiredWidth(built.text, built.paint) + 2).toInt())
            val b = StaticLayout.Builder.obtain(built.text, 0, built.text.length, built.paint, max(1, layoutW))
                .setAlignment(align)
                .setTextDirection(if (rtl == true) TextDirectionHeuristics.RTL else if (rtl == false) TextDirectionHeuristics.LTR else TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setIncludePad(false)
                .setLineSpacing(0f, 1f)
            if (Build.VERSION.SDK_INT >= 28) b.setUseLineSpacingFromFallbacks(true)
            if (algn == "just" || algn == "dist") b.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
            val sl = b.build()
            // When not wrapping, place the line according to alignment inside the box width.
            val xShift = if (!bodyPr.wrap && layoutW > width) when (align) {
                Layout.Alignment.ALIGN_CENTER -> -(layoutW - width) / 2
                Layout.Alignment.ALIGN_OPPOSITE -> if (rtl == true) 0f else -(layoutW - width)
                else -> if (rtl == true) -(layoutW - width) else 0f
            } else 0f
            out += Triple(sl, y, xShift)
            y += sl.height
            prevSpcAft = spcAft
        }
        return Laid(out, y)
    }

    fun draw(c: Canvas, laid: Laid, x: Float, y: Float, w: Float, h: Float, bodyPr: BodyProps) {
        val inner = h - bodyPr.tIns - bodyPr.bIns
        val top = when (bodyPr.anchor) {
            "ctr" -> y + bodyPr.tIns + (inner - laid.height) / 2
            "b" -> y + h - bodyPr.bIns - laid.height
            else -> y + bodyPr.tIns
        }
        for ((sl, oy, sx) in laid.layouts) {
            c.save()
            c.translate(x + bodyPr.lIns + sx, top + oy)
            sl.draw(c)
            c.restore()
        }
    }

    private fun spacing(n: XNode?, sizePx: Float, scale: Float): Float {
        if (n == null) return 0f
        n.child("spcPts")?.int("val")?.let { return it / 100f * EMU_PER_PT * scale }
        n.child("spcPct")?.int("val")?.let { return it / 100000f * sizePx }
        return 0f
    }

    class Built(val text: SpannableStringBuilder, val paint: TextPaint, val maxSizePx: Float)

    private fun buildParagraph(p: XNode, chain: StyleChain, ctx: TextContext, bodyPr: BodyProps, lvl: Int, counters: HashMap<Int, Int>): Built {
        val sb = SpannableStringBuilder()
        val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        var maxSize = 0f
        var firstColor: Int? = null
        var firstSize = 0f
        var firstTf: Typeface? = null
        for (r in p.children) {
            val txt = when (r.name) {
                "r" -> r.child("t")?.text ?: ""
                "fld" -> if (r.attr("type") == "slidenum") ctx.slideNumber.toString() else r.child("t")?.text ?: ""
                "br" -> "\n"
                else -> continue
            }
            if (txt.isEmpty()) continue
            val rPr = r.child("rPr")
            val st = runStyle(rPr, chain, ctx, bodyPr, ArabicText.hasArabic(txt))
            val start = sb.length
            sb.append(txt)
            val end = sb.length
            sb.setSpan(AbsoluteSizeSpan(st.sizePx.roundToInt().coerceAtLeast(1)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(st.color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(TypefaceSpan2(st.typeface, st.fakeBold), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (st.underline) sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (st.strike) sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (st.baseline != 0f) sb.setSpan(BaselineShiftSpan(st.baseline), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            maxSize = max(maxSize, st.sizePx)
            if (firstColor == null) { firstColor = st.color; firstSize = st.sizePx; firstTf = st.typeface }
        }
        // Empty paragraph: its height comes from endParaRPr / inherited size.
        val endSt = runStyle(p.child("endParaRPr"), chain, ctx, bodyPr, false)
        if (sb.isEmpty()) {
            sb.append(" ")
            sb.setSpan(AbsoluteSizeSpan(endSt.sizePx.roundToInt().coerceAtLeast(1)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            maxSize = endSt.sizePx
        }
        if (maxSize <= 0f) maxSize = endSt.sizePx
        basePaint.textSize = maxSize
        basePaint.color = firstColor ?: endSt.color

        // Line spacing (PowerPoint "single" is ~1.2 x font size).
        val lnSpc = chain.pChild("lnSpc")
        val pct = lnSpc?.child("spcPct")?.int("val")?.let { it / 100000f } ?: 1f
        val reduce = bodyPr.lnSpcReduction
        val lineH = lnSpc?.child("spcPts")?.int("val")?.let { it / 100f * EMU_PER_PT * ctx.scale }
            ?: (maxSize * 1.2f * max(0.5f, pct - reduce))
        sb.setSpan(FixedLineHeight(lineH.roundToInt()), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)

        // Margins and bullet.
        val marL = (chain.pAttr("marL")?.toLongOrNull() ?: 0L) * ctx.scale
        val indent = (chain.pAttr("indent")?.toLongOrNull() ?: 0L) * ctx.scale
        val bu = chain.bullet()
        var bulletText = ""
        val bulletPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        if (bu != null && bu.name != "buNone" && !(sb.length == 1 && sb[0] == ' ')) {
            val szPct = chain.pChild("buSzPct")?.int("val")?.let { it / 100000f } ?: 1f
            bulletPaint.textSize = (if (firstSize > 0) firstSize else maxSize) * szPct
            bulletPaint.color = chain.pChild("buClr")?.let { ctx.colors.color(it) } ?: firstColor ?: endSt.color
            when (bu.name) {
                "buChar" -> {
                    val font = chain.pChild("buFont")?.attr("typeface")
                    bulletText = mapSymbolBullet(bu.attr("char") ?: "•", font)
                    bulletPaint.typeface = firstTf ?: ctx.fonts.typeface(null, false, false, false)
                }
                "buAutoNum" -> {
                    val start = bu.int("startAt") ?: 1
                    val n = (counters[lvl] ?: (start - 1)) + 1
                    counters[lvl] = n
                    bulletText = AutoNumber.format(bu.attr("type") ?: "arabicPeriod", n)
                    bulletPaint.typeface = firstTf ?: ctx.fonts.typeface(null, false, false, false)
                }
            }
        }
        if (bu?.name != "buAutoNum") counters.keys.filter { it >= lvl }.forEach { counters.remove(it) }
        val bulletW = if (bulletText.isNotEmpty()) bulletPaint.measureText(bulletText + " ") else 0f
        val bulletPos = marL + indent
        val firstMargin = if (bulletText.isNotEmpty() && indent >= 0) (marL + indent + bulletW) else (marL + indent).coerceAtLeast(0f)
        val firstLine = if (bulletText.isNotEmpty() && indent < 0) marL else firstMargin
        if (marL > 0 || indent != 0f || bulletText.isNotEmpty()) {
            sb.setSpan(PptBulletSpan(marL.roundToInt(), bulletPos.roundToInt().coerceAtLeast(0), bulletText, bulletPaint, firstLine.roundToInt().coerceAtLeast(0)),
                0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        }
        return Built(sb, basePaint, maxSize)
    }

    /** Wingdings / Symbol bullets are private-use glyphs; map the common ones to Unicode. */
    private fun mapSymbolBullet(ch: String, font: String?): String {
        if (font == null || !(font.startsWith("Wingdings") || font == "Symbol")) return ch
        return when (ch) {
            "§" -> "■"; "Ø" -> "➢"; "ü" -> "✓"; "q" -> "❑"; "v" -> "❖"; "n" -> "■"; "l" -> "●"; "Ÿ" -> "•"; "è" -> "➔"
            "·" -> "•"; "o" -> "○"
            else -> "•"
        }
    }

    class RunStyle(val sizePx: Float, val color: Int, val typeface: Typeface, val fakeBold: Boolean,
                   val underline: Boolean, val strike: Boolean, val baseline: Float)

    private fun runStyle(rPr: XNode?, chain: StyleChain, ctx: TextContext, bodyPr: BodyProps, arabic: Boolean): RunStyle {
        fun a(n: String) = rPr?.attr(n) ?: chain.rAttr(n)
        val sz = (a("sz")?.toIntOrNull() ?: 1800) / 100f
        val sizePx = sz * EMU_PER_PT * ctx.scale * bodyPr.fontScale
        val bold = a("b").let { it == "1" || it == "true" }
        val italic = a("i").let { it == "1" || it == "true" }
        val u = a("u").let { it != null && it != "none" }
        val strike = a("strike").let { it != null && it != "noStrike" }
        val baseline = (a("baseline")?.toIntOrNull() ?: 0) / 100000f
        val fill = rPr?.child("solidFill") ?: rPr?.child("gradFill")?.find("gs")
        val color = ctx.colors.color(fill)
            ?: chain.rChild("solidFill")?.let { ctx.colors.color(it) }
            ?: ctx.fontRefColor
            ?: ctx.colors.scheme("tx1") ?: 0xFF000000.toInt()
        val noFill = rPr?.child("noFill") != null
        val famNode = if (arabic) (rPr?.child("cs") ?: chain.rChild("cs")) else (rPr?.child("latin") ?: chain.rChild("latin"))
        var family = ctx.theme.fontFor(famNode?.attr("typeface"), arabic)
        if (family == null) family = if (arabic) ctx.theme.minorCs.ifEmpty { null } else ctx.fontRefFamily ?: ctx.theme.minorLatin
        val tf = ctx.fonts.typeface(family, bold, italic, arabic)
        val fake = bold && !tf.isBold
        return RunStyle(sizePx, if (noFill) 0 else color, tf, fake, u, strike, if (baseline != 0f) baseline * 1.0f else 0f)
    }
}

/** a:bodyPr resolved values (px). */
class BodyProps(
    val lIns: Float, val tIns: Float, val rIns: Float, val bIns: Float,
    val anchor: String, val wrap: Boolean, val fontScale: Float, val lnSpcReduction: Float,
    val vert: String?,
) {
    companion object {
        /** [chain]: bodyPr nodes, highest priority first. */
        fun resolve(chain: List<XNode?>, scale: Float): BodyProps {
            fun a(n: String): String? { for (b in chain) b?.attr(n)?.let { return it }; return null }
            fun ins(n: String, def: Long) = (a(n)?.toLongOrNull() ?: def) * scale
            val fit = chain.firstNotNullOfOrNull { it?.child("normAutofit") }
            return BodyProps(
                ins("lIns", 91440), ins("tIns", 45720), ins("rIns", 91440), ins("bIns", 45720),
                a("anchor") ?: "t", a("wrap") != "none",
                (fit?.int("fontScale") ?: 100000) / 100000f,
                (fit?.int("lnSpcReduction") ?: 0) / 100000f,
                a("vert"),
            )
        }
    }
}
