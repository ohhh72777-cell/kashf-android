package com.alborai.classroom.data

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.alborai.classroom.ink.InkCodec
import com.alborai.classroom.ink.InkIds
import com.alborai.classroom.ink.InkItem
import com.alborai.classroom.ink.InkKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StorageTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private lateinit var db: AppDatabase

    @Before fun setUp() { ctx.deleteDatabase("t.db"); db = AppDatabase.build(ctx, "t.db") }
    @After fun tearDown() { db.close() }

    /** Room forbids synchronous queries on the main thread (the app runs them on background threads). */
    private fun <T> bg(f: () -> T): T = java.util.concurrent.Executors.newSingleThreadExecutor().submit<T> { f() }.get()

    private fun item(n: Int) = InkItem(InkIds.next(), InkKind.PEN, -16777216, 3f, FloatArray(n * 2) { it.toFloat() })

    @Test fun inkSurvivesReopeningTheDatabase() {
        val store = InkStore(db)
        store.schedule(1, 0, listOf(item(50), item(10)))
        store.schedule(1, 3, listOf(item(5)))
        store.flush()
        db.close()
        // Simulates the app being killed and started again.
        db = AppDatabase.build(ctx, "t.db")
        val store2 = InkStore(db)
        assertEquals(2, bg { store2.load(1, 0) }.size)
        assertEquals(1, bg { store2.load(1, 3) }.size)
        assertEquals(0, bg { store2.load(1, 1) }.size)
        assertEquals(listOf(0, 3), runBlocking { db.ink().pagesWithInk(1) }.sorted())
    }

    @Test fun debouncedWritesKeepOnlyTheLatestSnapshot() {
        val store = InkStore(db)
        for (k in 1..20) store.schedule(7, 0, List(k) { item(3) })
        store.flush()
        assertEquals(20, bg { store.load(7, 0) }.size)
        assertTrue(store.saveCount in 1..3)
    }

    @Test fun corruptRowFallsBackToPreviousVersion() {
        val good = InkCodec.encode(listOf(item(4), item(4)))
        bg { db.ink().put(InkRow(9, 0, byteArrayOf(9, 9, 9), good, 2)) }
        assertEquals(2, bg { InkStore(db).load(9, 0) }.size)
    }

    @Test fun sessionIsRestorable() = runBlocking {
        bg { db.session().put(SessionRow(lessonId = 5, page = 12, step = 1, active = true)) }
        val s = db.session().get()!!
        assertEquals(12, s.page); assertTrue(s.active)
        bg { db.session().end() }
        assertFalse(db.session().get()!!.active)
    }

    @Test fun importCopiesFileAndNeverTouchesOriginal() = runBlocking {
        val repo = LibraryRepository(ctx, db)
        val original = File(ctx.cacheDir, "درس المعادلات.pptx")
        javaClass.classLoader!!.getResourceAsStream("fixtures/lesson.pptx")!!.use { i -> original.outputStream().use { i.copyTo(it) } }
        val before = original.readBytes(); val mtime = original.lastModified()
        val r = repo.import(Uri.fromFile(original))
        assertFalse(r.alreadyExisted)
        assertEquals(LessonType.PPTX, r.lesson.type)
        assertEquals("درس المعادلات", r.lesson.title)
        val copy = File(r.lesson.filePath!!)
        assertTrue(copy.exists()); assertTrue(copy.absolutePath != original.absolutePath)
        assertArrayEquals(before, copy.readBytes())
        // Same file again: no duplicate, same lesson (keeps its ink).
        val again = repo.import(Uri.fromFile(original))
        assertTrue(again.alreadyExisted); assertEquals(r.lesson.id, again.lesson.id)
        assertEquals(1, db.lessons().all().first().size)
        // Duplicate keeps ink; deleting the duplicate keeps the shared file.
        InkStore(db).apply { schedule(r.lesson.id, 2, listOf(item(5))); flush() }
        val dup = repo.duplicate(r.lesson, "نسخة")
        assertEquals(1, bg { InkStore(db).load(dup.id, 2) }.size)
        repo.delete(dup)
        assertTrue(copy.exists())
        repo.delete(r.lesson)
        assertFalse(copy.exists())
        // The teacher's original is byte-identical and untouched.
        assertArrayEquals(before, original.readBytes()); assertEquals(mtime, original.lastModified())
    }

    @Test fun importIsRefusedWhenStorageIsReallyFull() = runBlocking {
        val repo = LibraryRepository(ctx, db)
        // 1 GB disk with 50 MB free: below the 200 MB safety margin.
        org.robolectric.shadows.ShadowStatFs.registerStats(repo.libraryDir, 262144, 12800, 12800)
        val f = File(ctx.cacheDir, "x.pdf").apply { writeBytes("%PDF-1.4 test".toByteArray()) }
        try { repo.import(Uri.fromFile(f)); org.junit.Assert.fail("imported with a full disk") }
        catch (e: ImportException) { assertTrue(e.message!!.contains("مساحة")) }
        org.robolectric.shadows.ShadowStatFs.reset()
        assertEquals("no partial file left behind", 0, repo.libraryDir.listFiles { x -> x.name.endsWith(".tmp") }!!.size)
    }

    @Test fun pdfIsDetectedByContentNotJustName() {
        assertEquals(LessonType.PDF, LibraryRepository.detectType("x.bin", "%PDF-1.7".toByteArray()))
        assertEquals(LessonType.PPTX, LibraryRepository.detectType("a.pptx", byteArrayOf(0x50, 0x4B, 3, 4)))
    }

    @Test fun deletingAFolderKeepsItsLessons() = runBlocking {
        val repo = LibraryRepository(ctx, db)
        val f = repo.createFolder("الصف الثالث", null)
        val sub = repo.createFolder("الوحدة الأولى", f)
        val board = repo.createBoard("سبورة", "grid", sub)
        repo.deleteFolder(db.folders().all().first().first { it.id == sub })
        assertEquals(f, db.lessons().get(board.id)!!.folderId)
    }
}
