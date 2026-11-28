package com.alborai.classroom.doc.pptx

import com.alborai.classroom.doc.CompatIssue
import com.alborai.classroom.doc.UnsupportedFileException
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** Parsed structure of one slide and the parts it inherits from. */
class SlideInfo(
    val index: Int,
    val path: String,
    val xml: XNode,
    val layoutPath: String?,
    val layout: XNode?,
    val masterPath: String?,
    val master: XNode?,
    val theme: PptxTheme,
    val colors: ColorResolver,
    /** cNvPr id -> click step at which the shape appears (entrance) */
    val appearStep: Map<String, Int>,
    /** cNvPr id -> click step at which the shape disappears (exit) */
    val exitStep: Map<String, Int>,
    val steps: Int,
    val notes: String?,
)

class PptxDocument(file: File) {
    val pkg: OpcPackage
    val slideCx: Long
    val slideCy: Long
    val slides = ArrayList<SlideInfo>()
    val issues = ArrayList<CompatIssue>()
    val defaultTextStyle: XNode?
    private val themes = HashMap<String, PptxTheme>()
    var hiddenSlides = 0; private set

    init {
        checkSignature(file)
        val zip = try { ZipFile(file) } catch (e: ZipException) {
            throw UnsupportedFileException("الملف تالف أو ليس عرض PowerPoint حديثًا", "افتح الملف في PowerPoint على الكمبيوتر واحفظه بصيغة PPTX أو PDF.")
        }
        pkg = OpcPackage(zip)
        val presPath = findPresentationPart()
        val pres = pkg.xml(presPath) ?: run {
            pkg.close()
            throw UnsupportedFileException("لم أجد محتوى العرض داخل الملف", "احفظ الملف من PowerPoint مرة أخرى بصيغة PPTX.")
        }
        val sz = pres.child("sldSz")
        var cx = sz?.long("cx") ?: 12192000L
        var cy = sz?.long("cy") ?: 6858000L
        if (cx <= 0 || cy <= 0 || cx > 51206400L * 10 || cy > 51206400L * 10) { cx = 12192000L; cy = 6858000L
            issues += CompatIssue(null, "مقاس الشرائح", "مقاس الشرائح في الملف غير صالح؛ عُرضت بمقاس 16:9.", CompatIssue.Severity.WARNING) }
        // Aspect ratios outside 1:4..4:1 are never real slides; clamp so a page bitmap stays bounded.
        val ratio = cx.toDouble() / cy
        if (ratio > 4.0) cy = cx / 4 else if (ratio < 0.25) cy = cx * 4
        slideCx = cx; slideCy = cy
        defaultTextStyle = pres.child("defaultTextStyle")
        val rels = pkg.rels(presPath)
        val ids = pres.child("sldIdLst")?.all("sldId") ?: emptyList()
        if (ids.size > MAX_SLIDES) issues += CompatIssue(null, "عدد الشرائح", "الملف يذكر ${ids.size} شريحة؛ تُعرض أول $MAX_SLIDES فقط.", CompatIssue.Severity.WARNING)
        for (sid in ids.take(MAX_SLIDES)) {
            val rel = rels[sid.attr("r:id")] ?: continue
            val sx = pkg.xml(rel.target)
            if (sx == null) {
                issues += CompatIssue(slides.size, "شريحة تالفة", "تعذرت قراءة ${rel.target}", CompatIssue.Severity.ERROR)
                continue
            }
            if (sx.attr("show") == "0") { hiddenSlides++; continue }
            slides += loadSlide(slides.size, rel.target, sx)
        }
        if (hiddenSlides > 0) issues += CompatIssue(null, "شرائح مخفية", "$hiddenSlides شريحة مخفية في PowerPoint لن تظهر في العرض (مثل PowerPoint).", CompatIssue.Severity.INFO)
        if (slides.isEmpty()) {
            pkg.close()
            throw UnsupportedFileException("العرض لا يحتوي على شرائح قابلة للعرض", "تأكد أن الملف ليس فارغًا وأن الشرائح غير مخفية.")
        }
        scanCompatibility()
        if (pkg.refusedParts.isNotEmpty()) issues += CompatIssue(null, "أجزاء مرفوضة لأسباب أمان",
            "${pkg.refusedParts.size} جزء من الملف تجاوز حدود الأمان (حجم أو تعقيد غير طبيعي) ولم يُقرأ.", CompatIssue.Severity.WARNING)
    }

