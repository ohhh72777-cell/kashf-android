package com.alborai.classroom

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.testTag
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.alborai.classroom.data.SessionRow
import com.alborai.classroom.ui.home.HomeScreen
import com.alborai.classroom.ui.home.SettingsDialog
import com.alborai.classroom.ui.present.PresenterScreen
import com.alborai.classroom.ui.theme.AlBoraiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class OpenRequest(val lessonId: Long, val page: Int?, val step: Int, val board: Boolean)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class MainActivity : ComponentActivity() {
    private var pendingImports by mutableStateOf<List<Uri>>(emptyList())
    private var open by mutableStateOf<OpenRequest?>(null)
    private var session by mutableStateOf<SessionRow?>(null)
    private var showSettings by mutableStateOf(false)
    private var uiScale by mutableStateOf(1f)
    private var selfTestAuto by mutableStateOf(false)
    private var showSelfTest by mutableStateOf(false)
    private var showPenTest by mutableStateOf(false)
    /** Pages whose ink could not be written when the teacher pressed Exit (0 = no problem). */
    private var exitProblem by mutableStateOf(0)
    private var exiting by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = App.of(this)
        uiScale = app.settings.uiScale
        WindowCompat.setDecorFitsSystemWindows(window, false)
        immersive()
        handleIntent(intent)
        lifecycleScope.launch {
            val s = withContext(Dispatchers.IO) { app.db.session().get() }
            session = s
            // An explicit request (a file to open, a lesson from a test) wins over resuming the last class.
            if (savedInstanceState == null && s?.active == true && app.settings.autoResume && pendingImports.isEmpty() && open == null) {
                open = OpenRequest(s.lessonId, s.page, s.step, s.boardMode)
            }
        }
        setContent {
            AlBoraiTheme(uiScale) {
              androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.semantics { testTagsAsResourceId = true }) {
                val req = open
                LaunchedEffect(req) {
                    if (req != null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        session = withContext(Dispatchers.IO) { app.db.session().get() }
                    }
                }
                if (showPenTest) {
                    BackHandler { showPenTest = false }
                    com.alborai.classroom.ui.selftest.PenTestScreen(app, onClose = { showPenTest = false })
                } else if (selfTestAuto || showSelfTest) {
                    BackHandler { selfTestAuto = false; showSelfTest = false }
                    com.alborai.classroom.ui.selftest.SelfTestScreen(app, autoRun = selfTestAuto, onClose = { selfTestAuto = false; showSelfTest = false }, onPenTest = { showPenTest = true })
                } else if (req != null) {
                    BackHandler { open = null }
                    PresenterScreen(app, req.lessonId, req.page, req.step, req.board, onClose = { open = null }, onExit = { requestExit() })
                } else {
                    HomeScreen(
                        app, session, pendingImports, onImportsConsumed = { pendingImports = emptyList() },
                        onOpen = { id, page, step, board -> open = OpenRequest(id, page, step, board) },
                        onSettings = { showSettings = true },
                        onExit = { requestExit() },
                    )
                    // Android Back on the library leaves the app (after saving), no Force Stop needed.
                    BackHandler { requestExit() }
                }
                if (showSettings) SettingsDialog(app, onDismiss = { showSettings = false }, onUiScale = { uiScale = it }, onSelfTest = { showSettings = false; showSelfTest = true },
                    onPenTest = { showSettings = false; showPenTest = true })
                if (exiting) androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xAA000000)), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    androidx.compose.material3.Text("جارٍ حفظ الكتابة…", color = androidx.compose.ui.graphics.Color.White, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
                }
                if (exitProblem > 0) androidx.compose.material3.AlertDialog(
                    onDismissRequest = { exitProblem = 0 },
                    title = { androidx.compose.material3.Text("لم يكتمل حفظ الكتابة") },
                    text = { androidx.compose.material3.Text("تعذر حفظ كتابة $exitProblem صفحة حتى الآن (غالبًا مساحة التخزين ممتلئة). إذا خرجت الآن قد تُفقد هذه الكتابة. التطبيق يعيد المحاولة تلقائيًا.") },
                    confirmButton = { androidx.compose.material3.Button(onClick = { exitProblem = 0; requestExit() }, modifier = androidx.compose.ui.Modifier.testTag("exit_retry")) { androidx.compose.material3.Text("إعادة المحاولة") } },
                    dismissButton = { androidx.compose.material3.TextButton(onClick = { exitProblem = 0; finishExit() }, modifier = androidx.compose.ui.Modifier.testTag("exit_anyway")) { androidx.compose.material3.Text("خروج دون حفظ") } },
                )
              }
            }
        }
    }

    /**
     * Exit button / Back on the library: wait until every queued stroke is on disk, then leave to
     * the Android home screen. Asks only if something could not be saved (real risk of loss).
     */
    @androidx.annotation.VisibleForTesting
    internal fun requestExit() {
        if (exiting) return
        exiting = true
        val app = App.of(this)
        lifecycleScope.launch {
            val pending = withContext(Dispatchers.IO) { app.inkStore.flush(); app.inkStore.pendingCount }
            exiting = false
            if (pending > 0) exitProblem = pending else finishExit()
        }
    }

    /** Closes the lesson (saves, ends the session, deletes the temporary whiteboard) and leaves. */
    private fun finishExit() {
        val app = App.of(this)
        open = null // the presenter's close() runs when it leaves the composition
        lifecycleScope.launch {
            // Let the presenter leave the composition (its close() saves and ends the session).
            kotlinx.coroutines.android.awaitFrame(); kotlinx.coroutines.android.awaitFrame()
            withContext(Dispatchers.IO) {
                app.inkStore.flush()
                runCatching { app.serial.submit { }.get(3, java.util.concurrent.TimeUnit.SECONDS) }
                app.inkStore.flush()
            }
            Log.i("AlBorai", "exit: all ink saved, pending=${app.inkStore.pendingCount}")
            // Back to the Android home screen. (finishAndRemoveTask would also kill the process, like a
            // swipe from the recent apps; not needed: everything is already on disk.)
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) i.data?.let { uri ->
            if (isSafeIncoming(uri)) { open = null; pendingImports = listOf(uri) }
        }
        // Direct open of a library lesson by id: automated tests only (debug builds). A release build
        // ignores it, so other apps cannot drive the presenter.
        if (BuildConfig.DEBUG) {
            val id = i?.getLongExtra(EXTRA_LESSON_ID, -1L) ?: -1L
            if (id > 0) open = OpenRequest(id, i!!.getIntExtra(EXTRA_PAGE, -1).takeIf { it >= 0 }, 0, false)
        }
        if (i?.getBooleanExtra(EXTRA_SELF_TEST, false) == true) selfTestAuto = true
    }

    /**
     * Files offered by other apps: content:// is fine (read through the provider's own permission).
     * A file:// path inside this app's private storage is refused, so another app cannot make us
     * "import" our own database or library and read it back through an export.
     */
    private fun isSafeIncoming(uri: android.net.Uri): Boolean = isSafeIncomingUri(
        uri.scheme, uri.path,
        listOfNotNull(applicationInfo.dataDir, filesDir.parentFile?.path, cacheDir.parentFile?.path),
    )

    companion object {
        /**
         * Files offered by other apps: content:// is fine (read through the provider's own
         * permission). A file:// path into this app's private storage (or any /data path) is
         * refused, so another app cannot make us import our own database and read it back.
         */
        fun isSafeIncomingUri(scheme: String?, path: String?, ownDirs: List<String>): Boolean {
            if (scheme == "content") return true
            if (scheme != "file" || path == null) return false
            val canon = runCatching { java.io.File(path).canonicalPath }.getOrNull() ?: return false
            val own = ownDirs.map { runCatching { java.io.File(it).canonicalPath }.getOrDefault(it) }
            return own.none { canon == it || canon.startsWith("$it/") } && !canon.startsWith("/data/")
        }

        const val EXTRA_LESSON_ID = "lesson_id"
        const val EXTRA_PAGE = "page"
        /** Runs the device check automatically and logs the report (release smoke test in CI). */
        const val EXTRA_SELF_TEST = "self_test"
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    private fun immersive() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onPause() {
        super.onPause()
        // Make sure every stroke is on disk before the board can be switched off.
        App.of(this).inkStore.flush()
    }
}
