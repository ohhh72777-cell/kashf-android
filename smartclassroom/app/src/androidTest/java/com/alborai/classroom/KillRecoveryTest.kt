package com.alborai.classroom

import android.graphics.Point
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Run as separate instrumentations with the app force-stopped (or the device rebooted) in between:
 *  phaseA_drawAndLeave (holdOpen) -> am force-stop / adb reboot while the lesson is on screen -> phaseB_verifyRestored
 * Phase A never closes the presenter and never calls flush(): only the autosave protects the ink.
 */
@RunWith(AndroidJUnit4::class)
class KillRecoveryTest {
    private val marker get() = File(T.inst.targetContext.filesDir, "kill-test.txt")

    @Test fun phaseA_drawAndLeave() {
        val l = T.importFixture("lesson.pptx")
        T.app.settings.autoResume = true
        T.launch(l.id, 3)
        val board = T.waitBoardReady()
        T.click("tool_pen")
        val w = board.width; val h = board.height
        T.device.swipe(arrayOf(Point(w / 5, h / 3), Point(w / 3, h / 2), Point(w / 2, h / 3), Point(3 * w / 5, h / 2)), 10)
        T.device.swipe(w / 5, h * 3 / 4, w * 4 / 5, h * 3 / 4, 20)
        SystemClock.sleep(1500)
        val n = T.bg { T.app.inkStore.load(l.id, 3) }.size
        marker.writeText("${l.id},$n")
        T.shot("kill-A-before")
        T.log("- kill المرحلة أ: كتابة $n خط على الشريحة 4 ثم إيقاف التطبيق قسرًا والدرس مفتوح")
        assertTrue(n >= 2)
        // Run from tests/run_device_tests.sh: keep the lesson open until the script kills the app,
        // so the test runner cannot close the lesson normally first (that would end the session).
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("holdOpen") == "true") SystemClock.sleep(120_000)
    }

    @Test fun phaseB_verifyRestored() {
        val (id, n) = marker.readText().split(",").map { it.trim().toLong() }
        T.launch() // plain launch, as after a power cut: auto-resume must reopen the class
        T.waitBoardReady(60_000) // right after a reboot the system is still busy (dexopt, services)
        assertNotNull("presenter resumed on slide 4", T.device.wait(Until.findObject(By.text("4 من 7")), 10_000))
        val restored = T.bg { T.app.inkStore.load(id, 3) }.size
        T.shot("kill-B-restored")
        T.log("- kill المرحلة ب: التطبيق عاد تلقائيًا للشريحة 4، الخطوط المستعادة = $restored من $n")
        assertEquals(n.toInt(), restored)
        T.click("close")
    }
}