    companion object {
        const val MAX_SLIDES = 2000
        /** Elements drawn per slide; real slides have a few hundred at most. */
        const val MAX_ELEMENTS_PER_SLIDE = 20_000
    }

    private fun checkSignature(file: File) {
        val head = ByteArray(8)
        RandomAccessFile(file, "r").use { it.read(head) }
        // OLE2 compound file: either legacy .ppt or an encrypted (password protected) .pptx.
        if (head[0] == 0xD0.toByte() && head[1] == 0xCF.toByte() && head[2] == 0x11.toByte() && head[3] == 0xE0.toByte()) {
            throw UnsupportedFileException(
                "هذا عرض بصيغة PowerPoint القديمة (PPT 97-2003) أو ملف محمي بكلمة مرور",
                "افتحه في PowerPoint على الكمبيوتر ثم: ملف ← حفظ باسم ← اختر صيغة PPTX أو PDF. الملف الأصلي لن يتغير."
            )
        }
        if (head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) {
            throw UnsupportedFileException("الملف ليس عرض PowerPoint صالحًا", "تأكد أن الامتداد صحيح وأن الملف اكتمل نسخه.")
        }
    }

    private fun findPresentationPart(): String {
        val root = pkg.rels("")
        return root.values.firstOrNull { it.type.endsWith("/officeDocument") }?.target ?: "ppt/presentation.xml"
    }

    private fun themeFor(masterPath: String?): PptxTheme {
        val tp = masterPath?.let { pkg.relOfType(it, "/theme")?.target } ?: ""
        return themes.getOrPut(tp) { PptxTheme(if (tp.isNotEmpty()) pkg.xml(tp) else null) }
    }

    private fun loadSlide(index: Int, path: String, xml: XNode): SlideInfo {
        val layoutPath = pkg.relOfType(path, "/slideLayout")?.target
        val layout = layoutPath?.let { pkg.xml(it) }
        val masterPath = layoutPath?.let { pkg.relOfType(it, "/slideMaster")?.target }
        val master = masterPath?.let { pkg.xml(it) }
        val theme = themeFor(masterPath)
        var clrMap = ColorResolver.clrMapOf(master?.child("clrMap"))
        // Layout / slide may override the colour map.
        layout?.path("clrMapOvr", "overrideClrMapping")?.let { clrMap = it.attrs }
        xml.path("clrMapOvr", "overrideClrMapping")?.let { clrMap = it.attrs }
        val (appear, exit, steps) = parseBuilds(xml)
        val notes = pkg.relOfType(path, "/notesSlide")?.target?.let { pkg.xml(it) }?.let { notesText(it) }
        return SlideInfo(index, path, xml, layoutPath, layout, masterPath, master, theme, ColorResolver(theme, clrMap), appear, exit, steps, notes)
    }

    private fun notesText(n: XNode): String? {
        val body = n.child("cSld")?.child("spTree")?.all("sp")?.firstOrNull { sp ->
            sp.path("nvSpPr", "nvPr", "ph")?.attr("type") == "body"
        } ?: return null
        val text = body.child("txBody")?.all("p")?.joinToString("\n") { p ->
            p.children.joinToString("") { r -> if (r.name == "r" || r.name == "fld") r.child("t")?.text ?: "" else if (r.name == "br") "\n" else "" }
        }?.trim()
        return text?.ifEmpty { null }
    }

    /**
     * Click-build sequence from p:timing. Each top-level group of the main sequence whose first
     * effect is a click effect is one click step. Entrance effects reveal a shape at that step,
     * exit effects hide it. Emphasis and motion paths are not reproduced.
     */
    private fun parseBuilds(slide: XNode): Triple<Map<String, Int>, Map<String, Int>, Int> {
        val appear = HashMap<String, Int>(); val exit = HashMap<String, Int>()
        val timing = slide.child("timing") ?: return Triple(appear, exit, 0)
        val main = timing.findAll("cTn").firstOrNull { it.attr("nodeType") == "mainSeq" } ?: return Triple(appear, exit, 0)
        var step = 0
        val groups = main.child("childTnLst")?.all("par") ?: emptyList()
        for (g in groups) {
            val effects = g.findAll("cTn").filter { it.attr("presetClass") != null }
            if (effects.isEmpty()) continue
            if (effects.first().attr("nodeType") == "clickEffect") step++
            for (e in effects) {
                val ids = e.findAll("spTgt").mapNotNull { it.attr("spid") }.toSet()
                when (e.attr("presetClass")) {
                    "entr" -> ids.forEach { id -> appear[id] = minOf(appear[id] ?: Int.MAX_VALUE, step) }
                    "exit" -> ids.forEach { id -> exit[id] = maxOf(exit[id] ?: 0, step) }
                }
            }
        }
        return Triple(appear, exit, step)
    }

