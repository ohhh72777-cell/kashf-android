package com.alborai.classroom.ink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkModelTest {
    private fun stroke(vararg p: Float, kind: InkKind = InkKind.PEN) = InkItem(InkIds.next(), kind, 0xFF000000.toInt(), 3f, p)

    @Test fun codecRoundTripKeepsEverything() {
        val items = listOf(
            stroke(1f, 2f, 3f, 4f, 5.5f, 6.25f),
            InkItem(InkIds.next(), InkKind.TEXT, 0xFFC62828.toInt(), 28f, floatArrayOf(10f, 20f), 0, "√٢ + π ≥ ٣"),
            InkItem(InkIds.next(), InkKind.SHAPE, 0xFF2E7D32.toInt(), 4f, floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f), InkFlags.CLOSED or InkFlags.ARROW_END),
            InkItem(InkIds.next(), InkKind.MASK, 0xFF90A4AE.toInt(), 0f, floatArrayOf(0f, 0f, 100f, 50f)),
        )
        val back = InkCodec.decode(InkCodec.encode(items))
        assertEquals(items.size, back.size)
        for ((a, b) in items.zip(back)) {
            assertEquals(a.id, b.id); assertEquals(a.kind, b.kind); assertEquals(a.color, b.color)
            assertEquals(a.width, b.width, 0f); assertEquals(a.flags, b.flags); assertEquals(a.text, b.text)
            assertArrayEquals(a.pts, b.pts, 0f)
        }
    }

    @Test fun corruptDataIsRejectedNotMisread() {
        val bytes = InkCodec.encode(listOf(stroke(1f, 1f, 2f, 2f)))
        var threw = false
        try { InkCodec.decode(bytes.copyOf(bytes.size - 3)) } catch (e: Exception) { threw = true }
        assertTrue(threw)
        threw = false
        try { InkCodec.decode(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)) } catch (e: Exception) { threw = true }
        assertTrue(threw)
    }

    @Test fun undoRedoAndZOrder() {
        val page = InkPage()
        val a = stroke(0f, 0f, 1f, 1f); val b = stroke(5f, 5f, 6f, 6f); val c = stroke(9f, 9f, 8f, 8f)
        page.add(a); page.add(b); page.add(c)
        val b2 = b.transformed(InkIds.next(), 10f, 0f)
        page.replace(listOf(b), listOf(b2))
        assertEquals(listOf(a.id, b2.id, c.id), page.items.map { it.id }) // replaced item keeps its slot
        assertTrue(page.undo())
        assertEquals(listOf(a.id, b.id, c.id), page.items.map { it.id })
        assertTrue(page.redo())
        assertEquals(b2.id, page.items[1].id)
        page.clear(); assertTrue(page.items.isEmpty())
        page.undo(); assertEquals(3, page.items.size)
        assertFalse(InkPage().undo())
    }

    @Test fun groupedHistoryIsOneUndoStep() {
        val page = InkPage(); val a = stroke(0f, 0f, 100f, 0f); page.add(a)
        val pieces = InkGeometry.eraseAt(a, 50f, 0f, 5f)!!
        page.replaceNoHistory(listOf(a), pieces)
        page.recordHistory(listOf(a), pieces)
        assertEquals(2, page.items.size)
        page.undo()
        assertEquals(listOf(a.id), page.items.map { it.id })
    }

    @Test fun partialEraserSplitsStrokeInTwo() {
        val s = stroke(0f, 0f, 100f, 0f)
        val pieces = InkGeometry.eraseAt(s, 50f, 0f, 6f)
        assertNotNull(pieces); assertEquals(2, pieces!!.size)
        assertTrue(pieces[0].pts.all { it <= 50f } )
        assertTrue(pieces[1].pts.filterIndexed { i, _ -> i % 2 == 0 }.all { it >= 50f })
        assertNull(InkGeometry.eraseAt(s, 50f, 40f, 6f)) // far away: untouched
        val shape = InkItem(1, InkKind.SHAPE, 0, 3f, floatArrayOf(0f, 0f, 100f, 0f))
        assertEquals(0, InkGeometry.eraseAt(shape, 50f, 0f, 6f)!!.size) // exact shapes are erased whole
    }

    @Test fun lassoSelectsInsideOnly() {
        val inside = stroke(10f, 10f, 20f, 20f); val outside = stroke(200f, 200f, 220f, 220f)
        val lasso = floatArrayOf(0f, 0f, 50f, 0f, 50f, 50f, 0f, 50f)
        assertTrue(InkGeometry.inLasso(inside, lasso)); assertFalse(InkGeometry.inLasso(outside, lasso))
    }

    @Test fun simplifyKeepsShapeButDropsPoints() {
        val pts = FloatArray(400) { i -> if (i % 2 == 0) i / 2f else 0f }
        val s = InkGeometry.simplify(pts, 0.1f)
        assertEquals(4, s.size)
    }
}
