package com.alborai.classroom.ui.home

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alborai.classroom.App
import com.alborai.classroom.data.Folder
import com.alborai.classroom.data.Lesson
import com.alborai.classroom.data.LessonType
import com.alborai.classroom.data.SessionRow
import com.alborai.classroom.doc.BoardBackground
import com.alborai.classroom.doc.PdfTextSearch
import com.alborai.classroom.ui.theme.AB
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Section(val label: String, val icon: ImageVector) {
    HOME("الرئيسية", Icons.Filled.Home),
    FOLDERS("دروسي ومجلداتي", Icons.Filled.Folder),
    ALL("كل الدروس", Icons.Filled.LibraryBooks),
    PPTX("العروض التقديمية", Icons.Filled.Slideshow),
    PDF("ملفات PDF", Icons.Filled.PictureAsPdf),
    BOARD("السبورات", Icons.Filled.Dashboard),
    FAV("المفضلة", Icons.Filled.Star),
}

val GRADES = listOf("", "الأول الإعدادي", "الثاني الإعدادي", "الثالث الإعدادي", "الأول الثانوي", "الثاني الثانوي", "الثالث الثانوي")

@Composable
fun HomeScreen(
    app: App,
    session: SessionRow?,
    pendingImports: List<Uri>,
    onImportsConsumed: () -> Unit,
    onOpen: (lessonId: Long, page: Int?, step: Int, board: Boolean) -> Unit,
    onSettings: () -> Unit,
    onExit: () -> Unit = {},
) {
    val lessons by app.library.lessons().collectAsState(initial = emptyList())
    val folders by app.library.folders().collectAsState(initial = emptyList())
    var section by remember { mutableStateOf(Section.HOME) }
    var folderId by remember { mutableStateOf<Long?>(null) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<HomeDialog?>(null) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun importAll(uris: List<Uri>) = scope.launch {
        var last: Lesson? = null
        for ((k, u) in uris.withIndex()) {
            busy = "جارٍ نسخ الملف ${k + 1} من ${uris.size} إلى مكتبة الدروس…"
            try {
                val r = app.library.import(u, if (section == Section.FOLDERS) folderId else null)
                last = r.lesson
                withContext(Dispatchers.Default) { app.library.makeThumbnail(r.lesson, app.fonts) }
                if (r.alreadyExisted) snack.showSnackbar("«${r.lesson.title}» موجود بالفعل في المكتبة — تم فتح النسخة المحفوظة مع شرحك.")
            } catch (e: Exception) {
                snack.showSnackbar("تعذر استيراد الملف: ${e.message ?: ""}")
            }
        }
        busy = null
        if (uris.size == 1) last?.let { onOpen(it.id, null, 0, false) }
    }

    LaunchedEffect(pendingImports) { if (pendingImports.isNotEmpty()) { importAll(pendingImports); onImportsConsumed() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) importAll(uris) }
    val openPicker = {
        picker.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.presentationml.presentation", "application/vnd.ms-powerpoint"))
    }

    Row(Modifier.fillMaxSize().background(AB.Bg)) {
        // ---------------- side navigation (on the right in RTL)
        Column(
            Modifier.width(260.dp).fillMaxHeight().background(AB.PrimaryDark).padding(vertical = 18.dp, horizontal = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(AB.Accent), contentAlignment = Alignment.Center) {
                    Text("ب", color = AB.PrimaryDark, style = MaterialTheme.typography.headlineSmall)
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("البرعي", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    Text("Smart Classroom", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(24.dp))
            for (s in Section.entries) {
                val sel = s == section
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (sel) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { section = s; if (s != Section.FOLDERS) folderId = null }
                        .padding(horizontal = 14.dp, vertical = 12.dp).testTag("nav_${s.name}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(s.icon, null, tint = if (sel) AB.Accent else Color.White.copy(alpha = 0.85f), modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(s.label, color = Color.White, style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onSettings() }.padding(14.dp).testTag("settings"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Settings, null, tint = Color.White)
                Spacer(Modifier.width(12.dp))
                Text("الإعدادات", color = Color.White, style = MaterialTheme.typography.titleSmall)
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onExit() }.padding(14.dp).testTag("home_exit"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.ExitToApp, null, tint = Color.White)
                Spacer(Modifier.width(12.dp))
                Text("خروج من التطبيق", color = Color.White, style = MaterialTheme.typography.titleSmall)
            }
        }

        // ---------------- content
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(section.label, style = MaterialTheme.typography.headlineMedium, color = AB.Ink)
                    Spacer(Modifier.weight(1f))
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        placeholder = { Text("ابحث عن درس، صف، وحدة…") },
                        modifier = Modifier.width(420.dp).testTag("search"),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = openPicker, modifier = Modifier.height(52.dp).testTag("open_file"), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Filled.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("فتح ملف")
                    }
                }
                Spacer(Modifier.height(16.dp))

                val q = PdfTextSearch.normalize(query.trim())
                val filtered = lessons.filter { l ->
                    (q.isEmpty() || PdfTextSearch.normalize("${l.title} ${l.grade} ${l.subject} ${l.unit} ${l.originalName ?: ""}").contains(q)) &&
                        when (section) {
                            Section.PPTX -> l.type == LessonType.PPTX
                            Section.PDF -> l.type == LessonType.PDF
                            Section.BOARD -> l.type == LessonType.BOARD
                            Section.FAV -> l.favorite
                            Section.FOLDERS -> q.isNotEmpty() || l.folderId == folderId
                            else -> true
                        }
                }

                val lessonMenu: @Composable (Lesson) -> Unit = { l -> LessonMenu(l, folders, onAction = { a -> dialog = a }, app = app) }

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(250.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (section == Section.HOME && query.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            HomeHeader(app, session, lessons, onOpen, openPicker, onNewBoard = { bg ->
                                scope.launch {
                                    val n = lessons.count { it.type == LessonType.BOARD } + 1
                                    val l = app.library.createBoard("سبورة $n", bg.code, null)
                                    onOpen(l.id, 0, 0, false)
                                }
                            })
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(if (lessons.isEmpty()) "" else "آخر الدروس", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                    if (section == Section.FOLDERS && query.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            FolderHeader(folders, folderId, onEnter = { folderId = it }, onNew = { dialog = HomeDialog.NewFolder(folderId) },
                                onFolderMenu = { f, act -> dialog = if (act == "rename") HomeDialog.RenameFolder(f) else HomeDialog.DeleteFolder(f) })
                        }
                    }
                    val shown = if (section == Section.HOME && query.isEmpty()) filtered.take(12) else filtered
                    items(shown, key = { it.id }) { l ->
                        LessonCard(app, l, onClick = { onOpen(l.id, null, 0, false) }, menu = { lessonMenu(l) })
                    }
                    if (shown.isEmpty() && !(section == Section.HOME && lessons.isEmpty())) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                if (query.isNotEmpty()) "لا توجد دروس تطابق «$query»" else "لا توجد دروس هنا بعد. اضغط «فتح ملف» لإضافة عرض أو PDF.",
                                color = AB.Muted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp),
                            )
                        }
                    }
                }
            }
            busy?.let { msg ->
                Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                    Card(shape = RoundedCornerShape(18.dp)) {
                        Row(Modifier.padding(28.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(); Spacer(Modifier.width(18.dp)); Text(msg, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
        }
    }

    dialog?.let { d -> HomeDialogs(d, app, folders, onDismiss = { dialog = null }, onOpen = onOpen, snack = snack) }
}

@Composable
private fun HomeHeader(
    app: App, session: SessionRow?, lessons: List<Lesson>,
    onOpen: (Long, Int?, Int, Boolean) -> Unit, openPicker: () -> Unit, onNewBoard: (BoardBackground) -> Unit,
) {
    Column {
        val resume = session?.takeIf { it.active }?.let { s -> lessons.firstOrNull { it.id == s.lessonId }?.let { s to it } }
        val last = lessons.firstOrNull { it.lastOpenedAt > 0 }
        if (resume != null) {
            val (s, l) = resume
            Surface(
                color = AB.Primary, shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().clickable { onOpen(l.id, s.page, s.step, s.boardMode) }.testTag("resume"),
            ) {
                Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(AB.Accent), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.PlayArrow, null, tint = AB.PrimaryDark, modifier = Modifier.size(40.dp))
                    }
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text("استئناف الحصة", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                        Text("${l.title} — ${if (s.boardMode) "السبورة الجانبية" else "الشريحة ${s.page + 1}"} · الشرح محفوظ كما تركته",
                            color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        } else if (last != null) {
            Surface(
                color = Color.White, shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFFDCE3EB), RoundedCornerShape(20.dp)).clickable { onOpen(last.id, null, 0, false) }.testTag("open_last"),
            ) {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PlayArrow, null, tint = AB.Primary, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("فتح آخر درس", style = MaterialTheme.typography.titleLarge)
                        Text("${last.title} — من الشريحة ${last.lastPage + 1}", color = AB.Muted)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ActionTile("فتح ملف", "PowerPoint أو PDF من الجهاز أو الفلاشة", Icons.Filled.FolderOpen, AB.Primary, Modifier.weight(1f).testTag("tile_open")) { openPicker() }
            ActionTile("سبورة بيضاء", "صفحات فارغة للشرح الحر", Icons.Filled.Draw, AB.Success, Modifier.weight(1f).testTag("tile_board")) { onNewBoard(BoardBackground.WHITE) }
            ActionTile("سبورة رياضيات", "مستوى إحداثي ومربعات", Icons.Filled.GridOn, Color(0xFF6A1B9A), Modifier.weight(1f).testTag("tile_math")) { onNewBoard(BoardBackground.AXES) }
        }
        if (lessons.isEmpty()) {
            Spacer(Modifier.height(30.dp))
            Text("مرحبًا بك! ابدأ بفتح ملف درس. يُنسخ الملف إلى مكتبة التطبيق ولا يتغير الأصل أبدًا، ويُحفظ شرحك تلقائيًا على كل شريحة.",
                color = AB.Muted, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun ActionTile(title: String, sub: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(color = Color.White, shape = RoundedCornerShape(20.dp), shadowElevation = 2.dp, modifier = modifier.clickable(onClick = onClick)) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = color, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column { Text(title, style = MaterialTheme.typography.titleMedium); Text(sub, color = AB.Muted, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun FolderHeader(folders: List<Folder>, current: Long?, onEnter: (Long?) -> Unit, onNew: () -> Unit, onFolderMenu: (Folder, String) -> Unit) {
    Column {
        // Breadcrumb
        val path = ArrayList<Folder>()
        var c = folders.firstOrNull { it.id == current }
        while (c != null) { path.add(0, c); c = folders.firstOrNull { it.id == c!!.parentId } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (current != null) IconButton(onClick = { onEnter(path.getOrNull(path.size - 2)?.id) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
            TextButton(onClick = { onEnter(null) }) { Text("دروسي") }
            for (f in path) { Text("›", color = AB.Muted); TextButton(onClick = { onEnter(f.id) }) { Text(f.name) } }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onNew, modifier = Modifier.testTag("new_folder")) { Icon(Icons.Filled.CreateNewFolder, null); Spacer(Modifier.width(6.dp)); Text("مجلد جديد") }
        }
        val children = folders.filter { it.parentId == current }
        if (children.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (f in children) {
                    var menu by remember { mutableStateOf(false) }
                    Surface(shape = RoundedCornerShape(14.dp), color = Color.White, shadowElevation = 1.dp, modifier = Modifier.clickable { onEnter(f.id) }) {
                        Row(Modifier.padding(start = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Folder, null, tint = AB.Accent)
                            Spacer(Modifier.width(8.dp))
                            Text(f.name, style = MaterialTheme.typography.titleSmall)
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "خيارات المجلد") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(text = { Text("إعادة تسمية") }, onClick = { menu = false; onFolderMenu(f, "rename") })
                                    DropdownMenuItem(text = { Text("حذف المجلد (يبقى محتواه)") }, onClick = { menu = false; onFolderMenu(f, "delete") })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LessonCard(app: App, l: Lesson, onClick: () -> Unit, menu: @Composable () -> Unit) {
    val thumb by produceState<android.graphics.Bitmap?>(null, l.id, l.lastOpenedAt) {
        value = withContext(Dispatchers.IO) {
            File(app.filesDir, "thumbs/${l.id}.jpg").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        }
    }
    Card(
        onClick = onClick, shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp),
        modifier = Modifier.testTag("lesson_${l.title}"),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color(0xFFE8EDF3)), contentAlignment = Alignment.Center) {
            val t = thumb
            if (t != null) Image(t.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(iconFor(l.type), null, tint = AB.Primary.copy(alpha = 0.5f), modifier = Modifier.size(56.dp))
            Surface(color = colorFor(l.type), shape = RoundedCornerShape(8.dp), modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Text(typeLabel(l.type), color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
            }
            if (l.favorite) Icon(Icons.Filled.Star, null, tint = AB.Accent, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(l.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOf(l.grade, l.unit).filter { it.isNotBlank() }.joinToString(" · ")
                Text(meta.ifEmpty { if (l.pageCount > 0) "${l.pageCount} صفحة" else "—" }, color = AB.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            menu()
        }
    }
}

fun iconFor(t: String) = when (t) { LessonType.PDF -> Icons.Filled.PictureAsPdf; LessonType.BOARD -> Icons.Filled.Dashboard; else -> Icons.Filled.Slideshow }
fun colorFor(t: String) = when (t) { LessonType.PDF -> Color(0xFFC62828); LessonType.BOARD -> Color(0xFF2E7D32); else -> Color(0xFFD35400) }
fun typeLabel(t: String) = when (t) { LessonType.PDF -> "PDF"; LessonType.BOARD -> "سبورة"; else -> "PowerPoint" }

sealed class HomeDialog {
    data class Rename(val l: Lesson) : HomeDialog()
    data class Details(val l: Lesson) : HomeDialog()
    data class Move(val l: Lesson) : HomeDialog()
    data class Duplicate(val l: Lesson) : HomeDialog()
    data class Delete(val l: Lesson) : HomeDialog()
    data class NewFolder(val parent: Long?) : HomeDialog()
    data class RenameFolder(val f: Folder) : HomeDialog()
    data class DeleteFolder(val f: Folder) : HomeDialog()
}

@Composable
private fun LessonMenu(l: Lesson, @Suppress("UNUSED_PARAMETER") folders: List<Folder>, onAction: (HomeDialog) -> Unit, app: App) {
    var open by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("menu_${l.title}")) { Icon(Icons.Filled.MoreVert, "خيارات") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                text = { Text(if (l.favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة") },
                leadingIcon = { Icon(if (l.favorite) Icons.Filled.StarBorder else Icons.Filled.Star, null) },
                onClick = { open = false; scope.launch { app.library.update(l.copy(favorite = !l.favorite)) } },
            )
            DropdownMenuItem(text = { Text("إعادة تسمية") }, onClick = { open = false; onAction(HomeDialog.Rename(l)) })
            DropdownMenuItem(text = { Text("الصف والمادة والوحدة") }, onClick = { open = false; onAction(HomeDialog.Details(l)) })
            DropdownMenuItem(text = { Text("نقل إلى مجلد") }, onClick = { open = false; onAction(HomeDialog.Move(l)) })
            DropdownMenuItem(text = { Text("إنشاء نسخة من الدرس (مع الشرح)") }, onClick = { open = false; onAction(HomeDialog.Duplicate(l)) })
            HorizontalDivider()
            DropdownMenuItem(text = { Text("حذف من المكتبة", color = AB.Danger) }, onClick = { open = false; onAction(HomeDialog.Delete(l)) })
        }
    }
}

@Composable
private fun HomeDialogs(d: HomeDialog, app: App, folders: List<Folder>, onDismiss: () -> Unit, onOpen: (Long, Int?, Int, Boolean) -> Unit, snack: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    when (d) {
        is HomeDialog.Rename -> TextPrompt("إعادة تسمية الدرس", d.l.title, onDismiss) { t -> scope.launch { app.library.update(d.l.copy(title = t)) }; onDismiss() }
        is HomeDialog.Duplicate -> TextPrompt("اسم النسخة الجديدة", "${d.l.title} — بعد الشرح", onDismiss) { t ->
            scope.launch { val c = app.library.duplicate(d.l, t); snack.showSnackbar("تم إنشاء «${c.title}» ويحتوي على نفس الشرح.") }; onDismiss()
        }
        is HomeDialog.NewFolder -> TextPrompt("مجلد جديد", "", onDismiss) { t -> scope.launch { app.library.createFolder(t, d.parent) }; onDismiss() }
        is HomeDialog.RenameFolder -> TextPrompt("إعادة تسمية المجلد", d.f.name, onDismiss) { t -> scope.launch { app.library.renameFolder(d.f, t) }; onDismiss() }
        is HomeDialog.DeleteFolder -> ConfirmDialog("حذف المجلد «${d.f.name}»؟", "الدروس والمجلدات التي بداخله لن تُحذف، بل تنتقل إلى المستوى الأعلى.", "حذف المجلد", onDismiss) {
            scope.launch { app.library.deleteFolder(d.f) }; onDismiss()
        }
        is HomeDialog.Delete -> ConfirmDialog("حذف «${d.l.title}» من المكتبة؟", "سيتم حذف نسخة التطبيق وكل الشرح المحفوظ عليها. ملفك الأصلي على الجهاز أو الفلاشة لن يتأثر.", "حذف", onDismiss) {
            scope.launch { app.library.delete(d.l) }; onDismiss()
        }
        is HomeDialog.Move -> AlertDialog(
            onDismissRequest = onDismiss, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
            title = { Text("نقل «${d.l.title}» إلى") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FolderRow("دروسي (بدون مجلد)", 0) { scope.launch { app.db.lessons().move(d.l.id, null) }; onDismiss() }
                    fun walk(parent: Long?, depth: Int): List<Pair<Folder, Int>> = folders.filter { it.parentId == parent }.flatMap { listOf(it to depth) + walk(it.id, depth + 1) }
                    for ((f, depth) in walk(null, 1)) FolderRow(f.name, depth) { scope.launch { app.db.lessons().move(d.l.id, f.id) }; onDismiss() }
                    if (folders.isEmpty()) Text("لا توجد مجلدات بعد. أنشئ مجلدًا من «دروسي ومجلداتي».", color = AB.Muted)
                }
            },
        )
        is HomeDialog.Details -> DetailsDialog(d.l, onDismiss) { u -> scope.launch { app.library.update(u) }; onDismiss() }
    }
}

@Composable
private fun FolderRow(name: String, depth: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = (depth * 18).dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Folder, null, tint = AB.Accent); Spacer(Modifier.width(10.dp)); Text(name)
    }
}

@Composable
fun TextPrompt(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(t, { t = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("prompt_field")) },
        confirmButton = { Button(onClick = { if (t.isNotBlank()) onOk(t.trim()) }, modifier = Modifier.testTag("prompt_ok")) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
fun ConfirmDialog(title: String, body: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { Button(onClick = onOk, colors = ButtonDefaults.buttonColors(containerColor = AB.Danger), modifier = Modifier.testTag("confirm_ok")) { Text(ok) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun DetailsDialog(l: Lesson, onDismiss: () -> Unit, onSave: (Lesson) -> Unit) {
    var grade by remember { mutableStateOf(l.grade) }
    var subject by remember { mutableStateOf(l.subject) }
    var unit by remember { mutableStateOf(l.unit) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("بيانات الدرس") },
        text = {
            Column {
                Text("الصف الدراسي", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (g in GRADES.drop(1).take(3)) FilterChip(grade == g, { grade = if (grade == g) "" else g }, { Text(g) })
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (g in GRADES.drop(4)) FilterChip(grade == g, { grade = if (grade == g) "" else g }, { Text(g) })
                }
                OutlinedTextField(subject, { subject = it }, label = { Text("المادة / الفرع (جبر، هندسة، تفاضل…)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(unit, { unit = it }, label = { Text("الوحدة / الدرس") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { onSave(l.copy(grade = grade, subject = subject.trim(), unit = unit.trim())) }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Suppress("unused") private val unusedWeight = FontWeight.Bold
