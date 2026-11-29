package com.alborai.classroom.ui.board

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.input.motionprediction.MotionEventPredictor
import com.alborai.classroom.ink.FloatArrayBuilder
import com.alborai.classroom.ink.InkFlags
import com.alborai.classroom.ink.InkGeometry
import com.alborai.classroom.ink.InkIds
import com.alborai.classroom.ink.InkItem
import com.alborai.classroom.ink.InkKind
import com.alborai.classroom.ink.InkPage
import com.alborai.classroom.ink.InkRenderer
import com.alborai.classroom.ink.PAGE_UNITS
import com.alborai.classroom.ink.ShapeRecognizer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The page surface: page image + vector ink + teaching overlays, with low-latency input.
 *
 * Latency measures: unbuffered input dispatch for every drawing gesture, all historical
 * points consumed, committed ink cached in a GPU display list (RenderNode), the live stroke is
 * extended incrementally (constant work per point) and kept in short path pieces the GPU can
 * cache, optional motion prediction, and (Android 10+) an optional front-buffer layer that shows
 * the live pen stroke without waiting for the normal frame queue ([FrontInk]).
 */
@SuppressLint("ViewConstructor")
class BoardView(context: Context, mathTypeface: Typeface?) : View(context) {

    interface Listener {
        fun onInkChanged() {}
        fun onSwipe(next: Boolean) {}
        fun onSelectionChanged(count: Int) {}
        fun onTextRequest(x: Float, y: Float) {}
        fun onShapeRecognized(name: String) {}
        fun onViewportChanged() {}
        fun onCompassStage(stage: Int) {}
        fun onTap() {}
        /** A finger or pen touched the page (any tool): close floating option panels. */
        fun onTouchDown() {}
    }

    var listener: Listener? = null
    private val density = resources.displayMetrics.density

    // ------------------------------------------------------------------ settings
    var tool: Tool = Tool.VIEW
        set(v) {
            if (field == v) return
            field = v
            if (v != Tool.LASSO) clearSelection()
            if (v != Tool.COMPASS) { compassCenter = null; compassRadius = 0f }
            cancelActive(); invalidate()
        }
    var penColor = Color.rgb(26, 35, 126)
    var penWidth = 3.2f
    var highlighterColor = 0x66FFEB3B
    var highlighterWidth = 18f
    var eraserRadius = 14f
    var smartShapes = false
    var multiWriter = false
    var palmErase = false
    var maskColor = Color.rgb(144, 164, 174)
    var usePrediction = true
        set(v) { field = v; predictor = if (v) newPredictor() else null }

    /** How the live stroke is shown. The recorded points are the same in every mode. */
    enum class InkPath { COMPAT_011, OPTIMIZED, FRONT }
    var inkPath = InkPath.OPTIMIZED
        set(v) { cancelActive(); field = v }
    /** Front-buffer layer (set by [BoardHost] when the device supports it). */
    var frontInk: FrontInk? = null
    /** Live pen measurements (always on; a few array writes per point). */
    val metrics = PenMetrics()

    // ------------------------------------------------------------------ page + ink
    private var pageBmp: Bitmap? = null
    private var prevBmp: Bitmap? = null
    private var fadeStart = 0L
    private var tile: Bitmap? = null
    private val tileRect = RectF()
    var aspect = 16f / 9f; private set
    val pageHeightUnits get() = PAGE_UNITS / aspect
    var ink = InkPage(); private set
    /** True once a real page (with its saved ink) has been attached. */
    var hasPage = false; private set
    val revealed = HashSet<Long>()
    private val inkRenderer = InkRenderer(mathTypeface)
    private var inkNode: RenderNode? = if (Build.VERSION.SDK_INT >= 29) RenderNode("ink") else null
    private var inkNodeVersion = -1L
    private var inkNodeKey = ""

    // ------------------------------------------------------------------ viewport
    private val base = Matrix()
    private val vp = Matrix()
    private val pageToView = Matrix()
    private val viewToPage = Matrix()
    private val pageRect = RectF()
    val zoom: Float get() { val v = FloatArray(9); vp.getValues(v); return v[Matrix.MSCALE_X] }

    // ------------------------------------------------------------------ overlays
    var rulerVisible = false; set(v) { field = v; if (v && ruler.len == 0f) ruler.reset(pageHeightUnits); invalidate() }
    var protractorVisible = false; set(v) { field = v; if (v && prot.r == 0f) prot.reset(pageHeightUnits); invalidate() }
    val ruler = Ruler()
    val prot = Protractor()
    var curtainOn = false; set(v) { field = v; curtainTop = pageHeightUnits * 0.25f; invalidate() }
    private var curtainTop = 0f
    var screenCover: Int? = null; set(v) { field = v; invalidate() } // black / white screen
    private val laser = ArrayList<FloatArray>() // x, y (view px), time
    private var spotX = -1f; private var spotY = -1f; var spotR = 360f

    // ------------------------------------------------------------------ gesture state
    private enum class Mode { NONE, DRAW, PINCH, SWIPE, RULER_DRAG, RULER_ROTATE, PROT_DRAG, PROT_ROTATE, PROT_NEEDLE,
        LASSO, SEL_MOVE, SEL_SCALE, SHAPE, COMPASS_RADIUS, COMPASS_ARC, ERASE, PALM, LASER, SPOT, SPOT_PINCH, MASK, TAP, CURTAIN }
    private var mode = Mode.NONE
    private class Active(val id: Int, val kind: InkKind, val color: Int, val width: Float, val downTime: Long) {
        val pts = FloatArrayBuilder(256)
        var path = Path()
        /** Finished pieces of the live path: unchanged, so the GPU keeps their rasterisation. */
        val done = ArrayList<Path>()
        var segs = 0
        var snapped = false // follows the ruler edge
        /** Shown by the front-buffer layer instead of this view while drawing. */
        var front = false
        var frontBatch: Path? = null
        var lastMidX = 0f; var lastMidY = 0f
    }
    private val tmpPt = FloatArray(2)
    private val active = HashMap<Int, Active>()
    private var predictor: MotionEventPredictor? = newPredictor()
    /** Prediction is optional: if the platform cannot provide it, drawing works without it. */
    private fun newPredictor(): MotionEventPredictor? = runCatching { MotionEventPredictor.newInstance(this) }.getOrNull()
    private var predicted: FloatArray? = null
    private var downX = 0f; private var downY = 0f; private var downT = 0L
    private var lastTapT = 0L
    private var pinchDist = 0f; private var pinchAng = 0f; private var pinchCx = 0f; private var pinchCy = 0f
    private var shapeStart: FloatArray? = null; private var shapeEnd: FloatArray? = null
    private var lasso: FloatArrayBuilder? = null
    private val selected = LinkedHashSet<Long>()
    private var selBounds: RectF? = null
    private val selTransform = Matrix()
    private var selAnchor = FloatArray(2)
    private var compassCenter: FloatArray? = null
    private var compassRadius = 0f
    private var compassStartAng = 0f; private var compassSweep = 0f; private var compassLastAng = 0f
    private var eraserPos: FloatArray? = null
    private var eraseBatchRemoved = ArrayList<InkItem>(); private var eraseBatchAdded = ArrayList<InkItem>()
    private var palmRadius = 0f

    // ------------------------------------------------------------------ latency stats
    private var lastEventUptime = 0L
    private val latencies = LongArray(240); private var latN = 0
    fun latencyStats(): Pair<Double, Long>? {
        val n = min(latN, latencies.size); if (n == 0) return null
        var sum = 0L; var mx = 0L
        for (i in 0 until n) { sum += latencies[i]; mx = max(mx, latencies[i]) }
        return sum.toDouble() / n to mx
    }

