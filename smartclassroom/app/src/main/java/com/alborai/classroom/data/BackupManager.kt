package com.alborai.classroom.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.util.Log
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backups of the whole library (lessons, folders, ink, sessions + the private file copies).
 *
 *  - [autoBackup]: once a day, a consistent copy of the database inside the app (last 3 kept),
 *    protecting against database corruption.
 *  - [export]: one .zip the teacher saves to a USB stick (survives uninstalling the app or a new board).
 *  - [stage] + [apply]: restore. The archive is fully validated in a staging folder (paths, sizes,
 *    SQLite header, expected tables) before anything current is touched, and the current database
 *    is backed up first.
 */
class BackupManager(private val context: Context, private val dbName: String = "alborai.db") {
    private val files = context.filesDir
    val backupDir = File(files, "backups").apply { mkdirs() }
    private val dbFile get() = context.getDatabasePath(dbName)

    class BackupException(message: String) : Exception(message)

    data class Staged(val dir: File, val lessons: Int, val inkPages: Int, val created: String)

    // ------------------------------------------------------------------ database snapshot

    /** Consistent single-file copy of the live database (WAL content included). */
    fun snapshotDb(db: AppDatabase, out: File) {
        out.parentFile?.mkdirs(); out.delete()
        val sdb = db.openHelper.writableDatabase
        if (Build.VERSION.SDK_INT >= 30) {
            // VACUUM INTO writes a compact, transactionally consistent copy (SQLite 3.27+).
            sdb.execSQL("VACUUM INTO '" + out.absolutePath.replace("'", "''") + "'")
        } else {
            sdb.query("PRAGMA wal_checkpoint(FULL)").close()
            dbFile.copyTo(out, overwrite = true)
        }
    }

