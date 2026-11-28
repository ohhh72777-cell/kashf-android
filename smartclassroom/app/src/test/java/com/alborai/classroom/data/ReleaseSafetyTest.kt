package com.alborai.classroom.data

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.alborai.classroom.App
import com.alborai.classroom.MainActivity
import com.alborai.classroom.doc.PageSource
import com.alborai.classroom.ink.InkIds
import com.alborai.classroom.ink.InkItem
import com.alborai.classroom.ink.InkKind
import com.alborai.classroom.ui.present.PresenterController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class)
class ReleaseSafetyTest {
    private val app get() = ApplicationProvider.getApplicationContext<App>()
    private fun <T> bg(f: () -> T): T = java.util.concurrent.Executors.newSingleThreadExecutor().submit<T> { f() }.get()
    private fun stroke() = InkItem(InkIds.next(), InkKind.PEN, -16777216, 3f, floatArrayOf(1f, 2f, 3f, 4f))

    // ---------------------------------------------------------------- backup

    @Test fun backupRoundTripRestoresLessonsInkAndFiles() {
        val db = AppDatabase.build(app, "bk.db")
        val bm = BackupManager(app, "bk.db")
        val lib = File(app.filesDir, "library").apply { mkdirs() }
        val f = File(lib, "11111111-aaaa.pptx").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val id = runBlocking { db.lessons().insert(Lesson(title = "المعادلات", type = LessonType.PPTX, filePath = "/somewhere/else/library/${f.name}", originalName = "a.pptx")) }
        InkStore(db).apply { schedule(id, 3, listOf(stroke(), stroke())); flush() }
        val zip = ByteArrayOutputStream()
        bg { bm.export(db, zip, "test") }
        db.close()
        // Wipe everything, as after uninstalling the app.
        app.deleteDatabase("bk.db"); f.delete()
        val staged = bg { bm.stage(ByteArrayInputStream(zip.toByteArray())) }
        assertEquals(1, staged.lessons); assertEquals(1, staged.inkPages)
        bg { bm.apply(staged) }
        val db2 = AppDatabase.build(app, "bk.db")
        val l = runBlocking { db2.lessons().get(id) }!!
        assertEquals("المعادلات", l.title)
        assertEquals(File(lib, f.name).absolutePath, l.filePath) // re-pointed to this device's library
        assertTrue(File(l.filePath!!).exists())
        assertEquals(2, bg { InkStore(db2).load(id, 3) }.size)
        db2.close()
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also { b ->
        ZipOutputStream(b).use { z -> for ((n, d) in entries) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } }
    }.toByteArray()

    private val manifest = """{"app":"com.alborai.classroom","format":1}""".toByteArray()

    @Test fun zipSlipBackupIsRejectedBeforeWritingAnything() {
        val bm = BackupManager(app)
        val victim = File(app.filesDir, "victim.txt").apply { writeText("original") }
        for (evil in listOf("../../files/victim.txt", "library/../../victim.txt", "/data/data/x", "library/sub/x", "shared_prefs/settings.xml")) {
            try { bm.stage(ByteArrayInputStream(zipOf("manifest.json" to manifest, evil to "pwned".toByteArray()))); fail("accepted $evil") }
            catch (e: BackupManager.BackupException) { /* expected */ }
        }
        assertEquals("original", victim.readText())
    }

    @Test fun fakeOrForeignBackupsAreRejected() {
        val bm = BackupManager(app)
        val cases = listOf(
            zipOf("alborai.db" to "not a database".toByteArray()),                          // no manifest
            zipOf("manifest.json" to """{"app":"other"}""".toByteArray(), "alborai.db" to ByteArray(10)),
            zipOf("manifest.json" to manifest, "alborai.db" to "SQLite format 3\u0000garbage".toByteArray()),
            "this is not a zip at all".toByteArray(),
        )
        for ((k, c) in cases.withIndex()) {
            try { bm.stage(ByteArrayInputStream(c)); fail("case $k accepted") } catch (e: BackupManager.BackupException) { assertTrue(e.message!!.isNotBlank()) }
        }
        assertFalse(BackupManager.isAllowedEntry("library/..")); assertFalse(BackupManager.isAllowedEntry("library/.hidden"))
        assertTrue(BackupManager.isAllowedEntry("library/5f2c-uuid.pdf")); assertTrue(BackupManager.isAllowedEntry("thumbs/12.jpg"))
    }

