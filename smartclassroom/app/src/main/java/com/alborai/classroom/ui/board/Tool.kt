package com.alborai.classroom.ui.board

/** What a touch on the page does. */
enum class Tool {
    /** Navigate: swipe changes slide, two fingers zoom/pan, double tap resets zoom. */
    VIEW,
    PEN, HIGHLIGHTER,
    /** Erases only the touched part of strokes. */
    ERASER,
    /** Erases whole strokes. */
    STROKE_ERASER,
    LASSO,
    LINE, ARROW, RECT, ELLIPSE, TRIANGLE, RIGHT_TRIANGLE,
    /** Two gestures: drag center->radius, then drag around to draw the arc. */
    COMPASS,
    /** Tap to place math symbols / text. */
    TEXT,
    LASER, SPOTLIGHT,
    /** Draw cover rectangles that hide content until tapped in REVEAL. */
    MASK, REVEAL;

    val draws get() = this == PEN || this == HIGHLIGHTER
    val isShape get() = this in setOf(LINE, ARROW, RECT, ELLIPSE, TRIANGLE, RIGHT_TRIANGLE)
}
