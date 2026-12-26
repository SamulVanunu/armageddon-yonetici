package com.armageddon.yonetici.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.armageddon.yonetici.data.ThemeMode

data class Ak(
    val dark: Boolean, val bg: Color, val card: Color, val cardHi: Color, val line: Color, val text: Color, val dim: Color,
    val blue: Color, val blueText: Color, val track: Color, val bar: Color,
)

private val Dark = Ak(true, Color(0xFF04060B), Color(0xFF0E121C), Color(0xFF151B29), Color(0xFF1D2536), Color(0xFFF3F6FC), Color(0xFF97A1B5),
    Color(0xFF1478FF), Color(0xFF4DA3FF), Color(0xFF212736), Color(0xFF0A0D15))
private val Light = Ak(false, Color(0xFFF3F6FB), Color(0xFFFFFFFF), Color(0xFFE6EFFE), Color(0xFFDCE3EE), Color(0xFF0D1524), Color(0xFF56627A),
    Color(0xFF0F68E8), Color(0xFF0B5BD0), Color(0xFFDCE3EE), Color(0xFFFFFFFF))

val LocalAk = staticCompositionLocalOf { Dark }
val ak: Ak @Composable get() = LocalAk.current
val Danger = Color(0xFFFF5A4F)

@Composable
fun isDark(mode: ThemeMode) = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }

@Composable
fun ArmageddonTheme(dark: Boolean, content: @Composable () -> Unit) {
    val a = if (dark) Dark else Light
    val m = if (dark) darkColorScheme(primary = a.blue, onPrimary = Color.White, background = a.bg, onBackground = a.text, surface = a.card, onSurface = a.text,
        onSurfaceVariant = a.dim, surfaceContainer = a.card, surfaceContainerHigh = a.cardHi, surfaceContainerHighest = a.track, outline = a.line, outlineVariant = a.line,
        secondaryContainer = a.cardHi, onSecondaryContainer = a.text, error = Danger)
    else lightColorScheme(primary = a.blue, onPrimary = Color.White, background = a.bg, onBackground = a.text, surface = a.card, onSurface = a.text,
        onSurfaceVariant = a.dim, surfaceContainer = a.card, surfaceContainerHigh = a.card, surfaceContainerHighest = a.track, outline = a.line, outlineVariant = a.line,
        secondaryContainer = a.cardHi, onSecondaryContainer = a.text, error = Color(0xFFC62F25))
    CompositionLocalProvider(LocalAk provides a) { MaterialTheme(colorScheme = m) { TvInput { androidx.compose.material3.ProvideTextStyle(androidx.compose.ui.text.TextStyle(letterSpacing = androidx.compose.ui.unit.TextUnit(0f, androidx.compose.ui.unit.TextUnitType.Sp)), content) } } }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TvInput(content: @Composable () -> Unit) {
    if (!LocalTv.current) return content()
    val strong = androidx.compose.material3.RippleConfiguration(Color(0xFF7CB9FF), androidx.compose.material.ripple.RippleAlpha(draggedAlpha = .3f, focusedAlpha = .42f, hoveredAlpha = .12f, pressedAlpha = .5f))
    CompositionLocalProvider(androidx.compose.foundation.LocalIndication provides TvFocus, androidx.compose.material3.LocalRippleConfiguration provides strong, content = content)
}
