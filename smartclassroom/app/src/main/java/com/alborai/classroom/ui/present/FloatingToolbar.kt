package com.alborai.classroom.ui.present

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alborai.classroom.Settings
import com.alborai.classroom.ui.theme.AB
import kotlin.math.roundToInt

/** One toolbar button. */
class TbItem(
    val icon: ImageVector, val label: String, val tag: String,
    val selected: Boolean = false, val enabled: Boolean = true, val dot: Color? = null,
    val onClick: () -> Unit,
)

/** Placement rules of the floating toolbar (pure, unit-tested). Positions are fractions 0..1 of the free space. */
object ToolbarPlacement {
    /** Releasing within [snapPx] of an edge sticks the toolbar to it (0 = left, 1 = right). */
    fun snapX(xPx: Float, freePx: Float, snapPx: Float): Float {
        if (freePx <= 0f) return 1f
        return when {
            xPx <= snapPx -> 0f
            freePx - xPx <= snapPx -> 1f
            else -> (xPx / freePx).coerceIn(0f, 1f)
        }
    }
    fun clampY(f: Float) = f.coerceIn(0f, 1f)
    /** Button width per size (small, medium, large). */
    val widths = listOf(62, 74, 90)
    /** True when the toolbar is on the right half: extra panels open towards the left (screen centre). */
    fun onRight(fx: Float) = fx >= 0.5f
}

/**
 * Floating toolbar for a 75" board: drag the grip anywhere; released near the right or left edge it
 * sticks there. Three sizes, compact (the tools a teacher needs every minute) or expanded (all
 * tools in a second column), and a one-tap hide that leaves a small round button. Position, size and
 * mode are saved and come back after the app is closed.
 */
