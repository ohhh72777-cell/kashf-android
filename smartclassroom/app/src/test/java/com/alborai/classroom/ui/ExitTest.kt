package com.alborai.classroom.ui

import android.os.Looper
import com.alborai.classroom.App
import com.alborai.classroom.MainActivity
import com.alborai.classroom.ink.InkIds
import com.alborai.classroom.ink.InkItem
import com.alborai.classroom.ink.InkKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** The real exit path of MainActivity: waits for queued ink, then closes the activity (no crash). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "w1920dp-h1080dp-land-xhdpi")
class ExitTest {
    private fun settle(ms: Long = 3000) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); Thread.sleep(20) }
    }

    @Test fun backOnTheLibraryLeavesTheAppAfterSaving() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = c.get()
        val app = a.application as App
        settle(1500)
        // A stroke still waiting for the 0.4 s autosave when the teacher leaves.
        app.inkStore.schedule(424242L, 0, listOf(InkItem(InkIds.next(), InkKind.PEN, 0, 3f, floatArrayOf(1f, 2f, 3f, 4f))), 60_000)
        a.onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue("activity finished (returns to the Android home screen)", a.isFinishing)
        assertEquals("nothing left unsaved", 0, app.inkStore.pendingCount)
    }

    @Test fun exitRequestFromAnywhereFinishesWithoutCrashing() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle(1500)
        a.requestExit()
        settle()
        assertTrue(a.isFinishing)
    }
}
