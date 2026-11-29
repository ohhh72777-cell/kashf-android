package com.alborai.classroom.doc

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import com.alborai.classroom.data.InkStore
import com.alborai.classroom.ink.InkRenderer
import com.alborai.classroom.ink.PAGE_UNITS
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileOutputStream
import java.text.Normalizer

/**
 * Writes "the lesson after class" as a new PDF: each page image with the teacher's ink on top.
 * Ink is written as vector paths. The original file is not touched.
 */
object Exporter {
    /** [inkOffset]: saved-page number of page 0 (0 for slides; the whiteboard's offset for its pages). */
    fun exportAnnotated(source: PageSource, lessonId: Long, inkStore: InkStore, out: File, inkOffset: Int = 0, onProgress: (Int, Int) -> Unit = { _, _ -> }): File {
        val doc = PdfDocument()
        val renderer = InkRenderer()
        val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        try {
            for (i in 0 until source.pageCount) {
                onProgress(i, source.pageCount)
                val aspect = source.aspect(i)
                val wPt = 960; val hPt = (wPt / aspect).toInt()
                val page = doc.startPage(PdfDocument.PageInfo.Builder(wPt, hPt, i + 1).create())
                val c = page.canvas
                val bmp = source.render(i, 1920, Int.MAX_VALUE)
                c.drawBitmap(bmp, null, RectF(0f, 0f, wPt.toFloat(), hPt.toFloat()), bmpPaint)
                bmp.recycle()
                val items = inkStore.load(lessonId, inkOffset + i)
                if (items.isNotEmpty()) {
                    c.save(); val s = wPt / PAGE_UNITS; c.scale(s, s)
                    renderer.draw(c, items, emptySet(), showMasks = false)
                    c.restore()
                }
                doc.finishPage(page)
            }
            out.parentFile?.mkdirs()
            FileOutputStream(out).use { doc.writeTo(it); it.fd.sync() }
        } finally { doc.close() }
        return out
    }
}

/** Text search inside PDFs (PdfBox-Android). Arabic is normalised so the teacher's spelling matches. */
class PdfTextSearch(context: Context, private val file: File) {
    init { PDFBoxResourceLoader.init(context.applicationContext) }
    private var pages: List<String>? = null

    data class Hit(val page: Int, val snippet: String)

    fun search(query: String): List<Hit> {
        val q = normalize(query)
        if (q.isBlank()) return emptyList()
        val qRev = q.reversed() // some PDFs store Arabic in visual (reversed) order
        val texts = pages ?: load().also { pages = it }
        val out = ArrayList<Hit>()
        for ((i, raw) in texts.withIndex()) {
            val t = normalize(raw)
            val at = t.indexOf(q).takeIf { it >= 0 } ?: t.indexOf(qRev)
            if (at >= 0) {
                val s = raw.replace('\n', ' ')
                val k = at.coerceAtMost(s.length)
                out += Hit(i, s.substring((k - 30).coerceAtLeast(0), (k + q.length + 40).coerceAtMost(s.length)).trim())
            }
        }
        return out
    }

    /**
     * Page texts. Encrypted PDFs (BouncyCastle is deliberately not bundled) and broken files give
     * an empty result instead of an error; at most [MAX_PAGES] pages and [MAX_CHARS] per page.
     */
    private fun load(): List<String> = try {
        PDDocument.load(file, com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()).use { d ->
            if (d.isEncrypted) return emptyList()
            val st = PDFTextStripper()
            (1..minOf(d.numberOfPages, MAX_PAGES)).map { p ->
                st.startPage = p; st.endPage = p
                runCatching { st.getText(d).take(MAX_CHARS) }.getOrDefault("")
            }
        }
    } catch (t: Throwable) {
        if (t is OutOfMemoryError) System.gc()
        android.util.Log.w("PdfTextSearch", "cannot read text: ${t.javaClass.simpleName}")
        emptyList()
    }

    companion object {
        const val MAX_PAGES = 3000
        const val MAX_CHARS = 200_000

        fun normalize(s: String): String {
            val n = Normalizer.normalize(s, Normalizer.Form.NFKC) // presentation forms -> base letters
            val sb = StringBuilder(n.length)
            for (ch in n) {
                when (ch) {
                    in 'ً'..'ْ', 'ٰ', 'ـ' -> {} // tashkeel, tatweel
                    'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                    'ى' -> sb.append('ي')
                    'ة' -> sb.append('ه')
                    in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
                    else -> sb.append(ch.lowercaseChar())
                }
            }
            return sb.toString().replace(Regex("\\s+"), " ")
        }
    }
}
