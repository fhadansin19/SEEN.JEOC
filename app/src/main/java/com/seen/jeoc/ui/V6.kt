package com.seen.jeoc.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.Ai
import com.seen.jeoc.Air
import com.seen.jeoc.Groups
import com.seen.jeoc.RGroup
import com.seen.jeoc.Analyzer
import com.seen.jeoc.Band
import com.seen.jeoc.Conv
import com.seen.jeoc.FSource
import com.seen.jeoc.FType
import com.seen.jeoc.Finding
import com.seen.jeoc.Findings
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Gt
import com.seen.jeoc.Guard
import com.seen.jeoc.HuntAudio
import com.seen.jeoc.Hub
import com.seen.jeoc.IncidentReport
import com.seen.jeoc.Interference
import com.seen.jeoc.LANGS
import com.seen.jeoc.Level
import com.seen.jeoc.MissionOpts
import com.seen.jeoc.MissionReport
import com.seen.jeoc.OverlayTx
import com.seen.jeoc.Phrases
import com.seen.jeoc.Prefs
import com.seen.jeoc.R
import com.seen.jeoc.Retention
import com.seen.jeoc.Sdr
import com.seen.jeoc.Sev
import com.seen.jeoc.SrcKind
import com.seen.jeoc.Sweep
import com.seen.jeoc.SigClass
import com.seen.jeoc.Translate
import com.seen.jeoc.Tts
import com.seen.jeoc.langName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/* ================================================================ ชิ้นส่วนร่วม V6 */

@Composable
fun Stripe(h: Dp = 3.dp) {
    val pal = LocalPal.current
    Row(Modifier.fillMaxWidth().height(h)) {
        Box(Modifier.weight(1f).fillMaxHeight().background(pal.red))
        Box(Modifier.weight(1f).fillMaxHeight().background(pal.royal))
        Box(Modifier.weight(1f).fillMaxHeight().background(pal.accent))
    }
}

@Composable
fun Pane(modifier: Modifier = Modifier, bg: Color? = null, border: Color? = null, pad: Dp = 14.dp, content: @Composable () -> Unit) {
    val pal = LocalPal.current
    val base = bg ?: pal.panel
    val shape = RoundedCornerShape(16.dp)
    // V7.3: ไล่เฉดบางๆ จากสว่างด้านบนลงล่าง ให้การ์ดดูมีมิติ (เฉพาะพื้นมาตรฐาน ไม่แตะพื้นสีเน้น)
    val fill = if (bg == null)
        Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(base.liftV6(0.08f), base, base.liftV6(-0.03f))))
    else Modifier.background(base)
    Box(
        modifier.fillMaxWidth().clip(shape).then(fill)
            .border(1.dp, border ?: pal.border, shape).padding(pad),
    ) { content() }
}

/** ปรับสีให้สว่าง (f>0) หรือเข้ม (f<0) เล็กน้อย เพื่อไล่เฉดให้ดูมีมิติ */
private fun Color.liftV6(f: Float): Color = if (f >= 0f)
    Color(red + (1 - red) * f, green + (1 - green) * f, blue + (1 - blue) * f, alpha)
else Color(red * (1 + f), green * (1 + f), blue * (1 + f), alpha)

@Composable
fun LvlTag(l: Level, small: Boolean = false) {
    val pal = LocalPal.current
    val (fg, bg) = when (l) {
        Level.ALERT -> Color.White to pal.red
        Level.WATCH -> pal.warn to pal.warn.copy(alpha = 0.16f)
        Level.SUSPECT -> (if (pal.dark) pal.bg else Color.White) to pal.suspect
        Level.INFO -> pal.accent to pal.accent.copy(alpha = 0.15f)
    }
    Text(
        l.th, fontSize = if (small) 10.sp else 11.sp, fontWeight = FontWeight.Bold, color = fg,
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** ปุ่ม V6: kind 0 = หลัก (ฟ้า) · 1 = รอง · 2 = อันตราย (กรอบแดง) */
@Composable
fun Btn(label: String, icon: ImageVector? = null, kind: Int = 1, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val pal = LocalPal.current
    val (bg, fg, bd) = when (kind) {
        0 -> Triple(pal.accent, pal.onAccent, Color.Transparent)
        2 -> Triple(Color.Transparent, pal.danger, pal.red)
        else -> Triple(pal.card, pal.text, pal.border)
    }
    Row(
        modifier.heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp)).background(bg).border(1.dp, bd, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Ic(icon, fg.copy(alpha = if (enabled) 1f else 0.4f), 18.dp); Spacer(Modifier.width(7.dp)) }
        Text(label, fontSize = 13.sp, fontWeight = if (kind == 0) FontWeight.Bold else FontWeight.SemiBold, color = fg.copy(alpha = if (enabled) 1f else 0.4f), maxLines = 1)
    }
}

@Composable
fun SegRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit, subs: List<String>? = null) {
    val pal = LocalPal.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Column(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (on) pal.accent else pal.card).border(1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(11.dp))
                    .clickable { onSelect(i) }.padding(vertical = 7.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text(o, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) pal.onAccent else pal.text, maxLines = 1)
                subs?.getOrNull(i)?.let { Text(it, fontSize = 10.sp, color = if (on) pal.onAccent.copy(alpha = 0.75f) else pal.dim, maxLines = 1) }
            }
        }
    }
}

@Composable
fun ToggleRow(label: String, on: Boolean, sub: String? = null, last: Boolean = false, onChange: (Boolean) -> Unit) {
    val pal = LocalPal.current
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 13.sp, color = pal.text)
                if (sub != null) Text(sub, fontSize = 11.sp, color = pal.muted)
            }
            Switch(
                checked = on, onCheckedChange = onChange,
                colors = SwitchDefaults.colors(checkedTrackColor = pal.accent, checkedThumbColor = pal.onAccent, uncheckedTrackColor = pal.track, uncheckedBorderColor = pal.border),
            )
        }
        if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(pal.border))
    }
}

@Composable
fun IconTile(icon: ImageVector, bg: Color, fg: Color, size: Dp = 44.dp, iconSize: Dp = 24.dp, border: Color? = null) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(bg).let { if (border != null) it.border(1.dp, border, RoundedCornerShape(12.dp)) else it },
        contentAlignment = Alignment.Center,
    ) { Ic(icon, fg, iconSize) }
}

fun typeIcon(f: Finding): ImageVector = when (f.type) {
    // ยังไม่ยืนยันว่าเป็นโดรน (เช่น ได้ยินจากเสียงอย่างเดียว) → ใช้ไอคอนคลื่นเสียง ไม่ใช่ไอคอนโดรน
    FType.DRONE -> if (f.unconfirmed) Ico.waves else Ico.drone
    FType.INTERFERENCE -> Ico.waves
    FType.GNSS -> Ico.gnss
    FType.EAVESDROP -> if (f.title.contains("กล้อง")) Ico.cam else Ico.mic
    FType.TRACKER -> Ico.pin
    FType.AIRCRAFT -> Ico.plane
    FType.NEWSIG -> Ico.wifi
}

// V7.9 ป้ายชนิดแหล่งหลักฐาน (สำหรับมิเตอร์ความเชื่อมั่น)
fun srcLabel(k: SrcKind): String = when (k) {
    SrcKind.WIFI -> "Wi-Fi"; SrcKind.BLE -> "BLE"; SrcKind.MIC -> "เสียง"; SrcKind.GNSS -> "GNSS"
    SrcKind.SDR -> "SDR"; SrcKind.AIR -> "อากาศยาน"; SrcKind.RID -> "Remote ID"
}

// V7.9 ประเมิน % ความเชื่อมั่นว่าเป็นโดรน จากหลักฐาน + การยืนยัน
fun confPct(f: Finding, confirmed: Boolean, cleared: Boolean): Int {
    if (cleared) return 5
    val base = when (f.confidence) { "สูง" -> 78; "กลาง" -> 58; "ต่ำ" -> 34; else -> 50 }
    val kinds = f.sources.map { it.kind }.distinct().size
    var p = base + (kinds - 1) * 8
    if (confirmed || f.sources.any { it.kind == SrcKind.RID }) p = maxOf(p, 95)
    return p.coerceIn(5, 99)
}

fun srcIcon(k: SrcKind): ImageVector = when (k) {
    SrcKind.WIFI -> Ico.wifi; SrcKind.BLE -> Ico.bt; SrcKind.MIC -> Ico.mic; SrcKind.GNSS -> Ico.gnss
    SrcKind.SDR -> Ico.sdr; SrcKind.AIR -> Ico.plane; SrcKind.RID -> Ico.drone
}

private fun elapsed(from: Long, now: Long = System.currentTimeMillis()): String {
    val s = ((now - from) / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d ชม.".format(s / 3600, (s / 60) % 60) else "%d:%02d".format(s / 60, s % 60)
}

/* ================================================================ โครงหลัก */

@Composable
fun MainScreen(onToggle: () -> Unit, onClear: () -> Unit) {
    var setupOpen by remember { mutableStateOf(false) }
    if (setupOpen) MissionSetupDialog(onDismiss = { setupOpen = false }) { setupOpen = false; onToggle() }
    val pal = LocalPal.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var more by rememberSaveable { mutableStateOf("") }
    // V7.6: เด้ง "มีอะไรใหม่" ครั้งแรกหลังอัปเดตเวอร์ชัน
    var whatsNew by remember { mutableStateOf(Prefs.lastWhatsNew != com.seen.jeoc.WhatsNew.latest) }
    if (whatsNew) WhatsNewDialog(
        onDismiss = { Prefs.lastWhatsNew = com.seen.jeoc.WhatsNew.latest; whatsNew = false },
        onOpen = { Prefs.lastWhatsNew = com.seen.jeoc.WhatsNew.latest; whatsNew = false; more = "whatsnew"; tab = 5 },
    )
    var talk by rememberSaveable { mutableStateOf("") }
    var detectSub by rememberSaveable { mutableIntStateOf(0) }
    var findingId by rememberSaveable { mutableStateOf<String?>(null) }
    var targetId by rememberSaveable { mutableStateOf<String?>(null) }
    var reportPick by rememberSaveable { mutableStateOf<String?>(null) }

    // V6.3: แท็บ 3 = รายงาน · แปลภาษาย้ายไป เพิ่มเติม → เครื่องมือ
    fun openReport(pick: String?) { reportPick = pick; findingId = null; targetId = null; talk = ""; more = "report"; tab = 5 }

    BackHandler(enabled = targetId != null || findingId != null || more.isNotEmpty() || talk.isNotEmpty() || tab != 0) {
        when {
            targetId != null -> targetId = null
            findingId != null -> findingId = null
            tab == 5 && talk.isNotEmpty() -> talk = ""
            tab == 5 && more.isNotEmpty() -> more = ""
            else -> tab = 0
        }
    }

    var unlocked by rememberSaveable { mutableStateOf(com.seen.jeoc.Prefs.pinLock.isEmpty()) }
    if (!unlocked) { PinGate { unlocked = true }; return }

    val fieldOn by FieldMode.on.collectAsState()
    if (fieldOn) { FieldModeScreen { FieldMode.on.value = false }; return }

    Surface(Modifier.fillMaxSize(), color = pal.bg) {
        Column(Modifier.fillMaxSize()) {
            Stripe()
            AppHeader({ if (Hub.running.value) onToggle() else setupOpen = true })
            MissionStrip()
            Box(Modifier.weight(1f)) {
                val tid = targetId
                val fid = findingId
                when {
                    tid != null -> TargetScreen(tid, onBack = { targetId = null }, onHunt = { targetId = null; findingId = null; tab = 1 })
                    fid != null -> FindingScreen(
                        fid, onBack = { findingId = null },
                        onMap = { findingId = null; tab = 1 },
                        onSweep = { sig -> Sweep.start(sig); findingId = null; tab = 2; detectSub = 1 },
                        onReport = { openReport(it) },
                        onTech = { targetId = it },
                        onGnss = { findingId = null; tab = 2; detectSub = 6 },
                    )
                    tab == 0 -> HomeV6(onFinding = { findingId = it }, onReport = { openReport(null) }, onMap = { tab = 1 })
                    tab == 1 -> Box(Modifier.fillMaxSize()) { MapTab(); CompassWarn(Modifier.align(Alignment.TopCenter).padding(top = 8.dp)) }
                    tab == 2 -> DetectV6(detectSub, { detectSub = it }, onFinding = { findingId = it })
                    tab == 3 -> CameraEoScreen()
                    tab == 4 -> SdrTab()
                    tab == 5 && more == "translate" -> when (talk) {
                        "phrases" -> Column { BackBar("วลีสำเร็จรูป") { talk = "" }; PhrasesV6() }
                        "split" -> Column { BackBar("แบ่งจอหันหน้าคุย") { talk = "" }; Box(Modifier.weight(1f)) { ConversationScreen(onPhrases = { talk = "phrases" }) } }
                        else -> Column {
                            BackBar("เพิ่มเติม › แปลภาษา (ทดลอง)") { more = "" }
                            Box(Modifier.weight(1f)) { TranslateTab(onPhrases = { talk = "phrases" }, onSplit = { talk = "split" }, onReport = { openReport(null) }) }
                        }
                    }
                    else -> MoreV6(more, onOpen = { if (it == "field") FieldMode.on.value = true else more = it }, reportPick = reportPick, onClear = onClear)
                }
            }
            BottomNav(if (findingId != null || targetId != null) -1 else tab) { i ->
                findingId = null; targetId = null
                if (i == tab && i == 5) { more = ""; talk = "" }
                tab = i
            }
        }
    }
}

@Composable
private fun PinGate(onOk: () -> Unit) {
    val pal = LocalPal.current
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = pal.bg) {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Ic(Ico.lock, pal.accent, 44.dp)
            Text("ใส่ PIN เพื่อเข้าใช้งาน", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.text, modifier = Modifier.padding(top = 14.dp))
            Text("SEEN.JEOC ถูกล็อกด้วย PIN", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            OutlinedTextField(
                pin, { pin = it.filter { c -> c.isDigit() }.take(6); err = false },
                Modifier.fillMaxWidth(0.6f), singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 24.sp, letterSpacing = 8.sp, color = pal.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            )
            if (err) Text("PIN ไม่ถูกต้อง", fontSize = 12.sp, color = pal.danger, modifier = Modifier.padding(top = 8.dp))
            Btn("ปลดล็อก", Ico.check, 0, Modifier.fillMaxWidth(0.6f).padding(top = 16.dp), enabled = pin.length in 4..6) {
                if (com.seen.jeoc.PinUtil.check(pin)) onOk() else { err = true; pin = "" }
            }
        }
    }
}

@Composable
private fun AppHeader(onToggle: () -> Unit) {
    val pal = LocalPal.current
    val running by Hub.running.collectAsState()
    val guard by Guard.enabled.collectAsState()
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.unit_logo), contentDescription = "ตราหน่วย", modifier = Modifier.height(36.dp))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SEEN.JEOC", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = pal.text, letterSpacing = 0.4.sp)
                Spacer(Modifier.width(6.dp))
                Text(
                    APP_VERSION, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = pal.bg,
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(pal.gold).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Text("ระบบเฝ้าระวังสัญญาณ · รับสัญญาณอย่างเดียว", fontSize = 10.sp, color = pal.dim, maxLines = 1)
        }
        Row(
            Modifier.height(36.dp).clip(RoundedCornerShape(999.dp)).background(if (guard) pal.accent.copy(alpha = 0.14f) else pal.card)
                .border(1.dp, if (guard) pal.accent.copy(alpha = 0.5f) else pal.border, RoundedCornerShape(999.dp))
                .clickable {
                    if (!guard && Guard.baseline.value == null) Guard.captureBaseline()
                    Guard.enabled.value = !guard
                    Hub.addEvent(Sev.INFO, if (!guard) "เปิดโหมดตั้งรับ" else "ปิดโหมดตั้งรับ", "")
                }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (guard) pal.accent else pal.muted))
            Spacer(Modifier.width(5.dp))
            Text("ตั้งรับ", fontSize = 12.sp, color = if (guard) pal.accent else pal.dim, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(7.dp))
        Box(
            Modifier.height(36.dp).clip(RoundedCornerShape(999.dp)).background(if (running) pal.red else pal.accent).clickable(onClick = onToggle).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) { Text(if (running) "หยุด" else "สแกน", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (running) Color.White else pal.onAccent) }
    }
}

