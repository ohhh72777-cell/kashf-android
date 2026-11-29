package com.alborai.classroom.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.alborai.classroom.ink.InkCodec
import com.alborai.classroom.ink.InkItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class ImportResult(val lesson: Lesson, val alreadyExisted: Boolean)

/** A user-facing reason why a file was not imported. */
class ImportException(message: String) : Exception(message)

const val MAX_IMPORT_BYTES = 1024L * 1024 * 1024
const val MIN_FREE_BYTES = 200L * 1024 * 1024

class LibraryRepository(private val context: Context, val db: AppDatabase) {
    val libraryDir = File(context.filesDir, "library").apply { mkdirs() }
    val exportDir = File(context.filesDir, "exports").apply { mkdirs() }

    fun lessons() = db.lessons().all()
    fun folders() = db.folders().all()

    /**
     * Copies the picked file into the app library (the original stays untouched wherever it is),
     * computing its SHA-256 on the way. Importing the same file twice returns the existing lesson,
     * so its saved ink is kept.
     */
    suspend fun import(uri: Uri, folderId: Long? = null): ImportResult = withContext(Dispatchers.IO) {
        val name = (displayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "ملف")
            .replace(Regex("[\\p{Cntrl}/\\\\]"), "_").take(200) // display only; never used as a path
        val declared = declaredSize(uri)
        if (declared != null && declared > MAX_IMPORT_BYTES) throw ImportException("الملف كبير جدًا (${declared / 1048576} ميجابايت). الحد الأقصى ${MAX_IMPORT_BYTES / 1048576} ميجابايت.")
        // Only trust the free-space figure when the device reports real totals (unknown != full).
        val stat = runCatching { android.os.StatFs(libraryDir.path) }.getOrNull()
        val free = if (stat != null && stat.totalBytes > 0) stat.availableBytes else Long.MAX_VALUE
        if (free < (declared ?: 0L) + MIN_FREE_BYTES) throw ImportException("مساحة التخزين على الجهاز لا تكفي لنسخ هذا الملف. احذف دروسًا غير مستخدمة أو ملفات أخرى.")
        val tmp = File(libraryDir, "import-${UUID.randomUUID()}.tmp")
        try { importInto(tmp, uri, name, folderId) } finally { if (tmp.exists()) tmp.delete() }
    }

    private suspend fun importInto(tmp: File, uri: Uri, name: String, folderId: Long?): ImportResult {
        val md = MessageDigest.getInstance("SHA-256")
        var size = 0L
        val head = ByteArray(8)
        var headLen = 0
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "تعذر فتح الملف" }
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    if (size + n > MAX_IMPORT_BYTES) throw ImportException("الملف كبير جدًا. الحد الأقصى ${MAX_IMPORT_BYTES / 1048576} ميجابايت.")
                    if (headLen < 8) { val k = minOf(8 - headLen, n); System.arraycopy(buf, 0, head, headLen, k); headLen += k }
                    md.update(buf, 0, n); out.write(buf, 0, n); size += n
                }
                out.fd.sync()
            }
        }
        val hash = md.digest().joinToString("") { "%02x".format(it) }
        db.lessons().byHash(hash)?.let { tmp.delete(); return ImportResult(it, true) }
        val type = detectType(name, head)
        val ext = when (type) { LessonType.PDF -> "pdf"; else -> name.substringAfterLast('.', "pptx").lowercase() }
        val dest = File(libraryDir, "${UUID.randomUUID()}.$ext")
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
        val title = name.substringBeforeLast('.').ifBlank { name }
        val lesson = Lesson(title = title, type = type, filePath = dest.absolutePath, originalName = name, sizeBytes = size, sha256 = hash, folderId = folderId)
        val id = db.lessons().insert(lesson)
        return ImportResult(lesson.copy(id = id), false)
    }

    private fun declaredSize(uri: Uri): Long? = runCatching {
        if (uri.scheme == "file") return@runCatching File(uri.path!!).length()
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull()

    /** Library card picture: first page, rendered once. Failures are ignored (the card shows an icon). */
    fun makeThumbnail(l: Lesson, fonts: com.alborai.classroom.doc.pptx.FontProvider) {
        val f = File(context.filesDir, "thumbs/${l.id}.jpg")
        if (f.exists() || l.filePath == null) return
        runCatching {
            val src = if (l.type == LessonType.PDF) com.alborai.classroom.doc.PdfPageSource(File(l.filePath))
                else com.alborai.classroom.doc.pptx.PptxPageSource(File(l.filePath), fonts)
            try {
                val b = src.render(0, 480, Int.MAX_VALUE)
                f.parentFile?.mkdirs()
                f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
            } finally { src.close() }
        }
    }

    /** Links a PDF exported from PowerPoint to a PPTX lesson (exact look; ink stays per slide). */
    suspend fun attachRendition(lessonId: Long, uri: Uri): Lesson = withContext(Dispatchers.IO) {
        val l = requireNotNull(db.lessons().get(lessonId))
        val dest = File(libraryDir, "${UUID.randomUUID()}.pdf")
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input)
            FileOutputStream(dest).use { input.copyTo(it); it.fd.sync() }
        }
        val head = dest.inputStream().use { s -> ByteArray(5).also { s.read(it) } }
        require(String(head) == "%PDF-") { "الملف المختار ليس PDF" }
        l.renditionPath?.let { old -> File(old).delete() }
        val updated = l.copy(renditionPath = dest.absolutePath, useRendition = true)
        db.lessons().update(updated)
        updated
    }

    suspend fun createBoard(title: String, background: String, folderId: Long?): Lesson {
        val l = Lesson(title = title, type = LessonType.BOARD, filePath = null, originalName = null, folderId = folderId,
            boardBackground = background, boardPages = 1, pageCount = 1)
        return l.copy(id = db.lessons().insert(l))
    }

    suspend fun update(l: Lesson) = db.lessons().update(l)

    /** "Copy of the lesson after class": same file, ink copied, original lesson untouched. */
    suspend fun duplicate(l: Lesson, title: String): Lesson = withContext(Dispatchers.IO) {
        val copy = l.copy(id = 0, title = title, sha256 = null, createdAt = System.currentTimeMillis(), lastOpenedAt = 0, favorite = false)
        val id = db.lessons().insert(copy)
        for (row in db.ink().allFor(l.id)) db.ink().put(row.copy(lessonId = id))
        copy.copy(id = id)
    }

    suspend fun delete(l: Lesson) = withContext(Dispatchers.IO) {
        db.ink().deleteLesson(l.id)
        db.lessons().delete(l.id)
        // Remove the private copy only if no other lesson (a duplicate) still uses it.
        for (p in listOfNotNull(l.filePath, l.renditionPath)) if (db.lessons().fileUsers(p) == 0) File(p).delete()
    }

    suspend fun createFolder(name: String, parent: Long?) = db.folders().insert(Folder(name = name, parentId = parent))
    suspend fun renameFolder(f: Folder, name: String) = db.folders().update(f.copy(name = name))
    suspend fun deleteFolder(f: Folder) {
        // Content moves up one level; nothing is deleted with the folder.
        db.folders().releaseLessons(f.id, f.parentId)
        db.folders().releaseFolders(f.id, f.parentId)
        db.folders().delete(f.id)
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    companion object {
        fun detectType(name: String, head: ByteArray): String {
            if (head.size >= 4 && head[0] == '%'.code.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'D'.code.toByte() && head[3] == 'F'.code.toByte()) return LessonType.PDF
            val ext = name.substringAfterLast('.', "").lowercase()
            return when (ext) { "pdf" -> LessonType.PDF; else -> LessonType.PPTX }
        }
    }
}

