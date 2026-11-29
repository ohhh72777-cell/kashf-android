package com.alborai.classroom.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertTextContains
import androidx.test.core.app.ApplicationProvider
import com.alborai.classroom.App
import com.alborai.classroom.ui.home.HomeScreen
import com.alborai.classroom.ui.present.PresenterScreen
import com.alborai.classroom.ui.theme.AlBoraiTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** Renders the real screens at the board's 4K resolution for visual review (build/render/screen-*.png). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "w1920dp-h1080dp-land-xhdpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<App>()

    private fun save(name: String) {
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File("build/render").mkdirs()
        FileOutputStream("build/render/$name.png").use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun importLesson(): Long = runBlocking {
        val f = File(app.cacheDir, "المعادلات التربيعية.pptx")
        javaClass.classLoader!!.getResourceAsStream("fixtures/lesson.pptx")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        val l = app.library.import(Uri.fromFile(f)).lesson
        app.library.makeThumbnail(l, app.fonts)
        app.library.update(l.copy(grade = "الثالث الإعدادي", unit = "الوحدة الأولى", favorite = true))
        l.id
    }

    @Test fun homeScreen() {
        importLesson()
        runBlocking { app.library.createBoard("سبورة الحصة الأولى", "axes", null) }
        rule.setContent { AlBoraiTheme { HomeScreen(app, null, emptyList(), {}, { _, _, _, _ -> }, {}) } }
        rule.waitForIdle(); Thread.sleep(500); rule.waitForIdle()
        save("screen-home")
    }

    @Test fun settingsOpensTheDeviceCheck() {
        var opened = false
        rule.setContent { AlBoraiTheme { com.alborai.classroom.ui.home.SettingsDialog(app, onDismiss = {}, onUiScale = {}, onSelfTest = { opened = true }) } }
        rule.waitForIdle()
        rule.onNodeWithTag("open_selftest").performClick()
        rule.waitForIdle()
        org.junit.Assert.assertTrue("button opens the device check", opened)
        rule.onNodeWithTag("backup_export").assertExists()
        rule.onNodeWithTag("backup_restore").assertExists()
        save("screen-settings")
    }

    @Test fun deviceCheckScreenRenders() {
        rule.setContent { AlBoraiTheme { com.alborai.classroom.ui.selftest.SelfTestScreen(app, autoRun = false, onClose = {}) } }
        repeat(5) { rule.waitForIdle(); Thread.sleep(100) }
        rule.onNodeWithTag("selftest_results").assertIsDisplayed()
        rule.onNodeWithTag("selftest_run").assertIsDisplayed()
        rule.onNodeWithTag("touch_probe").assertIsDisplayed()
        save("screen-device-check")
    }

    @Test fun presenterScreen() {
        val id = importLesson()
        rule.setContent { AlBoraiTheme { PresenterScreen(app, id, 1, 0, false, onClose = {}) } }
        repeat(20) { rule.waitForIdle(); Thread.sleep(150) }
        rule.onNodeWithTag("tool_pen").performClick()
        repeat(5) { rule.waitForIdle(); Thread.sleep(100) }
        save("screen-presenter")
    }

    private fun settle(n: Int = 10) = repeat(n) { rule.waitForIdle(); Thread.sleep(120) }

    @Test fun floatingToolbarCompactExpandHideAndRemember() {
        val id = importLesson()
        app.settings.toolbarExpanded = false; app.settings.toolbarHidden = false; app.settings.toolbarSize = 1
        var exited = false
        rule.setContent { AlBoraiTheme { PresenterScreen(app, id, 1, 0, false, onClose = {}, onExit = { exited = true }) } }
        settle(20)
        // Compact: the tools a teacher needs every minute.
        for (t in listOf("tool_view", "tool_pen", "pen_color", "tool_eraser", "undo", "redo", "whiteboard", "fb_prev", "fb_counter", "fb_next", "exit")) rule.onNodeWithTag(t).assertExists()
        rule.onNodeWithTag("tool_ruler").assertDoesNotExist()
        save("screen-presenter-compact")
        rule.onNodeWithTag("tb_expand").performClick(); settle()
        rule.onNodeWithTag("tool_ruler").assertExists(); rule.onNodeWithTag("tool_curtain").assertExists()
        org.junit.Assert.assertTrue(app.settings.toolbarExpanded)
        save("screen-presenter-expanded")
        rule.onNodeWithTag("tb_size").performClick(); settle()
        org.junit.Assert.assertEquals(2, app.settings.toolbarSize)
        rule.onNodeWithTag("tb_hide").performClick(); settle()
        rule.onNodeWithTag("tool_pen").assertDoesNotExist(); rule.onNodeWithTag("tb_show").assertExists()
        org.junit.Assert.assertTrue(app.settings.toolbarHidden)
        save("screen-presenter-hidden")
        rule.onNodeWithTag("tb_show").performClick(); settle()
        rule.onNodeWithTag("tool_pen").assertExists()
        org.junit.Assert.assertFalse(app.settings.toolbarHidden)
        rule.onNodeWithTag("exit").performClick(); settle(3)
        org.junit.Assert.assertTrue("exit button calls the exit path", exited)
        app.settings.toolbarSize = 1; app.settings.toolbarExpanded = false
    }

    @Test fun whiteboardOpensAndReturnsToTheSlide() {
        val id = importLesson()
        rule.setContent { AlBoraiTheme { PresenterScreen(app, id, 2, 0, false, onClose = {}) } }
        settle(20)
        rule.onNodeWithTag("fb_counter").assertTextContains("3 من", substring = true)
        rule.onNodeWithTag("whiteboard").performClick(); settle()
        rule.onNodeWithTag("board_bar").assertExists()
        rule.onNodeWithTag("fb_counter").assertTextContains("1 من 1", substring = true)
        save("screen-whiteboard")
        rule.onNodeWithTag("add_board_page").performClick(); settle()
        rule.onNodeWithTag("fb_counter").assertTextContains("2 من 2", substring = true)
        rule.onNodeWithTag("board_temp").performClick(); settle()
        rule.onNodeWithTag("fb_counter").assertTextContains("1 من 1", substring = true)
        rule.onNodeWithTag("board_back").performClick(); settle()
        rule.onNodeWithTag("board_bar").assertDoesNotExist()
        rule.onNodeWithTag("fb_counter").assertTextContains("3 من", substring = true)
    }
}