    private fun scanCompatibility() {
        var animatedSlides = 0
        for (s in slides) {
            if (s.steps > 0) animatedSlides++
            val tree = s.xml.find("spTree") ?: continue
            val count = tree.findAll("sp").size + tree.findAll("pic").size + tree.findAll("cxnSp").size
            if (count > MAX_ELEMENTS_PER_SLIDE) issues += CompatIssue(s.index, "عدد العناصر", "الشريحة بها $count عنصرًا؛ يُرسم أول $MAX_ELEMENTS_PER_SLIDE فقط.", CompatIssue.Severity.WARNING)
            val equations = tree.findAll("AlternateContent").count { ac -> ac.find("oMath") != null || ac.find("oMathPara") != null }
            if (equations > 0) issues += CompatIssue(s.index, "معادلات", "$equations معادلة تُعرض من الصورة التي حفظها PowerPoint لها (دقة جيدة، لكن لا يمكن تعديلها).", CompatIssue.Severity.INFO)
            for (gf in tree.findAll("graphicFrame")) {
                val uri = gf.find("graphicData")?.attr("uri") ?: continue
                when {
                    uri.endsWith("/chart") || uri.contains("chartex") ->
                        issues += CompatIssue(s.index, "مخطط بياني", "المخططات البيانية (Charts) لا يرسمها المحرك الداخلي.", CompatIssue.Severity.WARNING)
                    uri.endsWith("/diagram") ->
                        issues += CompatIssue(s.index, "SmartArt", "يُرسم SmartArt من النسخة المرسومة المحفوظة في الملف إن وجدت.", CompatIssue.Severity.INFO)
                    uri.endsWith("/ole") ->
                        issues += CompatIssue(s.index, "كائن مضمن", "الكائنات المضمنة (OLE) تُعرض كصورتها المحفوظة فقط.", CompatIssue.Severity.INFO)
                }
            }
            if (tree.findAll("videoFile").isNotEmpty() || tree.findAll("audioFile").isNotEmpty() || tree.findAll("media").isNotEmpty())
                issues += CompatIssue(s.index, "وسائط", "الفيديو والصوت لا يُشغّلان؛ تظهر صورة الغلاف فقط.", CompatIssue.Severity.WARNING)
            val rels = pkg.rels(s.path)
            val vector = rels.values.count { !it.external && (it.target.endsWith(".emf", true) || it.target.endsWith(".wmf", true)) }
            if (vector > 0) issues += CompatIssue(s.index, "صور EMF/WMF", "$vector صورة بصيغة EMF/WMF (صيغة ويندوز) لا يمكن عرضها على Android.", CompatIssue.Severity.WARNING)
            if (tree.findAll("sp3d").any { it.children.isNotEmpty() } || tree.findAll("scene3d").isNotEmpty())
                issues += CompatIssue(s.index, "تأثيرات ثلاثية الأبعاد", "التأثيرات ثلاثية الأبعاد تظهر مسطحة.", CompatIssue.Severity.INFO)
        }
        if (animatedSlides > 0) issues += CompatIssue(null, "الحركات", "$animatedSlides شريحة بها حركات: يظهر كل عنصر عند النقر بالترتيب الصحيح (بتلاشٍ بسيط)، أما مسار الحركة وتأثيرات التوكيد فلا تُعاد.", CompatIssue.Severity.INFO)
        if (slides.any { it.xml.child("transition") != null })
            issues += CompatIssue(null, "الانتقالات", "انتقالات الشرائح تُعرض كتلاشٍ موحد.", CompatIssue.Severity.INFO)
    }

    private val tableStyles: Map<String, XNode> by lazy {
        val path = pkg.relOfType(findPresentationPart(), "/tableStyles")?.target ?: "ppt/tableStyles.xml"
        pkg.xml(path)?.all("tblStyle")?.associateBy { it.attr("styleId") ?: "" } ?: emptyMap()
    }

    fun tableStyle(id: String): XNode? = tableStyles[id]

    fun close() = pkg.close()
}
