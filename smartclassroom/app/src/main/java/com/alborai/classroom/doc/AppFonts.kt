package com.alborai.classroom.doc

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import com.alborai.classroom.R
import com.alborai.classroom.doc.pptx.FontProvider

/**
 * Font substitution for slides. Windows fonts are not on Android, so each family is mapped to
 * the closest bundled (OFL-licensed) or system face:
 *  - Arabic serif families (Traditional Arabic, Simplified Arabic, Times New Roman ...) -> Amiri
 *  - Arabic sans families (Arial, Tahoma, Segoe UI, Calibri ...) -> Noto Sans Arabic / system
 *  - Latin serif -> system serif, Latin sans -> system sans (Roboto), mono -> monospace
 */
class AppFonts(context: Context) : FontProvider {
    private val app = context.applicationContext
    private val amiri: Typeface? by lazy { load(R.font.amiri_regular) }
    private val amiriBold: Typeface? by lazy { load(R.font.amiri_bold) }
    private val naskh: Typeface? by lazy { load(R.font.noto_naskh_arabic) }
    private val sansArabic: Typeface? by lazy { load(R.font.noto_sans_arabic) }
    private val cache = HashMap<String, Typeface>()

    private fun load(id: Int): Typeface? = runCatching { ResourcesCompat.getFont(app, id) }.getOrNull()

    override fun typeface(family: String?, bold: Boolean, italic: Boolean, arabic: Boolean): Typeface {
        val key = "${family?.lowercase()}|$bold|$italic|$arabic"
        return cache.getOrPut(key) { resolve(family?.lowercase()?.trim(), bold, italic, arabic) }
    }

    private fun resolve(f: String?, bold: Boolean, italic: Boolean, arabic: Boolean): Typeface {
        val style = when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
        val cls = classify(f, arabic)
        val base: Typeface = when (cls) {
            Cls.ARABIC_SERIF -> (if (bold) amiriBold else amiri) ?: naskh ?: Typeface.SERIF
            Cls.ARABIC_NASKH -> naskh ?: amiri ?: Typeface.SERIF
            Cls.ARABIC_SANS -> sansArabic ?: Typeface.SANS_SERIF
            Cls.SERIF -> Typeface.SERIF
            Cls.MONO -> Typeface.MONOSPACE
            Cls.SANS -> Typeface.SANS_SERIF
        }
        if (cls == Cls.ARABIC_SERIF && bold && amiriBold != null) return if (italic) Typeface.create(amiriBold, Typeface.ITALIC) else amiriBold!!
        return if (Build.VERSION.SDK_INT >= 28 && (base === sansArabic || base === naskh)) {
            Typeface.create(base, if (bold) 700 else 400, italic)
        } else Typeface.create(base, style)
    }

    enum class Cls { ARABIC_SERIF, ARABIC_NASKH, ARABIC_SANS, SERIF, SANS, MONO }

    private fun classify(f: String?, arabic: Boolean): Cls {
        if (f == null) return if (arabic) Cls.ARABIC_SANS else Cls.SANS
        val serifArabic = listOf("traditional arabic", "simplified arabic", "arabic typesetting", "sakkal majalla", "amiri",
            "al-mohanad", "times new roman", "lotus", "badr", "mudir", "akhbar", "aldhabi", "urdu typesetting", "scheherazade")
        val naskhs = listOf("naskh", "kfgqpc", "uthman", "me_quran", "al qalam")
        val mono = listOf("courier", "consolas", "lucida console", "monaco")
        val serifLatin = listOf("times", "cambria", "georgia", "garamond", "book antiqua", "palatino", "century", "constantia", "bookman")
        return when {
            mono.any { f.contains(it) } -> Cls.MONO
            arabic && naskhs.any { f.contains(it) } -> Cls.ARABIC_NASKH
            arabic && serifArabic.any { f.contains(it) } -> Cls.ARABIC_SERIF
            arabic -> Cls.ARABIC_SANS
            serifLatin.any { f.contains(it) } -> Cls.SERIF
            else -> Cls.SANS
        }
    }
}
