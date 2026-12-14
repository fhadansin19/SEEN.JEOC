package com.seen.jeoc.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.Analyzer
import com.seen.jeoc.Band
import com.seen.jeoc.Fusion
import com.seen.jeoc.GeoStore
import com.seen.jeoc.GnssState
import com.seen.jeoc.Guard
import com.seen.jeoc.Hub
import com.seen.jeoc.Air
import com.seen.jeoc.Interference
import com.seen.jeoc.IncidentReport
import com.seen.jeoc.Kind
import com.seen.jeoc.scan.Acoustic
import com.seen.jeoc.Locator
import com.seen.jeoc.Prefs
import com.seen.jeoc.R
import com.seen.jeoc.Recorder
import com.seen.jeoc.ReportOpts
import com.seen.jeoc.Sev
import com.seen.jeoc.Target
import com.seen.jeoc.Threat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

val APP_VERSION = "v" + com.seen.jeoc.BuildConfig.VERSION_NAME

/* ---------------------------------------------------------- โครงหลัก v4 */

@Composable
fun MainScreen(onToggle: () -> Unit, onClear: () -> Unit) {
    val pal = LocalPal.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var sub by rememberSaveable { mutableStateOf("") }      // หน้าย่อยในเมนู "เพิ่มเติม"
    var targetId by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = targetId != null || sub.isNotEmpty() || tab != 0) {
        when {
            targetId != null -> targetId = null
            sub.isNotEmpty() -> sub = ""
            else -> tab = 0
        }
    }

    Surface(Modifier.fillMaxSize(), color = pal.bg) {
        Column(Modifier.fillMaxSize()) {
            Header(onToggle, onClear)
            MissionBar()
            Box(Modifier.weight(1f)) {
                val tid = targetId
                when {
                    tid != null -> TargetScreen(tid, onBack = { targetId = null }, onHunt = { targetId = null; tab = 1 })
                    tab == 0 -> HomeTab(onTarget = { targetId = it }, onGo = { t, s -> tab = t; sub = s })
                    tab == 1 -> MapTab()
                    tab == 2 -> DetectTab()
                    tab == 3 -> ReportTab()
                    else -> MoreTab(sub, onOpen = { sub = it })
                }
            }
            NavigationBar(containerColor = pal.panel, tonalElevation = 0.dp) {
                val items = listOf(
                    Triple("ภาพรวม", Icons.Filled.Home, 0),
                    Triple("แผนที่", Icons.Filled.LocationOn, 1),
                    Triple("ตรวจจับ", Icons.Filled.Search, 2),
                    Triple("รายงาน", Icons.Filled.Edit, 3),
                    Triple("เพิ่มเติม", Icons.Filled.MoreVert, 4),
                )
                items.forEach { (label, icon, i) ->
                    NavigationBarItem(
                        selected = tab == i && targetId == null,
                        onClick = { tab = i; targetId = null; if (i == 4) sub = "" },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = pal.accent, selectedTextColor = pal.accent,
                            indicatorColor = pal.accent.copy(alpha = 0.15f),
                            unselectedIconColor = pal.dim, unselectedTextColor = pal.dim,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun Header(onToggle: () -> Unit, onClear: () -> Unit) {
    val pal = LocalPal.current
    val running by Hub.running.collectAsState()
    val guard by Guard.enabled.collectAsState()
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.unit_logo), contentDescription = "ตราหน่วย", modifier = Modifier.height(34.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SEEN.JEOC", fontWeight = FontWeight.Black, fontSize = 19.sp, color = pal.text, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.width(6.dp))
                Text(
                    APP_VERSION, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (pal.dark) Color.Black else Color.White,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(pal.accent).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Text("ระบบตรวจจับโดรน • รับสัญญาณอย่างเดียว", fontSize = 10.sp, color = pal.dim, maxLines = 1)
        }
        Text(
            if (pal.dark) "☀" else "☾", fontSize = 18.sp, color = pal.text,
            modifier = Modifier.clip(CircleShape).clickable { Prefs.setTheme(if (pal.dark) 1 else 2) }.padding(8.dp),
        )
        Row(
            Modifier.clip(RoundedCornerShape(20.dp))
                .background(if (guard) pal.accent.copy(alpha = 0.18f) else pal.track)
                .clickable {
                    if (!guard && Guard.baseline.value == null) Guard.captureBaseline()
                    Guard.enabled.value = !guard
                    Hub.addEvent(Sev.INFO, if (!guard) "เปิดโหมดตั้งรับ" else "ปิดโหมดตั้งรับ", "")
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (guard) pal.accent else pal.dim))
            Spacer(Modifier.width(5.dp))
            Text("ตั้งรับ", fontSize = 12.sp, color = if (guard) pal.accent else pal.dim, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(6.dp))
        Button(
            onClick = onToggle,
            colors = ButtonDefaults.buttonColors(containerColor = if (running) pal.danger else pal.accent),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
        ) { Text(if (running) "หยุด" else "สแกน", fontSize = 12.sp, color = if (running || !pal.dark) Color.White else Color.Black) }
    }
}

@Composable
private fun MissionBar() {
    val pal = LocalPal.current
    val start by Hub.sessionStart.collectAsState()
    val running by Hub.running.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val s = ((now - start) / 1000).coerceAtLeast(0)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(10.dp))
            .background(pal.panel).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("ภารกิจ ", fontSize = 12.sp, color = pal.dim)
        Text(Prefs.mission, fontSize = 12.sp, color = pal.text, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
        Text(
            (if (running) "● REC " else "■ หยุด ") + "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60),
            fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = if (running) pal.danger else pal.dim,
        )
    }
}

/* ---------------------------------------------------------- ภาพรวม (ระดับภัย) */

@Composable
private fun ThreatRing(threat: Threat, count: Int) {
    val pal = LocalPal.current
    val c = pal.of(threat.argb)
    Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 12.dp.toPx()
            drawCircle(c.copy(alpha = 0.10f), radius = size.minDimension / 2 - sw / 2)
            drawArc(c, -90f, 360f, false, topLeft = Offset(sw / 2, sw / 2), size = Size(size.width - sw, size.height - sw), style = Stroke(sw))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("ระดับภัย", fontSize = 12.sp, color = pal.dim, fontWeight = FontWeight.Bold)
            Text(threat.th, fontSize = 32.sp, color = c, fontWeight = FontWeight.Black)
            Text(if (count > 0) "โดรน $count ลำ" else "ไม่พบโดรน", fontSize = 12.sp, color = pal.text)
        }
    }
}

@Composable
fun TargetRow(t: Target, onClick: () -> Unit) {
    val pal = LocalPal.current
    val c = pal.of(t.threat.argb)
    val b = t.best
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(pal.panel)
            .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(c.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Text("🚁", fontSize = 22.sp)
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(t.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (b?.let { "${it.band.th} • ${it.level.toInt()} dBm • " } ?: "Remote ID • ") +
                    "${((System.currentTimeMillis() - t.firstSeen) / 60_000).coerceAtLeast(0)} นาที",
                fontSize = 11.sp, color = pal.dim, maxLines = 1,
            )
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                t.sigs.map { if (it.band == Band.BLE) "BLE" else "Wi‑Fi" }.distinct().forEach { Tag(it, pal.band(Band.BLE)) }
                if (t.drone != null) Tag("Remote ID", pal.danger)
                if (t.hum) Tag("เสียงใบพัด", pal.warn)
            }
        }
        Text("›", fontSize = 22.sp, color = pal.dim)
    }
}

