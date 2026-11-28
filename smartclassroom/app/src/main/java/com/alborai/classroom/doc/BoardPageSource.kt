package com.alborai.classroom.doc

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

enum class BoardBackground(val code: String, val label: String) {
    WHITE("white", "أبيض"),
    GRID("grid", "مربعات"),
    LINES("lines", "سطور"),
    DOTS("dots", "نقاط"),
    AXES("axes", "مستوى إحداثي"),
    GREEN("green", "سبورة خضراء"),
    DARK("dark", "داكن");

    val dark get() = this == GREEN || this == DARK

    companion object { fun of(c: String?) = entries.firstOrNull { it.code == c } ?: WHITE }
}

/** Blank whiteboard pages (16:9). The number of pages is owned by the lesson record. */
class BoardPageSource(var pages: Int, var background: BoardBackground) : PageSource {
    override val pageCount get() = pages
    override fun aspect(i: Int) = 16f / 9f

    override fun render(i: Int, widthPx: Int, step: Int): Bitmap {
        val w = widthPx.coerceIn(16, 8192)
        val h = (w * 9 / 16).coerceAtLeast(9)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawBackground(Canvas(bmp), w.toFloat(), h.toFloat(), background)
        return bmp
    }

    override fun renderRegion(i: Int, fullWidthPx: Int, left: Int, top: Int, outW: Int, outH: Int, step: Int): Bitmap {
        val bmp = Bitmap.createBitmap(outW.coerceIn(1, 8192), outH.coerceIn(1, 8192), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(-left.toFloat(), -top.toFloat())
        drawBackground(c, fullWidthPx.toFloat(), fullWidthPx * 9f / 16f, background)
        return bmp
    }

    override fun close() {}

    companion object {
        fun drawBackground(c: Canvas, w: Float, h: Float, bg: BoardBackground) {
            val base = when (bg) {
                BoardBackground.GREEN -> Color.rgb(28, 74, 56)
                BoardBackground.DARK -> Color.rgb(30, 34, 40)
                else -> Color.WHITE
            }
            c.drawColor(base)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val cell = w / 40f // 40 cells across, independent of resolution
            when (bg) {
                BoardBackground.GRID, BoardBackground.AXES -> {
                    p.color = Color.rgb(222, 230, 238); p.strokeWidth = maxOf(1f, w / 2400f)
                    var x = 0f; while (x <= w) { c.drawLine(x, 0f, x, h, p); x += cell }
                    var y = 0f; while (y <= h) { c.drawLine(0f, y, w, y, p); y += cell }
                    if (bg == BoardBackground.AXES) {
                        val cx = (Math.round(w / 2 / cell) * cell); val cy = (Math.round(h / 2 / cell) * cell)
                        p.color = Color.rgb(60, 70, 85); p.strokeWidth = maxOf(2f, w / 900f)
                        c.drawLine(0f, cy, w, cy, p); c.drawLine(cx, 0f, cx, h, p)
                        // Arrowheads and unit ticks + numbers every 2 cells.
                        p.textSize = cell * 0.55f; p.textAlign = Paint.Align.CENTER
                        val tick = cell * 0.18f
                        var k = 1
                        while (cx + k * cell < w - cell) {
                            c.drawLine(cx + k * cell, cy - tick, cx + k * cell, cy + tick, p)
                            c.drawLine(cx - k * cell, cy - tick, cx - k * cell, cy + tick, p)
                            if (k % 2 == 0) {
                                c.drawText("$k", cx + k * cell, cy + cell * 0.8f, p)
                                c.drawText("-$k", cx - k * cell, cy + cell * 0.8f, p)
                            }
                            k++
                        }
                        k = 1
                        while (cy + k * cell < h - cell * 0.5f) {
                            c.drawLine(cx - tick, cy + k * cell, cx + tick, cy + k * cell, p)
                            c.drawLine(cx - tick, cy - k * cell, cx + tick, cy - k * cell, p)
                            if (k % 2 == 0) {
                                c.drawText("-$k", cx - cell * 0.6f, cy + k * cell + cell * 0.2f, p)
                                c.drawText("$k", cx - cell * 0.6f, cy - k * cell + cell * 0.2f, p)
                            }
                            k++
                        }
                        c.drawText("س", w - cell * 0.6f, cy - cell * 0.4f, p)
                        c.drawText("ص", cx + cell * 0.6f, cell * 0.7f, p)
                        c.drawText("و", cx - cell * 0.45f, cy + cell * 0.75f, p)
                    }
                }
                BoardBackground.LINES -> {
                    p.color = Color.rgb(205, 220, 240); p.strokeWidth = maxOf(1f, w / 1800f)
                    var y = cell * 2; while (y < h) { c.drawLine(0f, y, w, y, p); y += cell * 1.5f }
                }
                BoardBackground.DOTS -> {
                    p.color = Color.rgb(180, 190, 200)
                    val r = maxOf(1.2f, w / 1600f)
                    var x = cell; while (x < w) { var y = cell; while (y < h) { c.drawCircle(x, y, r, p); y += cell }; x += cell }
                }
                else -> {}
            }
        }
    }
}