@Composable
fun FloatingToolbar(
    settings: Settings,
    primary: List<TbItem>,
    extra: List<TbItem>,
    counter: String,
    options: (@Composable () -> Unit)?,
    /** Space kept free at the top (the lesson's top bar with the close button). */
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    var fx by remember { mutableFloatStateOf(settings.toolbarX) }
    var fy by remember { mutableFloatStateOf(settings.toolbarY) }
    var size by remember { mutableIntStateOf(settings.toolbarSize.coerceIn(0, 2)) }
    var expanded by remember { mutableStateOf(settings.toolbarExpanded) }
    var hidden by remember { mutableStateOf(settings.toolbarHidden) }
    var tbW by remember { mutableIntStateOf(0) }
    var tbH by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val W = constraints.maxWidth.toFloat(); val H = constraints.maxHeight.toFloat()
        val margin = with(density) { 8.dp.toPx() }
        val top = with(density) { topInset.toPx() }
        val snap = with(density) { 140.dp.toPx() }
        val freeX = (W - tbW - 2 * margin).coerceAtLeast(0f)
        val freeY = (H - top - tbH - 2 * margin).coerceAtLeast(0f)
        val x = margin + fx * freeX; val y = top + margin + fy * freeY
        // Read by the long-lived drag gesture: always the current free space.
        val freeXNow by rememberUpdatedState(freeX)
        val freeYNow by rememberUpdatedState(freeY)
        val drag = Modifier.pointerInput(Unit) {
            detectDragGestures(
                onDragEnd = {
                    fx = ToolbarPlacement.snapX(fx * freeXNow, freeXNow, snap)
                    settings.toolbarX = fx; settings.toolbarY = fy
                },
            ) { change, d ->
                change.consume()
                val fxW = freeXNow; val fyH = freeYNow
                if (fxW > 0) fx = (fx + d.x / fxW).coerceIn(0f, 1f)
                if (fyH > 0) fy = ToolbarPlacement.clampY(fy + d.y / fyH)
            }
        }

        val btnW = ToolbarPlacement.widths[size]
        val iconDp = listOf(24, 28, 34)[size]
        val labelSp = listOf(11, 12, 14)[size]
        val right = ToolbarPlacement.onRight(fx)

        Box(Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset { IntOffset(x.roundToInt(), y.roundToInt()) }.onSizeChanged { tbW = it.width; tbH = it.height }) {
            if (hidden) {
                Box(
                    Modifier.size((btnW - 6).dp).clip(CircleShape).background(AB.ToolbarBg).border(2.dp, AB.Accent, CircleShape)
                        .then(drag).clickable { hidden = false; settings.toolbarHidden = false }.testTag("tb_show"),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Build, "إظهار الأدوات", tint = Color.White, modifier = Modifier.size(iconDp.dp)) }
                return@Box
            }
            // Panels open towards the middle of the screen. Row is RTL: its first child is on the right.
            Row(verticalAlignment = Alignment.Top) {
                val bar: @Composable () -> Unit = {
                    Surface(color = AB.ToolbarBg, shape = RoundedCornerShape(20.dp), shadowElevation = 6.dp) {
                        Column(Modifier.padding(5.dp).heightIn(max = with(density) { (H - top - 2 * margin).toDp() }), horizontalAlignment = Alignment.CenterHorizontally) {
                            // Grip: drag to move the toolbar.
                            Box(Modifier.width((btnW * (if (expanded) 2 else 1)).dp).height(34.dp).clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.08f)).then(drag).testTag("tb_handle"), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.DragIndicator, "اسحب لنقل الأدوات", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(26.dp))
                            }
                            Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.padding(vertical = 2.dp)) {
                                Mini(Icons.Filled.VisibilityOff, "إخفاء", "tb_hide") { hidden = true; settings.toolbarHidden = true }
                                Mini(Icons.Filled.FormatSize, "الحجم", "tb_size") { size = (size + 1) % 3; settings.toolbarSize = size }
                                Mini(if (expanded) Icons.Filled.UnfoldLess else Icons.Filled.UnfoldMore, if (expanded) "أقل" else "الكل", "tb_expand") {
                                    expanded = !expanded; settings.toolbarExpanded = expanded
                                }
                            }
                            HorizontalDivider(Modifier.width((btnW - 16).dp).padding(vertical = 2.dp), color = Color.White.copy(alpha = 0.2f))
                            Row(Modifier.verticalScroll(rememberScrollState())) {
                                val col1: @Composable () -> Unit = {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        for (it in primary) {
                                            if (it.tag == "fb_next") Text(counter, color = Color.White, fontSize = (labelSp + 3).sp, textAlign = TextAlign.Center,
                                                modifier = Modifier.width(btnW.dp).padding(vertical = 2.dp).testTag("fb_counter"), maxLines = 1)
                                            TbButton(it, btnW, iconDp, labelSp)
                                        }
                                    }
                                }
                                val col2: @Composable () -> Unit = {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) { for (it in extra) TbButton(it, btnW, iconDp, labelSp) }
                                }
                                if (!expanded) col1() else if (right) { col1(); col2() } else { col2(); col1() }
                            }
                        }
                    }
                }
                val panel: @Composable () -> Unit = { if (options != null) Box(Modifier.padding(horizontal = 8.dp)) { options() } }
                if (right) { bar(); panel() } else { panel(); bar() }
            }
        }
    }
}


@Composable
private fun TbButton(it: TbItem, w: Int, icon: Int, label: Int) {
    Column(
        Modifier.width(w.dp).clip(RoundedCornerShape(14.dp))
            .background(if (it.selected) AB.Accent.copy(alpha = 0.28f) else Color.Transparent)
            .clickable(enabled = it.enabled, onClick = it.onClick).padding(vertical = 5.dp).testTag(it.tag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Icon(it.icon, it.label, tint = if (!it.enabled) Color.White.copy(alpha = 0.3f) else if (it.selected) AB.Accent else Color.White, modifier = Modifier.size(icon.dp))
            if (it.dot != null) Box(Modifier.align(Alignment.BottomEnd).size((icon / 2.4f).dp).clip(CircleShape).background(it.dot).border(1.dp, Color.White, CircleShape))
        }
        Text(it.label, color = Color.White.copy(alpha = if (it.enabled) 0.92f else 0.3f), fontSize = label.sp, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun Mini(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).testTag(tag), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
    }
}

@Suppress("unused") private val keep = Modifier.fillMaxWidth()
