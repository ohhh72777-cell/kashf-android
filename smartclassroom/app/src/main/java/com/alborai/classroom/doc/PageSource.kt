package com.alborai.classroom.doc

import android.graphics.Bitmap
import java.io.Closeable

/** One issue found while opening a file, shown to the teacher in the compatibility report. */
data class CompatIssue(
    val page: Int?, // 0-based page index, null = whole file
    val feature: String,
    val detail: String,
    val severity: Severity,
) {
    enum class Severity { INFO, WARNING, ERROR }
}

/**
 * A paged document: PDF, PPTX or a blank board. Implementations must be safe to call
 * [render] from a background thread; calls are serialised by the caller per source.
 */
interface PageSource : Closeable {
    val pageCount: Int
    /** width / height of page [i]. */
    fun aspect(i: Int): Float
    /**
     * Renders page [i] at [widthPx] wide. [step] is the click-build step for animated slides
     * (0 = nothing revealed yet); ignored by sources without builds.
     */
    fun render(i: Int, widthPx: Int, step: Int = Int.MAX_VALUE): Bitmap
    /**
     * Renders only part of page [i] as if the whole page were [fullWidthPx] wide: the region
     * starting at ([left],[top]) in those pixels, [outW] x [outH] big. Used for sharp zoom.
     */
    fun renderRegion(i: Int, fullWidthPx: Int, left: Int, top: Int, outW: Int, outH: Int, step: Int = Int.MAX_VALUE): Bitmap
    /** Number of click steps on page [i] (0 when the page has no click animations). */
    fun buildSteps(i: Int): Int = 0
    fun notes(i: Int): String? = null
    val issues: List<CompatIssue> get() = emptyList()
    /** True when the content is drawn by our own engine and may differ from the original app. */
    val approximate: Boolean get() = false
}

class UnsupportedFileException(val reason: String, val advice: String) : Exception(reason)
