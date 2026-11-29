package com.alborai.classroom.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.alborai.classroom.BuildConfig
import kotlinx.coroutines.launch
import com.alborai.classroom.ui.theme.AB

@Composable
fun SettingsDialog(app: com.alborai.classroom.App, onDismiss: () -> Unit, onUiScale: (Float) -> Unit, onSelfTest: () -> Unit, onPenTest: () -> Unit = {}) {
    val s = app.settings
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var backupMsg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var staged by remember { mutableStateOf<com.alborai.classroom.data.BackupManager.Staged?>(null) }
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) { busy = true; scope.launch {
            backupMsg = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    app.inkStore.flush()
                    ctx.contentResolver.openOutputStream(uri)!!.use { app.backups.export(app.db, it, BuildConfig.VERSION_NAME) }
                    "✓ تم حفظ النسخة الاحتياطية. احتفظ بها على فلاشة أو كمبيوتر."
                }.getOrElse { "✗ تعذر حفظ النسخة الاحتياطية: ${it.message}" }
            }; busy = false } }
    }
    val restorer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { busy = true; scope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)!!.use { app.backups.stage(it) } }
            }.fold({ staged = it }, { backupMsg = "✗ ${it.message}" }); busy = false } }
    }
    var tick by remember { mutableStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") tick
    fun toggle(block: () -> Unit) { block(); tick++ }
    staged?.let { st ->
        RestoreConfirm(st, onCancel = { st.dir.deleteRecursively(); staged = null }) {
            app.inkStore.flush()
            app.db.close()
            runCatching { app.backups.apply(st) }.onFailure { backupMsg = "✗ ${it.message}" }
            app.restart()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("settings_close")) { Text("تم") } },
        title = { Text("الإعدادات") },
        text = {
            // Dialogs are separate windows: expose test tags here too (UI automation on the board).
            @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
            Column(Modifier.width(640.dp).semantics { testTagsAsResourceId = true }.verticalScroll(rememberScrollState())) {
                Section("فحص الجهاز")
                Text("يقيس سرعة العرض والحفظ واللمس على هذه السبورة ويكتب تقريرًا يمكن إرساله.", color = AB.Muted, style = MaterialTheme.typography.bodySmall)
                Row {
                    androidx.compose.material3.OutlinedButton(onClick = onSelfTest, modifier = Modifier.padding(vertical = 6.dp).testTag("open_selftest")) { Text("تشغيل فحص الجهاز") }
                    Spacer(Modifier.width(10.dp))
                    androidx.compose.material3.OutlinedButton(onClick = onPenTest, modifier = Modifier.padding(vertical = 6.dp).testTag("open_pentest")) { Text("قياس سرعة القلم") }
                }
                Section("الكتابة")
                Item("الرسم منخفض التأخير", if (android.os.Build.VERSION.SDK_INT >= 29) "يظهر الحبر تحت القلم مباشرة دون انتظار إطار الشاشة (Android 10+). أوقفه إن ظهر أي خلل في الرسم." else "غير متاح على إصدار Android هذا (يحتاج Android 10 أو أحدث)",
                    s.lowLatencyInk) { toggle { s.lowLatencyInk = it } }
                Item("توقّع حركة القلم", "يقلل التأخير الظاهري عند الكتابة السريعة (في الرسم العادي)", s.motionPrediction) { toggle { s.motionPrediction = it } }
                Item("الأشكال الذكية افتراضيًا", "تحويل الدائرة والمثلث والخط المرسوم باليد إلى شكل منتظم", s.smartShapes) { toggle { s.smartShapes = it } }
                Item("أكثر من شخص يكتب معًا", "كل إصبع يرسم خطًا مستقلًا (يُلغي التكبير بإصبعين أثناء الكتابة)", s.multiWriter) { toggle { s.multiWriter = it } }
                Item("المسح براحة اليد", "لمسة عريضة تعمل كممحاة (حسب قدرة شاشة اللمس على قياس حجم اللمسة)", s.palmErase) { toggle { s.palmErase = it } }
                Item("تأكيد قبل مسح الصفحة", "", s.confirmClear) { toggle { s.confirmClear = it } }
                Section("العرض")
                Item("تشغيل حركات الظهور بالنقر", "إظهار عناصر الشريحة بالترتيب المحدد في PowerPoint", s.showAnimations) { toggle { s.showAnimations = it } }
                Item("شريط الأدوات على اليسار", "يمكن أيضًا سحب الشريط من مقبضه إلى أي مكان", s.toolbarOnLeft) { toggle { s.toolbarOnLeft = it; s.toolbarX = if (it) 0f else 1f; s.toolbarY = 0.5f } }
                Item("استئناف الحصة تلقائيًا عند فتح التطبيق", "بعد انقطاع الكهرباء أو إعادة تشغيل السبورة", s.autoResume) { toggle { s.autoResume = it } }
                Text("حجم الواجهة", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
                Row(Modifier.padding(vertical = 6.dp)) {
                    for ((n, v) in listOf("عادي" to 1f, "كبير" to 1.2f, "كبير جدًا" to 1.4f)) {
                        FilterChip(s.uiScale == v, { toggle { s.uiScale = v; onUiScale(v) } }, { Text(n) }, Modifier.padding(end = 8.dp))
                    }
                }
                Section("النسخ الاحتياطي")
                Text("كل الدروس والشرح محفوظة على هذا الجهاز فقط. حذف التطبيق أو مسح بياناته يحذفها. احفظ نسخة احتياطية على فلاشة كل أسبوع.",
                    color = AB.Muted, style = MaterialTheme.typography.bodySmall)
                val last = app.backups.lastAutoBackup()
                Text("آخر نسخة تلقائية داخل الجهاز: " + (last?.name?.removePrefix("auto-")?.removeSuffix(".db")?.let { "${it.take(4)}/${it.substring(4, 6)}/${it.takeLast(2)}" } ?: "لا يوجد بعد"),
                    style = MaterialTheme.typography.bodySmall)
                Row(Modifier.padding(vertical = 6.dp)) {
                    androidx.compose.material3.Button(enabled = !busy, onClick = {
                        exporter.launch("البرعي-نسخة-احتياطية-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".zip")
                    }, modifier = Modifier.testTag("backup_export")) { Text("حفظ نسخة احتياطية…") }
                    Spacer(Modifier.width(10.dp))
                    androidx.compose.material3.OutlinedButton(enabled = !busy, onClick = { restorer.launch(arrayOf("application/zip", "application/octet-stream")) },
                        modifier = Modifier.testTag("backup_restore")) { Text("استعادة من نسخة احتياطية…") }
                }
                if (busy) Text("جارٍ العمل…", color = AB.Primary)
                backupMsg?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Section("حول التطبيق")
                Text("Al Borai Smart Classroom — الإصدار ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
                Text("كل البيانات محفوظة على هذا الجهاز فقط. لا يحتاج التطبيق إلى إنترنت أو حساب.", color = AB.Muted, style = MaterialTheme.typography.bodySmall)
                Text("الخطوط المضمنة: Cairo وAmiri وNoto (رخصة SIL OFL).", color = AB.Muted, style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}

@Composable private fun Section(t: String) {
    Text(t, style = MaterialTheme.typography.titleMedium, color = AB.Primary, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
}

@Composable private fun Item(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub.isNotEmpty()) Text(sub, color = AB.Muted, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(12.dp))
        Switch(value, onChange)
    }
}

@Composable
private fun RestoreConfirm(st: com.alborai.classroom.data.BackupManager.Staged, onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("استعادة النسخة الاحتياطية؟") },
        text = { Text("النسخة بتاريخ ${st.created}: ${st.lessons} درس، ${st.inkPages} صفحة بها شرح.\n\n" +
            "ستحل محل المكتبة الحالية بالكامل. تُحفظ المكتبة الحالية تلقائيًا قبل الاستعادة داخل الجهاز. سيُعاد تشغيل التطبيق.") },
        confirmButton = { androidx.compose.material3.Button(onClick = onConfirm, modifier = Modifier.testTag("restore_ok")) { Text("استعادة") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("إلغاء") } },
    )
}
