package com.alborai.classroom.doc

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File

/** PDF pages via the platform PdfRenderer (Pdfium inside Android): fast, no native libs of ours. */
class PdfPageSource(file: File) : PageSource {
    companion object { const val MAX_PIXELS = 16L * 1024 * 1024 }
    private val fd: ParcelFileDescriptor
    private val renderer: PdfRenderer
    private val aspects: FloatArray
    private val widthsPt: IntArray

    init {
        fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        renderer = try {
            PdfRenderer(fd)
        } catch (e: SecurityException) {
            fd.close()
            throw UnsupportedFileException("ملف PDF محمي بكلمة مرور", "افتح الملف على الكمبيوتر واحفظه نسخة بدون كلمة مرور.")
        } catch (e: Exception) {
            fd.close()
            throw UnsupportedFileException("ملف PDF تالف أو غير مكتمل", "جرّب نسخ الملف مرة أخرى أو تصديره من جديد.")
        }
        widthsPt = IntArray(renderer.pageCount)
        aspects = FloatArray(renderer.pageCount) { Float.NaN } // measured lazily: opening is O(1)
    }

    private fun measure(i: Int) {
        if (!aspects[i].isNaN()) return
        synchronized(renderer) {
            renderer.openPage(i).use { p ->
                widthsPt[i] = p.width.coerceAtLeast(1)
                aspects[i] = if (p.height > 0) p.width.toFloat() / p.height else 1.414f
            }
        }
    }

    override val pageCount get() = renderer.pageCount
    override fun aspect(i: Int): Float { measure(i); return aspects[i] }

    /** Bitmap size for width [w] keeping the page's proportions within a 16 M pixel budget. */
    private fun sizeFor(i: Int, w0: Int): Pair<Int, Int> {
        measure(i)
        var w = w0.coerceAtLeast(16)
        var h = (w / aspects[i]).toInt().coerceAtLeast(16)
        val px = w.toLong() * h
        if (px > MAX_PIXELS) { val k = Math.sqrt(MAX_PIXELS.toDouble() / px); w = (w * k).toInt().coerceAtLeast(16); h = (h * k).toInt().coerceAtLeast(16) }
        return w to h
    }

    override fun render(i: Int, widthPx: Int, step: Int): Bitmap {
        val (w, h) = sizeFor(i, widthPx)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE) // PDF pages are transparent by default; paper is white
        synchronized(renderer) {
            renderer.openPage(i).use { it.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        }
        return bmp
    }

    override fun renderRegion(i: Int, fullWidthPx: Int, left: Int, top: Int, outW: Int, outH: Int, step: Int): Bitmap {
        measure(i)
        val bmp = Bitmap.createBitmap(outW.coerceIn(1, 8192), outH.coerceIn(1, 8192), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        val k = fullWidthPx.toFloat() / widthsPt[i].coerceAtLeast(1)
        val m = Matrix().apply { setScale(k, k); postTranslate(-left.toFloat(), -top.toFloat()) }
        synchronized(renderer) {
            renderer.openPage(i).use { it.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        }
        return bmp
    }

    override fun close() {
        synchronized(renderer) { runCatching { renderer.close() } }
        runCatching { fd.close() }
    }
}