@Composable
private fun Tag(text: String, c: Color) {
    Text(text, fontSize = 10.sp, color = c, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.copy(alpha = 0.15f)).padding(horizontal = 7.dp, vertical = 2.dp))
}

@Composable
private fun Tile(label: String, value: String, c: Color, modifier: Modifier) {
    val pal = LocalPal.current
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(pal.panel).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 11.sp, color = pal.dim)
        Text(value, fontSize = 13.sp, color = c, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** แผงเซนเซอร์แบบไอคอน — ดูแวบเดียวรู้ว่าตรวจเจออะไรบ้าง แตะเพื่อไปหน้าที่เกี่ยวข้อง */
@Composable
private fun SensorGrid(onGo: (Int, String) -> Unit) {
    val pal = LocalPal.current
    val targets by Fusion.targets.collectAsState()
    val gnss by Fusion.gnss.collectAsState()
    val sigs by Hub.signals.collectAsState()
    val intf by Interference.state.collectAsState()
    val ac by Acoustic.result.collectAsState()
    val planes by Air.planes.collectAsState()
    val now = System.currentTimeMillis()

    val w = sigs.values.count { (it.band == Band.WIFI24 || it.band == Band.WIFI5 || it.band == Band.WIFI6) && now - it.seen < 45_000 }
    val bl = sigs.values.count { it.band == Band.BLE && now - it.seen < 8_000 }
    val trk = sigs.values.count { it.tracker && now - it.seen < 12_000 }
    val susp = sigs.values.count { it.kind == Kind.SUSPECT && now - it.seen < 20_000 }
    val acDrone = ac.cls == Acoustic.Cls.SHAHED || ac.cls == Acoustic.Cls.FPV || ac.cls == Acoustic.Cls.FIXEDWING
    val intfOn = intf.kind != Interference.Kind.NONE

    data class T(val icon: String, val label: String, val value: String, val c: Color, val go: Int)
    val tiles = listOf(
        T("🚁", "โดรน", if (targets.isEmpty()) "0" else "${targets.size}", if (targets.isEmpty()) pal.text else pal.danger, 2),
        T("⬡", "แอนตี้โดรน", if (intfOn) "พบ" else "ปกติ", if (intfOn) (if (intf.friendly) pal.of(0xFF3B82F6) else pal.danger) else pal.accent, 2),
        T("✈", "อากาศยาน", "${planes.size}", if (planes.isEmpty()) pal.text else pal.of(0xFF7FB8FF), 1),
        T("🔊", "เสียง", if (acDrone) "${ac.conf}%" else (if (ac.cls == Acoustic.Cls.SPEECH) "คน" else "ปกติ"), if (acDrone) pal.danger else pal.accent, 2),
        T("📍", "ติดตาม", "$trk", if (trk > 0) pal.warn else pal.text, 1),
        T("👁", "ดักฟัง", "$susp", if (susp > 0) pal.of(0xFFFFD54F) else pal.text, 1),
        T("📶", "Wi‑Fi", "$w", pal.text, 1),
        T("🎧", "Bluetooth", "$bl", pal.text, 1),
        T("🛰", "GNSS", if (gnss == GnssState.UNKNOWN) "—" else gnss.th.take(6), pal.of(gnss.argb), 2),
    )
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(pal.panel)
                            .clickable { onGo(t.go, "") }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(t.icon, fontSize = 22.sp)
                        Text(t.label, fontSize = 11.sp, color = pal.dim, maxLines = 1)
                        Text(t.value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.c, maxLines = 1)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Action(label: String, icon: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val pal = LocalPal.current
    Column(
        modifier.height(64.dp).clip(RoundedCornerShape(12.dp))
            .background(if (primary) pal.accent else pal.panel).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(icon, fontSize = 18.sp)
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (primary) (if (pal.dark) Color.Black else Color.White) else pal.text)
    }
}

@Composable
fun HomeTab(onTarget: (String) -> Unit, onGo: (Int, String) -> Unit) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val targets by Fusion.targets.collectAsState()
    val threat by Fusion.threat.collectAsState()
    val gnss by Fusion.gnss.collectAsState()
    val sigs by Hub.signals.collectAsState()
    val hum by Hub.audioHum.collectAsState()
    val alerts by Hub.alerts.collectAsState()
    val events by Hub.events.collectAsState()
    val rec by Recorder.recording.collectAsState()
    val now = System.currentTimeMillis()
    Scroll {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ThreatRing(threat, targets.size)
            Spacer(Modifier.height(10.dp))
            Text(Fusion.headline(), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = pal.text, textAlign = TextAlign.Center)
            val sub = targets.firstOrNull()?.let { "ยืนยันด้วย ${it.sources} แหล่ง • Remote ID: ${it.remoteIdText}" }
                ?: "เฝ้าระวัง Wi‑Fi • Bluetooth • GNSS • เสียง"
            Text(sub, fontSize = 12.sp, color = pal.dim, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(8.dp))
        targets.forEach { t -> TargetRow(t) { onTarget(t.id) } }
        InterferenceCard()
        AcousticCard()

        SensorGrid(onGo)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("สร้างรายงาน", "📄", true, Modifier.weight(1f)) { onGo(3, "") }
            Action("ล่าหา", "🎯", false, Modifier.weight(1f)) {
                targets.firstOrNull()?.best?.let { GeoStore.target.value = it.id }
                onGo(1, "")
            }
            Action(if (rec) "หยุดบันทึก" else "บันทึกเสียง", if (rec) "⏹" else "🎙", false, Modifier.weight(1f)) {
                if (rec) Recorder.stop(ctx) else Recorder.start(ctx)?.let { m -> Hub.addEvent(Sev.INFO, "บันทึกเสียงไม่ได้", m) }
            }
        }
        if (alerts.isNotEmpty()) {
            Section("การแจ้งเตือนตอนนี้")
            alerts.forEach { Text("⚠ $it", fontSize = 12.sp, color = pal.danger, modifier = Modifier.padding(vertical = 2.dp)) }
        }
        Section("เหตุการณ์ล่าสุด")
        if (events.isEmpty()) Text("ยังไม่มีเหตุการณ์", fontSize = 12.sp, color = pal.dim)
        events.take(5).forEach { e ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(Analyzer.time(e.t), fontSize = 11.sp, color = pal.dim, fontFamily = FontFamily.Monospace, modifier = Modifier.width(64.dp))
                Text(e.title, fontSize = 12.sp, color = pal.of(e.sev.argb), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/* ---------------------------------------------------------- การ์ดเป้าหมาย */

@Composable
fun TargetScreen(id: String, onBack: () -> Unit, onHunt: () -> Unit) {
    val pal = LocalPal.current
    val targets by Fusion.targets.collectAsState()
    val hist by Fusion.levelHist.collectAsState()
    val reg by GeoStore.registry.collectAsState()
    val t = targets.firstOrNull { it.id == id } ?: targets.firstOrNull { tt -> tt.sigs.any { it.id == id } }
    Column(Modifier.fillMaxSize()) {
        BackBar("เป้าหมาย", onBack)
        if (t == null) {
            Text("เป้าหมายนี้หายไปจากพื้นที่แล้ว (ไม่เห็นสัญญาณเกิน 2 นาที)", color = pal.dim, modifier = Modifier.padding(16.dp))
            return@Column
        }
        Column(Modifier.weight(1f).verticalScrollable().padding(horizontal = 14.dp)) {
            Card {
                Text(t.title, fontSize = 22.sp, fontWeight = FontWeight.Black, color = pal.text)
                Text("พบครั้งแรก ${Analyzer.time(t.firstSeen)} • ล่าสุด ${Analyzer.time(t.lastSeen)}", fontSize = 11.sp, color = pal.dim)
                Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    Stat("ความเชื่อมั่น", t.confidence, "${t.sources} แหล่งยืนยัน", pal.accent, Modifier.weight(1f))
                    Stat("ระยะประมาณ", t.best?.let { distWord(it.level) } ?: "—", "จาก RSSI", pal.text, Modifier.weight(1f))
                    Stat("Remote ID", if (t.drone != null) "มี" else "ไม่มี", if (t.model != null) "ตามสเปก" else "ไม่พบสัญญาณ", if (t.drone != null) pal.accent else pal.warn, Modifier.weight(1f))
                }
            }
            val fixes by Locator.fixes.collectAsState()
            val watchList by Locator.watch.collectAsState()
            val me by GeoStore.me.collectAsState()
            val fx = t.sigs.firstNotNullOfOrNull { fixes[it.id] }
            Card(if (fx != null) pal.accent.copy(alpha = 0.12f) else pal.panel) {
                if (fx != null) {
                    val m = me
                    Text("📍 ตำแหน่งแหล่งกำเนิดโดยประมาณ", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text)
                    Text(
                        (if (m != null) "ห่าง ${GeoStore.fmtDist(GeoStore.dist(m.lat, m.lon, fx.lat, fx.lon))} ทาง${GeoStore.compass(GeoStore.bearing(m.lat, m.lon, fx.lat, fx.lon))} • " else "") +
                            "คลาดเคลื่อน ±${GeoStore.fmtDist(fx.radiusM)} • ${fx.quality}",
                        fontSize = 12.sp, color = pal.text,
                    )
                    Text("วิธี: ${fx.method} • %.5f, %.5f".format(fx.lat, fx.lon), fontSize = 11.sp, color = pal.dim)
                } else {
                    Text("📍 ยังระบุตำแหน่งไม่ได้", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text)
                    Text("กด \"เริ่มล่าหา\" แล้วเดินวัด 4 จุดขึ้นไป หรือใช้ \"หมุนหาทิศ\" จาก 2 จุด", fontSize = 12.sp, color = pal.dim)
                }
                val watched = t.sigs.any { s -> watchList.any { it.id == s.id } }
                Row(Modifier.padding(top = 6.dp)) {
                    Chip(if (watched) "⭐ เฝ้าระวังอยู่ — เตือนเมื่อกลับมา" else "☆ เพิ่มเข้ารายการเฝ้าระวัง", watched) {
                        t.sigs.firstOrNull()?.let { s -> Locator.toggleWatch(s.id, t.title) }
                    }
                }
            }
            Section("สัญญาณที่เชื่อมโยงเป็นเป้าเดียว", if (t.sigs.size > 1) "MAC เรียงติดกัน/ชื่อเดียวกัน = อุปกรณ์เดียวกัน" else null)
            t.sigs.forEach { SigRow(it) }
            if (t.hum) Card(pal.warn.copy(alpha = 0.15f)) { Body("🔊 ไมค์จับเสียงคล้ายใบพัด โทนเด่น ${Hub.audioPeakHz.value.toInt()} Hz", size = 12) }
            t.drone?.let { DroneCard(it) }
            if (t.sigs.isNotEmpty()) {
                Section("ความแรงสัญญาณ 4 นาทีล่าสุด", "แรงขึ้นต่อเนื่อง = กำลังเข้าใกล้")
                LineGraph(t.sigs.map { it.band to (hist[it.id] ?: emptyList()) }, -100f, -30f, "dBm", 150.dp, points = 240)
            }
            t.model?.let { m ->
                Section("ข้อมูลรุ่นจากฐานข้อมูลในแอป")
                Card {
                    listOf("น้ำหนัก" to m.weight, "ลิงก์ควบคุม" to m.link, "ย่านความถี่" to m.bands, "Remote ID" to m.remoteId, "ระยะ" to m.range, "อ้างอิง" to m.source)
                        .forEach { (k, v) ->
                            Row(Modifier.padding(vertical = 2.dp)) {
                                Text(k, fontSize = 12.sp, color = pal.dim, modifier = Modifier.width(96.dp))
                                Text(v, fontSize = 12.sp, color = pal.text)
                            }
                        }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { t.best?.let { GeoStore.target.value = it.id }; onHunt() },
                modifier = Modifier.weight(1f).height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = pal.accent),
            ) { Text("เริ่มล่าหา", color = if (pal.dark) Color.Black else Color.White, fontWeight = FontWeight.Bold) }
            val known = t.sigs.isNotEmpty() && t.sigs.all { it.id in reg }
            OutlinedButton(onClick = { t.sigs.forEach { s -> if ((s.id in reg) == known) GeoStore.toggleRegistry(s.id) } }, modifier = Modifier.weight(1f).height(48.dp)) {
                Text(if (known) "ยกเลิก \"รู้จัก\"" else "ทำเครื่องหมายว่ารู้จัก", fontSize = 12.sp)
            }
        }
    }
}

private fun distWord(dbm: Float) = when { dbm >= -60 -> "ใกล้มาก"; dbm >= -72 -> "ใกล้"; dbm >= -85 -> "กลาง"; else -> "ไกล" }

@Composable
private fun Stat(label: String, value: String, sub: String, c: Color, modifier: Modifier) {
    val pal = LocalPal.current
    Column(modifier) {
        Text(label, fontSize = 11.sp, color = pal.dim)
        Text(value, fontSize = 15.sp, color = c, fontWeight = FontWeight.Bold)
        Text(sub, fontSize = 10.sp, color = pal.dim)
    }
}

@Composable
fun BackBar(title: String, onBack: () -> Unit) {
    val pal = LocalPal.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ", tint = pal.text)
        }
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = pal.text)
    }
}

