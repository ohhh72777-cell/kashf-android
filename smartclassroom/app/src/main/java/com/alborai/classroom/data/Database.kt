package com.alborai.classroom.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

object LessonType { const val PDF = "pdf"; const val PPTX = "pptx"; const val BOARD = "board" }

@Entity(tableName = "lesson", indices = [Index("folderId"), Index("sha256")])
data class Lesson(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val type: String,
    /** Private copy inside the app (the teacher's original file is never modified). */
    val filePath: String?,
    val originalName: String?,
    val sizeBytes: Long = 0,
    val sha256: String? = null,
    val folderId: Long? = null,
    val grade: String = "",
    val subject: String = "",
    val unit: String = "",
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = 0,
    val lastPage: Int = 0,
    val pageCount: Int = 0,
    /** PDF exported from PowerPoint, shown instead of our renderer when [useRendition]. */
    val renditionPath: String? = null,
    val useRendition: Boolean = false,
    val boardBackground: String = "white",
    val boardPages: Int = 1,
)

@Entity(tableName = "folder", indices = [Index("parentId")])
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val parentId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Ink of one page. [prevData] keeps the previous good version: if [data] is ever unreadable
 * (should not happen with SQLite, but costs nothing) the page falls back to it.
 */
@Entity(tableName = "ink", primaryKeys = ["lessonId", "page"])
data class InkRow(
    val lessonId: Long,
    val page: Int,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val data: ByteArray,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val prevData: ByteArray? = null,
    val itemCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** The class in progress: reopened after a crash, power cut or reboot. Single row (id = 1). */
@Entity(tableName = "session")
data class SessionRow(
    @PrimaryKey val id: Int = 1,
    val lessonId: Long,
    val page: Int,
    val step: Int,
    val active: Boolean,
    val boardMode: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Dao
interface LessonDao {
    @Query("SELECT * FROM lesson ORDER BY lastOpenedAt DESC, createdAt DESC") fun all(): Flow<List<Lesson>>
    @Query("SELECT * FROM lesson WHERE id = :id") suspend fun get(id: Long): Lesson?
    @Query("SELECT * FROM lesson WHERE sha256 = :hash LIMIT 1") suspend fun byHash(hash: String): Lesson?
    @Insert suspend fun insert(l: Lesson): Long
    @Update suspend fun update(l: Lesson)
    @Query("DELETE FROM lesson WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE lesson SET lastOpenedAt = :t WHERE id = :id") suspend fun touch(id: Long, t: Long = System.currentTimeMillis())
    @Query("UPDATE lesson SET lastPage = :page WHERE id = :id") suspend fun setLastPage(id: Long, page: Int)
    @Query("UPDATE lesson SET pageCount = :n WHERE id = :id") suspend fun setPageCount(id: Long, n: Int)
    @Query("UPDATE lesson SET folderId = :folder WHERE id = :id") suspend fun move(id: Long, folder: Long?)
    @Query("SELECT COUNT(*) FROM lesson WHERE filePath = :path OR renditionPath = :path") suspend fun fileUsers(path: String): Int
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folder ORDER BY name") fun all(): Flow<List<Folder>>
    @Insert suspend fun insert(f: Folder): Long
    @Update suspend fun update(f: Folder)
    @Query("DELETE FROM folder WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE lesson SET folderId = :parent WHERE folderId = :id") suspend fun releaseLessons(id: Long, parent: Long?)
    @Query("UPDATE folder SET parentId = :parent WHERE parentId = :id") suspend fun releaseFolders(id: Long, parent: Long?)
}

@Dao
interface InkDao {
    @Query("SELECT * FROM ink WHERE lessonId = :lesson AND page = :page") fun get(lesson: Long, page: Int): InkRow?
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(row: InkRow)
    @Query("DELETE FROM ink WHERE lessonId = :lesson") suspend fun deleteLesson(lesson: Long)
    @Query("DELETE FROM ink WHERE lessonId = :lesson AND page BETWEEN :from AND :to") fun deleteRange(lesson: Long, from: Int, to: Int)
    @Query("SELECT page FROM ink WHERE lessonId = :lesson AND itemCount > 0") suspend fun pagesWithInk(lesson: Long): List<Int>
    @Query("SELECT * FROM ink WHERE lessonId = :lesson") suspend fun allFor(lesson: Long): List<InkRow>

    @Transaction
    fun save(lesson: Long, page: Int, data: ByteArray, count: Int) {
        val old = get(lesson, page)
        put(InkRow(lesson, page, data, old?.data, count))
    }
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM session WHERE id = 1") suspend fun get(): SessionRow?
    @Query("SELECT * FROM session WHERE id = 1") fun getSync(): SessionRow?
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(s: SessionRow)
    @Query("UPDATE session SET active = 0 WHERE id = 1") fun end()
}

@Database(entities = [Lesson::class, Folder::class, InkRow::class, SessionRow::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun lessons(): LessonDao
    abstract fun folders(): FolderDao
    abstract fun ink(): InkDao
    abstract fun session(): SessionDao

    companion object {
        fun build(context: Context, name: String = "alborai.db"): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        // FULL: every commit is fsync'ed, so a power cut cannot lose a saved stroke.
                        // execSQL runs on the primary (writing) connection, which is the one that matters.
                        runCatching { db.execSQL("PRAGMA synchronous = FULL") }
                            .onFailure { runCatching { db.query("PRAGMA synchronous = FULL").close() } }
                    }
                })
                .build()
    }
}
