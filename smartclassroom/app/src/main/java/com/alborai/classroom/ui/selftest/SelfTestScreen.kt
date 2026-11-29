package com.alborai.classroom.ui.selftest

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.alborai.classroom.App
import com.alborai.classroom.ui.theme.AB
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Measures what the board's touch frame really delivers. */
@SuppressLint("ViewConstructor")
class TouchProbeView(context: Context, private val onUpdate: (List<String>) -> Unit) : View(context) {
    companion object { const val DESCRIPTION = "مساحة اختبار القلم واللمس" }
    private val density = resources.displayMetrics.density
    private val paths = ArrayList<Pair<Path, Int>>()
    private val live = HashMap<Int, Path>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4 * density; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val colors = intArrayOf(Color.rgb(26, 35, 126), Color.rgb(198, 40, 40), Color.rgb(46, 125, 50), Color.rgb(239, 108, 0), Color.rgb(106, 27, 154))

    private var samples = 0L; private var firstT = 0L; private var lastT = 0L
    private var maxPointers = 0
    private val tools = HashSet<String>()
    private var pMin = Float.MAX_VALUE; private var pMax = -Float.MAX_VALUE
    private var majorMin = Float.MAX_VALUE; private var majorMax = 0f
    private var lastEvent = 0L
    private val lat = ArrayList<Long>()
    private var maxGapMs = 0L
    private var prevSampleT = 0L

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) requestUnbufferedDispatch(e)
        maxPointers = max(maxPointers, e.pointerCount)
        for (i in 0 until e.pointerCount) {
            tools += when (e.getToolType(i)) { MotionEvent.TOOL_TYPE_STYLUS -> "قلم (stylus)"; MotionEvent.TOOL_TYPE_ERASER -> "ممحاة القلم"; MotionEvent.TOOL_TYPE_FINGER -> "إصبع"; MotionEvent.TOOL_TYPE_MOUSE -> "فأرة"; else -> "غير معروف" }
            pMin = min(pMin, e.getPressure(i)); pMax = max(pMax, e.getPressure(i))
            majorMin = min(majorMin, e.getTouchMajor(i)); majorMax = max(majorMax, e.getTouchMajor(i))
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                live[e.getPointerId(i)] = Path().apply { moveTo(e.getX(i), e.getY(i)) }
                if (firstT == 0L) firstT = e.eventTime
                prevSampleT = e.eventTime
            }
            MotionEvent.ACTION_MOVE -> {
                for (h in 0 until e.historySize) { tick(e.getHistoricalEventTime(h)); for (i in 0 until e.pointerCount) live[e.getPointerId(i)]?.lineTo(e.getHistoricalX(i, h), e.getHistoricalY(i, h)) }
                tick(e.eventTime)
                for (i in 0 until e.pointerCount) live[e.getPointerId(i)]?.lineTo(e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                live.remove(e.getPointerId(e.actionIndex))?.let { paths += it to colors[paths.size % colors.size] }
                publish()
            }
            MotionEvent.ACTION_CANCEL -> live.clear()
        }
        lastEvent = e.eventTime
        invalidate()
        return true
    }

    private fun tick(t: Long) {
        samples++; lastT = t
        if (prevSampleT != 0L) maxGapMs = max(maxGapMs, t - prevSampleT)
        prevSampleT = t
    }

    override fun onDraw(c: Canvas) {
        if (lastEvent != 0L) { val d = SystemClock.uptimeMillis() - lastEvent; if (d in 0..1000) lat += d; lastEvent = 0L }
        c.drawColor(Color.WHITE)
        for ((p, col) in paths) { paint.color = col; c.drawPath(p, paint) }
        paint.color = Color.BLACK
        for (p in live.values) c.drawPath(p, paint)
    }

    fun clear() { paths.clear(); live.clear(); samples = 0; firstT = 0; lastT = 0; maxPointers = 0; tools.clear(); pMin = Float.MAX_VALUE; pMax = -Float.MAX_VALUE; majorMin = Float.MAX_VALUE; majorMax = 0f; lat.clear(); maxGapMs = 0; invalidate(); onUpdate(emptyList()) }

    private fun publish() {
        val secs = (lastT - firstT) / 1000.0
        val rate = if (secs > 0.2) samples / secs else 0.0
        val out = ArrayList<String>()
        out += "معدل نقاط اللمس: ${"%.0f".format(rate)} نقطة/ثانية (${samples} نقطة في ${"%.1f".format(secs)} ث)؛ أطول فجوة بين نقطتين ${maxGapMs} ms"
        out += "أقصى عدد لمسات في وقت واحد: $maxPointers"
        out += "نوع أداة الإدخال كما تبلغ عنها الشاشة: ${tools.joinToString("، ")}"
        out += if (pMax - pMin > 0.05f) "الضغط: متغير (${"%.2f".format(pMin)}–${"%.2f".format(pMax)}) — الشاشة تدعم حساسية الضغط" else "الضغط: ثابت (${"%.2f".format(pMax)}) — لا تدعم الشاشة حساسية الضغط"
        out += "حجم اللمسة: ${"%.0f".format(majorMin / density)}–${"%.0f".format(majorMax / density)} dp" +
            if (majorMax / density > 48) " — اللمسة العريضة تُقاس: يمكن تفعيل «المسح براحة اليد»" else " — لم تُقس لمسة عريضة (جرّب وضع راحة اليد)؛ «المسح براحة اليد» قد لا يعمل"
        if (lat.isNotEmpty()) out += "التأخير داخل التطبيق (لمس ← رسم): متوسط ${"%.1f".format(lat.average())} ms، أقصى ${lat.max()} ms (${lat.size} إطار) — لا يشمل تأخير شاشة اللمس نفسها"
        onUpdate(out)
    }
}