@Composable
private fun Modifier.verticalScrollable(): Modifier = this.then(Modifier.verticalScroll(rememberScrollState()))

/* ---------------------------------------------------------- ตรวจจับ */

@Composable
fun DetectTab() {
    var sub by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("เสียง", "สเปกตรัม", "สัญญาณ", "โดรน", "GNSS", "กราฟย่าน").forEachIndexed { i, s -> Chip(s, sub == i) { sub = i } }
        }
        Box(Modifier.weight(1f)) {
            when (sub) {
                0 -> AcousticTab()
                1 -> SpectrumTab()
                2 -> SignalsTab()
                3 -> DroneTab()
                4 -> Column { GnssStatusCard(); InterferenceCard(); GnssTab() }
                else -> OverviewTab()
            }
        }
    }
}

@Composable
fun GnssStatusCard() {
    val pal = LocalPal.current
    val st by Fusion.gnss.collectAsState()
    val sats by Hub.sats.collectAsState()
    val c = pal.of(st.argb)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(c.copy(alpha = 0.14f)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(c))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text("GNSS: ${st.th}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = c)
            Text(st.detail, fontSize = 11.sp, color = pal.text)
        }
        Text("${sats.count { it.cn0 > 0 }} ดวง", fontSize = 12.sp, color = pal.dim)
    }
}

