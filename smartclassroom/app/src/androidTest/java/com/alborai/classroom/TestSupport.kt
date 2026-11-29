package com.alborai.classroom

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.alborai.classroom.data.Lesson
import com.alborai.classroom.ui.board.BoardView
import kotlinx.coroutines.runBlocking
import java.io.File

/** Helpers shared by the device tests. Results are written to a Markdown report + screenshots. */
object T {
    val inst get() = InstrumentationRegistry.getInstrumentation()
    val app get() = inst.targetContext.applicationContext as App
    val device: UiDevice get() = UiDevice.getInstance(inst)
    val reportDir: File get() = File(inst.targetContext.getExternalFilesDir(null), "report").apply { mkdirs() }

    fun log(line: String) { File(reportDir, "device-report.md").appendText(line + "\n"); android.util.Log.i("AlBoraiTest", line) }

    fun shot(name: String) { runCatching { device.takeScreenshot(File(reportDir, "$name.png"), 0.5f, 80) } }

    fun importFixture(name: String): Lesson = runBlocking {
        val f = File(inst.targetContext.cacheDir, name)
        inst.context.assets.open("fixtures/$name").use { i -> f.outputStream().use { i.copyTo(it) } }
        app.library.import(Uri.fromFile(f)).lesson
    }

    fun importFile(f: File): Lesson = runBlocking { app.library.import(Uri.fromFile(f)).lesson }

    fun launch(lessonId: Long? = null, page: Int? = null) {
        val i = Intent(inst.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (lessonId != null) i.putExtra(MainActivity.EXTRA_LESSON_ID, lessonId)
        if (page != null) i.putExtra(MainActivity.EXTRA_PAGE, page)
        inst.targetContext.startActivity(i)
    }

    fun waitRes(res: String, ms: Long = 15_000) = device.wait(Until.findObject(By.res(res)), ms)
        ?: throw AssertionError("'$res' did not appear within $ms ms")

    fun click(res: String) { waitRes(res).click(); device.waitForIdle(); SystemClock.sleep(300) }

    /** Must run on the main thread. */
    private fun resumedActivity(): Activity? = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()

    fun activity(): Activity? {
        var a: Activity? = null
        inst.runOnMainSync { a = resumedActivity() }
        return a
    }

    fun board(): BoardView? {
        var found: BoardView? = null
        inst.runOnMainSync {
            fun walk(v: View) { if (v is BoardView) found = v else if (v is ViewGroup) for (k in 0 until v.childCount) walk(v.getChildAt(k)) }
            resumedActivity()?.window?.decorView?.let { walk(it) }
        }
        return found
    }

    /** Waits until the board shows a page (rendered and laid out). */
    fun waitBoardReady(ms: Long = 20_000): BoardView {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            val b = board()
            if (b != null && b.width > 0 && b.hasPage) { SystemClock.sleep(500); return b }
            SystemClock.sleep(100)
        }
        shot("board-not-ready")
        var where = ""; inst.runOnMainSync { where = resumedActivity()?.javaClass?.simpleName ?: "no resumed activity" }
        val focus = device.executeShellCommand("dumpsys window").lines().filter { "mCurrentFocus" in it || "mFocusedApp" in it }.joinToString(" | ")
        val session = runCatching { bg { app.db.session().getSync() } }.getOrNull()
        throw AssertionError("board not ready after $ms ms; activity=$where; $focus; session=$session")
    }

    /** Visible texts on screen (for failure messages: CI screenshots are not always reachable). */
    fun screenText(): String = runCatching {
        device.findObjects(By.textContains("")).mapNotNull { it.text?.takeIf { t -> t.isNotBlank() } }.take(40).joinToString(" | ")
    }.getOrDefault("?")

    fun <R> bg(f: () -> R): R = java.util.concurrent.Executors.newSingleThreadExecutor().submit<R> { f() }.get()
}
