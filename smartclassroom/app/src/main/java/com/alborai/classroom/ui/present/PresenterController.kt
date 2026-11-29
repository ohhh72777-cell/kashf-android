package com.alborai.classroom.ui.present

import android.graphics.Bitmap
import android.graphics.RectF
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alborai.classroom.App
import com.alborai.classroom.data.Lesson
import com.alborai.classroom.data.LessonType
import com.alborai.classroom.data.SessionRow
import com.alborai.classroom.doc.BoardBackground
import com.alborai.classroom.doc.BoardPageSource
import com.alborai.classroom.doc.CompatIssue
import com.alborai.classroom.doc.PageSource
import com.alborai.classroom.doc.PdfPageSource
import com.alborai.classroom.doc.UnsupportedFileException
import com.alborai.classroom.doc.pptx.PptxPageSource
import com.alborai.classroom.ink.InkPage
import com.alborai.classroom.ink.PAGE_UNITS
import com.alborai.classroom.ui.board.BoardView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Page index offset for the whiteboard pages attached to a lesson (kept apart from slide ink). */
const val ATTACHED_BOARD_OFFSET = 100_000
/** Page index offset of the temporary whiteboard: saved while the lesson is open (power cut
 *  safety), deleted when the lesson is closed. Never part of the lesson or its export. */
const val TEMP_BOARD_OFFSET = 200_000
private const val BOARD_RANGE = 99_999

/** The two whiteboards a lesson can open over its slides. */
enum class BoardKind(val offset: Int) { LESSON(ATTACHED_BOARD_OFFSET), TEMP(TEMP_BOARD_OFFSET) }

@OptIn(ExperimentalCoroutinesApi::class)
class PresenterController(private val app: App, val lessonId: Long, private val scope: CoroutineScope) {
    private val render = Dispatchers.Default.limitedParallelism(1)
    private val io = Dispatchers.IO

    var lesson by mutableStateOf<Lesson?>(null); private set
    var loading by mutableStateOf(true); private set
    var error by mutableStateOf<UnsupportedFileException?>(null); private set
    var page by mutableIntStateOf(0); private set
    var pageCount by mutableIntStateOf(0); private set
    var step by mutableIntStateOf(0); private set
    var steps by mutableIntStateOf(0); private set
    var notes by mutableStateOf<String?>(null); private set
    var issues by mutableStateOf<List<CompatIssue>>(emptyList()); private set
    var approximate by mutableStateOf(false); private set
    var boardMode by mutableStateOf(false); private set
    var boardKind by mutableStateOf(BoardKind.LESSON); private set
    var boardPage by mutableIntStateOf(0); private set
    var boardPages by mutableIntStateOf(1); private set
    /** Time from the whiteboard button to the white page on screen (ms). */
    var lastBoardOpenMs by mutableStateOf(0L); private set
    private var boardOpenT0 = 0L
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    var lastRenderMs by mutableStateOf(0L); private set
    var lastOpenMs by mutableStateOf(0L); private set
    var renderingPdfRendition by mutableStateOf(false); private set
    /** Shown as a red banner: saving or reading ink failed (e.g. storage full). Cleared on success. */
    var storageWarning by mutableStateOf<String?>(null)