@Composable
private fun MissionStrip() {
    val pal = LocalPal.current
    val start by Hub.sessionStart.collectAsState()
    val running by Hub.running.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val s = ((now - start) / 1000).coerceAtLeast(0)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(Prefs.mission, fontSize = 11.sp, color = pal.dim, maxLines = 1)
        Text("  •  ", fontSize = 11.sp, color = pal.border)
        Text(
            (if (running) "กำลังสแกน " else "หยุดสแกน ") + "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) +
                (if (running) " / เป้า ${Prefs.targetMin} นาที" else ""),
            fontSize = 11.sp, color = if (running && s >= Prefs.targetMin * 60) pal.accent else if (running) pal.dim else pal.muted, fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.weight(1f))
        if (running) { Box(Modifier.size(6.dp).clip(CircleShape).background(pal.danger)); Spacer(Modifier.width(4.dp)); Text("REC", fontSize = 10.sp, color = pal.danger, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun BottomNav(tab: Int, onTab: (Int) -> Unit) {
    val pal = LocalPal.current
    val items = listOf(Ico.home to "ภาพรวม", Ico.map to "แผนที่", Ico.detect to "ตรวจจับ", Ico.cam to "กล้อง", Ico.sdr to "SDR", Ico.more to "เพิ่มเติม")
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(pal.border))
        Row(Modifier.fillMaxWidth().background(if (pal.dark) Color(0xFF08090D) else pal.panel).padding(horizontal = 6.dp, vertical = 6.dp)) {
            items.forEachIndexed { i, (ic, label) ->
                val on = i == tab
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onTab(i) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp)).background(if (on) pal.accent.copy(alpha = 0.15f) else Color.Transparent).padding(horizontal = 10.dp, vertical = 3.dp),
                    ) { Ic(ic, if (on) pal.accent else pal.muted, 22.dp, label) }
                    Text(label, fontSize = 10.sp, color = if (on) pal.accent else pal.muted, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                }
            }
        }
    }
}

/* ================================================================ ภาพรวม */

@Composable
fun HomeV6(onFinding: (String) -> Unit, onReport: () -> Unit, onMap: () -> Unit = {}) {
    val pal = LocalPal.current
    val list by Findings.list.collectAsState()
    val area by Findings.area.collectAsState()
    val running by Hub.running.collectAsState()
    val log by Findings.log.collectAsState()
    val active = list.filter { it.level != Level.INFO }
    val info = list.filter { it.level == Level.INFO }
    val past = if (running) emptyList() else log.values.sortedWith(compareByDescending<Finding> { it.level.rank }.thenByDescending { it.lastSeen })
    val sigsNow by Hub.signals.collectAsState()
    val startT by Hub.sessionStart.collectAsState()
    var tickH by remember { mutableIntStateOf(0) }
    LaunchedEffect(running) { while (running) { delay(1000); tickH++ } }
    val sensors = remember(sigsNow, tickH) { MissionReport.sensorsOn() }
    // V6.4: เพิ่งเริ่มสแกนและเซนเซอร์ยังไม่พร้อม → ยังไม่บอกว่า "ปกติ"
    val warming = running && sensors < 3 && System.currentTimeMillis() - startT < 30_000
    Column(Modifier.fillMaxSize().verticalScrollV6().padding(horizontal = 16.dp)) {
        if (warming) Pane(bg = pal.card, pad = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), color = pal.accent, strokeWidth = 3.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("กำลังเปิดเซนเซอร์ $sensors/5", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = pal.text)
                    Text("รอให้ Wi‑Fi / Bluetooth / GNSS พร้อมก่อนประเมินพื้นที่", fontSize = 12.sp, color = pal.dim)
                }
            }
        } else AreaBanner(area, active.size, running, onReport, past.count { it.level != Level.INFO })
        RadarScope(Modifier.padding(top = 14.dp), onMap = onMap, onReport = onReport)
        if (!running && past.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("ข้อมูลล่าสุดก่อนหยุดสแกน", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.dim)
                Spacer(Modifier.weight(1f))
                Text("ไม่ใช่สถานะสด", fontSize = 11.sp, color = pal.muted)
            }
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) { past.take(6).forEach { f -> FindingCard(f, gone = true) { onFinding(f.id) } } }
        } else if (active.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("สิ่งที่ตรวจพบ", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Spacer(Modifier.weight(1f))
                Text("เรียงตามความรุนแรง", fontSize = 11.sp, color = pal.dim)
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { active.forEach { f -> FindingCard(f) { onFinding(f.id) } } }
        } else {
            CalmBlock(running)
        }
        if (info.isNotEmpty()) {
            Text("ข้อมูลทั่วไป", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { info.forEach { f -> FindingCard(f) { onFinding(f.id) } } }
        }
        SensorStrip(Modifier.padding(top = 14.dp))
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun Modifier.verticalScrollV6(): Modifier = this.verticalScroll(rememberScrollState())

@Composable
private fun AreaBanner(area: Level, count: Int, running: Boolean, onReport: () -> Unit, stopped: Int = 0) {
    val pal = LocalPal.current
    val c = if (!running) pal.muted else when (area) { Level.INFO -> pal.accent; else -> pal.lvlText(area) }
    val word = when { !running && stopped > 0 -> "หยุดสแกน"; !running -> "ยังไม่เริ่มสแกน"; else -> area.th }
    val sub = when {
        !running && stopped > 0 -> "รอบนี้พบ $stopped รายการ · กด “สแกน” เพื่อเฝ้าระวังต่อ"
        count > 0 -> "พบ $count สิ่งผิดปกติในพื้นที่"
        running -> "กำลังเฝ้าระวัง · ไม่พบสิ่งผิดปกติ"
        else -> "กดปุ่ม “สแกน” ด้านบนเพื่อเริ่มเฝ้าระวัง"
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.copy(alpha = 0.11f))
            .border(1.dp, c.copy(alpha = 0.38f), RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ic(if (count > 0) Ico.warn else if (!running) Ico.stop else Ico.check, c, 34.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(word, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = c, lineHeight = 26.sp)
            Text(sub, fontSize = 12.sp, color = pal.dim)
        }
        if (count > 0 || stopped > 0) {
            Row(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, c.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onReport).padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Ic(Ico.doc, c, 16.dp); Spacer(Modifier.width(5.dp)); Text("ทำรายงาน", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c) }
        }
    }
}

@Composable
fun FindingCard(f: Finding, gone: Boolean = false, onClick: () -> Unit) {
    val pal = LocalPal.current
    val a = if (gone) 0.55f else 1f
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).height(44.dp).clip(RoundedCornerShape(3.dp)).background(pal.lvlFill(f.level).copy(alpha = a)))
        Spacer(Modifier.width(11.dp))
        IconTile(typeIcon(f), pal.lvlFill(f.level).copy(alpha = a), pal.lvlOn(f.level))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(f.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = pal.text.copy(alpha = a), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(f.sub, fontSize = 11.5.sp, color = pal.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (f.why.isNotBlank()) Text(f.why, fontSize = 10.5.sp, color = pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (gone) Text("ไม่พบแล้ว", fontSize = 10.sp, color = pal.muted) else LvlTag(f.level, small = true)
            if (!gone && f.unconfirmed) Text("ยังไม่ยืนยัน", fontSize = 9.5.sp, color = pal.muted, modifier = Modifier.padding(top = 3.dp))
            Spacer(Modifier.height(6.dp))
            Text(if (gone) Analyzer.time(f.lastSeen).take(5) else elapsed(f.firstSeen), fontSize = 10.sp, color = pal.muted)
        }
    }
}

@Composable
private fun CalmBlock(running: Boolean) {
    val pal = LocalPal.current
    val sigs by Hub.signals.collectAsState()
    val last by Findings.lastIncident.collectAsState()
    val start by Hub.sessionStart.collectAsState()
    val inf = rememberInfiniteTransition(label = "radar")
    val p by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                listOf(1f, 0.7f, 0.38f).forEach { k -> drawCircle(pal.border, r * k, style = Stroke(1.dp.toPx())) }
                if (running) drawCircle(pal.accent.copy(alpha = (1f - p) * 0.55f), r * (0.3f + 0.7f * p), style = Stroke(1.5.dp.toPx()))
                drawCircle(pal.accent, 6.dp.toPx(), center = Offset(size.width / 2, size.height / 2))
            }
            Ic(Ico.radar, if (running) pal.accent else pal.muted, 40.dp)
        }
        Text(if (running) "ระบบกำลังสแกนพื้นที่" else "ระบบพร้อมเฝ้าระวัง", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.padding(top = 16.dp))
        Text(
            "เซนเซอร์ทำงานอยู่ หากตรวจพบสิ่งผิดปกติ\nระบบจะแจ้งขึ้นที่นี่ทันที พร้อมระบุชนิด",
            fontSize = 12.5.sp, color = pal.dim, textAlign = TextAlign.Center, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp),
        )
        val now = System.currentTimeMillis()
        val quiet = now - maxOf(last, start)
        Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Stat6("0", "สิ่งผิดปกติ", pal.text)
            Box(Modifier.padding(horizontal = 16.dp).width(1.dp).height(30.dp).background(pal.border))
            Stat6("${sigs.size}", "อุปกรณ์ปกติ", pal.text)
            Box(Modifier.padding(horizontal = 16.dp).width(1.dp).height(30.dp).background(pal.border))
            Stat6("%d:%02d".format(quiet / 3_600_000, (quiet / 60_000) % 60), "ไม่มีเหตุ (ชม.)", pal.accent)
        }
    }
}

@Composable
private fun Stat6(v: String, l: String, c: Color) {
    val pal = LocalPal.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(v, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = c)
        Text(l, fontSize = 10.sp, color = pal.dim)
    }
}

/* ================================================================ เรดาร์สนามคลื่น (อินโฟกราฟิกหน้าแรก) */
private fun rgColor(g: RGroup): Color = when (g) {
    RGroup.DRONE -> Color(0xFFFF4D57); RGroup.JAM -> Color(0xFFFF8A8F); RGroup.TRACKER -> Color(0xFFE9C46A)
    RGroup.CAMERA -> Color(0xFFFFA24D); RGroup.PHONE -> Color(0xFF4AA8FF); RGroup.WIFI -> Color(0xFF39E6E0)
    RGroup.BLE -> Color(0xFF9D7BFF); RGroup.WATCH -> Color(0xFF7FE0A3); RGroup.CELL -> Color(0xFF7C8594)
    RGroup.AIR -> Color(0xFF56E39F); RGroup.UNKNOWN -> Color(0xFF6F7B8E)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RadarScope(modifier: Modifier = Modifier, onMap: () -> Unit = {}, onReport: () -> Unit = {}) {
    val pal = LocalPal.current
    val running by Hub.running.collectAsState()
    val sigs by Hub.signals.collectAsState()
    val area by Findings.area.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(running) { while (running) { delay(1200); tick++ } }
    val sums = remember(sigs, tick) { Groups.summary(false) }
    val total = remember(sums) { sums.sumOf { it.devices.size } }
    val cats = RGroup.entries
    val inf = rememberInfiniteTransition(label = "radar2")
    val sweep by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart), label = "sw2")
    val lvlCol = if (!running) pal.muted else if (area == Level.INFO) pal.accent else pal.lvlText(area)
    var full by remember { mutableStateOf(false) }
    if (full) RadarFullDialog(onMap = { full = false; onMap() }, onReport = { full = false; onReport() }) { full = false }
    Pane(modifier.fillMaxWidth(), bg = pal.card, pad = 14.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ic(Ico.radar, pal.accent, 18.dp); Spacer(Modifier.width(7.dp))
                Text("เรดาร์สนามคลื่น", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable { full = true }.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Ic(Ico.overlay, pal.accent, 15.dp); Spacer(Modifier.width(4.dp))
                    Text("เต็มจอ", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.accent)
                }
                Spacer(Modifier.width(6.dp))
                Text(if (running) area.th else "หยุดสแกน", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = lvlCol)
            }
            Box(Modifier.fillMaxWidth().height(300.dp).padding(top = 10.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val cx = size.width / 2; val cy = size.height / 2
                    val R = (size.minDimension / 2) - 6.dp.toPx()
                    listOf(1f, 0.74f, 0.48f, 0.24f).forEach { k -> drawCircle(pal.border, R * k, Offset(cx, cy), style = Stroke(1.dp.toPx())) }
                    cats.forEachIndexed { i, _ ->
                        val a = Math.toRadians(-90.0 + i * 360.0 / cats.size)
                        drawLine(pal.border.copy(alpha = 0.5f), Offset(cx, cy), Offset((cx + Math.cos(a) * R).toFloat(), (cy + Math.sin(a) * R).toFloat()), 1.dp.toPx())
                    }
                    if (running) {
                        val sa = sweep * 360.0 - 90.0
                        for (t in 0..16) {
                            val aa = Math.toRadians(sa - t * 2.2)
                            drawLine(pal.accent.copy(alpha = (1f - t / 16f) * 0.22f), Offset(cx, cy), Offset((cx + Math.cos(aa) * R).toFloat(), (cy + Math.sin(aa) * R).toFloat()), 2.dp.toPx())
                        }
                        val sar = Math.toRadians(sa)
                        drawLine(pal.accent, Offset(cx, cy), Offset((cx + Math.cos(sar) * R).toFloat(), (cy + Math.sin(sar) * R).toFloat()), 1.6.dp.toPx())
                    }
                    sums.forEach { gs ->
                        val base = -90.0 + cats.indexOf(gs.g) * 360.0 / cats.size
                        val span = 360.0 / cats.size - 14.0
                        gs.devices.forEachIndexed { di, v ->
                            val ang = Math.toRadians(base + 7.0 + (di * 37.0) % span)
                            val fr = ((-40f - v.sig.maxLevel) / 60f).coerceIn(0.1f, 1f)
                            val px = (cx + Math.cos(ang) * R * fr).toFloat(); val py = (cy + Math.sin(ang) * R * fr).toFloat()
                            val threat = v.level != Level.INFO
                            val col = if (threat) pal.lvlFill(v.level) else rgColor(gs.g)
                            if (threat) drawCircle(col.copy(alpha = 0.35f), 9.dp.toPx(), Offset(px, py))
                            drawCircle(col, (if (threat) 4.5f else 3f).dp.toPx(), Offset(px, py))
                        }
                    }
                    drawCircle(pal.accent, 5.dp.toPx(), Offset(cx, cy))
                }
                Column(Modifier.align(Alignment.TopStart)) {
                    Text("$total", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = pal.text)
                    Text("สัญญาณ", fontSize = 10.sp, color = pal.dim)
                }
            }
            val present = sums.filter { it.devices.isNotEmpty() }
            if (present.isNotEmpty()) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                present.forEach { gs ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(if (gs.level != Level.INFO) pal.lvlFill(gs.level) else rgColor(gs.g)))
                        Spacer(Modifier.width(5.dp))
                        Text("${gs.g.short} ${gs.devices.size}", fontSize = 11.sp, color = pal.dim)
                    }
                }
            }
        }
    }
}

