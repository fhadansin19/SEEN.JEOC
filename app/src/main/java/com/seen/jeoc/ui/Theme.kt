package com.seen.jeoc.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.seen.jeoc.Band
import com.seen.jeoc.Prefs

/** ชุดสีของแอป ใช้ได้ทั้งโหมดสว่างและมืด */
data class Palette(
    val dark: Boolean,
    val bg: Color,
    val panel: Color,
    val grid: Color,
    val text: Color,
    val dim: Color,
    val track: Color,
    val accent: Color,
    val danger: Color,
    val warn: Color,
)

val DarkPal = Palette(
    dark = true, bg = Color(0xFF05080C), panel = Color(0xFF0B1118), grid = Color(0x26FFFFFF),
    text = Color(0xFFF1F5F9), dim = Color(0xFF8A99A8), track = Color(0xFF1C252E),
    accent = Color(0xFF00E676), danger = Color(0xFFFF1744), warn = Color(0xFFFFA000),
)

val LightPal = Palette(
    dark = false, bg = Color(0xFFF3F5F7), panel = Color(0xFFFFFFFF), grid = Color(0x1F000000),
    text = Color(0xFF0E1620), dim = Color(0xFF5B6B7A), track = Color(0xFFDDE3E8),
    accent = Color(0xFF00A152), danger = Color(0xFFD50000), warn = Color(0xFFE65100),
)

val LocalPal = staticCompositionLocalOf { DarkPal }

/** สีของย่าน ปรับให้เข้มขึ้นในโหมดสว่างเพื่อให้อ่านง่าย */
fun Palette.band(b: Band): Color = Color(b.argb).let { if (dark) it else lerp(it, Color.Black, 0.30f) }
fun Palette.of(argb: Long): Color = Color(argb).let { if (dark) it else lerp(it, Color.Black, 0.20f) }

@Composable
fun JeocTheme(content: @Composable () -> Unit) {
    val mode by Prefs.theme.collectAsState()
    val dark = when (mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val pal = if (dark) DarkPal else LightPal
    val scheme = if (dark) darkColorScheme(
        primary = pal.accent, onPrimary = Color.Black, background = pal.bg, surface = pal.bg,
        onBackground = pal.text, onSurface = pal.text, surfaceVariant = pal.panel, error = pal.danger,
    ) else lightColorScheme(
        primary = pal.accent, onPrimary = Color.White, background = pal.bg, surface = pal.bg,
        onBackground = pal.text, onSurface = pal.text, surfaceVariant = pal.panel, error = pal.danger,
    )
    CompositionLocalProvider(LocalPal provides pal) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