    private var source: PageSource? = null
    private val boards = BoardKind.entries.associateWith { BoardPageSource(1, BoardBackground.of(app.settings.sideBoardBackground)) }
    private val boardPos = IntArray(BoardKind.entries.size)
    private val boardCount = IntArray(BoardKind.entries.size) { 1 }
    var view: BoardView? = null
    private val inkPages = HashMap<Int, InkPage>()
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 5).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val thumbs = object : LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }
    /** Any unexpected failure inside the presenter is logged and shown, never fatal for the class. */
    private val safe = kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        Log.e("Presenter", "unexpected", e)
        storageWarning = "حدث خطأ غير متوقع: ${e.javaClass.simpleName}. الكتابة المحفوظة لم تتأثر."
    }
    private var showJob: Job? = null
    private var tileJob: Job? = null

    init {
        app.inkStore.onError = { e ->
            storageWarning = if (e is android.database.sqlite.SQLiteFullException || e.message?.contains("ENOSPC") == true || e.message?.contains("full") == true)
                "⚠ مساحة التخزين ممتلئة: الكتابة لا تُحفظ الآن. احذف ملفات غير مستخدمة؛ سيُعاد الحفظ تلقائيًا."
            else "⚠ تعذر حفظ الكتابة الآن (${e.javaClass.simpleName}). يُعاد المحاولة تلقائيًا — لا تغلق التطبيق."
        }
        app.inkStore.onRecovered = { storageWarning = null }
    }

    private val activeSource get() = if (boardMode) boards.getValue(boardKind) else source
    private val activeIndex get() = if (boardMode) boardPage else page
    val inkKey get() = if (boardMode) boardKind.offset + boardPage else page
    /** The page source being shown (slides, or the open whiteboard) and its ink page offset. */
    val shownSource: PageSource? get() = activeSource
    val shownInkOffset get() = if (boardMode) boardKind.offset else 0

    fun open(startPage: Int? = null, startStep: Int = 0) = scope.launch(safe) {
        loading = true
        val t0 = System.nanoTime()
        val l = withContext(io) { app.db.lessons().get(lessonId) }
        if (l == null) { error = UnsupportedFileException("الدرس غير موجود", "ربما تم حذفه."); loading = false; return@launch }
        lesson = l
        try {
            source?.close()
            source = withContext(io) { openSource(l) }
        } catch (e: UnsupportedFileException) {
            error = e; loading = false; return@launch
        } catch (e: Throwable) {
            Log.e("Presenter", "open failed", e)
            error = UnsupportedFileException("تعذر فتح الملف", e.message ?: e.javaClass.simpleName); loading = false; return@launch
        }
        val src = source!!
        pageCount = src.pageCount
        issues = src.issues
        approximate = src.approximate
        renderingPdfRendition = l.type == LessonType.PPTX && src is PdfPageSource
        withContext(io) {
            app.db.lessons().touch(l.id)
            if (l.pageCount != src.pageCount) app.db.lessons().setPageCount(l.id, src.pageCount)
            val withInk = app.db.ink().pagesWithInk(l.id)
            for (k in BoardKind.entries) {
                val last = withInk.filter { it in k.offset..k.offset + BOARD_RANGE }.maxOrNull()
                boardCount[k.ordinal] = max(1, (last?.minus(k.offset) ?: 0) + 1)
                boards.getValue(k).pages = boardCount[k.ordinal]
            }
            boardPages = boardCount[boardKind.ordinal]
        }
        lastOpenMs = (System.nanoTime() - t0) / 1_000_000
        loading = false
        val p = (startPage ?: l.lastPage).coerceIn(0, max(0, pageCount - 1))
        show(p, startStep, animate = false)
        saveThumbnail(l)
    }

    private fun openSource(l: Lesson): PageSource = when (l.type) {
        LessonType.BOARD -> BoardPageSource(max(1, l.boardPages), BoardBackground.of(l.boardBackground))
        LessonType.PDF -> PdfPageSource(File(requireNotNull(l.filePath)))
        else -> {
            val rendition = l.renditionPath?.let { File(it) }?.takeIf { l.useRendition && it.exists() }
            if (rendition != null) PdfPageSource(rendition) else PptxPageSource(File(requireNotNull(l.filePath)), app.fonts)
        }
    }

    private fun renderWidth(): Int {
        val v = view
        val aspect = activeSource?.aspect(activeIndex) ?: (16f / 9f)
        val w = if (v != null && v.width > 0) min(v.width.toFloat(), v.height * aspect).toInt() else 1920
        return w.coerceIn(320, 3840)
    }

    private fun effectiveStep(src: PageSource, i: Int, s: Int) = if (!app.settings.showAnimations || boardMode) Int.MAX_VALUE else s.coerceAtMost(src.buildSteps(i))

    /**
     * Never throws (except cancellation): a page that cannot be drawn becomes a clear placeholder
     * so the class goes on and the teacher can still write on it. Out of memory: drop the cache
     * and retry once at half resolution.
     */
    internal suspend fun bitmapFor(src: PageSource, i: Int, s: Int, w: Int, background: Boolean = false): Bitmap {
        val st = effectiveStep(src, i, s)
        val key = "${System.identityHashCode(src)}:$i:$st:$w"
        cache.get(key)?.let { return it }
        return withContext(render) {
            // Prefetching runs at low priority so it never competes with the pen for the CPU.
            val tid = android.os.Process.myTid()
            val prio = if (background) runCatching { android.os.Process.getThreadPriority(tid) }.getOrNull() else null
            if (prio != null) runCatching { android.os.Process.setThreadPriority(tid, android.os.Process.THREAD_PRIORITY_BACKGROUND) }
            try { cache.get(key) ?: run {
                val t0 = System.nanoTime()
                val b = try {
                    src.render(i, w, st)
                } catch (e: OutOfMemoryError) {
                    Log.e("Presenter", "OOM rendering page $i at $w px; retrying smaller", e)
                    cache.evictAll(); thumbs.evictAll()
                    try { src.render(i, (w / 2).coerceAtLeast(320), st) } catch (e2: Throwable) { placeholder(src, i, w, "الذاكرة لا تكفي لعرض هذه الصفحة") }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.e("Presenter", "render failed for page $i", e)
                    placeholder(src, i, w, "تعذر عرض هذه الصفحة من الملف")
                }
                lastRenderMs = (System.nanoTime() - t0) / 1_000_000
                cache.put(key, b); b
            } } finally { if (prio != null) runCatching { android.os.Process.setThreadPriority(tid, prio) } }
        }
    }

    private fun placeholder(src: PageSource, i: Int, w: Int, msg: String): Bitmap {
        val aspect = runCatching { src.aspect(i) }.getOrDefault(16f / 9f).coerceIn(0.25f, 4f)
        val ww = w.coerceIn(320, 1920); val hh = (ww / aspect).toInt().coerceAtLeast(180)
        val b = Bitmap.createBitmap(ww, hh, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        c.drawColor(android.graphics.Color.rgb(250, 247, 240))
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(120, 90, 30); textSize = ww / 32f; textAlign = android.graphics.Paint.Align.CENTER
            typeface = app.fonts.typeface(null, true, false, true)
        }
        c.drawText("⚠ $msg (صفحة ${i + 1})", ww / 2f, hh / 2f, p)
        p.textSize = ww / 48f; p.color = android.graphics.Color.rgb(110, 110, 110)
        c.drawText("يمكنك الكتابة على هذه الصفحة وستُحفظ كتابتك. الملف الأصلي لم يتغير.", ww / 2f, hh / 2f + ww / 20f, p)
        return b
    }

    /**
     * Ink of a page. If the saved ink cannot be read (storage error), the page gets a detached
     * InkPage that is never saved, so nothing already saved can be overwritten by an empty page.
     */
    private suspend fun inkFor(key: Int): InkPage {
        inkPages[key]?.let { return it }
        val items = withContext(io) {
            runCatching { app.inkStore.load(lessonId, key) }
                .recoverCatching { kotlinx.coroutines.delay(300); app.inkStore.load(lessonId, key) }
        }
        return items.fold(
            onSuccess = { inkPages.getOrPut(key) { InkPage(it) } },
            onFailure = { e ->
                Log.e("Presenter", "cannot read ink of page $key", e)
                storageWarning = "تعذر قراءة الكتابة المحفوظة لهذه الصفحة. لن يُكتب فوقها؛ ما تكتبه الآن لن يُحفظ."
                InkPage()
            },
        )
    }

    /** Shows page [i] at build step [s]. */
    fun show(i: Int, s: Int = 0, animate: Boolean = true) {
        val src = activeSource ?: return
        if (i !in 0 until src.pageCount) return
        showJob?.cancel()
        showJob = scope.launch(safe) {
            persistInk()
            if (boardMode) boardPage = i else { page = i; step = s }
            steps = if (boardMode || !app.settings.showAnimations) 0 else src.buildSteps(i)
            notes = if (boardMode) null else src.notes(i)
            val bmp = bitmapFor(src, i, s, renderWidth())
            val ink = inkFor(inkKey)
            view?.setPage(bmp, src.aspect(i), ink, animate)
            if (boardOpenT0 != 0L && boardMode) { lastBoardOpenMs = (System.nanoTime() - boardOpenT0) / 1_000_000; boardOpenT0 = 0L }
            refreshUndo()
            saveSession()
            if (!boardMode) withContext(io) { app.db.lessons().setLastPage(lessonId, i) }
            prefetch(src, i)
        }
    }

    private fun prefetch(src: PageSource, i: Int) = scope.launch(safe) {
        val w = renderWidth()
        // The next click step of this slide first, so the reveal is instant.
        if (!boardMode && step < steps) runCatching { bitmapFor(src, i, step + 1, w, background = true) }
        for (j in listOf(i + 1, i - 1, i + 2)) if (j in 0 until src.pageCount) {
            runCatching { bitmapFor(src, j, 0, w, background = true) }
        }
        // The whiteboard's current page, so the whiteboard button shows it at once.
        if (!boardMode) runCatching { bitmapFor(boards.getValue(BoardKind.LESSON), boardPos[BoardKind.LESSON.ordinal], 0, w, background = true) }
    }

    fun next() {
        val src = activeSource ?: return
        if (!boardMode && step < steps) { changeStep(step + 1); return }
        val i = activeIndex
        if (i + 1 < src.pageCount) show(i + 1, 0)
    }

    fun prev() {
        val src = activeSource ?: return
        if (!boardMode && step > 0) { changeStep(step - 1); return }
        val i = activeIndex
        if (i > 0) show(i - 1, if (boardMode) 0 else src.buildSteps(i - 1))
    }

    private fun changeStep(s: Int) {
        val src = source ?: return
        showJob?.cancel()
        showJob = scope.launch(safe) {
            step = s
            view?.updatePageImage(bitmapFor(src, page, s, renderWidth()), animate = true)
            saveSession()
            if (s < steps) launch { runCatching { bitmapFor(src, page, s + 1, renderWidth()) } }
        }
    }

    fun goTo(i: Int) = show(i.coerceIn(0, max(0, (activeSource?.pageCount ?: 1) - 1)), 0, animate = false)

    // ------------------------------------------------------------------ whiteboard over the lesson

    /** Whiteboard button: opens the lesson's whiteboard, or returns to the slide (same place). */
    fun toggleBoard() { if (boardMode) closeBoard() else openBoard(BoardKind.LESSON) }

    /** Opens [kind] on its last page. The slide, its click step and its ink stay as they are. */
    fun openBoard(kind: BoardKind) {
        if (boardMode && kind == boardKind) return
        persistInk()
        if (boardMode) boardPos[boardKind.ordinal] = boardPage
        boardOpenT0 = System.nanoTime()
        boardKind = kind
        boardPage = boardPos[kind.ordinal].coerceIn(0, boardCount[kind.ordinal] - 1)
        boardPages = boardCount[kind.ordinal]
        boardMode = true
        view?.resetZoom()
        show(boardPage, 0, animate = false)
    }

    /** Back to the lesson at the same slide and click step. */
    fun closeBoard() {
        if (!boardMode) return
        persistInk()
        boardPos[boardKind.ordinal] = boardPage
        boardMode = false
        view?.resetZoom()
        show(page, step, animate = false)
    }

    fun addBoardPage() {
        if (!boardMode) return
        val k = boardKind.ordinal
        boardCount[k] += 1; boards.getValue(boardKind).pages = boardCount[k]; boardPages = boardCount[k]
        show(boardCount[k] - 1, 0, animate = false)
    }

    /** Standalone whiteboard lessons can grow too. */
    fun addLessonBoardPage() = scope.launch(safe) {
        val l = lesson ?: return@launch
        val src = source as? BoardPageSource ?: return@launch
        src.pages += 1
        val updated = l.copy(boardPages = src.pages, pageCount = src.pages)
        withContext(io) { app.db.lessons().update(updated) }
        lesson = updated; pageCount = src.pages
        show(src.pages - 1, 0, animate = false)
    }

    fun setBoardBackground(bg: BoardBackground) = scope.launch(safe) {
        if (boardMode) {
            // The whiteboards over a lesson share one background (a teacher preference).
            app.settings.sideBoardBackground = bg.code
            boards.values.forEach { it.background = bg }
            cache.evictAll()
            show(boardPage, 0, animate = false)
            return@launch
        }
        val l = lesson ?: return@launch
        val src = source as? BoardPageSource ?: return@launch
        src.background = bg
        cache.evictAll()
        withContext(io) { app.db.lessons().update(l.copy(boardBackground = bg.code)) }
        lesson = l.copy(boardBackground = bg.code)
        show(page, 0, animate = false)
    }

    // ------------------------------------------------------------------ ink + session

    /** The saved-page key of the ink the view is showing (by identity, never by the current index:
     *  during a page change the index moves before the new page's ink is attached). */
    private fun keyOfViewInk(): Int? { val v = view ?: return null; return inkPages.entries.firstOrNull { it.value === v.ink }?.key }

    fun onInkChanged() {
        val v = view ?: return
        val key = keyOfViewInk() ?: return
        app.inkStore.schedule(lessonId, key, v.ink.items)
        refreshUndo()
        saveSession()
    }

    fun refreshUndo() { canUndo = view?.ink?.canUndo == true; canRedo = view?.ink?.canRedo == true }

    /** Queue the visible page's ink immediately (page change, pause). */
    fun persistInk() {
        val v = view ?: return
        val key = keyOfViewInk() ?: return
        app.inkStore.schedule(lessonId, key, v.ink.items, 0)
    }

    private fun saveSession() {
        // A power cut on the temporary whiteboard resumes on the slide (its page is still saved).
        val row = SessionRow(lessonId = lessonId, page = page, step = step, active = true, boardMode = boardMode && boardKind == BoardKind.LESSON)
        app.serial.execute { runCatching { app.db.session().put(row) } }
    }

    // ------------------------------------------------------------------ zoom tiles

    fun onViewportChanged() {
        tileJob?.cancel()
        val v = view ?: return
        val src = activeSource ?: return
        if (v.zoom <= 1.05f) { v.setTile(null, RectF()); return }
        tileJob = scope.launch(safe) {
            delay(120)
            val vis = v.visiblePageRect()
            val ppu = v.pxPerUnit()
            val full = (PAGE_UNITS * ppu).toInt()
            if (full > 16000 || vis.isEmpty) return@launch
            val i = activeIndex; val st = effectiveStep(src, i, step)
            val bmp = withContext(render) {
                runCatching { src.renderRegion(i, full, (vis.left * ppu).toInt(), (vis.top * ppu).toInt(), (vis.width() * ppu).toInt() + 1, (vis.height() * ppu).toInt() + 1, st) }.getOrNull()
            } ?: return@launch
            v.setTile(bmp, vis)
        }
    }

    // ------------------------------------------------------------------ thumbnails

    suspend fun thumbnail(i: Int): Bitmap? {
        val src = source ?: return null
        thumbs.get(i)?.let { return it }
        return withContext(render) { runCatching { src.render(i, 360, Int.MAX_VALUE) }.getOrNull() }?.also { thumbs.put(i, it) }
    }

    private fun saveThumbnail(l: Lesson) = scope.launch(render + safe) {
        val f = File(app.filesDir, "thumbs/${l.id}.jpg")
        if (f.exists()) return@launch
        runCatching {
            f.parentFile?.mkdirs()
            val b = source?.render(0, 480, Int.MAX_VALUE) ?: return@launch
            f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        }
    }

    // ------------------------------------------------------------------ rendition switch

    fun setUseRendition(use: Boolean) = scope.launch(safe) {
        val l = lesson ?: return@launch
        withContext(io) { app.db.lessons().update(l.copy(useRendition = use)) }
        reopen()
    }

    fun reopen() {
        persistInk(); app.inkStore.flush()
        cache.evictAll(); thumbs.evictAll(); inkPages.clear()
        open(page, 0)
    }

    val source0: PageSource? get() = source

    private var closed = false

    /** Saves everything and ends the class session. Safe to call more than once. */
    fun close() {
        if (closed) return
        closed = true
        app.inkStore.onError = null; app.inkStore.onRecovered = null
        persistInk()
        app.inkStore.flush()
        // The temporary whiteboard is not kept after the lesson is closed.
        app.inkStore.deletePages(lessonId, TEMP_BOARD_OFFSET, TEMP_BOARD_OFFSET + BOARD_RANGE)
        app.serial.execute { runCatching { app.db.session().end() } }
        source?.close(); source = null
        cache.evictAll(); thumbs.evictAll()
    }
}