/* ===== Stage 2: เรดาร์เต็มจอ (ภาพรวมยุทธวิธี) ===== */
@Composable
private fun RadarFullDialog(onMap: () -> Unit, onReport: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val pal = LocalPal.current
        val ctx = LocalContext.current
        val running by Hub.running.collectAsState()
        val sigs by Hub.signals.collectAsState()
        val area by Findings.area.collectAsState()
        val list by Findings.list.collectAsState()
        val me by GeoStore.me.collectAsState()
        val heading by GeoStore.heading.collectAsState()
        var tick by remember { mutableIntStateOf(0) }
        LaunchedEffect(running) { while (running) { delay(1200); tick++ } }
        val sums = remember(sigs, tick) { Groups.summary(false) }
        val total = remember(sums) { sums.sumOf { it.devices.size } }
        val cats = RGroup.entries
        val inf = rememberInfiniteTransition(label = "radarF")
        val sweep by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart), label = "swF")
        val active = list.filter { it.level != Level.INFO }
        val top = active.maxByOrNull { it.level.rank }
        val ribbon = if (!running) pal.muted else if (area == Level.INFO) pal.accent else pal.lvlFill(area)

        Surface(color = pal.bg, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // Threat ribbon
                Row(
                    Modifier.fillMaxWidth().background(ribbon.copy(alpha = 0.16f)).border(1.dp, ribbon.copy(alpha = 0.5f), RoundedCornerShape(0.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Ic(Ico.radar, ribbon, 20.dp); Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (!running) "หยุดสแกน" else "ระดับพื้นที่: ${area.th}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = ribbon)
                        Text(top?.let { "เด่นสุด: ${it.title}" } ?: "ไม่มีรายการเฝ้าระวัง", fontSize = 11.5.sp, color = pal.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${active.size} เฝ้าระวัง", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ribbon)
                }

                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().padding(10.dp)) {
                        val cx = size.width / 2; val cy = size.height / 2
                        val R = (size.minDimension / 2) - 22.dp.toPx()
                        listOf(1f, 0.75f, 0.5f, 0.25f).forEach { k -> drawCircle(pal.border, R * k, Offset(cx, cy), style = Stroke(1.dp.toPx())) }
                        val lp = android.graphics.Paint().apply { color = pal.dim.toArgb(); textSize = 10.dp.toPx(); isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER }
                        cats.forEachIndexed { i, g ->
                            val a = Math.toRadians(-90.0 + i * 360.0 / cats.size)
                            val ex = (cx + Math.cos(a) * R).toFloat(); val ey = (cy + Math.sin(a) * R).toFloat()
                            drawLine(pal.border.copy(alpha = 0.5f), Offset(cx, cy), Offset(ex, ey), 1.dp.toPx())
                            val lx = (cx + Math.cos(a) * (R + 12.dp.toPx())).toFloat(); val ly = (cy + Math.sin(a) * (R + 12.dp.toPx())).toFloat() + 4.dp.toPx()
                            drawContext.canvas.nativeCanvas.drawText(g.short, lx, ly, lp)
                        }
                        if (running) {
                            val sa = sweep * 360.0 - 90.0
                            for (t in 0..18) {
                                val aa = Math.toRadians(sa - t * 2.2)
                                drawLine(pal.accent.copy(alpha = (1f - t / 18f) * 0.22f), Offset(cx, cy), Offset((cx + Math.cos(aa) * R).toFloat(), (cy + Math.sin(aa) * R).toFloat()), 2.dp.toPx())
                            }
                            val sar = Math.toRadians(sa)
                            drawLine(pal.accent, Offset(cx, cy), Offset((cx + Math.cos(sar) * R).toFloat(), (cy + Math.sin(sar) * R).toFloat()), 1.6.dp.toPx())
                        }
                        sums.forEach { gs ->
                            val base = -90.0 + cats.indexOf(gs.g) * 360.0 / cats.size
                            val span = 360.0 / cats.size - 14.0
                            gs.devices.forEachIndexed { di, v ->
                                val ang = Math.toRadians(base + 7.0 + (di * 37.0) % span)
                                val fr = ((-40f - v.sig.maxLevel) / 60f).coerceIn(0.1f, 1f)
                                val px = (cx + Math.cos(ang) * R * fr).toFloat(); val py = (cy + Math.sin(ang) * R * fr).toFloat()
                                val threat = v.level != Level.INFO
                                val col = if (threat) pal.lvlFill(v.level) else rgColor(gs.g)
                                if (threat) drawCircle(col.copy(alpha = 0.35f), 12.dp.toPx(), Offset(px, py))
                                drawCircle(col, (if (threat) 5.5f else 3.5f).dp.toPx(), Offset(px, py))
                            }
                        }
                        // ทิศที่เครื่องหันไป (ถ้ามีเข็มทิศ)
                        heading?.let {
                            val a = Math.toRadians(-90.0 + it)
                            drawLine(pal.suspect, Offset(cx, cy), Offset((cx + Math.cos(a) * R).toFloat(), (cy + Math.sin(a) * R).toFloat()), 2.dp.toPx())
                        }
                        drawCircle(pal.accent, 6.dp.toPx(), Offset(cx, cy))
                    }
                    // HUD มุมจอ
                    Column(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                        Text("$total", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = pal.text)
                        Text("สัญญาณ", fontSize = 10.sp, color = pal.dim)
                    }
                    Column(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalAlignment = Alignment.End) {
                        Text(if (GeoStore.fresh() != null) "GPS ✓" else "GPS…", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (GeoStore.fresh() != null) pal.accent else pal.warn)
                        heading?.let { Text("หันหน้า ${GeoStore.compass(it)} ${it.toInt()}°", fontSize = 11.sp, color = pal.dim) }
                    }
                    Text(com.seen.jeoc.Analyzer.time(System.currentTimeMillis()).take(5), Modifier.align(Alignment.BottomStart).padding(12.dp), fontSize = 12.sp, color = pal.dim)
                }

                // ปุ่มลัด
                Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("แผนที่", Ico.map, 1, Modifier.weight(1f)) { onMap() }
                    Btn("รายงาน", Ico.doc, 1, Modifier.weight(1f)) { onReport() }
                    Btn(if (running) "หยุด" else "เริ่ม", if (running) Ico.stop else Ico.radar, if (running) 1 else 0, Modifier.weight(1f)) {
                        if (running) com.seen.jeoc.Controller.stop() else com.seen.jeoc.Controller.start(ctx)
                    }
                    Btn("ปิด", Ico.chevron, 1, Modifier.weight(1f)) { onClose() }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SensorStrip(modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    val sigs by Hub.signals.collectAsState()
    val sats by Hub.sats.collectAsState()
    val audio by Hub.audioLevel.collectAsState()
    val sdr by Sdr.connected.collectAsState()
    val running by Hub.running.collectAsState()
    val now = System.currentTimeMillis()
    val wifi = running && sigs.values.any { (it.band == Band.WIFI24 || it.band == Band.WIFI5 || it.band == Band.WIFI6) && now - it.seen < 90_000 }
    val bt = running && sigs.values.any { it.band == Band.BLE && now - it.seen < 30_000 }
    val gnss = running && sats.any { it.cn0 > 0 }
    val mic = running && !audio.isNaN()
    val items = listOf(Triple(Ico.wifi, "Wi‑Fi", wifi), Triple(Ico.bt, "Bluetooth", bt), Triple(Ico.gnss, "GNSS", gnss), Triple(Ico.mic, "เสียง", mic), Triple(Ico.sdr, "SDR", sdr))
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(pal.panel).border(1.dp, pal.border, RoundedCornerShape(13.dp)).padding(horizontal = 14.dp, vertical = 11.dp)) {
        Column {
            Row {
                Text("เซนเซอร์ที่ทำงาน", fontSize = 11.sp, color = pal.dim); Spacer(Modifier.weight(1f))
                Text("${items.count { it.third }}/5", fontSize = 11.sp, color = if (items.all { it.third }) pal.accent else pal.muted)
            }
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items.forEach { (ic, name, on) ->
                    Row(
                        Modifier.clip(RoundedCornerShape(999.dp)).background(if (on) pal.accent.copy(alpha = 0.10f) else Color.Transparent)
                            .border(1.dp, if (on) pal.accent.copy(alpha = 0.45f) else pal.border, RoundedCornerShape(999.dp)).padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ic(ic, if (on) pal.accent else pal.muted, 15.dp); Spacer(Modifier.width(5.dp))
                        Text(if (on) name else "$name ปิด", fontSize = 11.5.sp, color = if (on) pal.text else pal.muted)
                    }
                }
            }
        }
    }
}

/* ================================================================ รายละเอียดสิ่งที่ตรวจพบ */