/** การ์ดแยกสัญญาณแอนตี้โดรน (Jammer/Spoofer) — v5.1 */
@Composable
fun InterferenceCard() {
    val pal = LocalPal.current
    val st by Interference.state.collectAsState()
    if (st.kind == Interference.Kind.NONE) return
    val edge = if (st.friendly) Color(0xFF3B82F6) else pal.of(st.kind.argb)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(pal.of(0xFFFF8A3D).copy(alpha = 0.14f))
            .border(2.dp, edge, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("⬡", fontSize = 26.sp, color = pal.of(0xFFFF8A3D))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(st.kind.th + if (st.friendly) " • ฝ่ายเรา" else "", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = edge)
            Text("${st.bands} • ${st.detail}", fontSize = 11.sp, color = pal.text)
            Text("มั่นใจ ${st.conf}% • แตะปุ่มด้านขวาเพื่อระบุฝ่าย", fontSize = 10.sp, color = pal.dim)
        }
        Column {
            Chip(if (st.friendly) "ฝ่ายเรา ✓" else "ฝ่ายเรา", st.friendly) { Interference.markFriendly(!st.friendly) }
        }
    }
}

/* ---------------------------------------------------------- รายงาน */

@Composable
fun ReportTab() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val targets by Fusion.targets.collectAsState()
    val events by Hub.events.collectAsState()
    val start by Hub.sessionStart.collectAsState()
    var mission by rememberSaveable { mutableStateOf(Prefs.mission) }
    var place by rememberSaveable { mutableStateOf(Prefs.place) }
    var reporter by rememberSaveable { mutableStateOf(Prefs.reporter) }
    var o by remember { mutableStateOf(ReportOpts()) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf(listOf<File>()) }
    fun refresh() { files = IncidentReport.dir(ctx).listFiles()?.sortedByDescending { it.lastModified() }.orEmpty() }
    LaunchedEffect(Unit) { refresh() }

    fun save() { Prefs.mission = mission; Prefs.place = place; Prefs.reporter = reporter }

    Scroll {
        Section("สร้างรายงานเหตุการณ์", "${Prefs.mission} • เริ่ม ${Analyzer.time(start)} • เป้า ${targets.size} • เหตุการณ์ ${events.size}")
        OutlinedTextField(mission, { mission = it }, label = { Text("ชื่อภารกิจ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(place, { place = it }, label = { Text("สถานที่") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(reporter, { reporter = it }, label = { Text("ผู้รายงาน (ยศ ชื่อ สกุล)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("วันที่และเวลาเติมอัตโนมัติจากบันทึก: ${IncidentReport.thaiDate(start)}", fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(top = 4.dp))

        Section("ใส่ในรายงาน")
        Check("สรุปสำหรับผู้บังคับบัญชา", o.summary) { o = o.copy(summary = it) }
        Check("เป้าหมายและสัญญาณที่เชื่อมโยง", o.targets) { o = o.copy(targets = it) }
        Check("ข้อมูลรุ่นโดรน", o.models) { o = o.copy(models = it) }
        Check("ลำดับเหตุการณ์ (รวมบทสนทนาที่บันทึกไว้)", o.timeline) { o = o.copy(timeline = it) }
        Check("สถานะ GNSS", o.gnss) { o = o.copy(gnss = it) }
        Check("สัญญาณน่าสงสัยอื่น", o.signals) { o = o.copy(signals = it) }

        Section("ความปลอดภัยข้อมูล")
        Check("ซ่อน MAC อุปกรณ์ของบุคคลทั่วไป", o.hideMac) { o = o.copy(hideMac = it) }
        Check("ซ่อนพิกัดจุดตรวจ (เมื่อจะเผยแพร่)", o.hideLoc) { o = o.copy(hideLoc = it) }

        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                enabled = !busy,
                onClick = {
                    save(); busy = true; msg = null
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { IncidentReport.buildPdf(ctx, o, reporter, place, mission) } }
                        busy = false
                        r.onSuccess { refresh(); shareFile(ctx, it, "application/pdf") }.onFailure { msg = "สร้าง PDF ไม่ได้: ${it.message}" }
                    }
                },
                modifier = Modifier.weight(2f).height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = pal.accent),
            ) { Text(if (busy) "กำลังสร้าง…" else "สร้าง PDF", color = if (pal.dark) Color.Black else Color.White, fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = {
                    save()
                    runCatching { IncidentReport.buildCsv(ctx, o) }.onSuccess { refresh(); shareFile(ctx, it, "text/csv") }
                        .onFailure { msg = "สร้าง CSV ไม่ได้: ${it.message}" }
                },
                modifier = Modifier.weight(1f).height(50.dp),
            ) { Text("CSV", fontSize = 13.sp) }
        }
        msg?.let { Text(it, color = pal.danger, fontSize = 12.sp) }

        if (files.isNotEmpty()) {
            Section("รายงานที่สร้างไว้")
            files.take(15).forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.name, fontSize = 11.sp, color = pal.text, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Chip("แชร์", false) { shareFile(ctx, f, if (f.name.endsWith(".pdf")) "application/pdf" else "text/csv") }
                    Spacer(Modifier.width(4.dp))
                    Chip("ลบ", false) { f.delete(); refresh() }
                }
            }
        }
    }
}

