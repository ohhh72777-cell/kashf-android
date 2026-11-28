package com.alborai.classroom.doc.pptx

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Minimal immutable XML element. Element names are stored without their namespace prefix
 * ("p:sp" -> "sp"); attribute names keep their prefix ("r:embed") because OOXML uses both
 * "id" and "r:id" on the same element.
 */
class XNode(val name: String, val attrs: Map<String, String>, val children: List<XNode>, val text: String) {

    fun attr(n: String): String? = attrs[n]
    fun int(n: String): Int? = attrs[n]?.toIntOrNull()
    fun long(n: String): Long? = attrs[n]?.toLongOrNull()
    fun bool(n: String): Boolean? = attrs[n]?.let { it == "1" || it == "true" || it == "on" }

    fun child(n: String): XNode? = children.firstOrNull { it.name == n }
    fun all(n: String): List<XNode> = children.filter { it.name == n }
    fun path(vararg names: String): XNode? {
        var cur: XNode? = this
        for (n in names) cur = cur?.child(n) ?: return null
        return cur
    }

    /** Depth-first search for the first descendant (or self) with this name. */
    fun find(n: String): XNode? {
        if (name == n) return this
        for (c in children) c.find(n)?.let { return it }
        return null
    }

    fun findAll(n: String, out: MutableList<XNode> = ArrayList()): MutableList<XNode> {
        if (name == n) out += this
        for (c in children) c.findAll(n, out)
        return out
    }

    companion object {
        private val factory: XmlPullParserFactory by lazy {
            XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        }

        /** Hard limits for untrusted documents (a real PowerPoint slide is far below all of them). */
        const val MAX_DEPTH = 256
        const val MAX_NODES = 1_000_000
        const val MAX_TEXT_CHARS = 8_000_000

        fun parse(input: InputStream): XNode = parse(input.readBytes())

        /**
         * Parses [bytes] into a tree. Rejects any DTD (OOXML never uses one): this blocks entity
         * expansion ("billion laughs") and external entities (XXE) regardless of the parser
         * implementation on the device. Depth, node count and text size are bounded.
         */
        fun parse(bytes: ByteArray): XNode {
            if (hasDoctype(bytes)) throw HostileContentException("DTD / entity declarations are not allowed")
            val p = factory.newPullParser()
            p.setInput(java.io.ByteArrayInputStream(bytes), null)
            val stack = ArrayList<Triple<String, Map<String, String>, Pair<MutableList<XNode>, StringBuilder>>>()
            var root: XNode? = null
            var nodes = 0; var chars = 0
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                when (ev) {
                    XmlPullParser.START_TAG -> {
                        if (stack.size >= MAX_DEPTH) throw HostileContentException("nesting deeper than $MAX_DEPTH")
                        if (++nodes > MAX_NODES) throw HostileContentException("more than $MAX_NODES elements")
                        val attrs = HashMap<String, String>(p.attributeCount * 2)
                        for (i in 0 until p.attributeCount) attrs[p.getAttributeName(i)] = p.getAttributeValue(i)
                        stack += Triple(local(p.name), attrs, ArrayList<XNode>() to StringBuilder())
                    }
                    XmlPullParser.TEXT -> if (!p.isWhitespace) {
                        val t = p.text
                        chars += t.length
                        if (chars > MAX_TEXT_CHARS) throw HostileContentException("more than $MAX_TEXT_CHARS characters of text")
                        stack.lastOrNull()?.third?.second?.append(t)
                    } else if (stack.lastOrNull()?.first == "t") stack.last().third.second.append(p.text) // keep spaces inside <a:t>
                    XmlPullParser.END_TAG -> {
                        val top = stack.removeAt(stack.size - 1)
                        val node = XNode(top.first, top.second, top.third.first, top.third.second.toString())
                        if (stack.isEmpty()) root = node else stack.last().third.first += node
                    }
                }
                ev = p.next()
            }
            return root ?: throw IllegalArgumentException("empty xml")
        }