@Composable
fun FindingScreen(
    id: String, onBack: () -> Unit, onMap: () -> Unit, onSweep: (String) -> Unit,
    onReport: (String) -> Unit, onTech: (String) -> Unit, onGnss: () -> Unit,
) {
    val pal = LocalPal.current
    val list by Findings.list.collectAsState()
    val log by Findings.log.collectAsState()
    val trails by Findings.trail.collectAsState()
    val reg by GeoStore.registry.collectAsState()
    val live = list.firstOrNull { it.id == id }
    val f = live ?: log[id]
    var dfTarget by remember { mutableStateOf<String?>(null) }
    var dfOpen by remember { mutableStateOf(false) }
    if (dfOpen) DfDialog(dfTarget, f?.title ?: "เป้า") { dfOpen = false }
    Column(Modifier.fillMaxSize()) {
        BackBar("รายละเอียดสิ่งที่ตรวจพบ", onBack)
        if (f == null) { Text("ไม่พบรายการนี้แล้ว", color = pal.dim, modifier = Modifier.padding(16.dp)); return@Column }
        Column(Modifier.weight(1f).verticalScrollV6().padding(horizontal = 16.dp)) {
            Pane {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(typeIcon(f), pal.lvlFill(f.level), pal.lvlOn(f.level), 56.dp, 30.dp)
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = pal.text, modifier = Modifier.weight(1f, false))
                            Spacer(Modifier.width(8.dp)); LvlTag(f.level)
                        }
                        Text(f.sub, fontSize = 12.sp, color = pal.dim)
                        Text(
                            "พบ ${Analyzer.time(f.firstSeen).take(5)} · ล่าสุด ${Analyzer.time(f.lastSeen).take(5)} · นาน ${elapsed(f.firstSeen, f.lastSeen)}" +
                                if (live == null) " · ไม่พบแล้ว" else "",
                            fontSize = 11.sp, color = pal.muted,
                        )
                    }
                }
            }
            if (f.why.isNotBlank()) {
                Pane(Modifier.padding(top = 10.dp), bg = pal.card, pad = 12.dp) {
                    Column {
                        Text("ทำไมถึงอยู่ระดับ “${f.level.th}”", fontSize = 11.sp, color = pal.dim)
                        Text(f.why, fontSize = 13.sp, color = pal.text, modifier = Modifier.padding(top = 2.dp))
                        if (f.unconfirmed) Text("ยังไม่ยืนยัน — ควรยืนยันด้วยสายตา/วิทยุก่อนรายงานเป็นเหตุจริง", fontSize = 11.sp, color = pal.warn, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Fact(f.bearing?.let { "%.0f° ${GeoStore.compass(it)}".format(it) } ?: "—", "ทิศจากจุดตั้ง", Modifier.weight(1f))
                Fact(f.range ?: "—", "ระยะประมาณ", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Fact(f.dbm?.let { "${it.toInt()} dBm" } ?: "—", "แรงสัญญาณ", Modifier.weight(1f))
                Fact(f.confidence, "ความมั่นใจ", Modifier.weight(1f), pal.accent)
            }
            if (f.type == FType.DRONE) {
                val verdicts by com.seen.jeoc.Review.verdict.collectAsState()
                val confirmed = verdicts[f.id] == "ok"
                val cleared = verdicts[f.id] == "no"
                val pct = confPct(f, confirmed, cleared)
                val barC = when { pct >= 80 -> pal.danger; pct >= 55 -> Color(0xFFE9C46A); else -> pal.dim }
                Pane(Modifier.padding(top = 10.dp), bg = pal.card, pad = 14.dp) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("ความเชื่อมั่นว่าเป็นโดรน", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.weight(1f))
                            Text("$pct%", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = barC)
                        }
                        Box(Modifier.fillMaxWidth().height(10.dp).padding(top = 7.dp).clip(RoundedCornerShape(5.dp)).background(pal.border)) {
                            Box(Modifier.fillMaxWidth(pct / 100f).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(barC))
                        }
                        val kinds = f.sources.map { it.kind }.distinct()
                        Text(
                            "หลักฐาน: " + (if (kinds.isEmpty()) "—" else kinds.joinToString(" + ") { srcLabel(it) }) +
                                (if (confirmed) " · เจ้าหน้าที่ยืนยันแล้ว" else if (cleared) " · ตรวจแล้วไม่ใช่" else ""),
                            fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(top = 7.dp),
                        )
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Btn(if (confirmed) "✓ ยืนยันแล้ว" else "ยืนยันว่าเป็นโดรน", Ico.drone, if (confirmed) 0 else 1, Modifier.weight(1.4f)) {
                                com.seen.jeoc.Review.set(f.id, if (confirmed) null else "ok")
                            }
                            Btn(if (cleared) "✓ ไม่ใช่" else "ตรวจแล้วไม่ใช่", Ico.shield, 1, Modifier.weight(1f)) {
                                com.seen.jeoc.Review.set(f.id, if (cleared) null else "no")
                            }
                        }
                        Text("ยืนยันแล้วจะผูกเข้ารายงานว่า “เจ้าหน้าที่ยืนยัน”", fontSize = 10.sp, color = pal.muted, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            if (f.bearing != null) CompassWarn(Modifier.padding(top = 8.dp))
            if (f.bearing == null && f.posKind?.contains("ตำแหน่งเรา") == true && f.type != FType.AIRCRAFT) {
                Text(
                    "ยังบอกทิศไม่ได้ — พิกัดนี้เป็นตำแหน่งเราเอง ระยะคิดจากแรงสัญญาณ · กด “ติดตามทิศ” แล้วเดินวน/เปลี่ยนจุดยืน 3 จุดขึ้นไปเพื่อหาทิศ",
                    fontSize = 11.sp, color = pal.muted, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (f.lat != null && f.lon != null || f.macs.isNotEmpty()) {
                val clip = LocalClipboardManager.current
                Pane(Modifier.padding(top = 10.dp), bg = pal.card, pad = 12.dp) {
                    Column {
                        if (f.lat != null && f.lon != null) {
                            Text("พิกัด · ${f.posKind ?: ""}", fontSize = 11.sp, color = pal.dim)
                            Text("%.6f, %.6f".format(f.lat, f.lon), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = pal.text, fontFamily = FontFamily.Monospace)
                            com.seen.jeoc.Mgrs.of(f.lat, f.lon)?.let { Text("MGRS $it", fontSize = 12.5.sp, color = pal.dim, fontFamily = FontFamily.Monospace) }
                        }
                        if (f.macs.isNotEmpty()) {
                            Text("MAC", fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(top = 6.dp))
                            f.macs.distinct().take(6).forEach { m -> Text(m, fontSize = 13.sp, color = pal.text, fontFamily = FontFamily.Monospace) }
                        }
                        Text(
                            "คัดลอกพิกัด/MAC", fontSize = 12.sp, color = pal.accent,
                            modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable {
                                val s = listOfNotNull(
                                    if (f.lat != null && f.lon != null) "%.6f, %.6f".format(f.lat, f.lon) + (com.seen.jeoc.Mgrs.of(f.lat, f.lon)?.let { " · MGRS $it" } ?: "") else null,
                                    f.macs.distinct().joinToString(", ").ifBlank { null },
                                ).joinToString("\n")
                                clip.setText(AnnotatedString(s))
                            }.padding(vertical = 4.dp),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                val nk = f.sources.map { if (it.kind == SrcKind.BLE) SrcKind.WIFI else it.kind }.distinct().size
                Text("หลักฐาน ${f.sources.size} รายการ · $nk ชนิดเซนเซอร์", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Spacer(Modifier.weight(1f))
                if (f.packets > 1) Text("รวม ${f.packets} สัญญาณเป็น 1 รายการ", fontSize = 11.sp, color = pal.gold)
            }
            f.sources.forEach { s -> SourceRow(s) }
            trails[id]?.takeIf { it.isNotEmpty() }?.let { tr ->
                Text("ระดับตลอดช่วงเวลา", fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                Row(Modifier.fillMaxWidth().height(10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    tr.forEachIndexed { i, (t, l) ->
                        val end = tr.getOrNull(i + 1)?.first ?: f.lastSeen
                        Box(Modifier.weight(((end - t).coerceAtLeast(1000)).toFloat()).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(pal.lvlFill(l)))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(Analyzer.time(tr.first().first).take(5), fontSize = 10.sp, color = pal.muted); Spacer(Modifier.weight(1f))
                    Text(Analyzer.time(f.lastSeen).take(5), fontSize = 10.sp, color = pal.muted)
                }
            }
            if (live != null && f.type != FType.AIRCRAFT) {
                Text(
                    "แจ้งผิด — สิ่งนี้ไม่ใช่ของจริง", fontSize = 12.sp, color = pal.danger,
                    modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(8.dp)).clickable { Findings.dismiss(f); onBack() }.padding(vertical = 8.dp),
                )
            }
            if (f.targetId != null) {
                Text(
                    "ข้อมูลเทคนิคของเป้า (สัญญาณ กราฟ รุ่น) ›", fontSize = 12.sp, color = pal.accent,
                    modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(8.dp)).clickable { onTech(f.targetId) }.padding(vertical = 8.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val known = f.sigIds.isNotEmpty() && f.sigIds.all { it in reg }
            when (f.type) {
                FType.DRONE, FType.TRACKER -> {
                    Btn("หาทิศ", Ico.target, 0, Modifier.weight(1.3f)) {
                        // มีสัญญาณ RF → เริ่มโหมดวิทยุ; ไม่มี (เช่น เจอด้วยเสียง) → เปิดหน้าหาทิศโหมดเสียง
                        dfTarget = f.sigIds.filter { Hub.signals.value[it] != null }.maxByOrNull { Hub.signals.value[it]?.level ?: -200f }
                        dfOpen = true
                    }
                    Btn(if (known) "ยกเลิกฝ่ายเรา" else "ฝ่ายเรา", Ico.flag, 1, Modifier.weight(1f), enabled = f.sigIds.isNotEmpty()) {
                        f.sigIds.forEach { s -> if ((s in reg) == known) GeoStore.toggleRegistry(s) }
                    }
                }
                FType.INTERFERENCE, FType.GNSS -> {
                    Btn("หาทิศแหล่งรบกวน", Ico.target, 0, Modifier.weight(1.5f)) {
                        val hz = com.seen.jeoc.RfBandWatch.bands.firstOrNull { it.key == f.id }?.hz ?: 1_575_420_000L
                        dfTarget = "jam:$hz"; dfOpen = true
                    }
                    Btn("GNSS", Ico.gnss, 1, Modifier.weight(0.9f)) { onGnss() }
                }
                FType.EAVESDROP -> {
                    Btn("ตรวจหาจุด", Ico.target, 0, Modifier.weight(1.3f), enabled = f.sigIds.isNotEmpty()) { onSweep(f.sigIds.first()) }
                    Btn("ปลอดภัย", Ico.shield, 1, Modifier.weight(1f), enabled = f.sigIds.isNotEmpty()) { f.sigIds.forEach { Sweep.markSafe(it) }; onBack() }
                }
                FType.NEWSIG -> Btn("รู้จักทั้งหมด", Ico.flag, 1, Modifier.weight(1f)) { GeoStore.registry.value.let { r -> f.sigIds.forEach { if (it !in r) GeoStore.toggleRegistry(it) } } }
                FType.AIRCRAFT -> Btn("ดูบนแผนที่", Ico.map, 0, Modifier.weight(1.3f)) { onMap() }
            }
            Btn("ใส่รายงาน", Ico.doc, 1, Modifier.weight(1f)) { onReport(f.id) }
        }
    }
}

@Composable
private fun Fact(v: String, l: String, modifier: Modifier, c: Color? = null) {
    val pal = LocalPal.current
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 9.dp)) {
        Text(v, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c ?: pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(l, fontSize = 10.5.sp, color = pal.dim)
    }
}

@Composable
private fun SourceRow(s: FSource) {
    val pal = LocalPal.current
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(srcIcon(s.kind), pal.accent.copy(alpha = 0.12f), pal.accent, 36.dp, 20.dp, pal.accent.copy(alpha = 0.35f))
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(s.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.detail, fontSize = 11.sp, color = pal.dim, maxLines = 2)
            }
            Text(Analyzer.time(s.t).take(5), fontSize = 10.5.sp, color = pal.muted)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(pal.border))
    }
}

/* ================================================================ ตรวจจับ */

@Composable
fun DetectV6(sub: Int, onSub: (Int) -> Unit, onFinding: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScrollV6().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("สิ่งที่ตรวจพบ", "ดักฟัง/กล้อง", "เสียง", "สเปกตรัม", "สัญญาณ", "โดรน", "GNSS", "กราฟย่าน", "สเปกตรัม SDR").forEachIndexed { i, s -> Chip(s, sub == i) { onSub(i) } }
        }
        Box(Modifier.weight(1f)) {
            when (sub) {
                0 -> FindingsList(onFinding)
                1 -> SweepScreen()
                2 -> AcousticTab()
                3 -> SpectrumTab()
                4 -> SignalsTab()
                5 -> DroneTab()
                6 -> Column { GnssStatusCard(); InterferenceCard(); GnssTab() }
                8 -> SdrSpectrumTab()
                else -> OverviewTab()
            }
        }
    }
}

@Composable
private fun Modifier.horizontalScrollV6(): Modifier = this.horizontalScroll(rememberScrollState())

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FindingsList(onFinding: (String) -> Unit) {
    val pal = LocalPal.current
    val list by Findings.list.collectAsState()
    val log by Findings.log.collectAsState()
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var showGone by rememberSaveable { mutableStateOf(false) }
    val liveIds = list.map { it.id }.toSet()
    val gone = log.values.filter { it.id !in liveIds }.sortedByDescending { it.lastSeen }
    val types = (list + gone).map { it.type }.distinct()
    Column(Modifier.fillMaxSize().verticalScrollV6().padding(horizontal = 16.dp)) {
        CategoryPanel()
        FlowRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("ทั้งหมด", filter == null) { filter = null }
            types.forEach { t -> Chip(t.th, filter == t.name) { filter = t.name } }
        }
        val cur = list.filter { filter == null || it.type.name == filter }
        if (cur.isEmpty()) Text("ตอนนี้ไม่พบสิ่งผิดปกติ", fontSize = 13.sp, color = pal.dim, modifier = Modifier.padding(vertical = 10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) { cur.forEach { f -> FindingCard(f) { onFinding(f.id) } } }
        if (gone.isNotEmpty()) {
            ToggleRow("แสดงรายการที่หายไปแล้วในรอบนี้ (${gone.size})", showGone, last = true) { showGone = it }
            if (showGone) Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                gone.filter { filter == null || it.type.name == filter }.forEach { f -> FindingCard(f, gone = true) { onFinding(f.id) } }
            }
        }
        Text(
            "สีบอกความรุนแรง · ไอคอนบอกชนิด — ทุกชนิดแจ้งด้วยมาตรฐานเดียวกัน", fontSize = 11.sp, color = pal.muted,
            modifier = Modifier.padding(vertical = 14.dp),
        )
    }
}

/* ================================================================ ตรวจหาดักฟัง / กล้อง */

@Composable
fun SweepScreen() {
    val pal = LocalPal.current
    val active by Sweep.active.collectAsState()
    val sus by Sweep.suspects.collectAsState()
    val sel by Sweep.selected.collectAsState()
    val trail by Sweep.trail.collectAsState()
    val normal by Sweep.normalCount.collectAsState()
    val start by Sweep.startedAt.collectAsState()
    val sigs by Hub.signals.collectAsState()
    val running by Hub.running.collectAsState()
    val huntOn by HuntAudio.on.collectAsState()
    var car by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { HuntAudio.stop() } }
    Column(Modifier.fillMaxSize().verticalScrollV6().padding(horizontal = 16.dp)) {
        Box(Modifier.padding(bottom = 8.dp)) { SegRow(listOf("ห้อง / พื้นที่", "ตรวจรถ"), if (car) 1 else 0, { car = it == 1 }, listOf("ดักฟัง · กล้อง", "ตัวติดตาม · GPS")) }
        Pane(Modifier.padding(top = 4.dp), pad = 16.dp) {
            if (active) {
                val name = sel?.let { sigs[it]?.name } ?: "—"
                val lv = trail.lastOrNull { !it.isNaN() } ?: Float.NaN
                val (word, d) = Sweep.trend()
                val bars = Sweep.bars(lv)
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(pal.accent)); Spacer(Modifier.width(7.dp))
                        Text("กำลังสแกน · ${elapsed(start)}", fontSize = 11.5.sp, color = pal.accent)
                        Spacer(Modifier.weight(1f))
                        Text("ติดตาม: $name", fontSize = 11.sp, color = pal.dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
                    }
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Bottom) {
                        Column {
                            Text(word, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = pal.text, lineHeight = 38.sp)
                            Text(
                                (if (lv.isNaN()) "ไม่มีสัญญาณ" else "${lv.toInt()} dBm") + if (d != 0f) " · %+.0f dB".format(d) else "",
                                fontSize = 12.sp, color = pal.dim,
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Row(Modifier.weight(1f).height(42.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
                            (0 until 5).forEach { i ->
                                val on = i < bars
                                Box(Modifier.weight(1f).height((14 + i * 7).dp).clip(RoundedCornerShape(4.dp)).background(if (!on) pal.track else if (i >= 3) pal.warn else pal.accent))
                            }
                        }
                    }
                    Text("ยิ่งแท่งเต็ม ยิ่งเข้าใกล้ตัวส่งสัญญาณ · เดินช้าๆ แล้วสังเกตคำว่า “ใกล้ขึ้น”", fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(top = 10.dp))
                    // V7.5: เสียงตามล่า — ยิ่งเข้าใกล้ยิ่งถี่/สูง (ไกเกอร์)
                    Btn(if (huntOn) "🔊 ปิดเสียงตามล่า" else "🔈 เปิดเสียงตามล่า (ยิ่งใกล้ยิ่งถี่)", null, if (huntOn) 0 else 1, Modifier.fillMaxWidth().padding(top = 10.dp)) { HuntAudio.toggle() }
                    if (huntOn) Text("ใช้หูฟังในพื้นที่ลับ (OPSEC) · เสียงคลิกถี่ขึ้น = เข้าใกล้ตัวอุปกรณ์", fontSize = 11.sp, color = pal.accent, modifier = Modifier.padding(top = 6.dp))
                }
            } else {
                Column {
                    Text("ตรวจหาเครื่องดักฟัง / กล้องแอบถ่าย", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                    Text(
                        "แอปคัดกรองอุปกรณ์ที่ส่งสัญญาณ Wi‑Fi/Bluetooth ผิดสังเกต เช่น ชื่อแบบกล้อง IP หรืออุปกรณ์ไม่รู้จักที่อยู่นิ่งจุดเดิมนาน " +
                            "แล้วใช้มาตรวัดใกล้–ไกลช่วยเดินหาจุดติดตั้ง",
                        fontSize = 12.sp, color = pal.dim, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
                    )
                    Btn(if (running) "เริ่มสแกน" else "เริ่มสแกน (กดสแกนด้านบนก่อน)", Ico.target, 0, Modifier.fillMaxWidth(), enabled = running) { Sweep.start() }
                }
            }
        }
        if (car) CarCheckPanel(active, sel, running) else {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ต้องสงสัย ${sus.size} รายการ", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
            Spacer(Modifier.weight(1f))
            Text("ซ่อนอุปกรณ์ปกติ $normal รายการ", fontSize = 11.sp, color = pal.muted)
        }
        if (sus.isEmpty()) Text("ยังไม่พบอุปกรณ์ต้องสงสัย — เดินสำรวจช้าๆ รอบพื้นที่", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(vertical = 6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            sus.forEach { s ->
                val on = active && sel == s.id
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.card)
                        .border(if (on) 1.5.dp else 1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(14.dp))
                        .clickable { if (active) Sweep.select(s.id) else if (running) Sweep.start(s.id) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconTile(when (s.kind) { Sweep.SKind.CAMERA -> Ico.cam; Sweep.SKind.WATCH -> Ico.watch; else -> Ico.mic }, pal.suspect, if (pal.dark) pal.bg else Color.White, 42.dp, 23.dp)
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.why, fontSize = 11.sp, color = pal.dim, maxLines = 2)
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        s.kind.tag, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (pal.dark) pal.bg else Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(pal.suspect).padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
        }
        Pane(Modifier.padding(top = 12.dp), bg = pal.card, pad = 13.dp) {
            Text(
                "คัดกรองเบื้องต้นเท่านั้น ไม่การันตี — อุปกรณ์ที่บันทึกในตัวโดยไม่ส่งสัญญาณ หรือ Bluetooth ที่จับคู่แล้วไม่โฆษณาตัวเอง " +
                    "มือถือตรวจไม่พบ ควรยืนยันด้วยเครื่องตรวจเฉพาะ (RF detector / NLJD / ตรวจเลนส์)",
                fontSize = 11.5.sp, color = pal.dim, lineHeight = 17.sp,
            )
        }
        if (active) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("หยุดสแกน", null, 1, Modifier.weight(1f)) { Sweep.stop() }
                Btn("ทำเครื่องหมายปลอดภัย", Ico.shield, 1, Modifier.weight(1.4f), enabled = sel != null) { sel?.let { Sweep.markSafe(it) } }
            }
        } else Spacer(Modifier.height(18.dp))
    }
}

/* ================================================================ แปลภาษา */

private val QUICK = listOf("km-KH" to "เขมร", "lo-LA" to "ลาว", "my-MM" to "พม่า", "ms-MY" to "มลายู", "zh-CN" to "จีน", "en-US" to "อังกฤษ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TranslateTab(onPhrases: () -> Unit, onSplit: () -> Unit, onReport: () -> Unit) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val lines by Conv.lines.collectAsState()
    val listening by Conv.listening.collectAsState()
    val partial by Conv.partial.collectAsState()
    val err by Conv.error.collectAsState()
    val top by Conv.topLang.collectAsState()
    val bot by Conv.bottomLang.collectAsState()
    val overlay by OverlayTx.running.collectAsState()
    var more by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        Tts.init(ctx)
        if (Conv.lines.value.isEmpty() && Conv.topLang.value != Prefs.talkLang && Conv.bottomLang.value == "th-TH") Conv.topLang.value = Prefs.talkLang
    }
    val other = if (bot.startsWith("th")) top else bot
    val local = Translate.mlkitSupports("th-TH", other)
    val gtErr by Gt.lastError.collectAsState()
    Column(Modifier.fillMaxSize()) {
        if (gtErr != null && !local) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                    .background(pal.gold.copy(alpha = 0.10f)).border(1.dp, pal.gold.copy(alpha = 0.45f), RoundedCornerShape(12.dp)).padding(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Ic(Ico.warn, pal.gold, 20.dp); Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(gtErr ?: "", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                    Text(
                        if (Ai.hasKey()) "ตอนนี้แปลด้วย AI สำรองให้แทน · แก้คีย์ได้ที่ ตั้งค่า" else "แก้คีย์ได้ที่ เพิ่มเติม › ตั้งค่า · หรือใส่คีย์ AI เพื่อใช้แปลสำรอง",
                        fontSize = 11.sp, color = pal.dim,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("แปลภาษา", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.text)
                Text("คุยต่อหน้า · ภาษาเพื่อนบ้านก่อน", fontSize = 11.sp, color = pal.dim)
            }
            Row(
                Modifier.height(40.dp).clip(RoundedCornerShape(999.dp)).background(if (overlay) pal.accent.copy(alpha = 0.15f) else pal.card)
                    .border(1.dp, if (overlay) pal.accent else pal.border, RoundedCornerShape(999.dp))
                    .clickable { OverlayTx.toggle(ctx); if (!OverlayTx.canDraw(ctx)) note = "อนุญาต “แสดงทับแอปอื่น” ในหน้าที่เด้งขึ้น แล้วกดอีกครั้ง" }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Ic(Ico.overlay, pal.accent, 16.dp); Spacer(Modifier.width(6.dp)); Text(if (overlay) "ปิดกล่องลอย" else "กล่องลอย", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.accent) }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Pane(pad = 12.dp) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("เรา", fontSize = 10.5.sp, color = pal.dim); Text(langName(bot), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.text)
                        }
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(pal.track).border(1.dp, pal.border, CircleShape).clickable { Conv.swap() },
                            contentAlignment = Alignment.Center,
                        ) { Ic(Ico.swap, pal.accent, 20.dp, "สลับภาษา") }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("คู่สนทนา", fontSize = 10.5.sp, color = pal.dim); Text(langName(top), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.accent)
                        }
                    }
                    val (badge, bc) = when {
                        local -> "แปลในเครื่อง · ไม่ส่งข้อมูลออก" to pal.accent
                        Gt.hasKey() -> "แปลออนไลน์ (Google) · ข้อความออกนอกเครื่อง" to pal.warn
                        else -> "ภาษานี้ต้องใส่ Google Cloud key ใน ตั้งค่า" to pal.warn
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                        Row(
                            Modifier.clip(RoundedCornerShape(999.dp)).background(bc.copy(alpha = 0.12f)).border(1.dp, bc.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { Box(Modifier.size(6.dp).clip(CircleShape).background(bc)); Spacer(Modifier.width(5.dp)); Text(badge, fontSize = 10.5.sp, color = bc) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("เลือกภาษาคู่สนทนา", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(6.dp).clip(CircleShape).background(pal.accent)); Text(" ในเครื่อง   ", fontSize = 10.sp, color = pal.dim)
                Box(Modifier.size(6.dp).clip(CircleShape).background(pal.warn)); Text(" ออนไลน์", fontSize = 10.sp, color = pal.dim)
            }
            fun pick(tag: String) { if (bot.startsWith("th")) Conv.topLang.value = tag else Conv.bottomLang.value = tag; Prefs.talkLang = tag }
            QUICK.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    row.forEach { (tag, name) -> LangBtn(name, other == tag, Translate.mlkitSupports("th-TH", tag), Modifier.weight(1f)) { pick(tag) } }
                }
            }
            Text(
                if (more) "ซ่อนภาษาอื่น ▴" else "ภาษาอื่น ▾", fontSize = 12.sp, color = pal.accent,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { more = !more }.padding(vertical = 4.dp),
            )
            if (more) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LANGS.filter { !it.first.startsWith("th") && QUICK.none { q -> q.first == it.first } }.forEach { (tag, name) -> Chip(name, other == tag) { pick(tag); more = false } }
            }
        }
        val st = rememberLazyListState()
        LaunchedEffect(lines.size) { if (lines.isNotEmpty()) st.animateScrollToItem(lines.size - 1) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), state = st, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item { Spacer(Modifier.height(6.dp)) }
            if (lines.isEmpty() && partial.isBlank()) item {
                Text("กด “เราพูด” หรือ “เขาพูด” แล้วพูดได้เลย ระบบจะแปลและอ่านออกเสียงให้", fontSize = 12.sp, color = pal.muted, modifier = Modifier.padding(vertical = 8.dp))
            }
            items(lines, key = { it.t }) { l -> Bubble(l, top, bot) }
            if (partial.isNotBlank()) item { Text("… $partial", fontSize = 14.sp, color = pal.dim) }
            item { Spacer(Modifier.height(4.dp)) }
        }
        (err ?: note)?.let { Text(it, fontSize = 11.sp, color = pal.warn, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MicBtn("เขาพูด", langName(top), listening == true, false, Modifier.weight(1f)) { Conv.listen(ctx, true) }
            MicBtn("เราพูด", langName(bot), listening == false, true, Modifier.weight(1f)) { Conv.listen(ctx, false) }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            SmallBtn("วลีสำเร็จรูป", Modifier.weight(1f)) { onPhrases() }
            SmallBtn("ใส่ในรายงาน", Modifier.weight(1f)) { val n = Conv.logToEvents(); note = if (n > 0) "บันทึก $n ข้อความลงบันทึกเหตุการณ์แล้ว" else "ไม่มีข้อความใหม่" }
            SmallBtn("แบ่งจอ", Modifier.weight(0.8f)) { onSplit() }
            SmallBtn("ล้าง", Modifier.weight(0.6f)) { Conv.clear(); note = null }
        }
    }
}

