package com.alborai.classroom.ink

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Page coordinate system: the page is always 1000 units wide and (1000 / aspect) units tall,
 * whatever the screen resolution. Ink stored in these units stays sharp at any zoom or on 4K.
 */
const val PAGE_UNITS = 1000f

enum class InkKind(val code: Int) {
    /** Freehand pen stroke: smoothed polyline. */
    PEN(0),
    /** Translucent marker drawn under nothing (multiply-like look via alpha). */
    HIGHLIGHTER(1),
    /** Geometric shape stored as exact vertices (polyline, not smoothed). */
    SHAPE(2),
    /** Text item (math symbols, labels); first point = baseline start. */
    TEXT(3),
    /** Opaque cover rectangle used by the reveal tool (two points = corners). */
    MASK(4);

    companion object {
        fun of(code: Int) = entries.firstOrNull { it.code == code } ?: PEN
    }
}

/** Shape flags (bit set). */
object InkFlags {
    const val CLOSED = 1
    const val ARROW_END = 2
    const val ARROW_START = 4
    const val FILLED = 8
    const val DASHED = 16
}

/**
 * One drawable item. [pts] holds x,y pairs in page units.
 * Items are immutable: edits create new items so undo/redo is trivial and thread-safe.
 */
class InkItem(
    val id: Long,
    val kind: InkKind,
    val color: Int,
    /** Stroke width in page units (for TEXT: font size in page units). */
    val width: Float,
    val pts: FloatArray,
    val flags: Int = 0,
    val text: String = "",
) {
    val pointCount get() = pts.size / 2

    fun bounds(): FloatArray {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var i = 0
        while (i < pts.size) {
            l = min(l, pts[i]); r = max(r, pts[i]); t = min(t, pts[i + 1]); b = max(b, pts[i + 1]); i += 2
        }
        if (kind == InkKind.TEXT && pts.size >= 2) {
            // Rough text box: width estimated from character count, height from font size.
            val w = max(width * 0.6f * text.length.coerceAtLeast(1), width)
            return floatArrayOf(pts[0], pts[1] - width, pts[0] + w, pts[1] + width * 0.3f)
        }
        val pad = width / 2
        return floatArrayOf(l - pad, t - pad, r + pad, b + pad)
    }

    fun transformed(newId: Long, dx: Float, dy: Float, scale: Float = 1f, ox: Float = 0f, oy: Float = 0f): InkItem {
        val out = FloatArray(pts.size)
        var i = 0
        while (i < pts.size) {
            out[i] = ox + (pts[i] - ox) * scale + dx
            out[i + 1] = oy + (pts[i + 1] - oy) * scale + dy
            i += 2
        }
        val w = if (kind == InkKind.TEXT) width * scale else width
        return InkItem(newId, kind, color, w, out, flags, text)
    }

    fun withPoints(newId: Long, newPts: FloatArray) = InkItem(newId, kind, color, width, newPts, flags, text)
}

/** Monotonic id source; ids only need to be unique within a page. */
object InkIds {
    private var last = System.currentTimeMillis() * 1000
    @Synchronized fun next(): Long { last += 1; return last }
}

/**
 * Compact binary format (versioned) for one page's items.
 * Format v1: magic "ABI1", count, then for each item:
 *  id(long) kind(byte) color(int) width(float) flags(int) textLen(int)+utf8 nPts(int) floats...
 */
object InkCodec {
    private const val MAGIC = 0x41424931 // "ABI1"

    fun encode(items: List<InkItem>): ByteArray {
        val bos = ByteArrayOutputStream(64 + items.sumOf { it.pts.size * 4 + 40 })
        DataOutputStream(bos).use { o ->
            o.writeInt(MAGIC)
            o.writeInt(items.size)
            for (it in items) {
                o.writeLong(it.id)
                o.writeByte(it.kind.code)
                o.writeInt(it.color)
                o.writeFloat(it.width)
                o.writeInt(it.flags)
                val tb = it.text.toByteArray(Charsets.UTF_8)
                o.writeInt(tb.size); o.write(tb)
                o.writeInt(it.pts.size)
                for (f in it.pts) o.writeFloat(f)
            }
        }
        return bos.toByteArray()
    }