/**
 * Ink persistence with autosave. Writes happen on one background thread, debounced, and
 * [flush] blocks until everything pending is on disk (called on page change / app pause).
 */
class InkStore(private val db: AppDatabase) {
    private val exec = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "ink-saver").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val pending = HashMap<Pair<Long, Int>, List<InkItem>>()
    private var scheduled: ScheduledFuture<*>? = null
    @Volatile var lastSaveMs = 0L; private set
    @Volatile var saveCount = 0; private set
    @Volatile var failures = 0; private set
    /** Called on the saver thread when a write fails / when writes succeed again. */
    @Volatile var onError: ((Throwable) -> Unit)? = null
    @Volatile var onRecovered: (() -> Unit)? = null

    fun load(lesson: Long, page: Int): List<InkItem> {
        val row = db.ink().get(lesson, page) ?: return emptyList()
        return try { InkCodec.decode(row.data) } catch (e: Exception) {
            Log.e("InkStore", "corrupt ink $lesson/$page, using previous copy", e)
            row.prevData?.let { runCatching { InkCodec.decode(it) }.getOrNull() } ?: emptyList()
        }
    }

    /** Queue a snapshot (items are immutable, so the list can be shared). */
    @Synchronized
    fun schedule(lesson: Long, page: Int, items: List<InkItem>, delayMs: Long = 400) {
        pending[lesson to page] = items
        scheduled?.cancel(false)
        scheduled = exec.schedule({ writePending() }, delayMs, TimeUnit.MILLISECONDS)
    }

    /** Blocks until all pending writes are durable. */
    fun flush() {
        val f: Future<*> = exec.submit { writePending() }
        runCatching { f.get(5, TimeUnit.SECONDS) }
    }

    private fun writePending() {
        val batch: Map<Pair<Long, Int>, List<InkItem>>
        synchronized(this) { batch = HashMap(pending); pending.clear() }
        var failed = false
        for ((k, items) in batch) {
            try {
                val t0 = System.nanoTime()
                db.ink().save(k.first, k.second, InkCodec.encode(items), items.size)
                lastSaveMs = (System.nanoTime() - t0) / 1_000_000
                saveCount++
            } catch (e: Throwable) {
                Log.e("InkStore", "save failed", e)
                failed = true
                synchronized(this) { pending.putIfAbsent(k, items) } // newer snapshot wins
                onError?.invoke(e)
            }
        }
        if (failed) {
            failures++
            // Keep retrying in the background (storage may be freed); back off up to 30 s.
            val delay = (1000L shl minOf(failures, 5)).coerceAtMost(30_000L)
            synchronized(this) { scheduled = exec.schedule({ writePending() }, delay, TimeUnit.MILLISECONDS) }
        } else if (batch.isNotEmpty() && failures > 0) {
            failures = 0; onRecovered?.invoke()
        }
    }

    /** Pages whose latest ink is not yet on disk. */
    val pendingCount: Int get() = synchronized(this) { pending.size }

    /**
     * Deletes saved pages [from]..[to] of a lesson (used for the temporary whiteboard). Runs on the
     * saver thread, after every write queued before it, and drops queued writes in the range.
     */
    fun deletePages(lesson: Long, from: Int, to: Int) {
        synchronized(this) { pending.keys.removeAll { it.first == lesson && it.second in from..to } }
        exec.execute { runCatching { db.ink().deleteRange(lesson, from, to) }.onFailure { Log.e("InkStore", "delete failed", it) } }
    }
}
