package com.alborai.classroom.doc

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File

/** PDF pages via the platform PdfRenderer (Pdfium inside Android): fast, no native libs of ours. */
class PdfPageSource(file: File) : PageSource {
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
        aspects = FloatArray(renderer.pageCount) { i ->
            synchronized(renderer) {
                renderer.openPage(i).use { p -> widthsPt[i] = p.width; if (p.height > 0) p.width.toFloat() / p.height else 1.414f }
            }
        }
    }

    override val pageCount get() = renderer.pageCount
    override fun aspect(i: Int) = aspects[i]

    override fun render(i: Int, widthPx: Int, step: Int): Bitmap {
        val w = widthPx.coerceAtLeast(16)
        val h = (w / aspects[i]).toInt().coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE) // PDF pages are transparent by default; paper is white
        synchronized(renderer) {
            renderer.openPage(i).use { it.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        }
        return bmp
    }

    override fun renderRegion(i: Int, fullWidthPx: Int, left: Int, top: Int, outW: Int, outH: Int, step: Int): Bitmap {
        val bmp = Bitmap.createBitmap(outW.coerceAtLeast(1), outH.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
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
