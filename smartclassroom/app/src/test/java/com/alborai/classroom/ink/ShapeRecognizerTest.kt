package com.alborai.classroom.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class ShapeRecognizerTest {
    private val rnd = Random(7)
    private fun jitter(v: Float, a: Float = 2f) = v + (rnd.nextFloat() - 0.5f) * a

    private fun hand(vararg corners: Float, perEdge: Int = 25, close: Boolean = true): FloatArray {
        val out = ArrayList<Float>()
        val n = corners.size / 2
        val edges = if (close) n else n - 1
        for (e in 0 until edges) {
            val ax = corners[2 * e]; val ay = corners[2 * e + 1]; val bx = corners[2 * ((e + 1) % n)]; val by = corners[2 * ((e + 1) % n) + 1]
            for (k in 0 until perEdge) { val t = k / perEdge.toFloat(); out += jitter(ax + (bx - ax) * t); out += jitter(ay + (by - ay) * t) }
        }
        out += corners[if (close) 0 else corners.size - 2]; out += corners[if (close) 1 else corners.size - 1]
        return out.toFloatArray()
    }

    @Test fun circle() {
        val p = FloatArray(160) { i -> val a = (i / 2) / 80.0 * 2 * Math.PI * 1.02; if (i % 2 == 0) jitter(300 + 100 * cos(a).toFloat()) else jitter(300 + 100 * sin(a).toFloat()) }
        assertEquals("circle", ShapeRecognizer.recognize(p)?.name)
    }
    @Test fun ellipse() {
        val p = FloatArray(160) { i -> val a = (i / 2) / 80.0 * 2 * Math.PI * 1.02; if (i % 2 == 0) jitter(300 + 160 * cos(a).toFloat()) else jitter(300 + 70 * sin(a).toFloat()) }
        assertEquals("ellipse", ShapeRecognizer.recognize(p)?.name)
    }
    @Test fun triangle() = assertEquals("triangle", ShapeRecognizer.recognize(hand(100f, 300f, 200f, 100f, 300f, 300f))?.name)
    @Test fun rectangle() = assertEquals("rectangle", ShapeRecognizer.recognize(hand(100f, 100f, 400f, 100f, 400f, 250f, 100f, 250f))?.name)
    @Test fun square() = assertEquals("square", ShapeRecognizer.recognize(hand(100f, 100f, 300f, 100f, 300f, 305f, 100f, 305f))?.name)
    @Test fun straightLine() = assertEquals("line", ShapeRecognizer.recognize(hand(50f, 50f, 400f, 180f, close = false))?.name)

    @Test fun handwritingIsLeftAlone() {
        // A zig-zag word-like scribble (open, many direction changes) must not become a shape.
        val p = FloatArray(120) { i -> if (i % 2 == 0) i * 2f else (if ((i / 6) % 2 == 0) 40f else 0f) + jitter(0f) }
        assertNull(ShapeRecognizer.recognize(p))
        assertNull(ShapeRecognizer.recognize(floatArrayOf(1f, 1f, 2f, 2f, 3f, 1f, 4f, 2f))) // tiny mark
    }
}
