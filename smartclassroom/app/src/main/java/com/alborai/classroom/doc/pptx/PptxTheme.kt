package com.alborai.classroom.doc.pptx

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Theme colours, fonts and line widths, plus the master's colour map (bg1 -> lt1 ...). */
class PptxTheme(themeXml: XNode?) {
    val colors = HashMap<String, Int>()
    var majorLatin = "Calibri Light"; var minorLatin = "Calibri"
    var majorCs = ""; var minorCs = ""
    val lineWidths = ArrayList<Long>()
    /** fillStyleLst entries (to resolve fillRef idx 1..3) */
    val fillStyles = ArrayList<XNode>()
    val bgFillStyles = ArrayList<XNode>()

    init {
        val te = themeXml?.child("themeElements")
        te?.child("clrScheme")?.children?.forEach { c ->
            val v = c.child("srgbClr")?.attr("val")?.let { parseHex(it) }
                ?: c.child("sysClr")?.let { s -> s.attr("lastClr")?.let { parseHex(it) } ?: sysColor(s.attr("val")) }
            if (v != null) colors[c.name] = v
        }
        te?.child("fontScheme")?.let { fs ->
            fs.path("majorFont", "latin")?.attr("typeface")?.let { majorLatin = it }
            fs.path("minorFont", "latin")?.attr("typeface")?.let { minorLatin = it }
            fs.path("majorFont", "cs")?.attr("typeface")?.let { majorCs = it }
            fs.path("minorFont", "cs")?.attr("typeface")?.let { minorCs = it }
            // <a:font script="Arab" typeface="..."/> overrides the cs font for Arabic.
            fs.child("majorFont")?.all("font")?.firstOrNull { it.attr("script") == "Arab" }?.attr("typeface")?.let { if (majorCs.isEmpty()) majorCs = it }
            fs.child("minorFont")?.all("font")?.firstOrNull { it.attr("script") == "Arab" }?.attr("typeface")?.let { if (minorCs.isEmpty()) minorCs = it }
        }
        te?.path("fmtScheme", "lnStyleLst")?.all("ln")?.forEach { lineWidths += it.long("w") ?: 9525L }
        te?.path("fmtScheme", "fillStyleLst")?.children?.let { fillStyles += it }
        te?.path("fmtScheme", "bgFillStyleLst")?.children?.let { bgFillStyles += it }
        // Office defaults when the theme is missing pieces.
        val defaults = mapOf(
            "dk1" to 0xFF000000.toInt(), "lt1" to 0xFFFFFFFF.toInt(), "dk2" to 0xFF44546A.toInt(), "lt2" to 0xFFE7E6E6.toInt(),
            "accent1" to 0xFF4472C4.toInt(), "accent2" to 0xFFED7D31.toInt(), "accent3" to 0xFFA5A5A5.toInt(),
            "accent4" to 0xFFFFC000.toInt(), "accent5" to 0xFF5B9BD5.toInt(), "accent6" to 0xFF70AD47.toInt(),
            "hlink" to 0xFF0563C1.toInt(), "folHlink" to 0xFF954F72.toInt(),
        )
        for ((k, v) in defaults) colors.putIfAbsent(k, v)
    }

    fun fontFor(ref: String?, cs: Boolean): String? = when (ref) {
        null -> null
        "+mj-lt", "+mj-ea" -> majorLatin
        "+mn-lt", "+mn-ea" -> minorLatin
        "+mj-cs" -> majorCs.ifEmpty { majorLatin }
        "+mn-cs" -> minorCs.ifEmpty { minorLatin }
        else -> ref
    }.let { if (it.isNullOrEmpty() && cs) null else it }

    companion object {
        fun parseHex(s: String): Int? = s.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }

        fun sysColor(v: String?): Int? = when (v) {
            "windowText", "menuText", "btnText", "captionText" -> 0xFF000000.toInt()
            "window", "menu", "btnFace", "btnHighlight" -> 0xFFFFFFFF.toInt()
            else -> null
        }

        private val preset = mapOf(
            "black" to 0x000000, "white" to 0xFFFFFF, "red" to 0xFF0000, "green" to 0x008000, "blue" to 0x0000FF,
            "yellow" to 0xFFFF00, "orange" to 0xFFA500, "gray" to 0x808080, "grey" to 0x808080, "darkGray" to 0xA9A9A9,
            "lightGray" to 0xD3D3D3, "darkBlue" to 0x00008B, "darkRed" to 0x8B0000, "darkGreen" to 0x006400,
            "purple" to 0x800080, "navy" to 0x000080, "cyan" to 0x00FFFF, "magenta" to 0xFF00FF, "brown" to 0xA52A2A,
            "gold" to 0xFFD700, "pink" to 0xFFC0CB, "lime" to 0x00FF00, "maroon" to 0x800000, "olive" to 0x808000,
            "teal" to 0x008080, "silver" to 0xC0C0C0,
        )
        fun presetColor(n: String?) = preset[n]?.let { (0xFF000000.toInt() or it) }

