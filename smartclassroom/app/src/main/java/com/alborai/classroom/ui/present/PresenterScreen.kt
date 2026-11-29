package com.alborai.classroom.ui.present

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AdsClick
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.ViewDay
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.alborai.classroom.App
import com.alborai.classroom.data.LessonType
import com.alborai.classroom.doc.BoardBackground
import com.alborai.classroom.doc.CompatIssue
import com.alborai.classroom.doc.Exporter
import com.alborai.classroom.doc.PdfTextSearch
import com.alborai.classroom.ink.PAGE_UNITS
import com.alborai.classroom.ui.board.BoardHost
import com.alborai.classroom.ui.board.BoardView
import com.alborai.classroom.ui.board.Tool
import com.alborai.classroom.ui.home.ConfirmDialog
import com.alborai.classroom.ui.theme.AB
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val PEN_COLORS = listOf(0xFF1A237E, 0xFF000000, 0xFFC62828, 0xFF2E7D32, 0xFF1565C0, 0xFF6A1B9A, 0xFFEF6C00, 0xFFFFFFFF).map { it.toInt() }
private val HL_COLORS = listOf(0x66FFEB3B, 0x6676FF03, 0x6600E5FF, 0x66FF80AB, 0x66FFAB40)
private val PEN_WIDTHS = listOf(1.6f, 3.2f, 6f, 11f)
private val HL_WIDTHS = listOf(10f, 18f, 30f)
private val SYMBOLS = listOf("π", "√", "∛", "∞", "±", "×", "÷", "≠", "≈", "≤", "≥", "°", "∠", "△", "⊥", "∥", "≅", "∽", "∈", "∉", "⊂",
    "∪", "∩", "∅", "Δ", "θ", "α", "β", "Σ", "∫", "²", "³", "½", "¼", "¾", "⇐", "⇒", "⇔", "∴", "∵", "س", "ص", "ع", "ل", "م", "ن")

private sealed class PDialog {
    object Thumbs : PDialog()
    object GoTo : PDialog()
    object Compat : PDialog()
    object Perf : PDialog()
    object Export : PDialog()
    object Search : PDialog()
    object ClearConfirm : PDialog()
    object BoardBg : PDialog()
    data class Text(val x: Float, val y: Float) : PDialog()
}