@Composable
private fun LangBtn(name: String, on: Boolean, local: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val pal = LocalPal.current
    Row(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(11.dp)).background(if (on) pal.accent else pal.card)
            .border(1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(11.dp)).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (on) pal.onAccent.copy(alpha = 0.6f) else if (local) pal.accent else pal.warn))
        Spacer(Modifier.width(6.dp))
        Text(name, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) pal.onAccent else pal.text)
    }
}

@Composable
private fun Bubble(l: Conv.Line, top: String, bot: String) {
    val pal = LocalPal.current
    val mine = !l.top
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = if (mine) 14.dp else 4.dp, bottomEnd = if (mine) 4.dp else 14.dp))
                .background(if (mine) pal.accent.copy(alpha = 0.12f) else pal.card)
                .border(1.dp, if (mine) pal.accent.copy(alpha = 0.28f) else pal.border, RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = if (mine) 14.dp else 4.dp, bottomEnd = if (mine) 4.dp else 14.dp))
                .clickable { l.translated?.let { Tts.speak(it, if (l.top) bot else top) } }.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text((if (mine) "เรา · " else "คู่สนทนา · ") + langName(if (mine) bot else top), fontSize = 10.sp, color = pal.dim)
            Text(l.text, fontSize = 15.sp, color = pal.text, modifier = Modifier.padding(top = 3.dp))
            Text(l.translated ?: "กำลังแปล…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (mine) pal.text else pal.accent, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

@Composable
private fun MicBtn(label: String, lang: String, listening: Boolean, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val pal = LocalPal.current
    val bg = if (listening) pal.red else if (primary) pal.accent else pal.card
    val fg = if (listening) Color.White else if (primary) pal.onAccent else pal.text
    Row(
        modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).background(bg).border(1.dp, if (primary || listening) Color.Transparent else pal.border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(if (primary && !listening) pal.onAccent else Color.White.copy(alpha = if (listening) 0.25f else 0.08f)), contentAlignment = Alignment.Center) {
            Ic(if (listening) Ico.stop else Ico.mic, if (primary && !listening) pal.accent else fg, 18.dp)
        }
        Spacer(Modifier.width(9.dp))
        Column {
            Text(if (listening) "กำลังฟัง…" else label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = fg)
            Text(lang, fontSize = 10.5.sp, color = fg.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun SmallBtn(label: String, modifier: Modifier, onClick: () -> Unit) {
    val pal = LocalPal.current
    Box(
        modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, pal.border, RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontSize = 11.5.sp, color = pal.dim, maxLines = 1) }
}

/* ================================================================ วลีสำเร็จรูป */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhrasesV6() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    var lang by rememberSaveable { mutableStateOf(Prefs.phraseLang) }
    var cat by rememberSaveable { mutableStateOf(Phrases.cats.first()) }
    var big by remember { mutableStateOf<Phrases.P?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var ttsTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { Tts.init(ctx); delay(800); ttsTick++ }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScrollV6().padding(horizontal = 16.dp)) {
            Text("แตะการ์ดเพื่อขยายเต็มจอให้คู่สนทนาอ่าน · แตะลำโพงเพื่ออ่านออกเสียง", fontSize = 11.sp, color = pal.dim)
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Badge("ใช้ได้ออฟไลน์", pal.accent); Badge("รอผู้รู้ภาษาตรวจทาน", pal.gold)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Phrases.langs.forEach { (k, n) ->
                    val av = if (ttsTick >= 0) Tts.available(Phrases.ttsTag[k] ?: k) else null
                    val on = lang == k
                    Row(
                        Modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(11.dp)).background(if (on) pal.accent else pal.card)
                            .border(1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(11.dp))
                            .clickable { lang = k; Prefs.phraseLang = k }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(if (on) pal.onAccent.copy(alpha = 0.6f) else when (av) { true -> pal.accent; false -> pal.warn; null -> pal.muted }))
                        Spacer(Modifier.width(6.dp))
                        Text(n, fontSize = 12.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) pal.onAccent else pal.text)
                    }
                }
            }
            FlowRow(Modifier.padding(top = 10.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Phrases.cats.forEach { c ->
                    val on = c == cat
                    Text(
                        c, fontSize = 12.sp, color = if (on) pal.gold else pal.dim,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(if (on) pal.gold.copy(alpha = 0.10f) else Color.Transparent)
                            .border(1.dp, if (on) pal.gold.copy(alpha = 0.55f) else pal.border, RoundedCornerShape(999.dp)).clickable { cat = c }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
            msg?.let { Text(it, fontSize = 11.5.sp, color = pal.warn, modifier = Modifier.padding(vertical = 4.dp)) }
            Phrases.all.filter { it.cat == cat }.forEach { p ->
                val tr = p.tr[lang].orEmpty()
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(pal.card)
                        .border(1.dp, pal.border, RoundedCornerShape(14.dp)).clickable { big = p; Conv.add(top = false, text = p.th, ready = tr) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.th, fontSize = 11.5.sp, color = pal.dim)
                        Text(tr, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = pal.text, lineHeight = 25.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(pal.accent.copy(alpha = 0.12f)).border(1.dp, pal.accent.copy(alpha = 0.38f), RoundedCornerShape(12.dp))
                            .clickable { msg = Tts.speak(tr, Phrases.ttsTag[lang] ?: lang) },
                        contentAlignment = Alignment.Center,
                    ) { Ic(Ico.speaker, pal.accent, 21.dp, "อ่านออกเสียง") }
                }
            }
            Text(
                "จุดฟ้า = เครื่องมีเสียงอ่านภาษานั้น · จุดชมพู = ต้องติดตั้งเสียงเพิ่ม (ตั้งค่า › ข้อความเป็นเสียง) หรือหันจอให้อ่านแทน",
                fontSize = 10.5.sp, color = pal.muted, lineHeight = 16.sp, modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        big?.let { p ->
            Column(
                Modifier.fillMaxSize().background(pal.bg).clickable { big = null }.padding(24.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(p.th, fontSize = 14.sp, color = pal.dim, textAlign = TextAlign.Center)
                Text(p.tr[lang].orEmpty(), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = pal.text, textAlign = TextAlign.Center, lineHeight = 46.sp, modifier = Modifier.padding(vertical = 18.dp))
                Btn("อ่านออกเสียง", Ico.speaker, 0, Modifier.width(220.dp)) { msg = Tts.speak(p.tr[lang].orEmpty(), Phrases.ttsTag[lang] ?: lang) }
                Text("แตะที่ว่างเพื่อปิด", fontSize = 12.sp, color = pal.muted, modifier = Modifier.padding(top = 14.dp))
            }
        }
    }
}

@Composable
private fun Badge(t: String, c: Color) {
    Text(t, fontSize = 10.5.sp, color = c, modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(c.copy(alpha = 0.10f)).border(1.dp, c.copy(alpha = 0.4f), RoundedCornerShape(999.dp)).padding(horizontal = 9.dp, vertical = 3.dp))
}

/* ================================================================ เพิ่มเติม */

@Composable
fun MoreV6(sub: String, onOpen: (String) -> Unit, reportPick: String?, onClear: () -> Unit) {
    val pal = LocalPal.current
    val items = listOf(
        Triple("whatsnew", "มีอะไรใหม่", "สิ่งที่เพิ่ม/แก้ในแต่ละเวอร์ชัน · สิ่งที่กำลังจะมา"),
        Triple("signatures", "คลังลายเซ็นสัญญาณ", "เพิ่ม/แก้รายการจำแนกเอง (ชื่อโดรน · OUI · ยกเว้น)"),
        Triple("report", "รายงาน", "ด่วน · สรุปภารกิจ A4 + อินโฟกราฟิก"),
        Triple("response", "แนวทางตอบโต้ (ตั้งรับ)", "เจอโดรน → ช่วยตัดสินใจ · รับอย่างเดียว ไม่กดกวน"),
        Triple("translate", "แปลภาษา", "คุยต่อหน้า · กล่องลอย · วลี (ยังปรับปรุงอยู่)"),
        Triple("checklist", "ตรวจความเสี่ยงอุปกรณ์ของหน่วย", "กล้อง/เราเตอร์ของหน่วยต้องไม่เปิดสู่อินเทอร์เน็ต"),
        Triple("privacy", "ข้อมูลและความเป็นส่วนตัว", "ลบอัตโนมัติ · พื้นที่ใช้งาน · ส่งออก"),
        Triple("guard", "โหมดตั้งรับ และบันทึกเหตุการณ์", "ฐานสภาพแวดล้อม · เตือนเสียง/สั่น"),
        Triple("replay", "บันทึกปฏิบัติการ & เล่นย้อน", "ไทม์ไลน์สิ่งที่พบ · กันหาย · ตรวจการแก้ไข (hash)"),
        Triple("selfcheck", "ตรวจความพร้อมระบบ", "สิทธิ์ · เซนเซอร์ · GPS · SDR ก่อนออกปฏิบัติ"),
        Triple("field", "โหมดสนาม / สเตลธ์", "จอมืดลดแสง · ปุ่มใหญ่ · เตือนสั่น/เสียง เหมาะซุ่มเฝ้า"),
        Triple("summary", "สรุปรูปแบบสัญญาณ และวิธีป้องกัน", "วิเคราะห์ออฟไลน์"),
        Triple("voice", "บันทึกเสียง / ฟังและแปลต่อเนื่อง", "ไฟล์ WAV · ถอดเสียงพร้อมแปล"),
        Triple("ai", "ผู้ช่วย AI", "ถาม‑ตอบจากข้อมูลที่สแกนได้"),
        Triple("camera", "กล้องสังเกตการณ์ (EO)", "ยืนยันด้วยตา + หาทิศ · ถ่ายภาพหลักฐาน"),
        Triple("antenna", "คู่มือเสาอากาศ", "ปรับความยาวตามย่าน · เคล็ดหาทิศ"),
        Triple("addons", "อุปกรณ์เสริม & ส่วนเสริม", "Plugin ซอฟต์แวร์ + ฮาร์ดแวร์ที่ต่อเพิ่มได้"),
        Triple("settings", "ตั้งค่า", "เกณฑ์เตือน · ธีม · API key"),
    )
    val badges = mapOf("whatsnew" to APP_VERSION, "signatures" to "ใหม่", "response" to "ใหม่", "camera" to "ใหม่", "antenna" to "ใหม่", "addons" to "ใหม่", "translate" to "ทดลอง", "checklist" to "ใหม่", "replay" to "ใหม่", "selfcheck" to "ใหม่", "field" to "ใหม่")
    val icons = mapOf("whatsnew" to Ico.list, "signatures" to Ico.detect, "response" to Ico.target, "camera" to Ico.cam, "antenna" to Ico.waves, "addons" to Ico.sdr, "translate" to Ico.translate, "checklist" to Ico.shield, "report" to Ico.doc, "privacy" to Ico.lock, "guard" to Ico.shield, "replay" to Ico.watch, "selfcheck" to Ico.check, "field" to Ico.shield, "summary" to Ico.list, "voice" to Ico.mic, "ai" to Ico.detect, "sdr" to Ico.sdr, "settings" to Ico.edit)
    if (sub.isNotEmpty()) {
        Column(Modifier.fillMaxSize()) {
            BackBar(items.firstOrNull { it.first == sub }?.second ?: "", onBack = { onOpen("") })
            Box(Modifier.weight(1f)) {
                when (sub) {
                    "whatsnew" -> WhatsNewScreen()
                    "signatures" -> SignatureScreen()
                    "report" -> ReportV6(reportPick)
                    "response" -> ResponseGuideScreen()
                    "camera" -> CameraEoScreen()
                    "antenna" -> AntennaGuideScreen()
                    "addons" -> AddonsScreen()
                    "checklist" -> ChecklistScreen()
                    "privacy" -> PrivacyTab()
                    "guard" -> GuardTab()
                    "replay" -> ReplayScreen()
                    "selfcheck" -> SelfCheckScreen()
                    "summary" -> SummaryTab()
                    "voice" -> VoiceTab()
                    "ai" -> AiTab()
                    "sdr" -> SdrTab()
                    else -> SettingsTab()
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScrollV6().padding(horizontal = 16.dp)) {
        Text("เพิ่มเติม · เครื่องมือ", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.text, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
        items.forEach { (key, title, desc) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(14.dp))
                    .clickable { onOpen(key) }.padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconTile(icons[key] ?: Ico.more, pal.accent.copy(alpha = 0.12f), if (key == "report" || key == "privacy") pal.gold else pal.accent, 38.dp, 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                        badges[key]?.let { b ->
                            Spacer(Modifier.width(6.dp))
                            Text(b, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = pal.bg, modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(pal.gold).padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                    Text(desc, fontSize = 11.sp, color = pal.dim)
                }
                Ic(Ico.chevron, pal.muted, 18.dp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("ล้างข้อมูลรอบนี้", Ico.trash, 1, Modifier.weight(1f)) { onClear() }
        }
        Text("SEEN.JEOC $APP_VERSION · ระบบเฝ้าระวังสัญญาณ · รับสัญญาณอย่างเดียว ไม่ส่งคลื่นรบกวน", fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(vertical = 14.dp))
    }
}

/* ================================================================ รายงาน */

@Composable
fun ReportV6(pick: String?) {
    val pal = LocalPal.current
    var fmt by rememberSaveable { mutableIntStateOf(if (pick != null) 0 else 1) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("รายงาน", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.text)
            Spacer(Modifier.weight(1f))
            Text(Prefs.reporter.ifBlank { "ยังไม่ระบุผู้รายงาน" }, fontSize = 11.sp, color = pal.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            SegRow(listOf("ด่วน", "สรุปภารกิจ"), fmt.coerceAtMost(1), { fmt = it }, listOf("ข้อความสั้น ส่งทันที", "A4 แยกกลุ่มคลื่น + อินโฟกราฟิก"))
        }
        Box(Modifier.weight(1f)) {
            when (fmt) {
                0 -> QuickReport(pick)
                else -> MissionPanel(onQuick = { fmt = 0 })
            }
        }
    }
}

@Composable
private fun QuickReport(pick: String?) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val list by Findings.list.collectAsState()
    val choices = list.filter { it.level != Level.INFO }.ifEmpty { list }
    var sel by rememberSaveable { mutableStateOf(pick ?: choices.firstOrNull()?.id) }
    var attachLoc by rememberSaveable { mutableStateOf(false) }
    var withGroups by rememberSaveable { mutableStateOf(Prefs.quickGroups) }
    var text by rememberSaveable { mutableStateOf("") }
    var edited by rememberSaveable { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val f = choices.firstOrNull { it.id == sel } ?: Findings.log.value[sel ?: ""]
    LaunchedEffect(sel, attachLoc, withGroups, f?.level) { if (!edited) text = MissionReport.quickText(f, Prefs.reporter, !attachLoc, withGroups) }
    Column(Modifier.fillMaxSize().verticalScrollV6().padding(horizontal = 16.dp)) {
        Text("เลือกเรื่องที่จะรายงาน", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
        if (choices.isEmpty()) Text("ยังไม่พบสิ่งผิดปกติ — จะส่งเป็นรายงานสถานะปกติ", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(vertical = 8.dp))
        choices.forEach { c ->
            Column {
                Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable { sel = c.id; edited = false }, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(20.dp).clip(CircleShape).border(if (sel == c.id) 6.dp else 2.dp, if (sel == c.id) pal.accent else pal.muted, CircleShape))
                    Spacer(Modifier.width(11.dp))
                    Text("${c.title} · ${Analyzer.time(c.firstSeen).take(5)}", fontSize = 13.sp, color = pal.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.level.th, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = pal.lvlText(c.level))
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(pal.border))
            }
        }
        Pane(Modifier.padding(top = 12.dp), bg = pal.card, pad = 12.dp) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ข้อความที่จะส่ง", fontSize = 11.sp, color = pal.dim); Spacer(Modifier.weight(1f))
                    Text(if (attachLoc) "แนบพิกัด/MAC" else "ไม่มีพิกัดละเอียด ✓", fontSize = 10.5.sp, color = if (attachLoc) pal.warn else pal.accent)
                }
                OutlinedTextField(text, { text = it; edited = true }, Modifier.fillMaxWidth().padding(top = 6.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, lineHeight = 22.sp, color = pal.text))
                if (edited) Text("คืนข้อความอัตโนมัติ", fontSize = 11.5.sp, color = pal.accent, modifier = Modifier.padding(top = 6.dp).clickable { edited = false; text = MissionReport.quickText(f, Prefs.reporter, !attachLoc, withGroups) })
            }
        }
        ToggleRow("แนบสรุปตามกลุ่มคลื่น", withGroups, "บรรทัดเดียว เช่น โดรน 1 (เฝ้าระวัง) · กล้อง 2 · รบกวน ไม่พบ") { withGroups = it; Prefs.quickGroups = it; edited = false }
        ToggleRow("แนบพิกัดและ MAC", attachLoc, "ปิดไว้เป็นค่าเริ่มต้น เพราะข้อความด่วนส่งผ่านแอปแชต (OPSEC)", last = true) { attachLoc = it; edited = false }
        Text("ส่งผ่านช่องทางที่หน่วยอนุญาตเท่านั้น", fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(top = 4.dp))
        note?.let { Text(it, fontSize = 11.5.sp, color = pal.accent, modifier = Modifier.padding(top = 6.dp)) }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("คัดลอก", Ico.copy, 1, Modifier.weight(1f)) { clip.setText(AnnotatedString(text)); note = "คัดลอกข้อความแล้ว" }
            Btn("ส่งรายงาน", Ico.send, 0, Modifier.weight(1.5f)) {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                runCatching { ctx.startActivity(Intent.createChooser(i, "ส่งรายงานด่วน")) }
                Hub.addEvent(Sev.INFO, "ส่งรายงานด่วน", f?.title ?: "สถานะปกติ")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MissionPanel(onQuick: () -> Unit) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mission by rememberSaveable { mutableStateOf(Prefs.mission) }
    var unit by rememberSaveable { mutableStateOf(Prefs.unit) }
    var place by rememberSaveable { mutableStateOf(Prefs.place) }
    var reporter by rememberSaveable { mutableStateOf(Prefs.reporter) }
    var headOpen by rememberSaveable { mutableStateOf(false) }
    var bluf by rememberSaveable { mutableStateOf(MissionReport.blufAuto().joinToString("\n")) }
    var assess by rememberSaveable { mutableStateOf(MissionReport.assessAuto().joinToString("\n")) }
    var actions by rememberSaveable { mutableStateOf(MissionReport.actionsAuto().joinToString("\n")) }
    var concl by rememberSaveable { mutableStateOf(MissionReport.conclusionAuto()) }
    var coa by rememberSaveable { mutableStateOf(MissionReport.coaAuto().joinToString("\n")) }
    var coaBusy by remember { mutableStateOf(false) }
    var coaMsg by remember { mutableStateOf<String?>(null) }
    var o by remember { mutableStateOf(MissionOpts(bystanderMac = Prefs.bystanderMac)) }
    var cls by rememberSaveable { mutableStateOf(Prefs.classification) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf(listOf<File>()) }
    fun refresh() { files = IncidentReport.dir(ctx).listFiles()?.filter { it.name.contains("summary") }?.sortedByDescending { it.lastModified() }.orEmpty() }
    LaunchedEffect(Unit) { refresh() }
    fun regen() {
        bluf = MissionReport.blufAuto().joinToString("\n"); assess = MissionReport.assessAuto().joinToString("\n")
        actions = MissionReport.actionsAuto().joinToString("\n"); concl = MissionReport.conclusionAuto()
        coa = MissionReport.coaAuto().joinToString("\n")
    }
    val lvl = MissionReport.maxLevel()
    Column(Modifier.fillMaxSize().verticalScrollV6().padding(horizontal = 16.dp)) {
        Pane(Modifier.padding(top = 8.dp), pad = 12.dp) {
            Column {
                Row(Modifier.fillMaxWidth().clickable { headOpen = !headOpen }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("ข้อมูลหัวรายงาน", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                        Text("$mission · ${place.ifBlank { "ยังไม่ระบุพื้นที่" }} · ${reporter.ifBlank { "ยังไม่ระบุผู้รายงาน" }}", fontSize = 11.sp, color = pal.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(if (headOpen) "▴" else "แก้ไข ▾", fontSize = 12.sp, color = pal.accent)
                }
                if (headOpen) {
                    OutlinedTextField(mission, { mission = it }, label = { Text("ชื่อภารกิจ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(unit, { unit = it }, label = { Text("หน่วย") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(place, { place = it }, label = { Text("พื้นที่ / สถานที่") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(reporter, { reporter = it }, label = { Text("ผู้รายงาน (ยศ ชื่อ สกุล)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        Pane(Modifier.padding(top = 10.dp), pad = 12.dp) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("สรุปประมวลผลการปฏิบัติ", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                    Text("  ผบ. อ่านส่วนนี้ก่อน", fontSize = 10.5.sp, color = pal.dim)
                    Spacer(Modifier.weight(1f)); LvlTag(lvl, small = true)
                }
                OutlinedTextField(bluf, { bluf = it }, Modifier.fillMaxWidth().padding(top = 6.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, lineHeight = 20.sp, color = pal.text))
                Text("เติมข้อความอัตโนมัติใหม่", fontSize = 11.5.sp, color = pal.accent, modifier = Modifier.padding(top = 6.dp).clickable { regen() })
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp)) {
            Text("ส่วนที่ใส่ในรายงาน", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text); Spacer(Modifier.weight(1f))
            Text("แตะเพื่อเปิด/ปิด", fontSize = 10.5.sp, color = pal.dim)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SecChip("ตัวเลขสำคัญ", o.numbers) { o = o.copy(numbers = it) }
            SecChip("ตารางสรุปตามกลุ่มคลื่น", o.table) { o = o.copy(table = it) }
            SecChip("รายละเอียดแยกกลุ่ม", o.details) { o = o.copy(details = it) }
            SecChip("การประเมิน", o.assess) { o = o.copy(assess = it) }
            SecChip("การปฏิบัติแล้ว", o.actions) { o = o.copy(actions = it) }
            SecChip("หนทางการปฏิบัติ (COA)", o.coa) { o = o.copy(coa = it) }
            SecChip("สรุป", o.conclusion) { o = o.copy(conclusion = it) }
            SecChip("บทสนทนาแปลภาษา", o.conv) { o = o.copy(conv = it) }
            SecChip("ภาคผนวก: สิ่งที่เจอทั้งหมด", o.appendix) { o = o.copy(appendix = it) }
            SecChip("อินโฟกราฟิก (แนวตั้ง)", o.infographic) { o = o.copy(infographic = it) }
            SecChip("อินโฟกราฟิก (แนวนอน)", o.landscape) { o = o.copy(landscape = it) }
            SecChip("รายงานละเอียด", o.detailed) { o = o.copy(detailed = it, appendix = it || o.appendix, details = it || o.details) }
        }
        ReviewPanel()
        GroupPicker(o.groups) { o = o.copy(groups = it); Groups.setSelected(it) }
        val ts = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, lineHeight = 20.sp, color = pal.text)
        if (o.assess) OutlinedTextField(assess, { assess = it }, label = { Text("การประเมิน (บรรทัดละข้อ)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textStyle = ts)
        if (o.actions) OutlinedTextField(actions, { actions = it }, label = { Text("การปฏิบัติที่ดำเนินการแล้ว (บรรทัดละข้อ)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textStyle = ts)
        if (o.coa) {
            OutlinedTextField(coa, { coa = it }, label = { Text("หนทางการปฏิบัติ — COA (บรรทัดละข้อ)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textStyle = ts)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("ร่างอัตโนมัติใหม่", fontSize = 11.5.sp, color = pal.accent, modifier = Modifier.clickable { coa = MissionReport.coaAuto().joinToString("\n"); coaMsg = null })
                Spacer(Modifier.weight(1f))
                Text(
                    if (coaBusy) "กำลังวิเคราะห์…" else "✦ ให้ AI ช่วยวิเคราะห์ (ออนไลน์)",
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (coaBusy) pal.dim else pal.accent,
                    modifier = Modifier.clickable(enabled = !coaBusy) {
                        if (!Ai.hasKey()) { coaMsg = "ยังไม่ได้ใส่ API key — ไปที่ ตั้งค่า > ผู้ช่วย AI ก่อน (ถ้าไม่ใส่ ใช้ร่างออฟไลน์ได้ตามปกติ)"; return@clickable }
                        coaBusy = true; coaMsg = null
                        scope.launch {
                            val r = runCatching {
                                val brief = MissionReport.coaBrief()
                                Ai.complete(Ai.COA_SYSTEM, listOf("user" to ("สรุปสถานการณ์ (ปิดบัง):\n$brief\n\nช่วยร่างหนทางการปฏิบัติเชิงตั้งรับ 3–6 ข้อ")), maxTokens = 800)
                            }
                            coaBusy = false
                            r.onSuccess { coa = it.trim(); coaMsg = "วิเคราะห์ออนไลน์เสร็จ — ตรวจทานก่อนใช้" }
                                .onFailure { coaMsg = "เรียก AI ไม่สำเร็จ: ${it.message} · ใช้ร่างออฟไลน์ต่อได้" }
                        }
                    },
                )
            }
            Text("ออนไลน์จะส่งเฉพาะ \"สรุปแบบปิดบัง\" (จำนวน/ชนิด/ระดับ) — ไม่มี MAC/พิกัด/ชื่อ/SSID", fontSize = 10.5.sp, color = pal.dim, modifier = Modifier.padding(top = 4.dp))
            coaMsg?.let { Text(it, fontSize = 11.sp, color = pal.accent, modifier = Modifier.padding(top = 4.dp)) }
        }
        if (o.conclusion) OutlinedTextField(concl, { concl = it }, label = { Text("สรุป") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textStyle = ts)
        Pane(Modifier.padding(top = 12.dp), bg = pal.card, pad = 12.dp) {
            Column {
                ToggleRow("ใส่พิกัด (lat/lon)", !o.hideLoc, "Remote ID = พิกัดจริง · อื่นๆ = ประมาณ/จุดที่พบ") { o = o.copy(hideLoc = !it) }
                ToggleRow("ใส่ MAC ของเป้าหมาย/อุปกรณ์ต้องสงสัย", !o.hideMac) { o = o.copy(hideMac = !it) }
                ToggleRow("ใส่ MAC ของบุคคลทั่วไป (ภาคผนวก)", o.bystanderMac, "ใช้ภายในหน่วยเท่านั้น · ระวังตามหลัก PDPA") { o = o.copy(bystanderMac = it); Prefs.bystanderMac = it }
                Text("ชั้นความลับ", fontSize = 13.sp, color = pal.text, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("" to "ไม่ระบุ", "ปกปิด" to "ปกปิด", "ลับ" to "ลับ", "ลับมาก" to "ลับมาก").forEach { (v, n) -> Chip(n, cls == v) { cls = v } }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
        msg?.let { Text(it, fontSize = 12.sp, color = pal.danger, modifier = Modifier.padding(top = 6.dp)) }
        if (o.bystanderMac) Row(
            Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(pal.red.copy(alpha = 0.12f)).border(1.dp, pal.danger.copy(alpha = 0.5f), RoundedCornerShape(10.dp)).padding(10.dp),
        ) {
            Ic(Ico.warn, pal.danger, 18.dp); Spacer(Modifier.width(8.dp))
            Text("รายงานนี้จะมี MAC และชื่ออุปกรณ์ของบุคคลทั่วไป — ใช้ภายในหน่วยเท่านั้น ห้ามเผยแพร่ (PDPA)", fontSize = 11.5.sp, color = pal.text)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("ส่งข้อความสั้น", null, 1, Modifier.weight(1f)) { onQuick() }
            Btn(if (busy) "กำลังสร้าง…" else "สร้าง PDF", Ico.doc, 0, Modifier.weight(1.3f), enabled = !busy) {
                Prefs.mission = mission; Prefs.unit = unit; Prefs.place = place; Prefs.reporter = reporter; Prefs.classification = cls
                busy = true; msg = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            MissionReport.buildPdf(
                                ctx, o, reporter, place, mission,
                                bluf.lines().map { it.trim().trimStart('•', '-', ' ') }.filter { it.isNotBlank() },
                                assess.lines().map { it.trim().trimStart('•', '-', ' ') }.filter { it.isNotBlank() },
                                actions.lines().map { it.trim().trimStart('•', '-', ' ') }.filter { it.isNotBlank() },
                                concl,
                                coa.lines().map { it.trim().trimStart('•', '-', ' ') }.filter { it.isNotBlank() },
                            )
                        }
                    }
                    busy = false
                    r.onSuccess { refresh(); shareFile(ctx, it, "application/pdf") }.onFailure { msg = "สร้าง PDF ไม่ได้: ${it.message}" }
                }
            }
        }
        if (files.isNotEmpty()) {
            Text("รายงานสรุปที่สร้างไว้", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.padding(bottom = 4.dp))
            files.take(10).forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.name, fontSize = 11.sp, color = pal.text, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Chip("แชร์", false) { shareFile(ctx, f, "application/pdf") }
                    Spacer(Modifier.width(4.dp))
                    Chip("ลบ", false) { f.delete(); refresh() }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SecChip(t: String, on: Boolean, set: (Boolean) -> Unit) {
    val pal = LocalPal.current
    Text(
        (if (on) "✓ " else "+ ") + t, fontSize = 11.5.sp, color = if (on) pal.accent else pal.dim,
        modifier = Modifier.heightIn(min = 34.dp).clip(RoundedCornerShape(999.dp)).background(if (on) pal.accent.copy(alpha = 0.10f) else Color.Transparent)
            .border(1.dp, if (on) pal.accent.copy(alpha = 0.45f) else pal.border, RoundedCornerShape(999.dp)).clickable { set(!on) }
            .padding(horizontal = 11.dp, vertical = 8.dp),
    )
}

/* ================================================================ ข้อมูลและความเป็นส่วนตัว */

@Composable
fun PrivacyTab() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val u by Retention.usage.collectAsState()
    var days by remember { mutableIntStateOf(Prefs.retentionDays) }
    var keep by remember { mutableStateOf(Prefs.keepReports) }
    var wipe by remember { mutableStateOf(Prefs.wipeConvOnEnd) }
    var mask by remember { mutableStateOf(Prefs.maskMacAtSave) }
    var pending by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(days, keep) { withContext(Dispatchers.IO) { Retention.refresh(ctx); pending = Retention.pending(ctx) } }
    Column(Modifier.fillMaxSize().verticalScrollV6().padding(horizontal = 16.dp)) {
        Text("ตามหลัก PDPA · เก็บเท่าที่จำเป็น", fontSize = 11.sp, color = pal.dim)
        Pane(Modifier.padding(top = 8.dp), pad = 14.dp) {
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("พื้นที่ที่ใช้", fontSize = 12.sp, color = pal.dim); Spacer(Modifier.weight(1f))
                    Text(Retention.fmt(u.total), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = pal.text)
                }
                val parts = listOf(u.signals to pal.accent, u.audio to pal.gold, u.reports to pal.suspect, u.conv to pal.warn)
                Row(Modifier.fillMaxWidth().padding(top = 9.dp).height(10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (u.total <= 0) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(3.dp)).background(pal.track))
                    else parts.filter { it.first > 0 }.forEach { (v, c) -> Box(Modifier.weight(v.toFloat().coerceAtLeast(1f)).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(c)) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f)) { Legend6(pal.accent, "สัญญาณที่บันทึก", u.signals); Legend6(pal.suspect, "รายงาน", u.reports) }
                    Column(Modifier.weight(1f)) { Legend6(pal.gold, "ไฟล์เสียง", u.audio); Legend6(pal.warn, "บทสนทนาแปล", u.conv) }
                }
            }
        }
        Text("ลบข้อมูลเก่าอัตโนมัติ", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        val opts = listOf(7, 30, 90, 0)
        SegRow(listOf("7 วัน", "30 วัน", "90 วัน", "ไม่ลบ"), opts.indexOf(days).coerceAtLeast(0), { i -> days = opts[i]; Prefs.retentionDays = days })
        Text(
            if (days == 0) "ไม่ลบอัตโนมัติ — ควรลบเองเมื่อจบภารกิจ" else "ลบไฟล์ที่เก่ากว่า $days วันวันละครั้ง · ตอนนี้มี $pending ไฟล์ที่เข้าเกณฑ์",
            fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(top = 7.dp),
        )
        Pane(Modifier.padding(top = 10.dp), bg = pal.card, pad = 14.dp) {
            Column {
                ToggleRow("เก็บรายงานที่สร้างไว้เสมอ", keep, "รายงานไม่ถูกลบอัตโนมัติ") { keep = it; Prefs.keepReports = it }
                ToggleRow("ลบบทสนทนาแปลภาษาเมื่อจบภารกิจ", wipe, "เมื่อกด “หยุด” สแกน") { wipe = it; Prefs.wipeConvOnEnd = it }
                ToggleRow("ปิดบัง MAC บุคคลทั่วไปตั้งแต่ตอนบันทึก", mask, "คงไว้เฉพาะสัญญาณที่เข้าข่ายภัย", last = true) { mask = it; Prefs.maskMacAtSave = it }
            }
        }
        msg?.let { Text(it, fontSize = 12.sp, color = pal.accent, modifier = Modifier.padding(top = 8.dp)) }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("ส่งออกก่อนลบ", Ico.export, 1, Modifier.weight(1f)) {
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { Retention.exportZip(ctx) } }
                    r.onSuccess { shareFile(ctx, it, "application/zip") }.onFailure { msg = "ส่งออกไม่ได้: ${it.message}" }
                }
            }
            Btn("ลบทั้งหมดตอนนี้", Ico.trash, 2, Modifier.weight(1f)) { confirm = true }
        }
        Text(
            "ลืมสมุดจำอุปกรณ์ลักษณะโดรนที่เคยพบ (${remember(msg) { Findings.seenCount() }} รายการ)", fontSize = 12.sp, color = pal.accent,
            modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(8.dp)).clickable {
                Findings.forgetSeen(); msg = "ลืมสมุดจำโดรนแล้ว"
            }.padding(vertical = 6.dp),
        )
        Text(
            "ลบข้อมูลเก่าตอนนี้", fontSize = 12.sp, color = pal.accent,
            modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(8.dp)).clickable {
                scope.launch { val n = withContext(Dispatchers.IO) { Retention.cleanup(ctx, force = true) }; pending = 0; msg = "ลบไฟล์เก่าแล้ว $n ไฟล์" }
            }.padding(vertical = 6.dp),
        )
        Text(
            "แอปเก็บข้อมูลไว้ในเครื่องนี้เท่านั้น ข้อมูลอุปกรณ์ของบุคคลทั่วไป (MAC/ชื่อ Wi‑Fi) ถูกปิดบังในรายงานตามค่าเริ่มต้น " +
                "การลบทั้งหมดไม่ลบการตั้งค่าและทะเบียนคลื่นฝ่ายเดียวกัน",
            fontSize = 11.sp, color = pal.muted, lineHeight = 17.sp, modifier = Modifier.padding(vertical = 14.dp),
        )
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("ลบข้อมูลทั้งหมด?") },
        text = { Text("รายงาน ไฟล์เสียง บทสนทนา และข้อมูลสัญญาณรอบนี้จะถูกลบถาวร ควรส่งออกก่อนหากยังต้องใช้") },
        confirmButton = { TextButton(onClick = { confirm = false; scope.launch { withContext(Dispatchers.IO) { Retention.wipeAll(ctx) }; pending = 0; msg = "ลบข้อมูลทั้งหมดแล้ว" } }) { Text("ลบทั้งหมด", color = pal.danger) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("ยกเลิก") } },
    )
}

@Composable
private fun Legend6(c: Color, t: String, v: Long) {
    val pal = LocalPal.current
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(c)); Spacer(Modifier.width(6.dp))
        Text(t, fontSize = 11.sp, color = pal.dim, modifier = Modifier.weight(1f)); Text(Retention.fmt(v), fontSize = 11.sp, color = pal.text)
    }
}

/* ================================================================ V6.1 ชิ้นส่วนเพิ่ม */

/** เตือนเมื่อเข็มทิศไม่แม่น (ใกล้รถ/โลหะ/แม่เหล็ก) — ให้หมุนมือถือเป็นเลข 8 */
@Composable
fun CompassWarn(modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    val acc by GeoStore.compassAcc.collectAsState()
    val upright by GeoStore.compassUpright.collectAsState()
    val mag by Hub.magUt.collectAsState()
    // V6.4: สนามแม่เหล็กผิดปกติ (ปกติ ~25–65 µT) = ใกล้โลหะ/รถ/มอเตอร์ เข็มทิศเชื่อไม่ได้
    val magBad = !mag.isNaN() && (mag > 75f || mag < 20f)
    if (acc > 1 && !magBad) return
    if (magBad && acc > 1) {
        Row(
            modifier.clip(RoundedCornerShape(999.dp)).background(pal.red.copy(alpha = 0.9f)).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ic(Ico.warn, Color.White, 16.dp); Spacer(Modifier.width(6.dp))
            Text("สนามแม่เหล็กผิดปกติ ${mag.toInt()} µT · ห่างจากรถ/โลหะ เข็มทิศไม่แม่น", fontSize = 11.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
        return
    }
    Row(
        modifier.clip(RoundedCornerShape(999.dp)).background(pal.red.copy(alpha = 0.9f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ic(Ico.warn, Color.White, 16.dp); Spacer(Modifier.width(6.dp))
        Text(
            "เข็มทิศไม่แม่น · หมุนมือถือเป็นเลข 8 และห่างจากรถ/โลหะ" + if (upright) " (ถือตั้ง)" else "",
            fontSize = 11.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold,
        )
    }
}

/** ขั้นที่ 1: สัญญาณที่เห็นตอนนี้ "คืออะไร" — แยกตามประเภท แล้วกดดูทีละประเภทพร้อมระดับและเหตุผล */
@Composable
private fun CategoryPanel() {
    val pal = LocalPal.current
    val fl by Findings.list.collectAsState()
    val reg by GeoStore.registry.collectAsState()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    // คำนวณใหม่ทุก ~3 วินาทีพอ เพื่อไม่ให้ตัวเลขกระพริบ
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(3000); tick++ } }
    val sums = remember(tick, reg, fl.size) { Groups.summary(false) }
    val by = sums.associate { it.g.name to it.devices }
    Text("สัญญาณที่เห็นตอนนี้ ${Hub.signals.value.size} · แยก 9 กลุ่ม", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
    sums.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            row.forEach { gs ->
                val on = open == gs.g.name
                val flagged = gs.level != Level.INFO && gs.count > 0
                val tileBase = if (on) pal.accent.copy(alpha = 0.14f) else pal.card
                val accent = if (flagged) pal.lvlText(gs.level) else pal.gold
                val iconTint = if (flagged) pal.lvlText(gs.level) else if (gs.count > 0) pal.gold else pal.muted
                Column(
                    Modifier.weight(1f).heightIn(min = 80.dp).clip(RoundedCornerShape(14.dp))
                        .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tileBase.liftV6(0.10f), tileBase, tileBase.liftV6(-0.04f))))
                        .border(1.dp, if (on) pal.accent else if (flagged) pal.lvlFill(gs.level).copy(alpha = 0.7f) else pal.gold.copy(alpha = if (gs.count > 0) 0.28f else 0.12f), RoundedCornerShape(14.dp))
                        .clickable { open = if (on) null else gs.g.name; showAll = false }.padding(horizontal = 9.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(30.dp).clip(RoundedCornerShape(9.dp))
                                .background(iconTint.copy(alpha = if (gs.count > 0) 0.16f else 0.08f)),
                            contentAlignment = Alignment.Center,
                        ) { Ic(groupIcon(gs.g), iconTint, 18.dp) }
                        Spacer(Modifier.weight(1f))
                        Text("${gs.count}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (gs.count == 0) pal.muted else pal.text)
                    }
                    Text(gs.g.short, fontSize = 11.5.sp, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (gs.count == 0) "ไม่พบ" else gs.level.th, fontSize = 10.sp, color = if (flagged) pal.lvlText(gs.level) else pal.muted)
                        if (gs.fresh > 0) {
                            Spacer(Modifier.width(5.dp))
                            Text("ใหม่ ${gs.fresh}", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = pal.gold,
                                modifier = Modifier.clip(RoundedCornerShape(5.dp)).border(1.dp, pal.gold.copy(alpha = 0.6f), RoundedCornerShape(5.dp)).padding(horizontal = 4.dp))
                        }
                    }
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    val openSum = sums.firstOrNull { it.g.name == open }
    if (openSum != null) {
        Text(openSum.g.th + " · " + openSum.note, fontSize = 11.5.sp, color = pal.dim, modifier = Modifier.padding(bottom = 4.dp))
        if (openSum.g == RGroup.CAMERA && openSum.count > 0) Text(Groups.CAMERA_HINT, fontSize = 11.sp, color = pal.gold, modifier = Modifier.padding(bottom = 4.dp))
    }
    val sel = open?.let { n -> by[n].orEmpty() }
        ?.sortedWith(compareByDescending<com.seen.jeoc.SigView> { it.level.rank }.thenByDescending { it.sig.level })
    if (sel != null) {
        if (sel.isEmpty()) Text(if (openSum?.findings?.isNotEmpty() == true) "ดูรายการในสิ่งที่ตรวจพบด้านล่าง" else "ไม่มีสัญญาณกลุ่มนี้ตอนนี้", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(vertical = 6.dp))
        (if (showAll) sel else sel.take(25)).forEach { v ->
            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(pal.panel).border(1.dp, pal.border, RoundedCornerShape(12.dp)).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(v.sig.name.ifBlank { v.sig.cat }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp)); LvlTag(v.level, small = true)
                }
                Text(
                    "${SigClass.mac(v.sig.id)} · ${v.sig.band.th} · ${v.sig.level.toInt()} dBm", fontSize = 11.sp, color = pal.dim,
                    fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text("เหตุผล: ${v.why}", fontSize = 11.sp, color = pal.muted)
                Text("จัดประเภทจาก: ${v.sig.cat} · ความมั่นใจ${v.catConf}", fontSize = 10.5.sp, color = pal.muted)
            }
        }
        if (!showAll && sel.size > 25) Text(
            "แสดงทั้งหมด ${sel.size} รายการ", fontSize = 12.sp, color = pal.accent,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { showAll = true }.padding(vertical = 6.dp),
        )
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(1.dp).background(pal.border))
    Text("สิ่งที่ตรวจพบ (ขั้นที่ 2: ระดับเฝ้าระวัง)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
}

private val CAR_SPOTS = listOf(
    "ช่อง OBD ใต้พวงมาลัย (กล่องเสียบปลั๊ก)",
    "ใต้กันชนหน้า/หลัง และซุ้มล้อ (กล่องแม่เหล็ก)",
    "ใต้เบาะ/ช่องเก็บของ/ซอกพรม",
    "ท้ายรถ ช่องยางอะไหล่",
    "หลังคอนโซล/ใต้แผงหน้าปัด (ต่อไฟถาวร)",
    "ใกล้แบตเตอรี่/สายไฟห้องเครื่อง",
)

/** โหมดตรวจรถ: หาแท็ก Bluetooth/อุปกรณ์ที่ตามมา + คู่มือจุดที่มักซ่อน */
@Composable
private fun CarCheckPanel(active: Boolean, sel: String?, running: Boolean) {
    val pal = LocalPal.current
    val sigs by Hub.signals.collectAsState()
    var memV by remember { mutableIntStateOf(0) }
    val now = System.currentTimeMillis()
    val reg = GeoStore.registry.value
    val cands = sigs.values.filter {
        it.band == Band.BLE && now - it.seen < 30_000 && it.id !in reg &&
            (it.tracker || (!it.randomMac && SigClass.of(it, reg, emptyList()).cat.let { c -> c == com.seen.jeoc.SigCat.UNKNOWN || c == com.seen.jeoc.SigCat.CAMERA }))
    }.sortedByDescending { it.level }
    Text("ตัวติดตามที่มองเห็นได้ ${cands.size} รายการ", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
    if (cands.isEmpty()) Text("ยังไม่พบแท็กติดตาม/อุปกรณ์ BLE แปลกปลอมในรถ", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(bottom = 6.dp))
    cands.take(15).forEach { s ->
        val moved = Findings.followMeters(s)
        val on = active && sel == s.id
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(pal.card)
                .border(if (on) 1.5.dp else 1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(14.dp))
                .clickable { if (active) Sweep.select(s.id) else if (running) Sweep.start(s.id) }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(Ico.pin, if (s.tracker) pal.warn else pal.suspect, if (pal.dark) pal.bg else Color.White, 40.dp, 22.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(if (s.tracker) s.cat else "อุปกรณ์ BLE ไม่รู้จัก", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Text(
                    "${SigClass.mac(s.id)} · ${s.level.toInt()} dBm · อยู่ใกล้ ${(now - s.firstSeen) / 60_000} นาที" +
                        if (moved >= 100) " · ตามมา ${GeoStore.fmtDist(moved)}" else "",
                    fontSize = 11.sp, color = pal.dim, fontFamily = FontFamily.Monospace,
                )
            }
            Text("หาจุด", fontSize = 11.sp, color = pal.accent)
        }
    }
    val mem = remember(memV) { Findings.memory() }
    if (mem.isNotEmpty()) {
        Text("สมุดจดจำ: อุปกรณ์ที่เคยตามมา (${mem.size})", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
        val fmt = java.text.SimpleDateFormat("d/M/yy HH:mm", java.util.Locale("th", "TH"))
        mem.takeLast(8).reversed().forEach { (id, t, label) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${SigClass.mac(id)} · $label · ${fmt.format(t)}", fontSize = 11.sp, color = pal.dim, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Chip("ลืม", false) { Findings.forget(id); memV++ }
            }
        }
    }
    Pane(Modifier.padding(top = 12.dp), bg = pal.card, pad = 13.dp) {
        Column {
            Text("จุดที่มักซ่อนกล่อง GPS ในรถ", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
            CAR_SPOTS.forEachIndexed { i, s -> Text("${i + 1}. $s", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(top = 3.dp)) }
            Text(
                "ขับรถไปอย่างน้อย 1 กม. ระหว่างสแกน — อุปกรณ์ที่ “ตามมา” จะถูกยกเป็นเตือน · กล่อง GPS แบบใส่ซิม (2G/4G) และเครื่องบันทึกที่ไม่ส่งสัญญาณ มือถือตรวจไม่ได้ ต้องค้นด้วยตาหรือเครื่องตรวจ RF ตอนจอดรถ ดับเครื่อง และปิดมือถือทุกเครื่อง",
                fontSize = 11.sp, color = pal.muted, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}


/* ================================================================ V6.3 */

fun groupIcon(g: RGroup): ImageVector = when (g) {
    RGroup.DRONE -> Ico.drone
    RGroup.JAM -> Ico.waves
    RGroup.TRACKER -> Ico.pin
    RGroup.CAMERA -> Ico.cam
    RGroup.WIFI -> Ico.wifi
    RGroup.BLE -> Ico.bt
    RGroup.WATCH -> Ico.watch
    RGroup.PHONE -> Ico.phone
    RGroup.CELL -> Ico.radar
    RGroup.AIR -> Ico.plane
    RGroup.UNKNOWN -> Ico.list
}

/** เลือกกลุ่มคลื่นที่จะใส่รายละเอียด/ภาคผนวกในรายงาน */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupPicker(sel: Set<RGroup>, onChange: (Set<RGroup>) -> Unit) {
    val pal = LocalPal.current
    val sums = remember { Groups.summary(true) }
    Pane(Modifier.padding(top = 12.dp), bg = pal.card, pad = 12.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("กลุ่มคลื่นที่ใส่ในรายงาน", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Spacer(Modifier.weight(1f))
                Text("ทั้งหมด", fontSize = 11.5.sp, color = pal.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange(RGroup.entries.toSet()) }.padding(6.dp))
                Text("เฉพาะภัย", fontSize = 11.5.sp, color = pal.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange(RGroup.entries.filter { it.threat }.toSet()) }.padding(6.dp))
            }
            Text("ตารางสรุปหน้าแรกแสดงครบ 9 กลุ่มเสมอ · ปิด Wi‑Fi/Bluetooth ทั่วไปเพื่อให้รายงานสั้น", fontSize = 10.5.sp, color = pal.dim, modifier = Modifier.padding(bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                sums.forEach { gs ->
                    SecChip("${gs.g.short} ${gs.count}", gs.g in sel) { on -> onChange(if (on) sel + gs.g else sel - gs.g) }
                }
            }
        }
    }
}

/** V6.3 — ตรวจความเสี่ยงอุปกรณ์ของหน่วย (คัดจากแนวทาง Shodan Monitor · แอปไม่เชื่อมต่อ Shodan เอง) */
@Composable
fun ChecklistScreen() {
    val pal = LocalPal.current
    val items = listOf(
        "กล้อง CCTV / NVR ของหน่วย" to "ไม่เปิดพอร์ตสู่อินเทอร์เน็ต · เปลี่ยนรหัสผ่านจากโรงงานแล้ว",
        "เราเตอร์ / Wi‑Fi ที่ตั้ง" to "ปิดหน้าจัดการจากภายนอก · อัปเดตเฟิร์มแวร์ · ไม่ใช้รหัสเริ่มต้น",
        "สถานีควบคุมโดรนของหน่วย" to "ไม่เชื่อมอินเทอร์เน็ตระหว่างภารกิจ · ปิดการซิงก์คลาวด์",
        "IP สาธารณะของหน่วยใน Shodan Monitor" to "ผู้รับผิดชอบไซเบอร์ตรวจ · ตั้งแจ้งเตือนเมื่อมีพอร์ตใหม่เปิด",
        "กล้องต้องสงสัยใกล้ที่ตั้ง (จากรายงาน)" to "ส่งต่อฝ่ายไซเบอร์ตรวจว่าเปิดสู่อินเทอร์เน็ตหรือไม่",
        "มือถือที่ใช้แอปนี้" to "ล็อกหน้าจอ · อัปเดตระบบ · ไม่ติดตั้งแอปนอก",
    )
    var done by remember { mutableStateOf(Prefs.checklist.split(',').mapNotNull { it.toIntOrNull() }.toSet()) }
    fun save(d: Set<Int>) { done = d; Prefs.checklist = d.joinToString(",") }
    Column(Modifier.fillMaxSize().verticalScrollV6().padding(horizontal = 16.dp)) {
        Pane(Modifier.padding(top = 8.dp), bg = pal.card, pad = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${done.size}/${items.size}", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = pal.accent)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("ผ่านแล้ว ${done.size} ข้อ", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(pal.panel)) {
                        Box(Modifier.fillMaxWidth(done.size / items.size.toFloat()).fillMaxHeight().background(pal.accent))
                    }
                }
            }
        }
        Text(
            "อุปกรณ์ของหน่วยที่เปิดสู่อินเทอร์เน็ต อาจถูกใช้ส่องการเคลื่อนไหวของเราได้ · ทำทุกเดือน หรือเมื่อย้ายที่ตั้ง",
            fontSize = 11.5.sp, color = pal.dim, lineHeight = 17.sp, modifier = Modifier.padding(vertical = 10.dp),
        )
        Pane(bg = pal.card, pad = 4.dp) {
            Column {
                items.forEachIndexed { i, (t, sub) ->
                    val on = i in done
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(10.dp)).clickable { save(if (on) done - i else done + i) }.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            Modifier.padding(top = 2.dp).size(22.dp).clip(RoundedCornerShape(6.dp)).background(if (on) pal.accent else Color.Transparent)
                                .border(2.dp, if (on) pal.accent else pal.muted, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) { if (on) Text("✓", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.onAccent) }
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = pal.text)
                            Text(sub, fontSize = 11.sp, color = pal.dim, lineHeight = 16.sp)
                        }
                    }
                }
            }
        }
        Row(
            Modifier.padding(vertical = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.red.copy(alpha = 0.10f))
                .border(1.dp, pal.danger.copy(alpha = 0.4f), RoundedCornerShape(12.dp)).padding(11.dp),
        ) {
            Ic(Ico.warn, pal.danger, 18.dp); Spacer(Modifier.width(9.dp))
            Text(
                "ตรวจเฉพาะอุปกรณ์ของหน่วย · ห้ามเข้าถึงหรือเปิดดูกล้อง/อุปกรณ์ของผู้อื่น (พ.ร.บ.คอมพิวเตอร์ · PDPA) · แอปนี้ไม่เชื่อมต่อ Shodan เอง",
                fontSize = 11.5.sp, color = pal.text, lineHeight = 17.sp,
            )
        }
        Text("ล้างเครื่องหมายทั้งหมด", fontSize = 12.sp, color = pal.accent, modifier = Modifier.padding(bottom = 18.dp).clip(RoundedCornerShape(8.dp)).clickable { save(emptySet()) }.padding(vertical = 6.dp))
    }
}


/* ================================================================ V6.4 */

/** ตั้งค่าภารกิจก่อนเริ่มสแกน: ชื่อภารกิจ · ชื่อจุด (ต้องกรอก) · MGRS · โหมดพื้นที่ · เวลาเป้าหมาย */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MissionSetupDialog(onDismiss: () -> Unit, onStart: () -> Unit) {
    val pal = LocalPal.current
    var mission by remember { mutableStateOf(Prefs.mission) }
    var place by remember { mutableStateOf(Prefs.place) }
    var mode by remember { mutableIntStateOf(Prefs.areaMode) }
    var target by remember { mutableIntStateOf(Prefs.targetMin) }
    val me by GeoStore.me.collectAsState()
    val mg = me?.let { com.seen.jeoc.Mgrs.of(it.lat, it.lon) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = pal.card,
        title = { Text("เริ่มภารกิจสแกน", fontWeight = FontWeight.Bold, color = pal.text) },
        text = {
            Column(Modifier.verticalScrollV6()) {
                OutlinedTextField(mission, { mission = it }, label = { Text("ชื่อภารกิจ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    place, { place = it }, label = { Text("ชื่อจุด / พื้นที่ (ต้องกรอก)") }, singleLine = true,
                    isError = place.isBlank(), modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                Text(
                    if (mg != null) "พิกัดตอนนี้ MGRS $mg" else "ยังไม่มีพิกัด GPS — จะบันทึกเมื่อได้พิกัด",
                    fontSize = 11.5.sp, color = pal.dim, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 6.dp),
                )
                Text("โหมดพื้นที่", fontSize = 13.sp, color = pal.text, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ชุมชน", "ที่ตั้งหน่วย", "ชายแดน").forEachIndexed { i, n -> Chip(n, mode == i) { mode = i } }
                }
                Text(
                    when (mode) {
                        0 -> "ชุมชน/ตลาด: ไม่นับอุปกรณ์ส่วนตัวที่เดินผ่านเป็น \"สัญญาณใหม่\" · เน้นโดรน กล้อง ตัวติดตาม"
                        1 -> "ที่ตั้งหน่วย: เทียบกับสภาพคลื่นตอนเริ่ม แจ้งทุกอย่างที่เข้ามาใหม่"
                        else -> "ชายแดน: เน้นโดรน รีโมต การรบกวน GNSS และอากาศยาน"
                    },
                    fontSize = 11.sp, color = pal.dim, lineHeight = 16.sp, modifier = Modifier.padding(top = 4.dp),
                )
                Text("เวลาสแกนเป้าหมาย", fontSize = 13.sp, color = pal.text, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 30).forEach { m -> Chip("$m นาที", target == m) { target = m } }
                }
                Text("แนะนำ 10–15 นาที และเดินเปลี่ยนจุดยืน 3 จุด เพื่อหาทิศและดูว่าอะไรตามเรามา", fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = place.isNotBlank(), onClick = {
                Prefs.mission = mission.ifBlank { "ภารกิจ-01" }; Prefs.place = place; Prefs.areaMode = mode; Prefs.targetMin = target
                onStart()
            }) { Text("เริ่มสแกน", fontWeight = FontWeight.Bold, color = if (place.isNotBlank()) pal.accent else pal.muted) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("ยกเลิก", color = pal.dim) } },
    )
}

/** ทบทวนก่อนออกรายงาน: เจ้าหน้าที่กด "ยืนยัน" หรือ "ตรวจแล้วไม่ใช่" ให้แต่ละรายการที่ต้องดู */
@Composable
fun ReviewPanel() {
    val pal = LocalPal.current
    val log by Findings.log.collectAsState()
    val verdict by com.seen.jeoc.Review.verdict.collectAsState()
    val items = log.values.filter { it.level != Level.INFO && it.type != FType.AIRCRAFT && it.type != FType.NEWSIG }.sortedByDescending { it.level.rank }
    if (items.isEmpty()) return
    Pane(Modifier.padding(top = 12.dp), bg = pal.card, pad = 12.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ทบทวนก่อนออกรายงาน", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Spacer(Modifier.weight(1f))
                Text("ตรวจแล้ว ${items.count { verdict[it.id] != null }}/${items.size}", fontSize = 11.sp, color = pal.dim)
            }
            Text("รายงานจะระบุว่าข้อไหนเจ้าหน้าที่ยืนยัน/ตรวจแล้วไม่ใช่ · ข้อที่ \"ไม่ใช่\" จะไม่นับในสรุป", fontSize = 10.5.sp, color = pal.dim, modifier = Modifier.padding(bottom = 6.dp))
            items.take(12).forEach { f ->
                val v = verdict[f.id]
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.sub, fontSize = 10.5.sp, color = pal.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(6.dp))
                    SecChip("ยืนยัน", v == "ok") { on -> com.seen.jeoc.Review.set(f.id, if (on) "ok" else null) }
                    Spacer(Modifier.width(4.dp))
                    SecChip("ไม่ใช่", v == "no") { on -> com.seen.jeoc.Review.set(f.id, if (on) "no" else null) }
                }
            }
        }
    }
}

/* ================================================================ V7.6 What's New popup */

@Composable
private fun WhatsNewDialog(onDismiss: () -> Unit, onOpen: () -> Unit) {
    val pal = LocalPal.current
    val r = com.seen.jeoc.WhatsNew.releases.firstOrNull() ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("มีอะไรใหม่ใน ${r.ver}") },
        text = {
            Column {
                r.items.forEach { Text("•  $it", fontSize = 13.sp, color = pal.text, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 4.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = onOpen) { Text("ดูทั้งหมด") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ปิด") } },
    )
}