    /** Throws [IllegalArgumentException] on corrupt data so callers can fall back to a backup copy. */
    fun decode(bytes: ByteArray): List<InkItem> {
        if (bytes.isEmpty()) return emptyList()
        DataInputStream(ByteArrayInputStream(bytes)).use { inp ->
            require(inp.readInt() == MAGIC) { "bad ink magic" }
            val n = inp.readInt()
            require(n in 0..1_000_000) { "bad ink count $n" }
            val out = ArrayList<InkItem>(n)
            repeat(n) {
                val id = inp.readLong()
                val kind = InkKind.of(inp.readUnsignedByte())
                val color = inp.readInt()
                val width = inp.readFloat()
                val flags = inp.readInt()
                val tl = inp.readInt(); require(tl in 0..100_000) { "bad text len" }
                val tb = ByteArray(tl); inp.readFully(tb)
                val np = inp.readInt(); require(np in 0..10_000_000 && np % 2 == 0) { "bad point count" }
                val pts = FloatArray(np)
                for (i in 0 until np) pts[i] = inp.readFloat()
                out += InkItem(id, kind, color, width, pts, flags, String(tb, Charsets.UTF_8))
            }
            return out
        }
    }
}

/** A reversible edit on one page. */
sealed class InkEdit {
    data class Replace(val removed: List<InkItem>, val added: List<InkItem>) : InkEdit()
}

/**
 * Items of one page plus its undo/redo history. Not thread-safe: used from the UI thread only;
 * the saver takes an immutable snapshot ([items] returns a copy-on-write list).
 */
class InkPage(initial: List<InkItem> = emptyList()) {
    private var list: List<InkItem> = initial.toList()
    private val undo = ArrayDeque<InkEdit.Replace>()
    private val redo = ArrayDeque<InkEdit.Replace>()
    /** Incremented on every change so renderers / savers know when to refresh. */
    var version = 0L; private set

    val items: List<InkItem> get() = list
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun add(item: InkItem) = apply(InkEdit.Replace(emptyList(), listOf(item)))

    fun replace(removed: List<InkItem>, added: List<InkItem>) {
        if (removed.isEmpty() && added.isEmpty()) return
        apply(InkEdit.Replace(removed, added))
    }

    /** Applies a change without an undo entry (used while an eraser gesture is in progress). */
    fun replaceNoHistory(removed: List<InkItem>, added: List<InkItem>) = perform(InkEdit.Replace(removed, added))

    /** Records an already-applied net change as one undo step. */
    fun recordHistory(removed: List<InkItem>, added: List<InkItem>) {
        undo.addLast(InkEdit.Replace(removed.toList(), added.toList()))
        if (undo.size > 500) undo.removeFirst()
        redo.clear()
        version++
    }

    fun clear() { if (list.isNotEmpty()) apply(InkEdit.Replace(list, emptyList())) }

    private fun apply(e: InkEdit.Replace, record: Boolean = true) {
        perform(e)
        if (record) {
            undo.addLast(e)
            if (undo.size > 500) undo.removeFirst()
            redo.clear()
        }
    }

    private fun perform(e: InkEdit.Replace) {
        val removedIds = e.removed.mapTo(HashSet()) { it.id }
        val next = ArrayList<InkItem>(list.size + e.added.size)
        // Keep z-order: an added item that replaces a removed one takes its slot.
        var inserted = false
        for (it in list) {
            if (it.id in removedIds) {
                if (!inserted) { next.addAll(e.added); inserted = true }
            } else next += it
        }
        if (!inserted) next.addAll(e.added)
        list = next
        version++
    }

    fun undo(): Boolean {
        val e = undo.removeLastOrNull() ?: return false
        perform(InkEdit.Replace(e.added, e.removed))
        redo.addLast(e)
        return true
    }

    fun redo(): Boolean {
        val e = redo.removeLastOrNull() ?: return false
        perform(e)
        undo.addLast(e)
        return true
    }
}