    // ------------------------------------------------------------------ paints
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.rgb(15, 76, 129) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 30, 45); typeface = mathTypeface }

    init { isFocusable = true }

    // ================================================================== public API

    fun setPage(bmp: Bitmap?, aspect: Float, ink: InkPage, animate: Boolean) {
        val sameGeometry = this.aspect == aspect
        prevBmp = if (animate && pageBmp != null && sameGeometry) pageBmp else null
        fadeStart = SystemClock.uptimeMillis()
        pageBmp = bmp
        tile = null
        if (this.ink !== ink) {
            cancelActive(); clearSelection(); revealed.clear()
            this.ink = ink
        }
        hasPage = true
        if (!sameGeometry) { this.aspect = aspect; layoutPage(); vp.reset(); updateMatrices() }
        inkNodeVersion = -1
        invalidate()
    }

    /** Replace only the page image (e.g. after a build step) without touching ink or viewport. */
    fun updatePageImage(bmp: Bitmap?, animate: Boolean) {
        prevBmp = if (animate) pageBmp else null
        fadeStart = SystemClock.uptimeMillis()
        pageBmp = bmp; tile = null; invalidate()
    }

    fun setTile(bmp: Bitmap?, rectPageUnits: RectF) { tile = bmp; tileRect.set(rectPageUnits); invalidate() }

    /** Visible part of the page in page units and the current px-per-unit (for sharp zoom tiles). */
    fun visiblePageRect(): RectF {
        val r = RectF(0f, 0f, width.toFloat(), height.toFloat()); viewToPage.mapRect(r)
        r.intersect(0f, 0f, PAGE_UNITS, pageHeightUnits); return r
    }
    fun pxPerUnit(): Float { val v = FloatArray(9); pageToView.getValues(v); return v[Matrix.MSCALE_X] }

    fun resetZoom() { vp.reset(); updateMatrices(); tile = null; listener?.onViewportChanged(); invalidate() }

    fun inkChanged() { inkNodeVersion = -1; invalidate() }

    fun undo() { cancelActive(); clearSelection(); if (ink.undo()) changed() }
    fun redo() { cancelActive(); clearSelection(); if (ink.redo()) changed() }
    fun clearPage() { cancelActive(); clearSelection(); ink.clear(); revealed.clear(); changed() }
    fun resetReveal() { revealed.clear(); inkNodeVersion = -1; invalidate() }

    fun addText(text: String, x: Float, y: Float, size: Float, color: Int) {
        if (text.isBlank()) return
        ink.add(InkItem(InkIds.next(), InkKind.TEXT, color, size, floatArrayOf(x, y), 0, text)); changed()
    }

    /** Commits the protractor's current angle as two rays + arc + label. */
    fun commitProtractorAngle(color: Int) {
        val c = prot
        val a0 = c.rotation; val a1 = c.rotation - c.needle // needle measured counter-clockwise on screen
        val r = c.r * 0.95f
        val ray1 = floatArrayOf(c.cx, c.cy, c.cx + r * cos(a0), c.cy + r * sin(a0))
        val ray2 = floatArrayOf(c.cx, c.cy, c.cx + r * cos(a1), c.cy + r * sin(a1))
        val arc = InkGeometry.arcPoints(c.cx, c.cy, c.r * 0.22f, a1, c.needle)
        val deg = Math.round(Math.toDegrees(c.needle.toDouble()))
        val mid = (a0 + a1) / 2
        val label = InkItem(InkIds.next(), InkKind.TEXT, color, 22f, floatArrayOf(c.cx + c.r * 0.32f * cos(mid) - 12f, c.cy + c.r * 0.32f * sin(mid) + 8f), 0, "$deg°")
        val items = listOf(
            InkItem(InkIds.next(), InkKind.SHAPE, color, penWidth, ray1),
            InkItem(InkIds.next(), InkKind.SHAPE, color, penWidth, ray2),
            InkItem(InkIds.next(), InkKind.SHAPE, color, max(1.5f, penWidth * 0.7f), arc),
            label,
        )
        ink.replace(emptyList(), items); changed()
    }

    fun deleteSelection() {
        if (selected.isEmpty()) return
        ink.replace(ink.items.filter { it.id in selected }, emptyList()); clearSelection(); changed()
    }

    fun duplicateSelection() {
        if (selected.isEmpty()) return
        val copies = ink.items.filter { it.id in selected }.map { it.transformed(InkIds.next(), 20f, 20f) }
        ink.replace(emptyList(), copies)
        selected.clear(); copies.forEach { selected += it.id }
        selBounds = InkGeometry.unionBounds(copies)?.let { RectF(it[0], it[1], it[2], it[3]) }
        listener?.onSelectionChanged(selected.size); changed()
    }

    fun recolorSelection(color: Int) {
        if (selected.isEmpty()) return
        val old = ink.items.filter { it.id in selected && it.kind != InkKind.MASK }
        val new = old.map { InkItem(InkIds.next(), it.kind, if (it.kind == InkKind.HIGHLIGHTER) (color and 0x00FFFFFF) or 0x66000000 else color, it.width, it.pts, it.flags, it.text) }
        ink.replace(old, new); selected.clear(); new.forEach { selected += it.id }; changed()
    }

    val selectionCount get() = selected.size

    // ================================================================== layout

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { layoutPage(); updateMatrices() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        display?.refreshRate?.takeIf { it > 1f }?.let { metrics.vsyncMs = 1000.0 / it }
    }

    private fun layoutPage() {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val pw: Float; val ph: Float
        if (w / h > aspect) { ph = h; pw = h * aspect } else { pw = w; ph = w / aspect }
        pageRect.set((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2)
        val s = pw / PAGE_UNITS
        base.setScale(s, s); base.postTranslate(pageRect.left, pageRect.top)
    }

    private fun updateMatrices() {
        pageToView.set(base); pageToView.postConcat(vp); pageToView.invert(viewToPage)
    }

    private fun toPage(x: Float, y: Float): FloatArray { val p = floatArrayOf(x, y); viewToPage.mapPoints(p); return p }
    private fun unitsPerPx() = 1f / max(1e-3f, pxPerUnit())

    // ================================================================== drawing

    override fun onDraw(c: Canvas) {
        if (lastEventUptime != 0L) {
            val d = SystemClock.uptimeMillis() - lastEventUptime
            if (d in 0..2000) { // ignore clock-skewed samples
                latencies[latN % latencies.size] = d; latN++
                if (mode == Mode.DRAW && active.values.any { !it.front }) metrics.draw.add(d.toDouble())
            }
            lastEventUptime = 0L
        }
        c.drawColor(Color.rgb(38, 42, 48))
        c.save()
        c.concat(pageToView)
        val pageBox = RectF(0f, 0f, PAGE_UNITS, pageHeightUnits)
        // Page image with cross-fade after a change.
        val t = ((SystemClock.uptimeMillis() - fadeStart) / 220f).coerceIn(0f, 1f)
        val prev = prevBmp
        if (prev != null && t < 1f) {
            bmpPaint.alpha = 255; c.drawBitmap(prev, null, pageBox, bmpPaint)
            bmpPaint.alpha = (255 * t).toInt()
            pageBmp?.let { c.drawBitmap(it, null, pageBox, bmpPaint) }
            bmpPaint.alpha = 255
            postInvalidateOnAnimation()
        } else {
            prevBmp = null
            pageBmp?.let { c.drawBitmap(it, null, pageBox, bmpPaint) } ?: run { fillPaint.color = Color.WHITE; c.drawRect(pageBox, fillPaint) }
        }
        tile?.let { c.drawBitmap(it, null, tileRect, bmpPaint) }

        // Committed ink (GPU display list), excluding a selection being transformed.
        c.save(); c.clipRect(pageBox)
        drawCommittedInk(c)
        if (!selTransform.isIdentity && selected.isNotEmpty()) {
            c.save(); c.concat(selTransform)
            for (it in ink.items) if (it.id in selected) inkRenderer.drawItem(c, it, it.id in revealed)
            c.restore()
        }
        drawActive(c)
        c.restore()

        drawCurtain(c)
        drawSelection(c)
        if (rulerVisible) ruler.draw(c, guidePaint, fillPaint, textPaint, unitsPerPx())
        if (protractorVisible) prot.draw(c, guidePaint, fillPaint, textPaint, unitsPerPx())
        drawCompass(c)
        eraserPos?.let { e ->
            strokePaint.color = Color.argb(160, 90, 90, 90); strokePaint.strokeWidth = unitsPerPx() * 1.5f * density
            c.drawCircle(e[0], e[1], if (mode == Mode.PALM) palmRadius else eraserRadius, strokePaint)
        }
        c.restore()

        drawLaser(c)
        drawSpotlight(c)
        screenCover?.let { c.drawColor(it) }
    }

    private fun drawCommittedInk(c: Canvas) {
        val excludeMoving = !selTransform.isIdentity && selected.isNotEmpty()
        val key = "${revealed.size}|${revealed.hashCode()}|$excludeMoving|${selected.hashCode()}"
        val node = inkNode
        if (node != null && c.isHardwareAccelerated) {
            if (inkNodeVersion != ink.version || inkNodeKey != key) {
                node.setPosition(0, 0, PAGE_UNITS.toInt(), pageHeightUnits.toInt() + 1)
                node.clipToBounds = false
                val rc = node.beginRecording()
                drawInkItems(rc, excludeMoving)
                node.endRecording()
                inkNodeVersion = ink.version; inkNodeKey = key
            }
            c.drawRenderNode(node)
        } else drawInkItems(c, excludeMoving)
    }

    private fun drawInkItems(c: Canvas, excludeMoving: Boolean) {
        for (it in ink.items) {
            if (excludeMoving && it.id in selected) continue
            inkRenderer.drawItem(c, it, it.id in revealed)
        }
    }

    private fun drawActive(c: Canvas) {
        for (a in active.values) {
            if (a.front) continue // on the front-buffer layer
            strokePaint.color = a.color; strokePaint.strokeWidth = a.width
            strokePaint.strokeCap = if (a.kind == InkKind.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokePaint.pathEffect = null
            if (inkPath == InkPath.COMPAT_011) { drawActive011(c, a); continue }
            val q = a.pts; val n = q.size
            if (a.snapped && n >= 4) { c.drawLine(q[0], q[1], q[n - 2], q[n - 1], strokePaint); continue }
            for (piece in a.done) c.drawPath(piece, strokePaint)
            c.drawPath(a.path, strokePaint)
            // Tail: last smoothing midpoint -> last point (+ predicted tip).
            if (n >= 4) {
                val mx = (q[n - 4] + q[n - 2]) / 2; val my = (q[n - 3] + q[n - 1]) / 2
                c.drawLine(mx, my, q[n - 2], q[n - 1], strokePaint)
                predicted?.let { pr -> if (active.size == 1) c.drawLine(q[n - 2], q[n - 1], pr[0], pr[1], strokePaint) }
            } else if (n == 2) {
                fillPaint.color = a.color; c.drawCircle(q[0], q[1], a.width / 2, fillPaint)
            }
        }
        // Shape / mask preview
        val s = shapeStart; val e = shapeEnd
        if (s != null && e != null) {
            buildShape(s, e)?.let { inkRenderer.drawItem(c, it) }
        }
        lasso?.let { l ->
            if (l.size >= 4) {
                val p = Path(); val a = l.toArray(); p.moveTo(a[0], a[1]); var i = 2; while (i < a.size) { p.lineTo(a[i], a[i + 1]); i += 2 }
                strokePaint.color = Color.rgb(15, 76, 129); strokePaint.strokeWidth = unitsPerPx() * 2 * density
                strokePaint.pathEffect = DashPathEffect(floatArrayOf(10 * unitsPerPx() * density, 6 * unitsPerPx() * density), 0f)
                c.drawPath(p, strokePaint); strokePaint.pathEffect = null
            }
        }
    }

    /** The 0.1.1 live-stroke drawing, unchanged (copies all points every frame). Comparison only. */
    private fun drawActive011(c: Canvas, a: Active) {
        if (a.snapped && a.pts.size >= 4) {
            val p = a.pts.toArray()
            c.drawLine(p[0], p[1], p[p.size - 2], p[p.size - 1], strokePaint)
            return
        }
        c.drawPath(a.path, strokePaint)
        if (a.pts.size >= 4) {
            val p = a.pts.toArray(); val n = p.size
            val mx = (p[n - 4] + p[n - 2]) / 2; val my = (p[n - 3] + p[n - 1]) / 2
            c.drawLine(mx, my, p[n - 2], p[n - 1], strokePaint)
            predicted?.let { pr -> if (active.size == 1) c.drawLine(p[n - 2], p[n - 1], pr[0], pr[1], strokePaint) }
        } else if (a.pts.size == 2) {
            fillPaint.color = a.color; val p = a.pts.toArray(); c.drawCircle(p[0], p[1], a.width / 2, fillPaint)
        }
    }

    private fun drawSelection(c: Canvas) {
        val b = selBounds ?: return
        val r = RectF(b); selTransform.mapRect(r)
        val u = unitsPerPx() * density
        guidePaint.strokeWidth = 2 * u; guidePaint.pathEffect = DashPathEffect(floatArrayOf(8 * u, 5 * u), 0f)
        c.drawRect(r, guidePaint); guidePaint.pathEffect = null
        fillPaint.color = Color.rgb(15, 76, 129)
        c.drawCircle(r.right, r.bottom, 12 * u, fillPaint)
        fillPaint.color = Color.WHITE; c.drawCircle(r.right, r.bottom, 6 * u, fillPaint)
    }

    private fun drawCompass(c: Canvas) {
        if (tool != Tool.COMPASS) return
        val ctr = compassCenter ?: return
        val u = unitsPerPx() * density
        guidePaint.strokeWidth = 1.5f * u
        fillPaint.color = Color.rgb(198, 40, 40); c.drawCircle(ctr[0], ctr[1], 5 * u, fillPaint)
        if (compassRadius > 0) {
            guidePaint.pathEffect = DashPathEffect(floatArrayOf(6 * u, 6 * u), 0f)
            guidePaint.color = Color.argb(120, 15, 76, 129)
            c.drawCircle(ctr[0], ctr[1], compassRadius, guidePaint)
            guidePaint.pathEffect = null; guidePaint.color = Color.rgb(15, 76, 129)
            val a = compassStartAng + compassSweep
            val px = ctr[0] + compassRadius * cos(a); val py = ctr[1] + compassRadius * sin(a)
            c.drawLine(ctr[0], ctr[1], px, py, guidePaint)
            fillPaint.color = Color.rgb(15, 76, 129); c.drawCircle(px, py, 6 * u, fillPaint)
            if (mode == Mode.COMPASS_ARC && abs(compassSweep) > 0.01f) {
                strokePaint.color = penColor; strokePaint.strokeWidth = penWidth; strokePaint.pathEffect = null
                val pts = InkGeometry.arcPoints(ctr[0], ctr[1], compassRadius, compassStartAng, compassSweep)
                val p = Path(); p.moveTo(pts[0], pts[1]); var i = 2; while (i < pts.size) { p.lineTo(pts[i], pts[i + 1]); i += 2 }
                c.drawPath(p, strokePaint)
            }
            textPaint.textSize = 16 * u
            c.drawText("نق = ${"%.1f".format(compassRadius / 25f)}", ctr[0] + 10 * u, ctr[1] - 10 * u, textPaint)
        }
    }

    private fun drawCurtain(c: Canvas) {
        if (!curtainOn) return
        val u = unitsPerPx() * density
        fillPaint.color = Color.rgb(55, 71, 79)
        c.drawRect(0f, curtainTop, PAGE_UNITS, pageHeightUnits, fillPaint)
        fillPaint.color = Color.rgb(242, 169, 0)
        c.drawRoundRect(PAGE_UNITS / 2 - 50 * u, curtainTop - 6 * u, PAGE_UNITS / 2 + 50 * u, curtainTop + 10 * u, 8 * u, 8 * u, fillPaint)
    }

    private fun drawLaser(c: Canvas) {
        if (laser.isEmpty()) return
        val now = SystemClock.uptimeMillis().toFloat()
        laser.removeAll { now - it[2] > 650 }
        for (i in 1 until laser.size) {
            val a = laser[i - 1]; val b = laser[i]
            val life = 1f - (now - b[2]) / 650f
            strokePaint.color = Color.argb((200 * life).toInt().coerceIn(0, 255), 255, 30, 30)
            strokePaint.strokeWidth = 7 * density * life + 1; strokePaint.pathEffect = null; strokePaint.strokeCap = Paint.Cap.ROUND
            c.drawLine(a[0], a[1], b[0], b[1], strokePaint)
        }
        laser.lastOrNull()?.let { l ->
            fillPaint.color = Color.argb(90, 255, 0, 0); c.drawCircle(l[0], l[1], 16 * density, fillPaint)
            fillPaint.color = Color.rgb(255, 40, 40); c.drawCircle(l[0], l[1], 7 * density, fillPaint)
        }
        if (laser.isNotEmpty()) postInvalidateOnAnimation()
    }

    private fun drawSpotlight(c: Canvas) {
        if (tool != Tool.SPOTLIGHT) return
        if (spotX < 0) { spotX = width / 2f; spotY = height / 2f }
        val p = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            addCircle(spotX, spotY, spotR * density / 2f, Path.Direction.CW)
        }
        fillPaint.color = Color.argb(215, 0, 0, 0); c.drawPath(p, fillPaint)
    }

    // ================================================================== input

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        // Until the page is shown, the ink page is a placeholder: writing now would be lost.
        if (!hasPage) return true
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN && (tool.draws || tool == Tool.ERASER || tool == Tool.STROKE_ERASER || tool == Tool.LASER)) {
            requestUnbufferedDispatch(ev) // deliver stylus/finger samples immediately, not per frame
        }
        if (mode == Mode.DRAW) predictor?.record(ev)
        val handledAt = SystemClock.uptimeMillis()
        when (action) {
            MotionEvent.ACTION_DOWN -> onDown(ev)
            MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(ev)
            MotionEvent.ACTION_MOVE -> onMove(ev)
            MotionEvent.ACTION_POINTER_UP -> onPointerUp(ev)
            MotionEvent.ACTION_UP -> { onPointerUp(ev); finishGesture(ev) }
            MotionEvent.ACTION_CANCEL -> { cancelActive(); mode = Mode.NONE; invalidate() }
        }
        if (mode == Mode.DRAW || action == MotionEvent.ACTION_UP && wasDrawing) metrics.delivery.add((handledAt - ev.eventTime).toDouble())
        wasDrawing = mode == Mode.DRAW
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) metrics.framesWhileDrawing(false)
        lastEventUptime = ev.eventTime
        return true
    }

    private var wasDrawing = false

    private fun onDown(ev: MotionEvent) {
        val x = ev.x; val y = ev.y
        downX = x; downY = y; downT = ev.eventTime
        val p = toPage(x, y)
        mode = Mode.NONE
        listener?.onTouchDown()
        // Screen cover (black/white) captures taps only to remove it.
        if (screenCover != null) { mode = Mode.TAP; return }
        // Curtain handle works with any tool.
        if (curtainOn && abs(p[1] - curtainTop) < 24 * density * unitsPerPx()) { mode = Mode.CURTAIN; return }
        val nearEdge = rulerVisible && tool.draws && ruler.nearEdge(p[0], p[1], 22 * density * unitsPerPx())
        if (rulerVisible && !nearEdge && ruler.hitBody(p[0], p[1])) { mode = Mode.RULER_DRAG; return }
        if (protractorVisible) {
            if (prot.hitNeedle(p[0], p[1], 26 * density * unitsPerPx())) { mode = Mode.PROT_NEEDLE; return }
            if (prot.hitBody(p[0], p[1])) { mode = Mode.PROT_DRAG; return }
        }
        when (tool) {
            Tool.VIEW -> mode = Mode.SWIPE
            Tool.PEN, Tool.HIGHLIGHTER -> {
                val major = ev.getTouchMajor(0)
                if (palmErase && major > 48 * density) {
                    mode = Mode.PALM; palmRadius = major / 2 * unitsPerPx(); beginErase(); eraseAt(p, palmRadius, true); return
                }
                mode = Mode.DRAW
                startStroke(ev.getPointerId(0), p, ev.eventTime, nearEdge)
            }
            Tool.ERASER, Tool.STROKE_ERASER -> { mode = Mode.ERASE; beginErase(); eraseAt(p, eraserRadius, tool == Tool.STROKE_ERASER) }
            Tool.LASSO -> {
                val b = selBounds
                if (b != null && hypot(p[0] - b.right, p[1] - b.bottom) < 22 * density * unitsPerPx()) { mode = Mode.SEL_SCALE; selAnchor = floatArrayOf(b.left, b.top) }
                else if (b != null && b.contains(p[0], p[1])) mode = Mode.SEL_MOVE
                else { clearSelection(); mode = Mode.LASSO; lasso = FloatArrayBuilder().apply { add(p[0], p[1]) } }
            }
            Tool.LINE, Tool.ARROW, Tool.RECT, Tool.ELLIPSE, Tool.TRIANGLE, Tool.RIGHT_TRIANGLE, Tool.MASK -> {
                mode = if (tool == Tool.MASK) Mode.MASK else Mode.SHAPE; shapeStart = p; shapeEnd = p
            }
            Tool.COMPASS -> {
                val ctr = compassCenter
                if (ctr == null || compassRadius <= 0f) { compassCenter = p; compassRadius = 0f; compassSweep = 0f; mode = Mode.COMPASS_RADIUS }
                else {
                    mode = Mode.COMPASS_ARC
                    compassStartAng = atan2(p[1] - ctr[1], p[0] - ctr[0]); compassLastAng = compassStartAng; compassSweep = 0f
                }
            }
            Tool.TEXT, Tool.REVEAL -> mode = Mode.TAP
            Tool.LASER -> { mode = Mode.LASER; laser += floatArrayOf(x, y, ev.eventTime.toFloat()) }
            Tool.SPOTLIGHT -> { mode = Mode.SPOT; spotX = x; spotY = y }
        }
        invalidate()
    }

    private fun onPointerDown(ev: MotionEvent) {
        val idx = ev.actionIndex
        when (mode) {
            Mode.DRAW -> {
                val first = active.values.firstOrNull()
                if (multiWriter) {
                    startStroke(ev.getPointerId(idx), toPage(ev.getX(idx), ev.getY(idx)), ev.eventTime, false)
                } else if (first != null && (ev.eventTime - first.downTime < 250 || first.pts.size < 12)) {
                    // A second finger right away means "zoom", not writing: drop the tiny stroke.
                    cancelActive(); startPinch(ev); mode = Mode.PINCH
                }
            }
            Mode.SWIPE, Mode.TAP, Mode.NONE -> { startPinch(ev); mode = Mode.PINCH }
            Mode.RULER_DRAG -> { startPinch(ev); mode = Mode.RULER_ROTATE }
            Mode.PROT_DRAG -> { startPinch(ev); mode = Mode.PROT_ROTATE }
            Mode.SPOT -> { startPinch(ev); mode = Mode.SPOT_PINCH }
            else -> {}
        }
    }

    private fun startPinch(ev: MotionEvent) {
        if (ev.pointerCount < 2) return
        val x0 = ev.getX(0); val y0 = ev.getY(0); val x1 = ev.getX(1); val y1 = ev.getY(1)
        pinchDist = hypot(x1 - x0, y1 - y0); pinchAng = atan2(y1 - y0, x1 - x0)
        pinchCx = (x0 + x1) / 2; pinchCy = (y0 + y1) / 2
    }

    private fun onMove(ev: MotionEvent) {
        when (mode) {
            Mode.DRAW -> {
                for (i in 0 until ev.pointerCount) {
                    val a = active[ev.getPointerId(i)] ?: continue
                    val measured = i == 0
                    for (h in 0 until ev.historySize) {
                        if (measured) metrics.point(ev.getHistoricalEventTime(h))
                        addPoint(a, ev.getHistoricalX(i, h), ev.getHistoricalY(i, h))
                    }
                    if (measured) metrics.point(ev.eventTime)
                    addPoint(a, ev.getX(i), ev.getY(i))
                    a.frontBatch?.let { b -> a.frontBatch = null; frontInk?.draw(b, a.color, a.width * pxPerUnit(), ev.eventTime) }
                }
                predicted = null
                if (active.values.any { !it.front }) {
                    if (active.size == 1) predictor?.predict()?.let { pe ->
                        val p = toPage(pe.x, pe.y); predicted = p; pe.recycle()
                    }
                    invalidate()
                }
            }
            Mode.PINCH, Mode.RULER_ROTATE, Mode.PROT_ROTATE, Mode.SPOT_PINCH -> if (ev.pointerCount >= 2) {
                val x0 = ev.getX(0); val y0 = ev.getY(0); val x1 = ev.getX(1); val y1 = ev.getY(1)
                val d = hypot(x1 - x0, y1 - y0); val ang = atan2(y1 - y0, x1 - x0)
                val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
                when (mode) {
                    Mode.PINCH -> {
                        val f = if (pinchDist > 0) d / pinchDist else 1f
                        val z = zoom
                        val nf = (z * f).coerceIn(1f, 6f) / z
                        vp.postScale(nf, nf, cx, cy); vp.postTranslate(cx - pinchCx, cy - pinchCy)
                        clampViewport(); updateMatrices(); tile = null
                    }
                    Mode.RULER_ROTATE -> { ruler.angle += ang - pinchAng; val pc = toPage(cx, cy); val pp = toPage(pinchCx, pinchCy); ruler.cx += pc[0] - pp[0]; ruler.cy += pc[1] - pp[1] }
                    Mode.PROT_ROTATE -> { prot.rotation += ang - pinchAng; val pc = toPage(cx, cy); val pp = toPage(pinchCx, pinchCy); prot.cx += pc[0] - pp[0]; prot.cy += pc[1] - pp[1] }
                    else -> { spotR = (spotR * (if (pinchDist > 0) d / pinchDist else 1f)).coerceIn(60f, 900f); spotX = cx; spotY = cy }
                }
                pinchDist = d; pinchAng = ang; pinchCx = cx; pinchCy = cy
                invalidate()
            }
            Mode.SWIPE -> {
                if (zoom > 1.01f) {
                    // Zoomed in: one finger pans.
                    val dx = ev.x - downX; val dy = ev.y - downY
                    vp.postTranslate(dx, dy); downX = ev.x; downY = ev.y; clampViewport(); updateMatrices(); tile = null; invalidate()
                }
            }
            Mode.RULER_DRAG, Mode.PROT_DRAG -> {
                val p = toPage(ev.x, ev.y); val q = toPage(downX, downY)
                if (mode == Mode.RULER_DRAG) { ruler.cx += p[0] - q[0]; ruler.cy += p[1] - q[1] } else { prot.cx += p[0] - q[0]; prot.cy += p[1] - q[1] }
                downX = ev.x; downY = ev.y; invalidate()
            }
            Mode.PROT_NEEDLE -> { val p = toPage(ev.x, ev.y); prot.setNeedleFrom(p[0], p[1]); invalidate() }
            Mode.ERASE, Mode.PALM -> {
                for (h in 0 until ev.historySize) eraseAt(toPage(ev.getHistoricalX(h), ev.getHistoricalY(h)), if (mode == Mode.PALM) palmRadius else eraserRadius, mode == Mode.PALM || tool == Tool.STROKE_ERASER)
                eraseAt(toPage(ev.x, ev.y), if (mode == Mode.PALM) palmRadius else eraserRadius, mode == Mode.PALM || tool == Tool.STROKE_ERASER)
            }
            Mode.LASSO -> { val p = toPage(ev.x, ev.y); lasso?.add(p[0], p[1]); invalidate() }
            Mode.SEL_MOVE -> { val p = toPage(ev.x, ev.y); val q = toPage(downX, downY); selTransform.setTranslate(p[0] - q[0], p[1] - q[1]); invalidate() }
            Mode.SEL_SCALE -> {
                val b = selBounds ?: return
                val p = toPage(ev.x, ev.y)
                val s = max(0.1f, max((p[0] - b.left) / max(1f, b.width()), (p[1] - b.top) / max(1f, b.height())))
                selTransform.setScale(s, s, selAnchor[0], selAnchor[1]); invalidate()
            }
            Mode.SHAPE, Mode.MASK -> { shapeEnd = toPage(ev.x, ev.y); invalidate() }
            Mode.COMPASS_RADIUS -> { val c = compassCenter ?: return; val p = toPage(ev.x, ev.y); compassRadius = hypot(p[0] - c[0], p[1] - c[1]); compassStartAng = atan2(p[1] - c[1], p[0] - c[0]); invalidate() }
            Mode.COMPASS_ARC -> {
                val c = compassCenter ?: return; val p = toPage(ev.x, ev.y)
                val a = atan2(p[1] - c[1], p[0] - c[0])
                var d = a - compassLastAng
                if (d > PI) d -= (2 * PI).toFloat(); if (d < -PI) d += (2 * PI).toFloat()
                compassSweep = (compassSweep + d).coerceIn(-(2 * PI).toFloat(), (2 * PI).toFloat()); compassLastAng = a; invalidate()
            }
            Mode.LASER -> {
                for (h in 0 until ev.historySize) laser += floatArrayOf(ev.getHistoricalX(h), ev.getHistoricalY(h), ev.getHistoricalEventTime(h).toFloat())
                laser += floatArrayOf(ev.x, ev.y, ev.eventTime.toFloat()); invalidate()
            }
            Mode.SPOT -> { spotX = ev.x; spotY = ev.y; invalidate() }
            Mode.CURTAIN -> { curtainTop = toPage(ev.x, ev.y)[1].coerceIn(0f, pageHeightUnits); invalidate() }
            else -> {}
        }
    }

    private fun onPointerUp(ev: MotionEvent) {
        val id = ev.getPointerId(ev.actionIndex)
        if (mode == Mode.DRAW) active.remove(id)?.let { a ->
            commitStroke(a)
            // Same frame: BoardView now draws the committed stroke and the front layer is hidden.
            if (a.front) frontInk?.clear()
            if (active.isEmpty()) metrics.strokeEnd()
        }
        if (mode == Mode.PINCH && ev.actionMasked == MotionEvent.ACTION_POINTER_UP) { listener?.onViewportChanged() }
        if ((mode == Mode.PINCH || mode == Mode.RULER_ROTATE || mode == Mode.PROT_ROTATE || mode == Mode.SPOT_PINCH) && ev.actionMasked == MotionEvent.ACTION_POINTER_UP) {
            // Continue with the remaining finger without jumping.
            val keep = if (ev.actionIndex == 0) 1 else 0
            downX = ev.getX(keep); downY = ev.getY(keep)
            mode = when (mode) { Mode.RULER_ROTATE -> Mode.RULER_DRAG; Mode.PROT_ROTATE -> Mode.PROT_DRAG; Mode.SPOT_PINCH -> Mode.SPOT; else -> Mode.SWIPE.also { downT = 0 } }
        }
    }

    private fun finishGesture(ev: MotionEvent) {
        val moved = hypot(ev.x - downX, ev.y - downY)
        val isTap = moved < 14 * density && ev.eventTime - downT < 350
        when (mode) {
            Mode.TAP -> {
                if (screenCover != null) { screenCover = null }
                else if (isTap) {
                    val p = toPage(ev.x, ev.y)
                    if (tool == Tool.TEXT) listener?.onTextRequest(p[0], p[1])
                    if (tool == Tool.REVEAL) toggleMaskAt(p)
                }
            }
            Mode.SWIPE -> {
                val dx = ev.x - downX; val dy = ev.y - downY
                if (downT != 0L && zoom <= 1.01f && abs(dx) > 90 * density && abs(dx) > 2 * abs(dy) && ev.eventTime - downT < 900) listener?.onSwipe(dx < 0)
                else if (isTap) {
                    if (ev.eventTime - lastTapT < 320) { resetZoom(); lastTapT = 0 } else { lastTapT = ev.eventTime; listener?.onTap() }
                }
                if (zoom > 1.01f) listener?.onViewportChanged()
            }
            Mode.ERASE, Mode.PALM -> endErase()
            Mode.LASSO -> {
                val l = lasso?.toArray(); lasso = null
                if (l != null && l.size >= 6) {
                    selected.clear()
                    ink.items.filter { InkGeometry.inLasso(it, l) }.forEach { selected += it.id }
                    selBounds = InkGeometry.unionBounds(ink.items.filter { it.id in selected })?.let { RectF(it[0], it[1], it[2], it[3]) }
                    listener?.onSelectionChanged(selected.size)
                }
            }
            Mode.SEL_MOVE, Mode.SEL_SCALE -> commitSelectionTransform()
            Mode.SHAPE -> {
                val s = shapeStart; val e = shapeEnd
                if (s != null && e != null && hypot(e[0] - s[0], e[1] - s[1]) > 4) buildShape(s, e)?.let { ink.add(it); changed() }
                shapeStart = null; shapeEnd = null
            }
            Mode.MASK -> {
                val s = shapeStart; val e = shapeEnd
                if (s != null && e != null && abs(e[0] - s[0]) > 8 && abs(e[1] - s[1]) > 8)
                    ink.add(InkItem(InkIds.next(), InkKind.MASK, maskColor, 0f, floatArrayOf(s[0], s[1], e[0], e[1]))).also { changed() }
                shapeStart = null; shapeEnd = null
            }
            Mode.COMPASS_RADIUS -> { if (compassRadius < 5f) { compassCenter = null; compassRadius = 0f } else listener?.onCompassStage(2) }
            Mode.COMPASS_ARC -> {
                val c = compassCenter
                if (c != null && abs(compassSweep) > 0.03f) {
                    val full = abs(compassSweep) >= (2 * PI - 0.05).toFloat()
                    val pts = if (full) InkGeometry.ellipsePoints(c[0], c[1], compassRadius, compassRadius) else InkGeometry.arcPoints(c[0], c[1], compassRadius, compassStartAng, compassSweep)
                    ink.add(InkItem(InkIds.next(), InkKind.SHAPE, penColor, penWidth, pts, if (full) InkFlags.CLOSED else 0)); changed()
                }
                compassStartAng += compassSweep; compassSweep = 0f
            }
            else -> {}
        }
        if (mode != Mode.DRAW) active.clear()
        predicted = null
        eraserPos = null
        mode = Mode.NONE
        selTransform.reset()
        invalidate()
    }

    // ------------------------------------------------------------------ strokes

    private fun startStroke(id: Int, p: FloatArray, t: Long, snapToRuler: Boolean) {
        val hl = tool == Tool.HIGHLIGHTER
        val a = Active(id, if (hl) InkKind.HIGHLIGHTER else InkKind.PEN, if (hl) highlighterColor else penColor, if (hl) highlighterWidth else penWidth, t)
        a.snapped = snapToRuler
        // Front layer: opaque pen only (a translucent highlighter would look darker where the
        // layer and the committed stroke overlap for one frame), one writer at a time.
        a.front = inkPath == InkPath.FRONT && frontInk != null && !hl && !snapToRuler && active.isEmpty() && Color.alpha(a.color) == 255
        if (snapToRuler) { val q = ruler.project(p[0], p[1]); a.pts.add(q[0], q[1]) } else { a.pts.add(p[0], p[1]); a.path.moveTo(p[0], p[1]) }
        active[id] = a
        if (active.size == 1) { metrics.strokeStart(t); metrics.framesWhileDrawing(true) }
        if (a.front) {
            // A dot at once where the pen touched.
            tmpPt[0] = p[0]; tmpPt[1] = p[1]; pageToView.mapPoints(tmpPt)
            val dot = Path().apply { moveTo(tmpPt[0], tmpPt[1]); lineTo(tmpPt[0] + 0.01f, tmpPt[1]) }
            frontInk?.draw(dot, a.color, a.width * pxPerUnit(), t)
        }
    }

    /**
     * Adds one touch point. Constant work per point: reads the last points in place (no copy of
     * the stroke), no allocation, and the live path is split into pieces of [PIECE] curves so the
     * GPU only re-rasterises the newest piece each frame. Same smoothing as before (quadratic
     * curves through the midpoints), so the stroke looks the same.
     */
    private fun addPoint(a: Active, vx: Float, vy: Float) {
        if (inkPath == InkPath.COMPAT_011) { addPoint011(a, vx, vy); return }
        val t = tmpPt; t[0] = vx; t[1] = vy; viewToPage.mapPoints(t)
        val px = t[0]; val py = t[1]
        val q = a.pts
        if (a.snapped) {
            val r = ruler.project(px, py)
            if (q.size >= 4) { val x0 = q[0]; val y0 = q[1]; q.clear(); q.add(x0, y0) }
            q.add(r[0], r[1]); return
        }
        if (hypot(px - q.lastX(), py - q.lastY()) < 0.35f) return // sub-pixel jitter
        q.add(px, py)
        val n = q.size
        if (n < 6) return
        val cx = q[n - 4]; val cy = q[n - 3]
        val mx = (cx + q[n - 2]) / 2; val my = (cy + q[n - 1]) / 2
        if (n == 6) {
            val m0x = (q[0] + q[2]) / 2; val m0y = (q[1] + q[3]) / 2
            a.path.lineTo(m0x, m0y)
            if (a.front) frontSegment(a, q[0], q[1]).lineTo2(m0x, m0y)
            a.lastMidX = m0x; a.lastMidY = m0y
        }
        a.path.quadTo(cx, cy, mx, my)
        if (a.front) {
            val b = frontSegment(a, a.lastMidX, a.lastMidY)
            t[0] = cx; t[1] = cy; pageToView.mapPoints(t); val vcx = t[0]; val vcy = t[1]
            t[0] = mx; t[1] = my; pageToView.mapPoints(t)
            b.quadTo(vcx, vcy, t[0], t[1])
        }
        a.lastMidX = mx; a.lastMidY = my
        if (++a.segs >= PIECE && a.kind == InkKind.PEN) {
            // Round caps make the joint invisible (pen only: a translucent highlighter would show it).
            a.done += a.path; a.path = Path().apply { moveTo(mx, my) }; a.segs = 0
        }
    }

    /** The front-layer path for this MotionEvent, started at page point (x, y). */
    private fun frontSegment(a: Active, x: Float, y: Float): Path {
        a.frontBatch?.let { return it }
        val t = tmpPt; t[0] = x; t[1] = y; pageToView.mapPoints(t)
        return Path().apply { moveTo(t[0], t[1]) }.also { a.frontBatch = it }
    }
    private fun Path.lineTo2(x: Float, y: Float) { val t = tmpPt; t[0] = x; t[1] = y; pageToView.mapPoints(t); lineTo(t[0], t[1]) }

    /** The 0.1.1 point handling, unchanged (copies the whole stroke on every point). Comparison only. */
    private fun addPoint011(a: Active, vx: Float, vy: Float) {
        val p = toPage(vx, vy)
        if (a.snapped) {
            val q = ruler.project(p[0], p[1])
            if (a.pts.size >= 4) { val arr = a.pts.toArray(); a.pts.clear(); a.pts.add(arr[0], arr[1]) }
            a.pts.add(q[0], q[1]); return
        }
        val lx = a.pts.lastX(); val ly = a.pts.lastY()
        if (hypot(p[0] - lx, p[1] - ly) < 0.35f) return // sub-pixel jitter
        a.pts.add(p[0], p[1])
        val n = a.pts.size
        if (n >= 6) {
            val arr = a.pts.toArray()
            val mx = (arr[n - 4] + arr[n - 2]) / 2; val my = (arr[n - 3] + arr[n - 1]) / 2
            if (n == 6) { val m0x = (arr[0] + arr[2]) / 2; val m0y = (arr[1] + arr[3]) / 2; a.path.lineTo(m0x, m0y) }
            a.path.quadTo(arr[n - 4], arr[n - 3], mx, my)
        }
    }

    private fun commitStroke(a: Active) {
        val pts = a.pts.toArray()
        if (pts.isEmpty()) return
        if (a.snapped && pts.size >= 4) {
            val line = floatArrayOf(pts[0], pts[1], pts[pts.size - 2], pts[pts.size - 1])
            ink.add(InkItem(InkIds.next(), InkKind.SHAPE, a.color, a.width, line, 0)); changed(); return
        }
        val simplified = if (pts.size > 8) InkGeometry.simplify(pts, 0.12f) else pts
        val item = InkItem(InkIds.next(), a.kind, a.color, a.width, simplified)
        ink.add(item)
        if (smartShapes && a.kind == InkKind.PEN) {
            ShapeRecognizer.recognize(pts)?.let { r ->
                ink.replace(listOf(item), listOf(InkItem(InkIds.next(), InkKind.SHAPE, a.color, a.width, r.pts, if (r.closed) InkFlags.CLOSED else 0)))
                listener?.onShapeRecognized(r.name)
            }
        }
        changed()
    }

    private fun cancelActive() {
        if (active.values.any { it.front }) frontInk?.clear()
        if (active.isNotEmpty()) { metrics.strokeEnd(); metrics.framesWhileDrawing(false) }
        active.clear(); shapeStart = null; shapeEnd = null; lasso = null; predicted = null
    }

    private fun buildShape(s: FloatArray, e: FloatArray): InkItem? {
        val l = min(s[0], e[0]); val r = max(s[0], e[0]); val t = min(s[1], e[1]); val b = max(s[1], e[1])
        val (pts, flags) = when (tool) {
            Tool.LINE -> floatArrayOf(s[0], s[1], e[0], e[1]) to 0
            Tool.ARROW -> floatArrayOf(s[0], s[1], e[0], e[1]) to InkFlags.ARROW_END
            Tool.RECT -> floatArrayOf(l, t, r, t, r, b, l, b) to InkFlags.CLOSED
            Tool.ELLIPSE -> InkGeometry.ellipsePoints((l + r) / 2, (t + b) / 2, (r - l) / 2, (b - t) / 2) to InkFlags.CLOSED
            Tool.TRIANGLE -> floatArrayOf((l + r) / 2, t, r, b, l, b) to InkFlags.CLOSED
            Tool.RIGHT_TRIANGLE -> floatArrayOf(s[0], s[1], s[0], e[1], e[0], e[1]) to InkFlags.CLOSED
            Tool.MASK -> return InkItem(0, InkKind.MASK, maskColor, 0f, floatArrayOf(s[0], s[1], e[0], e[1]))
            else -> return null
        }
        return InkItem(InkIds.next(), InkKind.SHAPE, penColor, penWidth, pts, flags)
    }

    // ------------------------------------------------------------------ erasing

    private fun beginErase() { eraseBatchRemoved = ArrayList(); eraseBatchAdded = ArrayList() }

    /** Erasing is grouped into one undo step per gesture. */
    private fun eraseAt(p: FloatArray, r: Float, whole: Boolean) {
        eraserPos = p
        val removed = ArrayList<InkItem>(); val added = ArrayList<InkItem>()
        for (it in ink.items) {
            if (it.kind == InkKind.MASK && tool != Tool.STROKE_ERASER) continue // masks: only the stroke eraser
            if (whole) { if (InkGeometry.hits(it, p[0], p[1], r)) removed += it }
            else InkGeometry.eraseAt(it, p[0], p[1], r)?.let { pieces -> removed += it; added += pieces }
        }
        if (removed.isNotEmpty()) {
            ink.replaceNoHistory(removed, added)
            // Track net effect for a single undo entry.
            val addedIds = eraseBatchAdded.mapTo(HashSet()) { it.id }
            for (x in removed) if (x.id in addedIds) eraseBatchAdded.removeAll { it.id == x.id } else eraseBatchRemoved += x
            eraseBatchAdded.addAll(added)
            inkNodeVersion = -1
        }
        invalidate()
    }

    private fun endErase() {
        if (eraseBatchRemoved.isNotEmpty() || eraseBatchAdded.isNotEmpty()) {
            ink.recordHistory(eraseBatchRemoved, eraseBatchAdded); changed()
        }
        beginErase()
    }

    // ------------------------------------------------------------------ selection

    private fun commitSelectionTransform() {
        if (selTransform.isIdentity || selected.isEmpty()) return
        val v = FloatArray(9); selTransform.getValues(v)
        val s = v[Matrix.MSCALE_X]; val tx = v[Matrix.MTRANS_X]; val ty = v[Matrix.MTRANS_Y]
        val old = ink.items.filter { it.id in selected }
        // Matrix maps p -> s*p + t; InkItem.transformed uses o + (p-o)*s + d, so use o = 0.
        val new = old.map { it.transformed(InkIds.next(), tx, ty, s, 0f, 0f) }
        ink.replace(old, new)
        selected.clear(); new.forEach { selected += it.id }
        selBounds = InkGeometry.unionBounds(new)?.let { RectF(it[0], it[1], it[2], it[3]) }
        selTransform.reset(); changed()
    }

    fun clearSelection() {
        if (selected.isEmpty() && selBounds == null) return
        selected.clear(); selBounds = null; selTransform.reset()
        listener?.onSelectionChanged(0); inkNodeVersion = -1; invalidate()
    }

    private fun toggleMaskAt(p: FloatArray) {
        val m = ink.items.lastOrNull { it.kind == InkKind.MASK && InkGeometry.hits(it, p[0], p[1], 0f) } ?: return
        if (!revealed.add(m.id)) revealed.remove(m.id)
        inkNodeVersion = -1; invalidate()
    }

    private fun clampViewport() {
        val z = zoom
        if (z <= 1.001f) { vp.reset(); return }
        val v = FloatArray(9); vp.getValues(v)
        val w = width.toFloat(); val h = height.toFloat()
        v[Matrix.MTRANS_X] = v[Matrix.MTRANS_X].coerceIn(w - w * z, 0f)
        v[Matrix.MTRANS_Y] = v[Matrix.MTRANS_Y].coerceIn(h - h * z, 0f)
        vp.setValues(v)
    }

    private fun changed() { inkNodeVersion = -1; invalidate(); listener?.onInkChanged() }

    private companion object { const val PIECE = 32 }

    // ================================================================== overlays

    /** Straight edge. Pen strokes started near its edge are snapped to a straight line. */
    inner class Ruler {
        var cx = 0f; var cy = 0f; var angle = 0f; var len = 0f; var thick = 0f
        fun reset(pageH: Float) { cx = PAGE_UNITS / 2; cy = pageH / 2; angle = 0f; len = PAGE_UNITS * 0.6f; thick = 56f }
        private fun local(x: Float, y: Float): FloatArray {
            val dx = x - cx; val dy = y - cy; val c = cos(-angle); val s = sin(-angle)
            return floatArrayOf(dx * c - dy * s, dx * s + dy * c)
        }
        fun hitBody(x: Float, y: Float): Boolean { val l = local(x, y); return abs(l[0]) <= len / 2 && l[1] >= -thick / 2 && l[1] <= thick / 2 }
        /** Near the top (writing) edge, outside the body. */
        fun nearEdge(x: Float, y: Float, tol: Float): Boolean { val l = local(x, y); return abs(l[0]) <= len / 2 + tol && l[1] < -thick / 2 + tol && l[1] > -thick / 2 - tol * 2 }
        fun project(x: Float, y: Float): FloatArray {
            val l = local(x, y)
            val lx = l[0].coerceIn(-len / 2, len / 2); val ly = -thick / 2 - penWidth / 2
            val c = cos(angle); val s = sin(angle)
            return floatArrayOf(cx + lx * c - ly * s, cy + lx * s + ly * c)
        }
        fun draw(c: Canvas, g: Paint, f: Paint, t: Paint, u: Float) {
            c.save(); c.translate(cx, cy); c.rotate(Math.toDegrees(angle.toDouble()).toFloat())
            f.color = Color.argb(200, 255, 248, 220); c.drawRect(-len / 2, -thick / 2, len / 2, thick / 2, f)
            g.color = Color.rgb(120, 90, 20); g.strokeWidth = 1.2f * u * density; c.drawRect(-len / 2, -thick / 2, len / 2, thick / 2, g)
            val unit = 25f // one "cm" of the board grid = 25 page units (40 per page width)
            t.textSize = 11f; t.textAlign = Paint.Align.CENTER; t.color = Color.rgb(80, 60, 10)
            var k = 0
            var x = -len / 2
            while (x <= len / 2 + 0.01f) {
                val major = k % 2 == 0
                c.drawLine(x, -thick / 2, x, -thick / 2 + if (major) 16f else 9f, g)
                if (major) c.drawText("${k / 2}", x, -thick / 2 + 28f, t)
                x += unit / 2; k++
            }
            c.restore(); g.color = Color.rgb(15, 76, 129)
        }
    }

    /** Semicircular protractor with a draggable measuring arm. */
    inner class Protractor {
        var cx = 0f; var cy = 0f; var r = 0f; var rotation = 0f
        /** Angle between the base line and the arm, radians (0..PI). */
        var needle = (PI / 3).toFloat()
        fun reset(pageH: Float) { cx = PAGE_UNITS / 2; cy = pageH * 0.7f; r = 190f; rotation = 0f }
        private fun local(x: Float, y: Float): FloatArray {
            val dx = x - cx; val dy = y - cy; val c = cos(-rotation); val s = sin(-rotation)
            return floatArrayOf(dx * c - dy * s, dx * s + dy * c)
        }
        fun hitBody(x: Float, y: Float): Boolean { val l = local(x, y); return l[1] <= 8f && sqrt(l[0] * l[0] + l[1] * l[1]) <= r }
        fun hitNeedle(x: Float, y: Float, tol: Float): Boolean {
            val a = rotation - needle
            return hypot(x - (cx + r * 1.05f * cos(a)), y - (cy + r * 1.05f * sin(a))) < tol * 1.6f
        }
        fun setNeedleFrom(x: Float, y: Float) {
            val l = local(x, y)
            needle = atan2(-l[1], l[0]).coerceIn(0f, PI.toFloat())
        }
        fun draw(c: Canvas, g: Paint, f: Paint, t: Paint, u: Float) {
            c.save(); c.translate(cx, cy); c.rotate(Math.toDegrees(rotation.toDouble()).toFloat())
            f.color = Color.argb(150, 225, 240, 255)
            val oval = RectF(-r, -r, r, r)
            c.drawArc(oval, 180f, 180f, true, f)
            g.color = Color.rgb(15, 76, 129); g.strokeWidth = 1.2f * u * density
            c.drawArc(oval, 180f, 180f, true, g)
            t.textSize = 12f; t.textAlign = Paint.Align.CENTER; t.color = Color.rgb(15, 50, 90)
            for (d in 0..180) {
                val a = Math.toRadians(-d.toDouble()).toFloat()
                val l = when { d % 10 == 0 -> 18f; d % 5 == 0 -> 12f; else -> 6f }
                c.drawLine(r * cos(a), r * sin(a), (r - l) * cos(a), (r - l) * sin(a), g)
                if (d % 10 == 0) c.drawText("$d", (r - 32f) * cos(a), (r - 32f) * sin(a) + 4f, t)
            }
            // Arm
            val a = -needle
            g.color = Color.rgb(198, 40, 40); g.strokeWidth = 2f * u * density
            c.drawLine(0f, 0f, r * 1.05f * cos(a), r * 1.05f * sin(a), g)
            f.color = Color.rgb(198, 40, 40); c.drawCircle(r * 1.05f * cos(a), r * 1.05f * sin(a), 10f, f)
            c.drawCircle(0f, 0f, 4f, f)
            t.textSize = 26f; t.color = Color.rgb(198, 40, 40)
            c.drawText("${Math.round(Math.toDegrees(needle.toDouble()))}°", 0f, -r * 0.45f, t)
            c.restore(); g.color = Color.rgb(15, 76, 129)
        }
    }
}
