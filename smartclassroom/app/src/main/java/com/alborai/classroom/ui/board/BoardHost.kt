package com.alborai.classroom.ui.board

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * The board view plus (when supported and enabled) the front-buffer layer above it. Touches go to
 * the board: the layer is not clickable, so the frame layout passes every event on to [board].
 */
@SuppressLint("ViewConstructor")
class BoardHost(context: Context, mathTypeface: Typeface?, lowLatency: Boolean) : FrameLayout(context) {
    val board = BoardView(context, mathTypeface)
    val front: FrontInk? = if (lowLatency) FrontInkLayer.createOrNull(context) else null

    init {
        addView(board, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        front?.let { f ->
            f.view.isClickable = false; f.view.isFocusable = false
            f.metrics = board.metrics
            addView(f.view, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            board.frontInk = f
            board.inkPath = BoardView.InkPath.FRONT
        }
    }

    /** True when the low-latency layer is actually running on this device. */
    val lowLatencyActive get() = front != null && board.inkPath == BoardView.InkPath.FRONT
}
