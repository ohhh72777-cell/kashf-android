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
                if (req != null) {
                    BackHandler { open = null }
                    PresenterScreen(app, req.lessonId, req.page, req.step, req.board, onClose = { open = null })
                } else {
                    HomeScreen(
                        app, session, pendingImports, onImportsConsumed = { pendingImports = emptyList() },
                        onOpen = { id, page, step, board -> open = OpenRequest(id, page, step, board) },
                        onSettings = { showSettings = true },
                    )
                }
                if (showSettings) SettingsDialog(app.settings, onDismiss = { showSettings = false }, onUiScale = { uiScale = it })
              }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) i.data?.let { open = null; pendingImports = listOf(it) }
        // Direct open of a library lesson (home-screen shortcuts, automated tests).
        val id = i?.getLongExtra(EXTRA_LESSON_ID, -1L) ?: -1L
        if (id > 0) open = OpenRequest(id, i!!.getIntExtra(EXTRA_PAGE, -1).takeIf { it >= 0 }, 0, false)
    }

    companion object {
        const val EXTRA_LESSON_ID = "lesson_id"
        const val EXTRA_PAGE = "page"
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