    /** Daily automatic copy; keeps the newest 3. Returns the file written, or null if not due. */
    fun autoBackup(db: AppDatabase, now: Long = System.currentTimeMillis()): File? {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))
        val target = File(backupDir, "auto-$day.db")
        if (target.exists()) return null
        return try {
            val tmp = File(backupDir, "auto-$day.tmp")
            snapshotDb(db, tmp)
            requireSqlite(tmp)
            tmp.renameTo(target)
            backupDir.listFiles { f -> f.name.startsWith("auto-") && f.name.endsWith(".db") }
                ?.sortedByDescending { it.name }?.drop(3)?.forEach { it.delete() }
            target
        } catch (e: Exception) { Log.e("Backup", "auto backup failed", e); null }
    }

    fun lastAutoBackup(): File? = backupDir.listFiles { f -> f.name.startsWith("auto-") && f.name.endsWith(".db") }?.maxByOrNull { it.name }

    // ------------------------------------------------------------------ export

    fun export(db: AppDatabase, out: OutputStream, versionName: String) {
        val snap = File(context.cacheDir, "export-snapshot.db")
        try {
            snapshotDb(db, snap)
            ZipOutputStream(out.buffered()).use { z ->
                z.putNextEntry(ZipEntry(MANIFEST))
                z.write("""{"app":"com.alborai.classroom","format":1,"version":"$versionName","created":${System.currentTimeMillis()}}""".toByteArray())
                z.closeEntry()
                z.putNextEntry(ZipEntry(DB_ENTRY)); snap.inputStream().use { it.copyTo(z) }; z.closeEntry()
                for (sub in listOf("library", "thumbs")) {
                    File(files, sub).listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.forEach { f ->
                        z.putNextEntry(ZipEntry("$sub/${f.name}")); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
                    }
                }
            }
        } finally { snap.delete() }
    }

    // ------------------------------------------------------------------ restore

    /** Unpacks and validates a backup into a staging folder. Nothing current is modified. */
    fun stage(input: InputStream): Staged {
        val dir = File(context.cacheDir, "restore-staging")
        dir.deleteRecursively(); dir.mkdirs()
        val root = dir.canonicalPath + File.separator
        var total = 0L; var count = 0; var hasDb = false; var hasManifest = false
        try {
            ZipInputStream(input.buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name
                    if (++count > MAX_ENTRIES) throw BackupException("النسخة الاحتياطية تحتوي ملفات أكثر من المسموح.")
                    if (!isAllowedEntry(name)) throw BackupException("النسخة الاحتياطية تحتوي مسارًا غير مسموح: $name")
                    val out = File(dir, name)
                    // Zip Slip guard: the resolved path must stay inside the staging folder.
                    if (!out.canonicalPath.startsWith(root)) throw BackupException("مسار غير آمن داخل النسخة الاحتياطية.")
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = z.read(buf); if (n < 0) break
                            total += n
                            if (total > MAX_TOTAL_BYTES) throw BackupException("النسخة الاحتياطية أكبر من الحد المسموح.")
                            o.write(buf, 0, n)
                        }
                    }
                    if (name == DB_ENTRY) hasDb = true
                    if (name == MANIFEST) hasManifest = true
                }
            }
            if (!hasManifest || !hasDb) throw BackupException("هذا الملف ليس نسخة احتياطية من تطبيق البرعي.")
            val manifest = File(dir, MANIFEST).readText()
            if (!manifest.contains("\"app\":\"com.alborai.classroom\"")) throw BackupException("هذا الملف ليس نسخة احتياطية من تطبيق البرعي.")
            val dbf = File(dir, DB_ENTRY)
            requireSqlite(dbf)
            val (lessons, ink) = SQLiteDatabase.openDatabase(dbf.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
                fun count(t: String) = d.rawQuery("SELECT COUNT(*) FROM $t", null).use { c -> c.moveToFirst(); c.getInt(0) }
                for (t in listOf("lesson", "folder", "ink", "session")) count(t) // throws if a table is missing
                count("lesson") to count("ink")
            }
            val created = Regex("\"created\":(\\d+)").find(manifest)?.groupValues?.get(1)?.toLongOrNull()
                ?.let { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(it)) } ?: "?"
            return Staged(dir, lessons, ink, created)
        } catch (e: BackupException) { dir.deleteRecursively(); throw e }
        catch (e: Exception) { dir.deleteRecursively(); throw BackupException("الملف تالف أو ليس نسخة احتياطية صالحة (${e.javaClass.simpleName}).") }
    }

    /**
     * Replaces the current library with a staged backup. The caller must have closed the
     * database and must restart the app afterwards. The current database is kept as
     * backups/before-restore-<time>.db.
     */
    fun apply(staged: Staged) {
        val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val before = File(backupDir, "before-restore-$time.db")
        if (dbFile.exists()) dbFile.copyTo(before, overwrite = true)
        // Prepare the new database beside the live one, then swap: a failure before the swap leaves
        // the current library untouched; a failure after it is undone from the copy above.
        val incoming = File(dbFile.path + ".restore")
        File(staged.dir, DB_ENTRY).copyTo(incoming, overwrite = true)
        requireSqlite(incoming)
        try {
            for (suffix in listOf("", "-wal", "-shm", "-journal")) File(dbFile.path + suffix).delete()
            if (!incoming.renameTo(dbFile)) incoming.copyTo(dbFile, overwrite = true)
        } catch (e: Exception) {
            if (before.exists()) before.copyTo(dbFile, overwrite = true)
            throw BackupException("تعذرت الاستعادة؛ أعيدت المكتبة السابقة كما كانت.")
        } finally { incoming.delete() }
        // Library files: add the backup's copies (existing files are left in place; the restored
        // database references the backup's file names, which are unique UUIDs).
        for (sub in listOf("library", "thumbs")) {
            val src = File(staged.dir, sub); val dst = File(files, sub).apply { mkdirs() }
            src.listFiles()?.forEach { it.copyTo(File(dst, it.name), overwrite = true) }
        }
        // File paths stored in the database are absolute: re-point them to this device's folders.
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { d ->
            val lib = File(files, "library").absolutePath
            d.rawQuery("SELECT id, filePath, renditionPath FROM lesson", null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    fun fix(p: String?) = p?.let { "$lib/" + it.substringAfterLast('/') }
                    d.execSQL("UPDATE lesson SET filePath = ?, renditionPath = ? WHERE id = ?", arrayOf(fix(c.getString(1)), fix(c.getString(2)), id))
                }
            }
            d.execSQL("UPDATE session SET active = 0")
        }
        staged.dir.deleteRecursively()
    }

    private fun requireSqlite(f: File) {
        val head = ByteArray(16)
        f.inputStream().use { if (it.read(head) != 16) throw BackupException("قاعدة البيانات في النسخة الاحتياطية تالفة.") }
        if (String(head, Charsets.US_ASCII) != "SQLite format 3\u0000") throw BackupException("قاعدة البيانات في النسخة الاحتياطية تالفة.")
    }

    companion object {
        const val MANIFEST = "manifest.json"
        const val DB_ENTRY = "alborai.db"
        const val MAX_ENTRIES = 50_000
        const val MAX_TOTAL_BYTES = 8L * 1024 * 1024 * 1024

        /** Only the expected layout; no folders other than library/ and thumbs/, no nesting, no "..". */
        fun isAllowedEntry(name: String): Boolean {
            if (name == MANIFEST || name == DB_ENTRY) return true
            val m = Regex("^(library|thumbs)/([A-Za-z0-9._-]{1,120})$").matchEntire(name) ?: return false
            val file = m.groupValues[2]
            return file != "." && file != ".." && !file.startsWith(".")
        }
    }
}
