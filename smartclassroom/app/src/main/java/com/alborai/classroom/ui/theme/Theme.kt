package com.alborai.classroom.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.alborai.classroom.R

/** Al Borai identity: deep classroom blue + chalk-gold accent. */
object AB {
    val Primary = Color(0xFF0F4C81)
    val PrimaryDark = Color(0xFF0A2F52)
    val Accent = Color(0xFFF2A900)
    val Bg = Color(0xFFF4F6F9)
    val Surface = Color.White
    val Ink = Color(0xFF1B2733)
    val Muted = Color(0xFF66768A)
    val Danger = Color(0xFFC62828)
    val Success = Color(0xFF2E7D32)
    val ToolbarBg = Color(0xF01B2733)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Cairo = FontFamily(
    Font(R.font.cairo, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.cairo, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.cairo, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.cairo, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

private fun t(size: Int, w: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = Cairo, fontSize = size.sp, fontWeight = w)

@Composable
fun AlBoraiTheme(uiScale: Float = 1f, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = AB.Primary, onPrimary = Color.White, secondary = AB.Accent, onSecondary = AB.Ink,
            background = AB.Bg, surface = AB.Surface, onSurface = AB.Ink, onBackground = AB.Ink,
            surfaceVariant = Color(0xFFE8EDF3), error = AB.Danger,
        ),
        typography = Typography(
            displaySmall = t(34, FontWeight.Bold), headlineMedium = t(28, FontWeight.Bold), headlineSmall = t(24, FontWeight.Bold),
            titleLarge = t(22, FontWeight.Bold), titleMedium = t(18, FontWeight.SemiBold), titleSmall = t(16, FontWeight.SemiBold),
            bodyLarge = t(17), bodyMedium = t(15), bodySmall = t(13), labelLarge = t(16, FontWeight.SemiBold),
            labelMedium = t(14, FontWeight.Medium), labelSmall = t(12, FontWeight.Medium),
        ),
    ) {
        // The whole app is Arabic: right-to-left regardless of the board's system language.
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Rtl,
            LocalDensity provides Density(d.density * uiScale, d.fontScale),
        ) { content() }
    }
}