@Composable
private fun Check(label: String, on: Boolean, set: (Boolean) -> Unit) {
    val pal = LocalPal.current
    Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, set, colors = CheckboxDefaults.colors(checkedColor = pal.accent))
        Text(label, fontSize = 13.sp, color = pal.text)
    }
}

/* ---------------------------------------------------------- เพิ่มเติม */

@Composable
fun MoreTab(sub: String, onOpen: (String) -> Unit) {
    val pal = LocalPal.current
    val items = listOf(
        Triple("conv", "แปลภาษาแบบคุยต่อหน้า", "แบ่งจอ 2 ฝั่ง พูดแล้วแปลให้อีกฝ่ายทันที"),
        Triple("phrases", "วลีสำเร็จรูปสำหรับเจ้าหน้าที่", "แตะแล้วเครื่องพูดเป็นภาษาปลายทาง"),
        Triple("guard", "โหมดตั้งรับ และบันทึกเหตุการณ์", "ฐานสภาพแวดล้อม • เตือนเสียง/สั่น"),
        Triple("summary", "สรุปรูปแบบสัญญาณ และวิธีป้องกัน", "วิเคราะห์ออฟไลน์"),
        Triple("voice", "บันทึกเสียง / ฟังและแปลต่อเนื่อง", "ไฟล์ WAV • ถอดเสียงพร้อมแปล"),
        Triple("ai", "ผู้ช่วย AI", "ถาม-ตอบจากข้อมูลที่สแกนได้"),
        Triple("sdr", "อุปกรณ์เสริม (RTL‑SDR)", "433 / 868 / 915 MHz / ADS‑B"),
        Triple("settings", "ตั้งค่า", "เกณฑ์เตือน • ธีม • API key"),
    )
    if (sub.isNotEmpty()) {
        Column(Modifier.fillMaxSize()) {
            BackBar(items.firstOrNull { it.first == sub }?.second ?: "", onBack = { onOpen("") })
            Box(Modifier.weight(1f)) {
                when (sub) {
                    "conv" -> ConversationScreen(onPhrases = { onOpen("phrases") })
                    "phrases" -> PhrasesScreen()
                    "guard" -> GuardTab()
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
    Scroll {
        Section("เมนูเพิ่มเติม")
        items.forEach { (key, title, desc) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(pal.panel)
                    .clickable { onOpen(key) }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.text)
                    Text(desc, fontSize = 11.sp, color = pal.dim)
                }
                Text("›", fontSize = 20.sp, color = pal.dim)
            }
        }
        Text("SEEN.JEOC $APP_VERSION • รับสัญญาณอย่างเดียว ไม่ส่งคลื่นรบกวน", fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(top = 12.dp))
    }
}
