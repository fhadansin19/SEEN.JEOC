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
import com.seen.jeoc.Level
import com.seen.jeoc.Prefs

/**
 * ชุดสี V6 "VIP": พื้นดำกราไฟต์ · ฟ้า = สีหลัก/ปกติ · แดง = เตือนเท่านั้น · ทองแชมเปญ = แบรนด์
 * สีบอก "ความรุนแรง" ส่วนไอคอนบอก "ชนิด"
 */
data class Palette(
    val dark: Boolean,
    val bg: Color,
    val panel: Color,
    val grid: Color,
    val text: Color,
    val dim: Color,
    val track: Color,
    val accent: Color,   // ฟ้า — ปุ่มหลัก แท็บที่เลือก สถานะปกติ
    val danger: Color,   // แดงสำหรับตัวอักษร
    val warn: Color,     // แดงอ่อน — เฝ้าระวัง
    val card: Color,
    val border: Color,
    val muted: Color,
    val gold: Color,
    val red: Color,      // แดงทึบสำหรับพื้น/ป้าย "เตือน"
    val suspect: Color,  // ขาว — ต้องสงสัย
    val royal: Color,    // น้ำเงินกลางของแถบสีธง
    val onAccent: Color,
)

val DarkPal = Palette(
    dark = true, bg = Color(0xFF0B0D12), panel = Color(0xFF14171F), grid = Color(0x22FFFFFF),
    text = Color(0xFFF5F7FA), dim = Color(0xFF9AA3B2), track = Color(0xFF1C212B),
    accent = Color(0xFF4AA8FF), danger = Color(0xFFFF4D57), warn = Color(0xFFFF8A8F),
    card = Color(0xFF171B24), border = Color(0xFF242A36), muted = Color(0xFF737D8E),
    gold = Color(0xFFD4AF61), red = Color(0xFFE5141E), suspect = Color(0xFFE6EAF2),
    royal = Color(0xFF1F4FD1), onAccent = Color(0xFF0B0D12),
)

val LightPal = Palette(
    dark = false, bg = Color(0xFFF4F6FA), panel = Color(0xFFFFFFFF), grid = Color(0x1A000000),
    text = Color(0xFF0D1B3A), dim = Color(0xFF45587F), track = Color(0xFFDDE3EE),
    accent = Color(0xFF1F6FD1), danger = Color(0xFFC1121F), warn = Color(0xFFD64550),
    card = Color(0xFFF7F9FC), border = Color(0xFFDCE3F0), muted = Color(0xFF6B7A99),
    gold = Color(0xFFA9842F), red = Color(0xFFD7141E), suspect = Color(0xFF0D1B3A),
    royal = Color(0xFF1F4FD1), onAccent = Color(0xFFFFFFFF),
)

// ===== V8.0 Tactical skins =====
/** Tactical OD — เขียวยุทธวิธี/เขียวจอเรดาร์ เน้นสนาม */
val TacticalPal = Palette(
    dark = true, bg = Color(0xFF0A0F0A), panel = Color(0xFF111A12), grid = Color(0x2240C060),
    text = Color(0xFFE9F3E6), dim = Color(0xFF9EB89C), track = Color(0xFF17241A),
    accent = Color(0xFF8FD14F), danger = Color(0xFFFF5B54), warn = Color(0xFFFFB454),
    card = Color(0xFF14211A), border = Color(0xFF28402C), muted = Color(0xFF6E856E),
    gold = Color(0xFFD4AF61), red = Color(0xFFE5141E), suspect = Color(0xFFE6EFE0),
    royal = Color(0xFF3B7A3B), onAccent = Color(0xFF07140A),
)

