package com.alborai.classroom

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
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
            if (savedInstanceState == null && s?.active == true && app.settings.autoResume && pendingImports.isEmpty()) {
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
                if (selfTestAuto || showSelfTest) {
                    BackHandler { selfTestAuto = false; showSelfTest = false }
                    com.alborai.classroom.ui.selftest.SelfTestScreen(app, autoRun = selfTestAuto, onClose = { selfTestAuto = false; showSelfTest = false })
                } else if (req != null) {
                    BackHandler { open = null }
                    PresenterScreen(app, req.lessonId, req.page, req.step, req.board, onClose = { open = null })
                } else {
                    HomeScreen(
                        app, session, pendingImports, onImportsConsumed = { pendingImports = emptyList() },
                        onOpen = { id, page, step, board -> open = OpenRequest(id, page, step, board) },
                        onSettings = { showSettings = true },
                    )
                }
                if (showSettings) SettingsDialog(app, onDismiss = { showSettings = false }, onUiScale = { uiScale = it }, onSelfTest = { showSettings = false; showSelfTest = true })
              }
            }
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