    @Test fun autoBackupOncePerDayKeepsThree() {
        val db = AppDatabase.build(app, "auto.db")
        val bm = BackupManager(app, "auto.db")
        bm.backupDir.listFiles()?.forEach { it.delete() }
        val day = 86_400_000L
        for (d in 0 until 5) assertNotNull(bg { bm.autoBackup(db, 1_800_000_000_000L + d * day) })
        assertEquals(null, bg { bm.autoBackup(db, 1_800_000_000_000L + 4 * day) }) // same day again: nothing
        assertEquals(3, bm.backupDir.listFiles { f -> f.name.startsWith("auto-") }!!.size)
        db.close()
    }

    // ---------------------------------------------------------------- presenter resilience

    private class FailingSource(val error: Throwable) : PageSource {
        override val pageCount = 3
        override fun aspect(i: Int) = 16f / 9f
        override fun render(i: Int, widthPx: Int, step: Int): Bitmap = throw error
        override fun renderRegion(i: Int, fullWidthPx: Int, left: Int, top: Int, outW: Int, outH: Int, step: Int): Bitmap = throw error
        override fun close() {}
    }

    @Test fun aPageThatCannotBeDrawnBecomesAPlaceholderNotACrash() {
        val c = PresenterController(app, 1, CoroutineScope(Dispatchers.Unconfined))
        for (err in listOf(IllegalStateException("corrupt page"), OutOfMemoryError("simulated"))) {
            val b = runBlocking { c.bitmapFor(FailingSource(err), 1, 0, 1280) }
            assertTrue(b.width >= 320)
            assertTrue("placeholder is not blank", b.getPixel(b.width / 2, b.height / 2) != 0 || b.getPixel(10, 10) == Color.rgb(250, 247, 240))
        }
        c.close()
    }

    @Test fun saveFailureRaisesTheWarningRetriesAndRecovers() {
        app.deleteDatabase("fail.db")
        val db = AppDatabase.build(app, "fail.db")
        val sdb = bg { db.openHelper.writableDatabase }
        // Every write to the ink table now fails, like a full or failing storage.
        bg { sdb.execSQL("CREATE TRIGGER reject_ink BEFORE INSERT ON ink BEGIN SELECT RAISE(ABORT, 'database or disk is full'); END") }
        val store = InkStore(db)
        var errors = 0; var recovered = false
        store.onError = { errors++ }; store.onRecovered = { recovered = true }
        store.schedule(5, 0, listOf(stroke()), 0); store.flush()
        assertTrue("error reported", errors >= 1)
        assertEquals("ink still waiting to be saved", 1, store.pendingCount)
        assertEquals(0, bg { store.load(5, 0) }.size)
        // Storage becomes available again: the automatic retry (2 s back-off) must save it.
        bg { sdb.execSQL("DROP TRIGGER reject_ink") }
        val end = System.currentTimeMillis() + 8000
        while (!recovered && System.currentTimeMillis() < end) Thread.sleep(100)
        assertTrue("recovered by itself", recovered)
        assertEquals(0, store.pendingCount)
        assertEquals(1, bg { store.load(5, 0) }.size)
        db.close()
    }

    // ---------------------------------------------------------------- incoming files

    @Test fun incomingFileUrisIntoPrivateStorageAreRefused() {
        val own = listOf("/data/user/0/com.alborai.classroom", "/data/data/com.alborai.classroom")
        assertTrue(MainActivity.isSafeIncomingUri("content", "/anything", own))
        assertTrue(MainActivity.isSafeIncomingUri("file", "/storage/emulated/0/Download/lesson.pptx", own))
        assertFalse(MainActivity.isSafeIncomingUri("file", "/data/data/com.alborai.classroom/databases/alborai.db", own))
        assertFalse(MainActivity.isSafeIncomingUri("file", "/storage/emulated/0/../../../data/data/com.alborai.classroom/x", own))
        assertFalse(MainActivity.isSafeIncomingUri("http", "/x.pptx", own))
        assertFalse(MainActivity.isSafeIncomingUri("file", null, own))
    }
}
