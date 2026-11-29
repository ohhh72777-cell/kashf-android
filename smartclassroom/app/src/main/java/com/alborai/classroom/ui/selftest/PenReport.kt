package com.alborai.classroom.ui.selftest

import com.alborai.classroom.ui.board.BoardView
import com.alborai.classroom.ui.board.PenMetrics

/** Text of the pen-speed measurement (screen + saved report). Pure: unit-tested on the JVM. */
object PenReport {
    fun modeName(m: BoardView.InkPath) = when (m) {
        BoardView.InkPath.COMPAT_011 -> "طريقة 0.1.1 (قبل التحسين)"
        BoardView.InkPath.OPTIMIZED -> "الرسم العادي المحسّن (0.1.2)"
        BoardView.InkPath.FRONT -> "الرسم منخفض التأخير (0.1.2)"
    }

    private fun f(x: Double, d: Int = 1) = if (x.isNaN()) "—" else "%.${d}f".format(x)

    fun lines(s: PenMetrics.Snapshot, mode: BoardView.InkPath): List<String> = listOf(
        "خطوط: ${s.strokes}، نقاط: ${s.points}",
        "معدل نقاط اللمس: ${f(s.pointsPerSec, 0)} نقطة/ثانية",
        "الزمن بين نقطتين: الوسيط ${f(s.intervalMedian)} ms، P95 ${f(s.intervalP95)} ms، الأقصى ${f(s.intervalMax, 0)} ms، فجوات (> 3× الوسيط): ${s.gaps}",
        "وصول اللمسة إلى التطبيق: متوسط ${f(s.deliveryAvg)} ms، P95 ${f(s.deliveryP95)} ms، أقصى ${f(s.deliveryMax, 0)} ms",
        (if (mode == BoardView.InkPath.FRONT) "من اللمسة حتى تسليم الحبر للشاشة: " else "من اللمسة حتى رسم الإطار: ") +
            "متوسط ${f(s.drawAvg)} ms، P95 ${f(s.drawP95)} ms، أقصى ${f(s.drawMax, 0)} ms (${s.drawSamples} قياس)",
        "إطارات أثناء الكتابة: ${s.frames}، فائتة: ${s.droppedFrames} (${f(s.droppedPct)}%)، أطول فجوة ${f(s.maxFrameGapMs, 0)} ms",
    )

    /** Where the delay comes from, judged from the numbers only. */
    fun diagnosis(results: Map<BoardView.InkPath, PenMetrics.Snapshot>, vsyncMs: Double): List<String> {
        val out = ArrayList<String>()
        val any = results.values.filter { it.points >= 50 }
        if (any.isEmpty()) return listOf("اكتب في كل وضع 15 ثانية على الأقل (50 نقطة أو أكثر) لتظهر النتيجة.")
        val rate = any.map { it.pointsPerSec }.filter { !it.isNaN() }.average()
        val p95Gap = any.map { it.intervalP95 }.filter { !it.isNaN() }.average()
        val gaps = any.sumOf { it.gaps }; val pts = any.sumOf { it.points }
        val delivery = any.map { it.deliveryP95 }.filter { !it.isNaN() }.average()
        if (!rate.isNaN()) out += when {
            rate < 90 -> "شاشة اللمس ترسل ${f(rate, 0)} نقطة/ثانية فقط: الحبر يتقدم بخطوات كل ~${f(1000 / rate, 0)} ms مهما كانت سرعة التطبيق. هذا حدّ شاشة اللمس (Touch Frame) نفسها."
            rate < 150 -> "شاشة اللمس ترسل ${f(rate, 0)} نقطة/ثانية (متوسط): مقبول للكتابة، ويضيف حتى ~${f(1000 / rate, 0)} ms بين النقاط."
            else -> "شاشة اللمس ترسل ${f(rate, 0)} نقطة/ثانية: معدل جيد."
        }
        if (pts > 0 && gaps * 100.0 / pts > 1.0) out += "فجوات غير منتظمة في نقاط اللمس ($gaps فجوة، P95 للزمن بين النقاط ${f(p95Gap)} ms): الشاشة تتوقف أحيانًا عن إرسال النقاط — مصدرها شاشة اللمس أو تعريفها، وليس الرسم."
        if (!delivery.isNaN()) out += if (delivery > 8) "Android يسلّم اللمسة للتطبيق بعد ${f(delivery)} ms (P95): تأخير في نظام السبورة نفسه قبل التطبيق."
            else "Android يسلّم اللمسة للتطبيق خلال ${f(delivery)} ms (P95): لا تأخير يُذكر هنا."
        val old = results[BoardView.InkPath.COMPAT_011]?.takeIf { it.drawSamples >= 20 }
        val opt = results[BoardView.InkPath.OPTIMIZED]?.takeIf { it.drawSamples >= 20 }
        val fr = results[BoardView.InkPath.FRONT]?.takeIf { it.drawSamples >= 20 }
        if (old != null && opt != null) out += "عمل التطبيق للرسم (P95): ${f(old.drawP95)} ms في 0.1.1 ← ${f(opt.drawP95)} ms بعد التحسين."
        for ((m, s) in results) if (s.frames > 20 && s.droppedPct > 5) out += "${modeName(m)}: ${f(s.droppedPct)}% من الإطارات فاتت أثناء الكتابة (التطبيق أو السبورة مشغولان)."
        if (fr != null) out += "في الوضع منخفض التأخير يُسلَّم الحبر للشاشة بعد ${f(fr.drawP95)} ms (P95) دون انتظار طابور الإطارات؛ في الأوضاع الأخرى ينتظر الإطار عادةً إطارًا أو اثنين إضافيين (~${f(vsyncMs, 0)}–${f(2 * vsyncMs, 0)} ms) قبل الظهور، وهذا لا يمكن قياسه من داخل التطبيق."
        out += "ما لا يقيسه التطبيق: زمن اكتشاف شاشة اللمس للقلم قبل وصوله إلى Android، وزمن إظهار الشاشة. للقياس الكامل صوّر الكتابة بفيديو بطيء (240 إطار/ثانية) وعُدّ الإطارات بين رأس القلم ونهاية الحبر."
        return out
    }

    fun markdown(results: Map<BoardView.InkPath, PenMetrics.Snapshot>, vsyncMs: Double, device: String): String = buildString {
        appendLine("# قياس سرعة القلم — Al Borai Smart Classroom")
        appendLine(); appendLine("الجهاز: $device · معدل تحديث الشاشة: ${f(1000 / vsyncMs, 0)} Hz"); appendLine()
        for ((m, s) in results) { appendLine("## ${modeName(m)}"); for (l in lines(s, m)) appendLine("- $l"); appendLine() }
        appendLine("## التشخيص"); for (l in diagnosis(results, vsyncMs)) appendLine("- $l")
    }
}