@Composable
fun PresenterScreen(app: App, lessonId: Long, startPage: Int?, startStep: Int, startBoard: Boolean, onClose: () -> Unit, onExit: () -> Unit = onClose) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val settings = app.settings
    val c = remember(lessonId) { PresenterController(app, lessonId, scope) }
    var tool by remember { mutableStateOf(Tool.VIEW) }
    var showOptions by remember { mutableStateOf(false) }
    var toolbarOpen by remember { mutableStateOf(true) }
    var chrome by remember { mutableStateOf(true) }
    var showNotes by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<PDialog?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var shapeNote by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableIntStateOf(0) }
    var penColor by remember { mutableIntStateOf(settings.penColor) }
    var penWidth by remember { mutableStateOf(settings.penWidth) }
    var hlColor by remember { mutableIntStateOf(settings.highlighterColor) }
    var hlWidth by remember { mutableStateOf(settings.highlighterWidth) }
    var smart by remember { mutableStateOf(settings.smartShapes) }
    var ruler by remember { mutableStateOf(false) }
    var protractor by remember { mutableStateOf(false) }
    var curtain by remember { mutableStateOf(false) }
    var cover by remember { mutableStateOf<Int?>(null) }
    var paused by remember { mutableStateOf(false) }
    var shapeTool by remember { mutableStateOf(Tool.LINE) }

    val host = remember { BoardHost(ctx, app.fonts.typeface("Cambria Math", false, false, false), settings.lowLatencyInk) }
    val view = remember {
        host.board.apply {
            usePrediction = settings.motionPrediction
            multiWriter = settings.multiWriter
            palmErase = settings.palmErase
            eraserRadius = settings.eraserRadius
        }
    }
    // Exit the app: the visible page is queued for saving first; MainActivity waits for the disk.
    fun exit() { c.persistInk(); onExit() }
    // Android Back on a whiteboard returns to the lesson (same slide); otherwise MainActivity handles it.
    androidx.activity.compose.BackHandler(enabled = c.boardMode) { c.closeBoard() }
    LaunchedEffect(Unit) {
        c.view = view
        view.listener = object : BoardView.Listener {
            override fun onInkChanged() = c.onInkChanged()
            override fun onSwipe(next: Boolean) { if (next) c.next() else c.prev() }
            override fun onSelectionChanged(count: Int) { selection = count }
            override fun onTextRequest(x: Float, y: Float) { dialog = PDialog.Text(x, y) }
            override fun onShapeRecognized(name: String) { shapeNote = shapeName(name) }
            override fun onViewportChanged() = c.onViewportChanged()
            override fun onCompassStage(stage: Int) { toast = "الآن اسحب حول المركز لرسم القوس أو الدائرة" }
            override fun onTap() { chrome = !chrome }
            override fun onTouchDown() { if (showOptions) showOptions = false }
        }
        // Wait for layout so the first page renders at the real screen width.
        while (view.width == 0) delay(16)
        if (startBoard) { c.open(startPage, startStep).join(); c.toggleBoard() } else c.open(startPage, startStep)
    }
    DisposableEffect(Unit) { onDispose { c.close() } }

    // Keep the view in sync with UI state.
    LaunchedEffect(tool) { view.tool = tool; if (tool == Tool.COMPASS) toast = "اسحب من المركز إلى طول نصف القطر" }
    LaunchedEffect(penColor, penWidth, hlColor, hlWidth, smart) {
        view.penColor = penColor; view.penWidth = penWidth; view.highlighterColor = hlColor; view.highlighterWidth = hlWidth; view.smartShapes = smart
        settings.penColor = penColor; settings.penWidth = penWidth; settings.highlighterColor = hlColor; settings.highlighterWidth = hlWidth; settings.smartShapes = smart
    }
    LaunchedEffect(ruler) { view.rulerVisible = ruler }
    LaunchedEffect(protractor) { view.protractorVisible = protractor }
    LaunchedEffect(curtain) { view.curtainOn = curtain }
    LaunchedEffect(cover) { view.screenCover = cover }
    LaunchedEffect(toast) { if (toast != null) { delay(3500); toast = null } }
    LaunchedEffect(shapeNote) { if (shapeNote != null) { delay(5000); shapeNote = null } }

    val renditionPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try { app.library.attachRendition(lessonId, uri); c.reopen(); toast = "تم ربط النسخة PDF. الكتابة محفوظة لكل شريحة كما هي." }
            catch (e: Exception) { toast = "تعذر ربط الملف: ${e.message}" }
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF262A30))) {
        AndroidView({ host }, Modifier.fillMaxSize().testTag("board").semantics { contentDescription = "board" })

        // ------------------------------------------------ loading / error
        if (c.loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AB.Accent) }
        c.error?.let { e ->
            Box(Modifier.fillMaxSize().background(AB.Bg), contentAlignment = Alignment.Center) {
                Card(Modifier.width(720.dp), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(32.dp)) {
                        Icon(Icons.Filled.Info, null, tint = AB.Accent, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(e.reason, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("error_reason"))
                        Spacer(Modifier.height(8.dp))
                        Text(e.advice, style = MaterialTheme.typography.bodyLarge, color = AB.Muted)
                        Spacer(Modifier.height(8.dp))
                        Text("ملفك الأصلي لم يتغير، والشرح المحفوظ (إن وُجد) باقٍ كما هو.", style = MaterialTheme.typography.bodyMedium, color = AB.Success)
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (c.lesson?.type == LessonType.PPTX) Button(onClick = { renditionPicker.launch(arrayOf("application/pdf")) }) {
                                Icon(Icons.Filled.PictureAsPdf, null); Spacer(Modifier.width(8.dp)); Text("ربط نسخة PDF من نفس العرض")
                            }
                            OutlinedButton(onClick = onClose, modifier = Modifier.testTag("error_back")) { Text("رجوع إلى المكتبة") }
                        }
                    }
                }
            }
            return@Box
        }

        // ------------------------------------------------ top bar
        AnimatedVisibility(chrome, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xCC11161C)).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarButton(Icons.Filled.Close, "إغلاق", Modifier.testTag("close")) { onClose() }
                Spacer(Modifier.width(8.dp))
                Text(c.lesson?.title ?: "", color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f))
                if (c.boardMode) Text(if (c.boardKind == BoardKind.TEMP) "صفحة مؤقتة" else "سبورة بيضاء", color = AB.Accent, style = MaterialTheme.typography.titleSmall)
                if (c.approximate && !c.boardMode) {
                    TextButton(onClick = { dialog = PDialog.Compat }) {
                        Text(if (c.issues.any { it.severity != CompatIssue.Severity.INFO }) "⚠ تقرير التوافق" else "تقرير التوافق", color = AB.Accent)
                    }
                }
                if (c.renderingPdfRendition) Text("نسخة PDF المطابقة", color = Color(0xFF9CCC65), style = MaterialTheme.typography.labelMedium)
                if (c.lesson?.type == LessonType.PPTX && c.lesson?.renditionPath != null) {
                    Text("PDF", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    Switch(c.renderingPdfRendition, { c.setUseRendition(it) }, modifier = Modifier.padding(horizontal = 6.dp))
                }
                val searchable = c.lesson?.type == LessonType.PDF || c.renderingPdfRendition
                if (searchable) BarButton(Icons.Filled.Search, "بحث") { dialog = PDialog.Search }
                BarButton(Icons.Filled.QueryStats, "الأداء") { dialog = PDialog.Perf }
                BarButton(Icons.Filled.IosShare, "تصدير نسخة بالشرح") { dialog = PDialog.Export }
            }
        }

        // ------------------------------------------------ floating toolbar
        fun pick(t: Tool) { if (tool == t) showOptions = !showOptions else { tool = t; showOptions = t.draws || t.isShape || t == Tool.ERASER } }
        val isBoardLesson = c.lesson?.type == LessonType.BOARD
        val primary = listOf(
            TbItem(Icons.Filled.PanTool, "عرض", "tool_view", tool == Tool.VIEW) { tool = Tool.VIEW; showOptions = false },
            TbItem(Icons.Filled.Edit, "قلم", "tool_pen", tool == Tool.PEN, dot = Color(penColor)) { pick(Tool.PEN) },
            TbItem(Icons.Filled.Palette, "اللون", "pen_color", dot = Color(if (tool == Tool.HIGHLIGHTER) hlColor or 0xFF000000.toInt() else penColor)) {
                // Colour without leaving the class: choosing a colour while erasing switches back to the pen.
                if (tool != Tool.PEN && tool != Tool.HIGHLIGHTER && !tool.isShape) { tool = Tool.PEN; showOptions = true } else showOptions = !showOptions
            },
            TbItem(Icons.Filled.CleaningServices, if (tool == Tool.STROKE_ERASER) "ممحاة الخط" else "ممحاة", "tool_eraser", tool == Tool.ERASER || tool == Tool.STROKE_ERASER) {
                if (tool == Tool.ERASER || tool == Tool.STROKE_ERASER) showOptions = !showOptions else { tool = Tool.ERASER; showOptions = true }
            },
            TbItem(Icons.AutoMirrored.Filled.Undo, "تراجع", "undo", enabled = c.canUndo) { view.undo(); c.refreshUndo() },
            TbItem(Icons.AutoMirrored.Filled.Redo, "إعادة", "redo", enabled = c.canRedo) { view.redo(); c.refreshUndo() },
            if (isBoardLesson) TbItem(Icons.AutoMirrored.Filled.NoteAdd, "صفحة جديدة", "whiteboard") { c.addLessonBoardPage() }
            else TbItem(Icons.Filled.Dashboard, if (c.boardMode) "للدرس" else "سبورة", "whiteboard", c.boardMode) { c.toggleBoard() },
            TbItem(Icons.AutoMirrored.Filled.NavigateBefore, "السابق", "fb_prev") { c.prev() },
            TbItem(Icons.AutoMirrored.Filled.NavigateNext, "التالي", "fb_next") { c.next() },
            TbItem(Icons.AutoMirrored.Filled.ExitToApp, "خروج", "exit") { exit() },
        )
        val extra = listOf(
            TbItem(Icons.Filled.BorderColor, "تمييز", "tool_hl", tool == Tool.HIGHLIGHTER, dot = Color(hlColor)) { pick(Tool.HIGHLIGHTER) },
            TbItem(Icons.Filled.Gesture, "تحديد", "tool_lasso", tool == Tool.LASSO) { tool = Tool.LASSO; showOptions = false },
            TbItem(Icons.Filled.Category, "أشكال", "tool_shapes", tool.isShape) { if (tool.isShape) showOptions = !showOptions else { tool = shapeTool; showOptions = true } },
            TbItem(Icons.Filled.Architecture, "فرجار", "tool_compass", tool == Tool.COMPASS) { tool = Tool.COMPASS; showOptions = false },
            TbItem(Icons.Filled.Straighten, "مسطرة", "tool_ruler", ruler) { ruler = !ruler },
            TbItem(Icons.Filled.Speed, "منقلة", "tool_protractor", protractor) { protractor = !protractor },
            TbItem(Icons.Filled.Functions, "رموز ونص", "tool_text", tool == Tool.TEXT) { tool = Tool.TEXT; showOptions = false; toast = "اضغط مكان كتابة الرمز" },
            TbItem(Icons.Filled.AdsClick, "ليزر", "tool_laser", tool == Tool.LASER) { tool = Tool.LASER; showOptions = false },
            TbItem(Icons.Filled.FlashlightOn, "كشّاف", "tool_spot", tool == Tool.SPOTLIGHT) { tool = Tool.SPOTLIGHT; showOptions = false; toast = "اسحب لتحريك الضوء، وبإصبعين لتغيير حجمه" },
            TbItem(Icons.Filled.VisibilityOff, "إخفاء جزء", "tool_mask", tool == Tool.MASK) { tool = Tool.MASK; showOptions = false; toast = "ارسم مستطيلًا فوق الجزء المراد إخفاؤه" },
            TbItem(Icons.Filled.Visibility, "كشف", "tool_reveal", tool == Tool.REVEAL) { tool = Tool.REVEAL; showOptions = false; toast = "اضغط على الجزء المخفي لكشفه" },
            TbItem(Icons.Filled.ViewDay, "ستارة", "tool_curtain", curtain) { curtain = !curtain },
            TbItem(Icons.Filled.DeleteSweep, "مسح الصفحة", "clear") { if (settings.confirmClear) dialog = PDialog.ClearConfirm else view.clearPage() },
            TbItem(Icons.Filled.ZoomOutMap, "إلغاء التكبير", "zoom_reset") { view.resetZoom() },
            TbItem(if (chrome) Icons.Filled.Fullscreen else Icons.Filled.FullscreenExit, if (chrome) "ملء الشاشة" else "الأشرطة", "fullscreen", !chrome) { chrome = !chrome },
        )
        val total = if (c.boardMode) c.boardPages else c.pageCount
        val cur = (if (c.boardMode) c.boardPage else c.page) + 1
        FloatingToolbar(settings, primary, extra, "$cur من $total", topInset = if (chrome) 56.dp else 0.dp, options = if (!showOptions) null else { {
            ToolOptions(
                tool, penColor, penWidth, hlColor, hlWidth, smart, view.eraserRadius,
                onPenColor = { penColor = it }, onPenWidth = { penWidth = it }, onHlColor = { hlColor = it }, onHlWidth = { hlWidth = it },
                onSmart = { smart = it }, onEraser = { t, r -> tool = t; view.eraserRadius = r; settings.eraserRadius = r },
                onShape = { shapeTool = it; tool = it },
            )
        } })

        // ------------------------------------------------ whiteboard bar
        if (c.boardMode) {
            Surface(color = AB.ToolbarBg, shape = RoundedCornerShape(18.dp), shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = if (chrome) 64.dp else 8.dp).testTag("board_bar")) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val chipColors = androidx.compose.material3.FilterChipDefaults.filterChipColors(labelColor = Color.White, selectedContainerColor = AB.Accent, selectedLabelColor = Color.Black)
                    FilterChip(c.boardKind == BoardKind.LESSON, { c.openBoard(BoardKind.LESSON) }, { Text("سبورة الدرس") }, colors = chipColors, modifier = Modifier.testTag("board_lesson"))
                    FilterChip(c.boardKind == BoardKind.TEMP, { c.openBoard(BoardKind.TEMP) }, { Text("صفحة مؤقتة") }, colors = chipColors, modifier = Modifier.testTag("board_temp"))
                    Text(if (c.boardKind == BoardKind.TEMP) "تُمسح عند إغلاق الدرس" else "تُحفظ مع الدرس، منفصلة عن الشرائح", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                    TextButton(onClick = { c.addBoardPage() }, modifier = Modifier.testTag("add_board_page")) { Text("+ صفحة", color = Color.White) }
                    TextButton(onClick = { dialog = PDialog.BoardBg }, modifier = Modifier.testTag("board_bg")) { Text("الخلفية", color = Color.White) }
                    TextButton(onClick = { dialog = PDialog.Export }, modifier = Modifier.testTag("board_export")) { Text("تصدير PDF", color = Color.White) }
                    Button(onClick = { c.closeBoard() }, modifier = Modifier.testTag("board_back")) { Text("العودة للدرس") }
                }
            }
        }

        // ------------------------------------------------ selection actions
        if (selection > 0 && tool == Tool.LASSO) {
            Surface(color = AB.ToolbarBg, shape = RoundedCornerShape(16.dp), modifier = Modifier.align(Alignment.TopCenter).padding(top = 70.dp)) {
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("محدد: $selection", color = Color.White, modifier = Modifier.padding(horizontal = 12.dp))
                    BarButton(Icons.Filled.ContentCopy, "نسخ") { view.duplicateSelection() }
                    for (col in PEN_COLORS.take(5)) Box(Modifier.padding(4.dp).size(30.dp).clip(CircleShape).background(Color(col)).border(2.dp, Color.White, CircleShape).clickable { view.recolorSelection(col) })
                    BarButton(Icons.Filled.Delete, "حذف") { view.deleteSelection() }
                }
            }
        }

        // ------------------------------------------------ notes panel
        if (showNotes && !c.boardMode) {
            Surface(color = Color(0xF2FFFDF5), shape = RoundedCornerShape(16.dp), shadowElevation = 8.dp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp).width(820.dp)) {
                Column(Modifier.padding(18.dp)) {
                    Text("ملاحظات المدرس — الشريحة ${c.page + 1}", style = MaterialTheme.typography.titleSmall, color = AB.Primary)
                    Spacer(Modifier.height(6.dp))
                    Text(c.notes ?: "لا توجد ملاحظات لهذه الشريحة.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("notes_text"))
                }
            }
        }

        // ------------------------------------------------ bottom navigation
        AnimatedVisibility(chrome, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Surface(color = AB.ToolbarBg, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BarButton(Icons.Filled.GridView, "المصغرات", Modifier.testTag("thumbs")) { dialog = PDialog.Thumbs }
                    if (!c.boardMode) BarButton(Icons.AutoMirrored.Filled.Notes, "الملاحظات", Modifier.testTag("notes")) { showNotes = !showNotes }
                    BarButton(Icons.Filled.Circle, "شاشة سوداء", Modifier.testTag("black")) { cover = android.graphics.Color.BLACK }
                    BarButton(Icons.Outlined.Circle, "شاشة بيضاء", Modifier.testTag("white")) { cover = android.graphics.Color.WHITE }
                    BarButton(Icons.Filled.Pause, "إيقاف مؤقت", Modifier.testTag("pause")) { paused = true }
                    Spacer(Modifier.width(18.dp))
                    BigNav(Icons.AutoMirrored.Filled.NavigateBefore, "السابق", "prev") { c.prev() }
                    Column(Modifier.width(150.dp).clickable { dialog = PDialog.GoTo }.testTag("counter"), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$cur من $total", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        if (c.steps > 0) Text("خطوة ${c.step} من ${c.steps}", color = AB.Accent, style = MaterialTheme.typography.labelMedium)
                    }
                    BigNav(Icons.AutoMirrored.Filled.NavigateNext, "التالي", "next") { c.next() }
                    if (c.lesson?.type == LessonType.BOARD && !c.boardMode) {
                        Spacer(Modifier.width(18.dp))
                        TextButton(onClick = { c.addLessonBoardPage() }, modifier = Modifier.testTag("add_page")) { Text("+ صفحة", color = Color.White) }
                        TextButton(onClick = { dialog = PDialog.BoardBg }) { Text("الخلفية", color = Color.White) }
                    }
                }
            }
        }
        // Always-visible small navigation (chrome hidden).
        if (!chrome) {
            Row(Modifier.align(Alignment.BottomCenter).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SmallNav(Icons.AutoMirrored.Filled.NavigateBefore) { c.prev() }
                SmallNav(Icons.AutoMirrored.Filled.NavigateNext) { c.next() }
            }
        }

        // ------------------------------------------------ toasts
        toast?.let { t ->
            Surface(color = Color(0xEE1B2733), shape = RoundedCornerShape(14.dp), modifier = Modifier.align(Alignment.TopCenter).padding(top = 80.dp)) {
                Text(t, color = Color.White, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp), style = MaterialTheme.typography.titleSmall)
            }
        }
        shapeNote?.let { n ->
            Surface(color = Color(0xEE1B2733), shape = RoundedCornerShape(14.dp), modifier = Modifier.align(Alignment.TopCenter).padding(top = 80.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp)) {
                    Text("تم التحويل إلى $n", color = Color.White)
                    TextButton(onClick = { view.undo(); c.refreshUndo(); shapeNote = null }) { Text("استعادة الرسم اليدوي", color = AB.Accent) }
                }
            }
        }

        c.storageWarning?.let { w ->
            Surface(color = AB.Danger, shape = RoundedCornerShape(14.dp), shadowElevation = 8.dp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 76.dp).testTag("storage_warning")) {
                Row(Modifier.padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(w, color = Color.White, style = MaterialTheme.typography.titleSmall, modifier = Modifier.widthIn(max = 900.dp))
                    TextButton(onClick = { c.storageWarning = null }) { Text("حسنًا", color = Color.White) }
                }
            }
        }

        if (paused) {
            Box(Modifier.fillMaxSize().background(AB.PrimaryDark).clickable { paused = false }.testTag("pause_screen"), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("البرعي", color = AB.Accent, fontSize = 72.sp, fontWeight = FontWeight.Bold)
                    Text("العرض متوقف مؤقتًا — اضغط للاستئناف", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
    }

    // ------------------------------------------------ dialogs
    when (val d = dialog) {
        null -> {}
        PDialog.Thumbs -> ThumbsDialog(c, onDismiss = { dialog = null })
        PDialog.GoTo -> GoToDialog(if (c.boardMode) c.boardPages else c.pageCount, onDismiss = { dialog = null }) { c.goTo(it - 1); dialog = null }
        PDialog.Compat -> CompatDialog(c, onDismiss = { dialog = null }, onAttach = { dialog = null; renditionPicker.launch(arrayOf("application/pdf")) })
        PDialog.Perf -> PerfDialog(app, c, view, onDismiss = { dialog = null })
        PDialog.Export -> ExportDialog(app, c, onDismiss = { dialog = null })
        PDialog.Search -> SearchDialog(app, c, onDismiss = { dialog = null })
        PDialog.ClearConfirm -> ConfirmDialog("مسح كل الكتابة في هذه الصفحة؟", "يمكنك التراجع عن المسح بزر «تراجع».", "مسح", { dialog = null }) { view.clearPage(); c.refreshUndo(); dialog = null }
        PDialog.BoardBg -> BoardBgDialog(onDismiss = { dialog = null }) { c.setBoardBackground(it); dialog = null }
        is PDialog.Text -> SymbolDialog(onDismiss = { dialog = null }) { text, size ->
            view.addText(text, d.x, d.y, size, penColor); c.refreshUndo(); dialog = null
        }
    }
}

private fun shapeName(n: String) = when (n) {
    "line" -> "خط مستقيم"; "circle" -> "دائرة"; "ellipse" -> "شكل بيضاوي"; "triangle" -> "مثلث"; "square" -> "مربع"
    "rectangle" -> "مستطيل"; "quadrilateral" -> "شكل رباعي"; else -> "مضلع"
}

@Composable
private fun ToolBtn(icon: ImageVector, label: String, selected: Boolean, tag: String = "", enabled: Boolean = true, dot: Color? = null, onClick: () -> Unit) {
    Column(
        Modifier.width(78.dp).clip(RoundedCornerShape(14.dp))
            .background(if (selected) AB.Accent.copy(alpha = 0.25f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 4.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Icon(icon, label, tint = if (!enabled) Color.White.copy(alpha = 0.3f) else if (selected) AB.Accent else Color.White, modifier = Modifier.size(28.dp))
            if (dot != null) Box(Modifier.align(Alignment.BottomEnd).size(10.dp).clip(CircleShape).background(dot).border(1.dp, Color.White, CircleShape))
        }
        Text(label, color = Color.White.copy(alpha = if (enabled) 0.9f else 0.3f), fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, highlighted: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (highlighted) AB.Accent.copy(alpha = 0.3f) else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(28.dp))
        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun BigNav(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    Box(Modifier.size(72.dp).clip(CircleShape).background(AB.Primary).clickable(onClick = onClick).testTag(tag), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(52.dp))
    }
}

@Composable
private fun SmallNav(icon: ImageVector, onClick: () -> Unit) {
    Box(Modifier.size(56.dp).clip(CircleShape).background(Color(0x661B2733)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(40.dp))
    }
}

@Composable
private fun ToolOptions(
    tool: Tool, penColor: Int, penWidth: Float, hlColor: Int, hlWidth: Float, smart: Boolean, eraser: Float,
    onPenColor: (Int) -> Unit, onPenWidth: (Float) -> Unit, onHlColor: (Int) -> Unit, onHlWidth: (Float) -> Unit,
    onSmart: (Boolean) -> Unit, onEraser: (Tool, Float) -> Unit, onShape: (Tool) -> Unit,
) {
    Surface(color = AB.ToolbarBg, shape = RoundedCornerShape(20.dp), shadowElevation = 6.dp) {
        Column(Modifier.padding(14.dp).width(250.dp)) {
            when {
                tool == Tool.PEN || tool.isShape -> {
                    if (tool.isShape) {
                        Text("الشكل", color = Color.White, style = MaterialTheme.typography.labelLarge)
                        val shapes = listOf(Tool.LINE to "خط", Tool.ARROW to "سهم", Tool.RECT to "مستطيل", Tool.ELLIPSE to "دائرة", Tool.TRIANGLE to "مثلث", Tool.RIGHT_TRIANGLE to "قائم")
                        for (row in shapes.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                            for ((t, n) in row) FilterChip(tool == t, { onShape(t) }, { Text(n) }, modifier = Modifier.testTag("shape_${t.name}"))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Text("اللون", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    Swatches(PEN_COLORS, penColor, onPenColor)
                    Text("السُمك", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    Widths(PEN_WIDTHS, penWidth, Color(penColor), onPenWidth)
                    if (tool == Tool.PEN) Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("الأشكال الذكية", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            Text("تحويل الرسم اليدوي إلى شكل منتظم", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                        }
                        Switch(smart, onSmart, modifier = Modifier.testTag("smart_switch"))
                    }
                }
                tool == Tool.HIGHLIGHTER -> {
                    Text("لون التمييز", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    Swatches(HL_COLORS, hlColor, onHlColor)
                    Text("العرض", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    Widths(HL_WIDTHS, hlWidth, Color(hlColor), onHlWidth)
                }
                tool == Tool.ERASER || tool == Tool.STROKE_ERASER -> {
                    Text("نوع الممحاة", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(tool == Tool.ERASER, { onEraser(Tool.ERASER, eraser) }, { Text("جزء من الخط") }, modifier = Modifier.testTag("eraser_partial"))
                        FilterChip(tool == Tool.STROKE_ERASER, { onEraser(Tool.STROKE_ERASER, eraser) }, { Text("الخط كاملًا") }, modifier = Modifier.testTag("eraser_stroke"))
                    }
                    Text("الحجم", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (r in listOf(6f, 14f, 30f, 60f)) Box(Modifier.size(44.dp).clip(CircleShape).background(if (r == eraser) AB.Accent.copy(alpha = 0.4f) else Color.Transparent).clickable { onEraser(tool, r) }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size((8 + r / 2).dp).clip(CircleShape).border(2.dp, Color.White, CircleShape))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Swatches(colors: List<Int>, current: Int, onPick: (Int) -> Unit) {
    for (row in colors.chunked(4)) Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (col in row) Box(
            Modifier.size(44.dp).clip(CircleShape).background(Color(col or 0xFF000000.toInt()))
                .border(if (col == current) 4.dp else 1.dp, if (col == current) AB.Accent else Color.White.copy(alpha = 0.5f), CircleShape)
                .clickable { onPick(col) }.testTag("color_${Integer.toHexString(col)}"),
        )
    }
}

@Composable
private fun Widths(widths: List<Float>, current: Float, color: Color, onPick: (Float) -> Unit) {
    Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (w in widths) Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(if (w == current) AB.Accent.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f)).clickable { onPick(w) }.testTag("width_$w"),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.width(32.dp).height((w * 1.2f).coerceIn(2f, 22f).dp).clip(RoundedCornerShape(50)).background(color.copy(alpha = 1f))) }
    }
}

@Composable
private fun ThumbsDialog(c: PresenterController, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
        title = { Text("الشرائح (${c.pageCount})") }, modifier = Modifier.fillMaxWidth(0.9f),
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        text = {
            LazyVerticalGrid(GridCells.Adaptive(220.dp), Modifier.height(560.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(c.pageCount) { i ->
                    val bmp by produceState<Bitmap?>(null, i) { value = c.thumbnail(i) }
                    Column(Modifier.clickable { if (c.boardMode) c.toggleBoard(); c.goTo(i); onDismiss() }.testTag("thumb_$i"), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(c.source0?.aspect(i) ?: 1.77f).clip(RoundedCornerShape(10.dp))
                                .border(if (i == c.page) 4.dp else 1.dp, if (i == c.page) AB.Accent else Color.LightGray, RoundedCornerShape(10.dp)).background(Color.White),
                            contentAlignment = Alignment.Center,
                        ) { bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) } ?: CircularProgressIndicator(Modifier.size(24.dp)) }
                        Text("${i + 1}", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        },
    )
}

@Composable
private fun GoToDialog(total: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var t by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("الانتقال إلى صفحة (1 – $total)") },
        text = {
            Column {
                OutlinedTextField(t, { s -> t = s.filter { it.isDigit() || it in '٠'..'٩' } }, singleLine = true, modifier = Modifier.testTag("goto_field"))
                Spacer(Modifier.height(10.dp))
                // Large keypad for the board (no keyboard needed).
                for (row in listOf("123", "456", "789", "0")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    for (ch in row) OutlinedButton(onClick = { t += ch }, modifier = Modifier.size(64.dp)) { Text("$ch", fontSize = 22.sp) }
                    if (row == "0") OutlinedButton(onClick = { t = t.dropLast(1) }, modifier = Modifier.height(64.dp)) { Text("حذف") }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val n = t.map { if (it in '٠'..'٩') '0' + (it - '٠') else it }.joinToString("").toIntOrNull()
                if (n != null && n in 1..total) onGo(n)
            }, modifier = Modifier.testTag("goto_ok")) { Text("انتقال") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun CompatDialog(c: PresenterController, onDismiss: () -> Unit, onAttach: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, confirmButton = {
            if (c.lesson?.type == LessonType.PPTX) Button(onClick = onAttach) { Text(if (c.lesson?.renditionPath != null) "استبدال نسخة PDF" else "ربط نسخة PDF مطابقة") }
        }, dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
        title = { Text("تقرير توافق العرض") },
        text = {
            LazyColumn(Modifier.height(460.dp).width(640.dp)) {
                item {
                    Text("يعرض التطبيق ملفات PowerPoint بمحرك داخلي يعمل دون إنترنت. للحصول على شكل مطابق تمامًا: احفظ العرض PDF من PowerPoint على الكمبيوتر (ملف ← حفظ باسم ← PDF) ثم اربطه هنا؛ تبقى كتابتك على كل شريحة كما هي.",
                        style = MaterialTheme.typography.bodyMedium, color = AB.Muted)
                    Spacer(Modifier.height(12.dp))
                    if (c.issues.isEmpty()) Text("لم تُكتشف عناصر غير مدعومة في هذا العرض.", color = AB.Success)
                }
                items(c.issues) { i ->
                    Row(Modifier.padding(vertical = 6.dp)) {
                        Text(when (i.severity) { CompatIssue.Severity.ERROR -> "⛔"; CompatIssue.Severity.WARNING -> "⚠"; else -> "ℹ" }, fontSize = 18.sp)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(i.feature + (i.page?.let { " — الشريحة ${it + 1}" } ?: ""), style = MaterialTheme.typography.titleSmall)
                            Text(i.detail, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun PerfDialog(app: App, c: PresenterController, view: BoardView, onDismiss: () -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(500); tick++ } }
    val rt = Runtime.getRuntime()
    @Suppress("UNUSED_EXPRESSION") tick
    val lat = view.latencyStats()
    AlertDialog(
        onDismissRequest = onDismiss, confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
        title = { Text("قياس الأداء على هذا الجهاز") },
        text = {
            Column(Modifier.width(560.dp)) {
                PerfRow("زمن فتح الملف", "${c.lastOpenMs} مللي ثانية")
                PerfRow("زمن رسم آخر صفحة", "${c.lastRenderMs} مللي ثانية")
                PerfRow("التأخير داخل التطبيق (لمس ← رسم)", lat?.let { "متوسط ${"%.1f".format(it.first)} / أقصى ${it.second} مللي ثانية" } ?: "اكتب على الصفحة لقياسه")
                val pm = view.metrics.snapshot()
                PerfRow("طريقة رسم القلم", if (view.inkPath == BoardView.InkPath.FRONT && view.frontInk != null) "منخفض التأخير" else "عادي محسّن")
                if (pm.points > 0) {
                    PerfRow("معدل نقاط اللمس", "${"%.0f".format(pm.pointsPerSec)} نقطة/ثانية، فجوات: ${pm.gaps}")
                    PerfRow("من اللمسة حتى الرسم (P95)", "${"%.1f".format(pm.drawP95)} ms (متوسط ${"%.1f".format(pm.drawAvg)})")
                    PerfRow("إطارات فائتة أثناء الكتابة", "${pm.droppedFrames} من ${pm.frames + pm.droppedFrames}")
                }
                PerfRow("فتح السبورة البيضاء", if (c.lastBoardOpenMs > 0) "${c.lastBoardOpenMs} مللي ثانية" else "—")
                PerfRow("آخر حفظ تلقائي", "${app.inkStore.lastSaveMs} مللي ثانية (${app.inkStore.saveCount} عملية حفظ)")
                PerfRow("الذاكرة المستخدمة", "${(rt.totalMemory() - rt.freeMemory()) / 1048576} / ${rt.maxMemory() / 1048576} ميجابايت")
                PerfRow("دقة الشاشة", "${view.rootView.width} × ${view.rootView.height}")
                Spacer(Modifier.height(8.dp))
                Text("ملاحظة: التأخير المقاس هنا هو من لحظة استلام اللمسة إلى رسم الإطار داخل التطبيق، ولا يشمل تأخير شاشة اللمس والعرض في الجهاز نفسه.", color = AB.Muted, style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}

@Composable private fun PerfRow(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { Text(k, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); Text(v, style = MaterialTheme.typography.titleSmall) }
}

@Composable
private fun ExportDialog(app: App, c: PresenterController, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var progress by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val f = file
        if (uri != null && f != null) scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } } }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (c.boardMode) "تصدير صفحات السبورة PDF" else "تصدير نسخة من الدرس مع الشرح") },
        text = {
            Column(Modifier.width(560.dp)) {
                Text("يُنشأ ملف PDF جديد يحتوي كل صفحة مع كتابتك عليها (الكتابة محفوظة كخطوط Vector). الملف الأصلي لا يتغير.", color = AB.Muted)
                Spacer(Modifier.height(12.dp))
                progress?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                file?.let { Text("تم: ${it.name}", color = AB.Success, style = MaterialTheme.typography.titleSmall) }
            }
        },
        confirmButton = {
            if (file == null) Button(enabled = progress == null, onClick = {
                // On a whiteboard: its pages; otherwise the lesson's slides.
                val src = c.shownSource ?: return@Button
                val offset = c.shownInkOffset
                val suffix = when { !c.boardMode -> " - مع الشرح.pdf"; c.boardKind == BoardKind.TEMP -> " - صفحة مؤقتة.pdf"; else -> " - السبورة.pdf" }
                c.persistInk(); app.inkStore.flush()
                scope.launch {
                    val name = (c.lesson?.title ?: "درس").replace(Regex("[\\\\/:*?\"<>|]"), "_") + suffix
                    val out = File(app.library.exportDir, name)
                    file = withContext(Dispatchers.IO) {
                        runCatching { Exporter.exportAnnotated(src, c.lessonId, app.inkStore, out, offset) { i, n -> progress = "جارٍ التصدير: صفحة ${i + 1} من $n" } }.getOrNull()
                    }
                    progress = if (file == null) "تعذر التصدير" else null
                }
            }) { Text("تصدير") } else Row {
                Button(onClick = { saver.launch(file!!.name) }) { Text("حفظ في…") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = {
                    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file!!)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "مشاركة"))
                }) { Text("مشاركة") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
    )
}

@Composable
private fun SearchDialog(app: App, c: PresenterController, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PdfTextSearch.Hit>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val file = remember { c.lesson?.let { l -> if (l.type == LessonType.PDF) l.filePath else l.renditionPath }?.let { File(it) } }
    val search = remember(file) { file?.let { PdfTextSearch(ctx, it) } }
    AlertDialog(
        onDismissRequest = onDismiss, confirmButton = {
            Button(enabled = !busy && search != null, onClick = {
                busy = true
                scope.launch { results = withContext(Dispatchers.IO) { runCatching { search!!.search(q) }.getOrDefault(emptyList()) }; busy = false }
            }, modifier = Modifier.testTag("search_go")) { Text("بحث") }
        }, dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
        title = { Text("البحث داخل الملف") },
        text = {
            Column(Modifier.width(600.dp)) {
                OutlinedTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("search_field"))
                if (busy) CircularProgressIndicator(Modifier.padding(12.dp))
                results?.let { r ->
                    Text(if (r.isEmpty()) "لا توجد نتائج (قد يكون الملف صورًا ممسوحة بلا نص)." else "${r.size} نتيجة", color = AB.Muted, modifier = Modifier.padding(vertical = 8.dp))
                    LazyColumn(Modifier.height(360.dp)) {
                        items(r) { h ->
                            Column(Modifier.fillMaxWidth().clickable { c.goTo(h.page); onDismiss() }.padding(vertical = 8.dp).testTag("hit_${h.page}")) {
                                Text("صفحة ${h.page + 1}", style = MaterialTheme.typography.titleSmall, color = AB.Primary)
                                Text(h.snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun SymbolDialog(onDismiss: () -> Unit, onInsert: (String, Float) -> Unit) {
    var text by remember { mutableStateOf("") }
    var size by remember { mutableStateOf(28f) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("رموز رياضية ونص") },
        text = {
            Column(Modifier.width(640.dp)) {
                OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("symbol_field"), textStyle = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(10.dp))
                for (row in SYMBOLS.chunked(12)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 2.dp)) {
                    for (s in row) Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFE8EDF3)).clickable { text += s }, contentAlignment = Alignment.Center) { Text(s, fontSize = 22.sp) }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("الحجم:")
                    for ((n, v) in listOf("صغير" to 20f, "متوسط" to 28f, "كبير" to 42f, "كبير جدًا" to 64f)) FilterChip(size == v, { size = v }, { Text(n) }, Modifier.padding(horizontal = 4.dp))
                }
            }
        },
        confirmButton = { Button(onClick = { onInsert(text, size) }, modifier = Modifier.testTag("symbol_ok")) { Text("إدراج") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun BoardBgDialog(onDismiss: () -> Unit, onPick: (BoardBackground) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
        title = { Text("خلفية السبورة") },
        text = { Column { for (b in BoardBackground.entries) TextButton(onClick = { onPick(b) }) { Text(b.label, style = MaterialTheme.typography.titleMedium) } } },
    )
}

@Suppress("unused") private val keepImports = listOf(PAGE_UNITS, Color.Black.toArgb(), Modifier.fillMaxHeight())