@Composable
fun SelfTestScreen(app: App, autoRun: Boolean, onClose: () -> Unit, onPenTest: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var checks by remember { mutableStateOf<List<SelfTest.Check>>(emptyList()) }
    var touch by remember { mutableStateOf<List<String>>(emptyList()) }
    var saved by remember { mutableStateOf<String?>(null) }
    val probe = remember { TouchProbeView(ctx) { touch = it }.apply { contentDescription = TouchProbeView.DESCRIPTION } }

    fun start() {
        running = true; checks = emptyList()
        scope.launch {
            checks = withContext(Dispatchers.IO) { SelfTest.run(app) { progress = it } }
            running = false
            // Keep a copy inside the app too.
            withContext(Dispatchers.IO) { runCatching { File(app.library.exportDir, "device-check.md").writeText(SelfTest.report(checks, touch)) } }
        }
    }
    LaunchedEffect(autoRun) { if (autoRun) { delay(500); start() } }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            saved = runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(SelfTest.report(checks, touch).toByteArray()) }; "✓ تم حفظ التقرير" }.getOrElse { "✗ ${it.message}" }
        }
    }

    Row(Modifier.fillMaxSize().background(AB.Bg).padding(24.dp)) {
        Column(Modifier.weight(1.1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("فحص الجهاز", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose, modifier = Modifier.testTag("selftest_close")) { Text("إغلاق") }
            }
            Text("يقيس هذا الفحص على السبورة نفسها: سرعة عرض الشرائح وPDF، الحفظ الدائم، الذاكرة، والنسخ الاحتياطي. لا يغيّر دروسك.", color = AB.Muted)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { start() }, enabled = !running, modifier = Modifier.testTag("selftest_run")) { Text(if (checks.isEmpty()) "بدء الفحص" else "إعادة الفحص") }
                OutlinedButton(enabled = checks.isNotEmpty(), onClick = { saver.launch("فحص-السبورة.md") }) { Text("حفظ التقرير…") }
                OutlinedButton(enabled = checks.isNotEmpty(), onClick = {
                    val f = File(app.library.exportDir, "device-check.md").apply { writeText(SelfTest.report(checks, touch)) }
                    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "مشاركة التقرير"))
                }) { Text("مشاركة") }
                if (running) { CircularProgressIndicator(Modifier.padding(start = 8.dp)); Text(progress, color = AB.Primary) }
            }
            saved?.let { Text(it, color = AB.Success) }
            if (checks.isNotEmpty()) {
                val f = checks.count { it.status == SelfTest.Status.FAIL }; val w = checks.count { it.status == SelfTest.Status.WARN }
                // The verdict sits above the details so it is visible without scrolling.
                Text(if (f > 0) "النتيجة: $f فحص فشل — أرسل التقرير قبل الاعتماد على التطبيق في الحصة." else if (w > 0) "النتيجة: يعمل، مع $w ملاحظة." else "النتيجة: كل الفحوص ناجحة.",
                    style = MaterialTheme.typography.titleMedium, color = if (f > 0) AB.Danger else AB.Success, modifier = Modifier.padding(top = 8.dp).testTag("selftest_verdict"))
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("selftest_results")) {
                items(checks) { c ->
                    Surface(color = androidx.compose.ui.graphics.Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(Modifier.padding(14.dp)) {
                            Text(c.status.mark, style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.width(10.dp))
                            Column { Text(c.name, style = MaterialTheme.typography.titleSmall); Text(c.detail, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text("اختبار القلم واللمس", style = MaterialTheme.typography.titleLarge)
            Text("١) اكتب بالقلم بسرعة ٥ ثوانٍ  ٢) ارسم بإصبعين معًا  ٣) ضع راحة يدك على المساحة  ٤) اكتب بقلمين إن وجدا", color = AB.Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().weight(1f).border(2.dp, AB.Primary, RoundedCornerShape(12.dp))) {
                AndroidView({ probe }, Modifier.fillMaxSize().padding(2.dp).testTag("touch_probe"))
            }
            Row {
                TextButton(onClick = { probe.clear() }) { Text("مسح ومحاولة جديدة") }
                OutlinedButton(onClick = onPenTest, modifier = Modifier.testTag("open_pentest2")) { Text("قياس سرعة القلم بالتفصيل (قبل/بعد)") }
            }
            for (t in touch) Text("• $t", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