/** Carbon — เทา/คาร์บอน มินิมอล เน้นข้อมูล */
val CarbonPal = Palette(
    dark = true, bg = Color(0xFF0E0F11), panel = Color(0xFF16181C), grid = Color(0x18FFFFFF),
    text = Color(0xFFECEEF2), dim = Color(0xFF9AA0AB), track = Color(0xFF1E2126),
    accent = Color(0xFF79A7CC), danger = Color(0xFFFF5964), warn = Color(0xFFE0A24D),
    card = Color(0xFF17191D), border = Color(0xFF2A2E35), muted = Color(0xFF6C7079),
    gold = Color(0xFFC9A24B), red = Color(0xFFE5141E), suspect = Color(0xFFECEEF2),
    royal = Color(0xFF3A6EA5), onAccent = Color(0xFF0A0F14),
)

/** NVG Night — เขียวฟอสเฟอร์ล้วน หรี่แสง (กลางคืน/ซุ่ม) */
val NvgPal = Palette(
    dark = true, bg = Color(0xFF030A03), panel = Color(0xFF061206), grid = Color(0x2234FF55),
    text = Color(0xFF7CFF7A), dim = Color(0xFF3FBF4A), track = Color(0xFF0A1E0A),
    accent = Color(0xFF39FF6A), danger = Color(0xFFFF5A4A), warn = Color(0xFFE8E86A),
    card = Color(0xFF071807), border = Color(0xFF104A16), muted = Color(0xFF2A7A30),
    gold = Color(0xFF8FE08F), red = Color(0xFFFF4D57), suspect = Color(0xFFBFFFB0),
    royal = Color(0xFF2FA0FF), onAccent = Color(0xFF021002),
)

/** ชื่อชุดสีสำหรับหน้าตั้งค่า (index ตรงกับ Prefs.skin) */
val SKIN_NAMES = listOf("Dark HUD", "Tactical OD", "Carbon", "NVG Night", "สว่าง")
fun paletteOf(skin: Int): Palette = when (skin) {
    1 -> TacticalPal; 2 -> CarbonPal; 3 -> NvgPal; 4 -> LightPal; else -> DarkPal
}

val LocalPal = staticCompositionLocalOf { DarkPal }

/** สีของย่าน ปรับให้เข้มขึ้นในโหมดสว่างเพื่อให้อ่านง่าย */
fun Palette.band(b: Band): Color = Color(b.argb).let { if (dark) it else lerp(it, Color.Black, 0.30f) }
fun Palette.of(argb: Long): Color = Color(argb).let { if (dark) it else lerp(it, Color.Black, 0.20f) }

/** สีพื้นของป้าย/ไอคอนตามระดับความรุนแรง */
fun Palette.lvlFill(l: Level): Color = when (l) {
    Level.ALERT -> red; Level.WATCH -> warn; Level.SUSPECT -> suspect; Level.INFO -> accent
}

/** สีไอคอน/ตัวอักษรที่วางบนพื้นสีระดับ */
fun Palette.lvlOn(l: Level): Color = when (l) {
    Level.ALERT -> Color.White
    Level.SUSPECT -> if (dark) bg else Color.White
    else -> if (dark) bg else Color.White
}

/** สีตัวอักษรระดับบนพื้นเข้ม */
fun Palette.lvlText(l: Level): Color = when (l) {
    Level.ALERT -> danger; Level.WATCH -> warn; Level.SUSPECT -> suspect; Level.INFO -> accent
}

@Composable
fun JeocTheme(content: @Composable () -> Unit) {
    val skin by Prefs.skin.collectAsState()
    val pal = paletteOf(skin)
    val dark = pal.dark
    val scheme = if (dark) darkColorScheme(
        primary = pal.accent, onPrimary = pal.onAccent, background = pal.bg, surface = pal.bg,
        onBackground = pal.text, onSurface = pal.text, surfaceVariant = pal.panel, error = pal.danger,
    ) else lightColorScheme(
        primary = pal.accent, onPrimary = pal.onAccent, background = pal.bg, surface = pal.bg,
        onBackground = pal.text, onSurface = pal.text, surfaceVariant = pal.panel, error = pal.danger,
    )
    CompositionLocalProvider(LocalPal provides pal) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