        /** Looks for "<!DOCTYPE" / "<!ENTITY" in UTF-8 and UTF-16 (either byte order). */
        fun hasDoctype(b: ByteArray): Boolean {
            val keys = listOf("<!DOCTYPE", "<!ENTITY", "<!doctype", "<!entity")
            for (k in keys) {
                if (indexOf(b, k.toByteArray(Charsets.UTF_8)) >= 0) return true
                if (indexOf(b, k.toByteArray(Charsets.UTF_16LE)) >= 0) return true
                if (indexOf(b, k.toByteArray(Charsets.UTF_16BE)) >= 0) return true
            }
            return false
        }

        private fun indexOf(h: ByteArray, n: ByteArray): Int {
            outer@ for (i in 0..h.size - n.size) { for (j in n.indices) if (h[i + j] != n[j]) continue@outer; return i }
            return -1
        }

        private fun local(n: String): String { val i = n.indexOf(':'); return if (i >= 0) n.substring(i + 1) else n }
    }
}

/** An OPC package (the PPTX zip) with relationship resolution. */
class OpcPackage(private val zip: ZipFile) {
    private val xmlCache = HashMap<String, XNode?>()
    /** Parts refused because they broke a safety limit (shown in the compatibility report). */
    val refusedParts = java.util.Collections.synchronizedList(ArrayList<String>())

    init {
        if (zip.size() > MAX_ENTRIES) throw HostileContentException("package has ${zip.size()} entries")
    }
    private val relCache = HashMap<String, Map<String, Rel>>()

    data class Rel(val id: String, val type: String, val target: String, val external: Boolean)

    fun exists(path: String) = zip.getEntry(path) != null
    fun entry(path: String): ZipEntry? = zip.getEntry(path)
    fun open(path: String): InputStream? = zip.getEntry(path)?.let { zip.getInputStream(it) }

    /**
     * Reads a part fully, refusing it when it inflates beyond [limit] (zip bombs). The declared
     * size is checked first, and the real number of inflated bytes is enforced while reading
     * (a hostile zip can lie about the size).
     */
    fun bytes(path: String, limit: Long = MAX_MEDIA_BYTES): ByteArray? {
        val e = zip.getEntry(path) ?: return null
        if (e.size > limit) { refusedParts += path; return null }
        zip.getInputStream(e).use { input ->
            val out = java.io.ByteArrayOutputStream(if (e.size in 1..limit) e.size.toInt() else 8192)
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf); if (n < 0) break
                total += n
                if (total > limit) { refusedParts += path; return null }
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    @Synchronized
    fun xml(path: String): XNode? = xmlCache.getOrPut(path) {
        try {
            bytes(path, MAX_XML_BYTES)?.let { XNode.parse(it) }
        } catch (e: HostileContentException) {
            refusedParts += path; null
        } catch (e: Exception) { null }
    }

    /** Relationships of part [path], keyed by r:id, targets resolved to absolute zip paths. */
    @Synchronized
    fun rels(path: String): Map<String, Rel> = relCache.getOrPut(path) {
        val dir = path.substringBeforeLast('/', "")
        val relPath = (if (dir.isEmpty()) "" else "$dir/") + "_rels/" + path.substringAfterLast('/') + ".rels"
        val x = xml(relPath) ?: return@getOrPut emptyMap()
        x.all("Relationship").associate { r ->
            val ext = r.attr("TargetMode") == "External"
            val t = r.attr("Target") ?: ""
            val id = r.attr("Id") ?: ""
            id to Rel(id, r.attr("Type") ?: "", if (ext) t else resolve(dir, t), ext)
        }
    }

    fun relOfType(path: String, typeSuffix: String): Rel? = rels(path).values.firstOrNull { it.type.endsWith(typeSuffix) }

    fun close() = runCatching { zip.close() }

    companion object {
        const val MAX_ENTRIES = 20_000
        const val MAX_XML_BYTES = 32L * 1024 * 1024
        const val MAX_MEDIA_BYTES = 64L * 1024 * 1024

        fun resolve(baseDir: String, target: String): String {
            if (target.startsWith("/")) return target.removePrefix("/")
            val parts = ArrayList<String>()
            if (baseDir.isNotEmpty()) parts.addAll(baseDir.split('/'))
            for (seg in target.split('/')) {
                when (seg) {
                    ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                    ".", "" -> {}
                    else -> parts += seg
                }
            }
            return parts.joinToString("/")
        }
    }
}

/** Raised when an untrusted document breaks a safety limit. */
class HostileContentException(msg: String) : Exception(msg)
