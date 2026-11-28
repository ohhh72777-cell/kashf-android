package com.alborai.classroom.doc.pptx

import android.graphics.Bitmap
import android.graphics.Canvas
import com.alborai.classroom.doc.CompatIssue
import com.alborai.classroom.doc.PageSource
import java.io.File

/** PageSource backed by our own PPTX engine. */
class PptxPageSource(file: File, fonts: FontProvider) : PageSource {
    val doc = PptxDocument(file)
    private val renderer = PptxRenderer(doc, fonts)
    private val aspect = doc.slideCx.toFloat() / doc.slideCy

    override val pageCount get() = doc.slides.size
    override fun aspect(i: Int) = aspect
    override fun buildSteps(i: Int) = doc.slides[i].steps
    override fun notes(i: Int) = doc.slides[i].notes
    override val issues: List<CompatIssue> get() = doc.issues
    override val approximate get() = true

    @Synchronized
    override fun render(i: Int, widthPx: Int, step: Int): Bitmap {
        val w = widthPx.coerceIn(16, 8192)
        val h = (w / aspect).toInt().coerceAtLeast(9)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        renderer.render(doc.slides[i], Canvas(bmp), w, step)
        return bmp
    }

    @Synchronized
    override fun renderRegion(i: Int, fullWidthPx: Int, left: Int, top: Int, outW: Int, outH: Int, step: Int): Bitmap {
        val bmp = Bitmap.createBitmap(outW.coerceIn(1, 8192), outH.coerceIn(1, 8192), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(-left.toFloat(), -top.toFloat())
        renderer.render(doc.slides[i], c, fullWidthPx, step)
        return bmp
    }

    override fun close() { doc.close() }
}