        /** Applies DrawingML colour modifiers (children of a colour element). */
        fun applyMods(base: Int, mods: List<XNode>): Int {
            var a = (base ushr 24) / 255f
            var r = ((base shr 16) and 255) / 255f
            var g = ((base shr 8) and 255) / 255f
            var b = (base and 255) / 255f
            for (m in mods) {
                val v = (m.int("val") ?: 100000) / 100000f
                when (m.name) {
                    "alpha" -> a = v
                    "alphaMod" -> a *= v
                    "alphaOff" -> a += v
                    "tint" -> { r = 1 - (1 - r) * v; g = 1 - (1 - g) * v; b = 1 - (1 - b) * v }
                    "shade" -> { r *= v; g *= v; b *= v }
                    "lumMod", "lumOff", "satMod", "satOff", "hueMod", "hueOff" -> {
                        val hsl = rgbToHsl(r, g, b)
                        when (m.name) {
                            "lumMod" -> hsl[2] *= v
                            "lumOff" -> hsl[2] += v
                            "satMod" -> hsl[1] *= v
                            "satOff" -> hsl[1] += v
                            "hueMod" -> hsl[0] *= v
                            "hueOff" -> hsl[0] += (m.int("val") ?: 0) / 60000f / 360f
                        }
                        hsl[1] = hsl[1].coerceIn(0f, 1f); hsl[2] = hsl[2].coerceIn(0f, 1f)
                        val rgb = hslToRgb(hsl[0], hsl[1], hsl[2]); r = rgb[0]; g = rgb[1]; b = rgb[2]
                    }
                    "gray" -> { val y = 0.3f * r + 0.59f * g + 0.11f * b; r = y; g = y; b = y }
                    "inv" -> { r = 1 - r; g = 1 - g; b = 1 - b }
                }
            }
            fun c(x: Float) = (x.coerceIn(0f, 1f) * 255).roundToInt()
            return (c(a) shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
        }

        fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
            val l = (mx + mn) / 2
            if (mx == mn) return floatArrayOf(0f, 0f, l)
            val d = mx - mn
            val s = if (l > 0.5f) d / (2 - mx - mn) else d / (mx + mn)
            val h = when (mx) {
                r -> ((g - b) / d + (if (g < b) 6 else 0)) / 6
                g -> ((b - r) / d + 2) / 6
                else -> ((r - g) / d + 4) / 6
            }
            return floatArrayOf(h, s, l)
        }

        fun hslToRgb(h: Float, s: Float, l: Float): FloatArray {
            if (s == 0f) return floatArrayOf(l, l, l)
            val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
            val p = 2 * l - q
            fun hue(t0: Float): Float {
                var t = t0; if (t < 0) t += 1; if (t > 1) t -= 1
                return when { t < 1f / 6 -> p + (q - p) * 6 * t; t < 0.5f -> q; t < 2f / 3 -> p + (q - p) * (2f / 3 - t) * 6; else -> p }
            }
            val hh = ((h % 1f) + 1f) % 1f
            return floatArrayOf(hue(hh + 1f / 3), hue(hh), hue(hh - 1f / 3))
        }
    }
}

/** Resolves colour elements against a theme + colour map (+ optional placeholder colour "phClr"). */
class ColorResolver(val theme: PptxTheme, private val clrMap: Map<String, String>) {
    fun scheme(name: String): Int? {
        val mapped = clrMap[name] ?: when (name) { "bg1" -> "lt1"; "tx1" -> "dk1"; "bg2" -> "lt2"; "tx2" -> "dk2"; else -> name }
        return theme.colors[mapped]
    }

    /** [holder] is an element containing one colour child (solidFill, a:fontRef, ...). */
    fun color(holder: XNode?, phClr: Int? = null): Int? {
        if (holder == null) return null
        for (c in holder.children) {
            val base = when (c.name) {
                "srgbClr" -> c.attr("val")?.let { PptxTheme.parseHex(it) }
                "schemeClr" -> if (c.attr("val") == "phClr") phClr else c.attr("val")?.let { scheme(it) }
                "sysClr" -> c.attr("lastClr")?.let { PptxTheme.parseHex(it) } ?: PptxTheme.sysColor(c.attr("val"))
                "prstClr" -> PptxTheme.presetColor(c.attr("val"))
                "scrgbClr" -> {
                    fun p(k: String) = ((c.int(k) ?: 0) / 100000f * 255).roundToInt().coerceIn(0, 255)
                    (0xFF shl 24) or (p("r") shl 16) or (p("g") shl 8) or p("b")
                }
                "hslClr" -> {
                    val rgb = PptxTheme.hslToRgb((c.int("hue") ?: 0) / 60000f / 360f, (c.int("sat") ?: 0) / 100000f, (c.int("lum") ?: 0) / 100000f)
                    (0xFF shl 24) or ((rgb[0] * 255).roundToInt() shl 16) or ((rgb[1] * 255).roundToInt() shl 8) or (rgb[2] * 255).roundToInt()
                }
                else -> null
            } ?: continue
            return PptxTheme.applyMods(base, c.children)
        }
        return null
    }

    companion object {
        fun clrMapOf(node: XNode?): Map<String, String> = node?.attrs ?: emptyMap()
    }
}
