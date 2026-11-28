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
import androidx.compose.ui.unit.dp
import com.alborai.classroom.BuildConfig
import com.alborai.classroom.Settings
import com.alborai.classroom.ui.theme.AB

@Composable
fun SettingsDialog(s: Settings, onDismiss: () -> Unit, onUiScale: (Float) -> Unit) {
    var tick by remember { mutableStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") tick
    fun toggle(block: () -> Unit) { block(); tick++ }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("settings_close")) { Text("تم") } },
        title = { Text("الإعدادات") },
        text = {
            Column(Modifier.width(640.dp).verticalScroll(rememberScrollState())) {
                Section("الكتابة")
                Item("توقّع حركة القلم", "يقلل التأخير الظاهري عند الكتابة السريعة", s.motionPrediction) { toggle { s.motionPrediction = it } }
                Item("الأشكال الذكية افتراضيًا", "تحويل الدائرة والمثلث والخط المرسوم باليد إلى شكل منتظم", s.smartShapes) { toggle { s.smartShapes = it } }
                Item("أكثر من شخص يكتب معًا", "كل إصبع يرسم خطًا مستقلًا (يُلغي التكبير بإصبعين أثناء الكتابة)", s.multiWriter) { toggle { s.multiWriter = it } }
                Item("المسح براحة اليد", "لمسة عريضة تعمل كممحاة (حسب قدرة شاشة اللمس على قياس حجم اللمسة)", s.palmErase) { toggle { s.palmErase = it } }
                Item("تأكيد قبل مسح الصفحة", "", s.confirmClear) { toggle { s.confirmClear = it } }
                Section("العرض")
                Item("تشغيل حركات الظهور بالنقر", "إظهار عناصر الشريحة بالترتيب المحدد في PowerPoint", s.showAnimations) { toggle { s.showAnimations = it } }
                Item("شريط الأدوات على اليسار", "", s.toolbarOnLeft) { toggle { s.toolbarOnLeft = it } }
                Item("استئناف الحصة تلقائيًا عند فتح التطبيق", "بعد انقطاع الكهرباء أو إعادة تشغيل السبورة", s.autoResume) { toggle { s.autoResume = it } }
                Text("حجم الواجهة", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
                Row(Modifier.padding(vertical = 6.dp)) {
                    for ((n, v) in listOf("عادي" to 1f, "كبير" to 1.2f, "كبير جدًا" to 1.4f)) {
                        FilterChip(s.uiScale == v, { toggle { s.uiScale = v; onUiScale(v) } }, { Text(n) }, Modifier.padding(end = 8.dp))
                    }
                }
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
