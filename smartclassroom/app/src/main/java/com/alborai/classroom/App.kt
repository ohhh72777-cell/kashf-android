package com.alborai.classroom

import android.app.Application
import android.content.Context
import android.util.Log
import com.alborai.classroom.data.AppDatabase
import com.alborai.classroom.data.InkStore
import com.alborai.classroom.data.LibraryRepository
import com.alborai.classroom.doc.AppFonts

class App : Application() {
    lateinit var db: AppDatabase; private set
    lateinit var library: LibraryRepository; private set
    lateinit var inkStore: InkStore; private set
    lateinit var fonts: AppFonts; private set
    lateinit var settings: Settings; private set
    lateinit var backups: com.alborai.classroom.data.BackupManager; private set
    /** Serial executor for small DB writes whose order matters (session state). */
    val serial: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        db = AppDatabase.build(this)
        library = LibraryRepository(this, db)
        inkStore = InkStore(db)
        fonts = AppFonts(this)
        settings = Settings(this)
        backups = com.alborai.classroom.data.BackupManager(this)
        // One consistent copy of the database per day, inside the app (protects against corruption).
        serial.execute { runCatching { backups.autoBackup(db) } }
        // Last line of defence: if anything crashes, write pending ink before the process dies.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Log.e("AlBorai", "uncaught", e)
            runCatching { inkStore.flush() }
            previous?.uncaughtException(t, e)
        }
    }

    /** Restarts the app process (after a restore replaced the database). */
    fun restart() {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return
        startActivity(android.content.Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }

    companion object {
        fun of(c: Context) = c.applicationContext as App
    }
}

/** Teacher preferences (small values; SharedPreferences with commit for durability). */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var penColor: Int get() = p.getInt("penColor", 0xFF1A237E.toInt()); set(v) { p.edit().putInt("penColor", v).apply() }
    var penWidth: Float get() = p.getFloat("penWidth", 3.2f); set(v) { p.edit().putFloat("penWidth", v).apply() }
    var highlighterColor: Int get() = p.getInt("hlColor", 0x66FFEB3B); set(v) { p.edit().putInt("hlColor", v).apply() }
    var highlighterWidth: Float get() = p.getFloat("hlWidth", 18f); set(v) { p.edit().putFloat("hlWidth", v).apply() }
    var eraserRadius: Float get() = p.getFloat("eraser", 14f); set(v) { p.edit().putFloat("eraser", v).apply() }
    var smartShapes: Boolean get() = p.getBoolean("smartShapes", false); set(v) { p.edit().putBoolean("smartShapes", v).apply() }
    var motionPrediction: Boolean get() = p.getBoolean("prediction", true); set(v) { p.edit().putBoolean("prediction", v).apply() }
    var multiWriter: Boolean get() = p.getBoolean("multiWriter", false); set(v) { p.edit().putBoolean("multiWriter", v).apply() }
    var palmErase: Boolean get() = p.getBoolean("palmErase", false); set(v) { p.edit().putBoolean("palmErase", v).apply() }
    var toolbarOnLeft: Boolean get() = p.getBoolean("toolbarLeft", false); set(v) { p.edit().putBoolean("toolbarLeft", v).apply() }
    var uiScale: Float get() = p.getFloat("uiScale", 1f); set(v) { p.edit().putFloat("uiScale", v).apply() }
    var confirmClear: Boolean get() = p.getBoolean("confirmClear", true); set(v) { p.edit().putBoolean("confirmClear", v).apply() }
    var autoResume: Boolean get() = p.getBoolean("autoResume", false); set(v) { p.edit().putBoolean("autoResume", v).apply() }
    var showAnimations: Boolean get() = p.getBoolean("builds", true); set(v) { p.edit().putBoolean("builds", v).apply() }
    /** Front-buffer display of the live pen stroke (Android 10+). */
    var lowLatencyInk: Boolean get() = p.getBoolean("lowLatencyInk", true); set(v) { p.edit().putBoolean("lowLatencyInk", v).apply() }
    /** Background of the whiteboard pages attached to a lesson. */
    var sideBoardBackground: String get() = p.getString("sideBoardBg", "white") ?: "white"; set(v) { p.edit().putString("sideBoardBg", v).apply() }

    // Floating toolbar (kept across restarts). Position is a fraction of the free screen area.
    var toolbarX: Float get() = p.getFloat("tbX", if (toolbarOnLeft) 0f else 1f); set(v) { p.edit().putFloat("tbX", v).apply() }
    var toolbarY: Float get() = p.getFloat("tbY", 0.5f); set(v) { p.edit().putFloat("tbY", v).apply() }
    /** 0 small, 1 medium, 2 large. */
    var toolbarSize: Int get() = p.getInt("tbSize", 1); set(v) { p.edit().putInt("tbSize", v).apply() }
    var toolbarExpanded: Boolean get() = p.getBoolean("tbExpanded", false); set(v) { p.edit().putBoolean("tbExpanded", v).apply() }
    var toolbarHidden: Boolean get() = p.getBoolean("tbHidden", false); set(v) { p.edit().putBoolean("tbHidden", v).apply() }
}
