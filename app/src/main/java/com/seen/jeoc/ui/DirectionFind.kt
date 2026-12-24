package com.seen.jeoc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.seen.jeoc.Bearing
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Hub
import com.seen.jeoc.HuntAudio
import com.seen.jeoc.Locator
import com.seen.jeoc.Sweep
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * V8 — หาทิศระหว่างที่เจอสัญญาณ (Direction Finding) ด้วยมือถือล้วน
 *  1) หมุนตัวหาทิศ (body-shadow): หมุน 1 รอบ → เก็บ RSSI ต่อทิศเข็มทิศ → ทิศแรงสุด ≈ ทิศแหล่ง
 *  2) ไกเกอร์ร้อน–เย็น (เสียงถี่ขึ้นเมื่อเข้าใกล้) + แนวโน้ม
 *  3) เดินตัดเส้น (LOB): ยิงเส้นทิศจาก ≥2 จุด → จุดตัด = ตำแหน่งเป้า
 * เป็นการ "ประมาณทิศ" (±20–45°) รับสัญญาณอย่างเดียว ไม่ส่งคลื่น
 */
object DF {
    data class Lob(val lat: Double, val lon: Double, val bearing: Float)

    val lobs = MutableStateFlow<List<Lob>>(emptyList())
    val fix = MutableStateFlow<Pair<Double, Double>?>(null)

    fun clear() { lobs.value = emptyList(); fix.value = null }

    fun addLob(l: Lob) { lobs.value = lobs.value + l; recompute() }

    private fun recompute() {
        val ls = lobs.value
        if (ls.size < 2) { fix.value = null; return }
        val pts = mutableListOf<Pair<Double, Double>>()
        for (i in ls.indices) for (j in i + 1 until ls.size) intersect(ls[i], ls[j])?.let { pts += it }
        fix.value = if (pts.isEmpty()) null else pts.map { it.first }.average() to pts.map { it.second }.average()
    }

    /** จุดตัดเส้นทิศ 2 เส้น (แบนราบท้องถิ่น) — คืน null ถ้าขนานหรืออยู่ด้านหลัง */
    private fun intersect(a: Lob, b: Lob): Pair<Double, Double>? {
        val latR = Math.toRadians((a.lat + b.lat) / 2)
        val mLat = 111_320.0
        val mLon = 111_320.0 * Math.cos(latR)
        val bx = (b.lon - a.lon) * mLon
        val by = (b.lat - a.lat) * mLat
        val ad = Math.toRadians(a.bearing.toDouble()); val adx = Math.sin(ad); val ady = Math.cos(ad)
        val bd = Math.toRadians(b.bearing.toDouble()); val bdx = Math.sin(bd); val bdy = Math.cos(bd)
        val den = adx * bdy - ady * bdx
        if (Math.abs(den) < 1e-6) return null
        val t = (bx * bdy - by * bdx) / den
        val s = (bx * ady - by * adx) / den
        if (t < 0 || s < 0) return null
        val px = t * adx; val py = t * ady
        return (a.lat + py / mLat) to (a.lon + px / mLon)
    }
}

@Composable
fun DfDialog(targetId: String?, title: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val pal = LocalPal.current
        Surface(color = pal.bg, modifier = Modifier.fillMaxSize()) { DfScreen(targetId, title, onClose) }
    }
}

@Composable
private fun DfScreen(targetId: String?, title: String, onClose: () -> Unit) {
    val pal = LocalPal.current
    val ctx = LocalContext.current

    // โหมดหาทิศแหล่งรบกวน (แจม) — targetId = "jam:<hz>"
    val jamHz = targetId?.takeIf { it.startsWith("jam:") }?.removePrefix("jam:")?.toLongOrNull()
    val jamAvail = jamHz != null
    val rfId = if (jamAvail) null else targetId

    // โหมดแหล่งที่มา: 0 = วิทยุ (RF), 1 = เสียง (acoustic), 2 = แจม/SDR
    var mode by remember(targetId) { mutableIntStateOf(if (jamAvail) 2 else if (targetId == null) 1 else 0) }
    val isSound = mode == 1
    val isJam = mode == 2
    val mapKey = if (isJam) "jam" else if (isSound) "sound" else (rfId ?: "sound")

    DisposableEffect(targetId) {
        GeoStore.startCompass(ctx)
        if (rfId != null) Sweep.start(rfId)
        if (jamHz != null) com.seen.jeoc.Sdr.setFreq(jamHz)
        onDispose { runCatching { HuntAudio.stop() }; if (rfId != null) Sweep.stop(); GeoStore.stopCompass(ctx) }
    }

    val heading by GeoStore.heading.collectAsState()
    val acc by GeoStore.compassAcc.collectAsState()
    val me by GeoStore.me.collectAsState()
    val sigs by Hub.signals.collectAsState()
    val audioLv by Hub.audioLevel.collectAsState()
    val sdrDb by com.seen.jeoc.Sdr.centerDb.collectAsState()
    val trail by Sweep.trail.collectAsState()
    val hunting by HuntAudio.on.collectAsState()
    val lobs by DF.lobs.collectAsState()
    val fix by DF.fix.collectAsState()

    // ค่าความแรงปัจจุบันตามโหมด: RF = dBm · เสียง = ระดับไมค์ · แจม = พลังงาน SDR ที่ย่านนั้น
    val level: Float? = when {
        isJam -> sdrDb
        isSound -> if (audioLv.isNaN()) null else audioLv
        else -> rfId?.let { sigs[it]?.level }
    }
    val polar = remember(targetId, mode) { FloatArray(24) { Float.NaN } }
    var ver by remember(targetId, mode) { mutableIntStateOf(0) }

    // เก็บค่าสูงสุดต่อทิศ (ช่องละ 15°) ระหว่างหมุนตัว
    LaunchedEffect(targetId, mode) {
        while (true) {
            val h = GeoStore.heading.value
            val lv = when {
                isJam -> com.seen.jeoc.Sdr.centerDb.value
                isSound -> { val a = Hub.audioLevel.value; if (a.isNaN()) null else a }
                else -> rfId?.let { Hub.signals.value[it]?.level }
            }
            val thr = if (isSound) -120f else -130f
            if (h != null && lv != null && lv > thr) {
                val b = ((((h % 360f) + 360f) % 360f) / 15f).toInt().coerceIn(0, 23)
                if (polar[b].isNaN() || lv > polar[b]) { polar[b] = lv; ver++ }
            }
            delay(180)
        }
    }

    val bins = remember(ver) { polar.toList() }
    val valid = bins.withIndex().filter { !it.value.isNaN() }
    val peakIdx = valid.maxByOrNull { it.value }?.index
    val bearing = peakIdx?.let { it * 15f + 7.5f }
    val coverage = valid.size
    val vmin = valid.minOfOrNull { it.value } ?: -100f
    val vmax = valid.maxOfOrNull { it.value } ?: -40f

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ic(Ico.target, pal.accent, 22.dp); Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("หาทิศ (DF)", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.text)
                Text(title, fontSize = 12.sp, color = pal.dim, maxLines = 1)
            }
            Text("ปิด", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.accent,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onClose() }.padding(horizontal = 10.dp, vertical = 6.dp))
        }

        // แหล่งที่มาที่ใช้หาทิศ: วิทยุ (RF) หรือ เสียง (acoustic)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun seg(idx: Int, txt: String, ic: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (on) pal.accent.copy(alpha = 0.18f) else pal.card)
                        .border(1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(10.dp))
                        .clickable { mode = idx }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Ic(ic, if (on) pal.accent else pal.dim, 16.dp); Spacer(Modifier.width(6.dp))
                        Text(txt, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) pal.accent else pal.dim)
                    }
                }
            }
            when {
                jamAvail -> { seg(2, "แจม (SDR)", Ico.waves, isJam); seg(1, "เสียง", Ico.mic, isSound) }
                rfId != null -> { seg(0, "วิทยุ (RF)", Ico.waves, !isSound); seg(1, "เสียง", Ico.mic, isSound) }
                else -> seg(1, "เสียง", Ico.mic, true)
            }
        }
        if (isSound) Text("หาทิศจากเสียงโดรน/มอเตอร์ — เล็งไมค์ (ปลายล่างมือถือ) ไปทางเสียง แล้วหมุนช้าๆ", fontSize = 11.5.sp, color = pal.muted, modifier = Modifier.padding(top = 6.dp))

        // ===== 1) เข็มทิศ + กราฟโพลาร์หมุนตัว =====
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(280.dp)) {
                    val cx = size.width / 2; val cy = size.height / 2
                    val R = size.minDimension / 2 - 10f
                    fun pol(r: Float, deg: Float): Offset {
                        val a = Math.toRadians(deg.toDouble())
                        return Offset(cx + (r * Math.sin(a)).toFloat(), cy - (r * Math.cos(a)).toFloat())
                    }
                    // วงแหวน
                    listOf(1f, 0.66f, 0.33f).forEach { k -> drawCircle(pal.border, R * k, Offset(cx, cy), style = Stroke(1.5f)) }
                    for (d in 0 until 360 step 30) drawLine(pal.border.copy(alpha = 0.5f), Offset(cx, cy), pol(R, d.toFloat()), 1f)
                    // กราฟโพลาร์ RSSI ต่อทิศ
                    val rng = (vmax - vmin).coerceAtLeast(1f)
                    bins.forEachIndexed { i, v ->
                        if (v.isNaN()) return@forEachIndexed
                        val fr = (0.12f + 0.88f * ((v - vmin) / rng)).coerceIn(0.06f, 1f)
                        val deg = i * 15f + 7.5f
                        val col = if (i == peakIdx) pal.danger else pal.accent
                        drawLine(col.copy(alpha = if (i == peakIdx) 1f else 0.6f), pol(R * 0.08f, deg), pol(R * fr, deg), if (i == peakIdx) 6f else 4f)
                        drawCircle(col, if (i == peakIdx) 6f else 3.5f, pol(R * fr, deg))
                    }
                    // ทิศที่เครื่องหันไป
                    heading?.let { drawLine(pal.suspect, Offset(cx, cy), pol(R, it), 2f) }
                    // ลูกศรทิศเป้าโดยประมาณ
                    bearing?.let { if (coverage >= 6) { drawLine(pal.danger, Offset(cx, cy), pol(R * 0.92f, it), 4f); drawCircle(pal.danger, 8f, pol(R * 0.92f, it)) } }
                    drawCircle(pal.accent, 6f, Offset(cx, cy))
                }
                Text("N", Modifier.align(Alignment.TopCenter), color = pal.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("E", Modifier.align(Alignment.CenterEnd), color = pal.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("S", Modifier.align(Alignment.BottomCenter), color = pal.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("W", Modifier.align(Alignment.CenterStart), color = pal.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        // อ่านค่าทิศ
        Pane(Modifier.fillMaxWidth().padding(top = 10.dp), bg = pal.card) {
            if (bearing != null && coverage >= 6) {
                Text("ทิศโดยประมาณ: ${GeoStore.compass(bearing)} (${bearing.toInt()}°)",
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, color = pal.danger)
                Text("หมุนตัวต่อให้ครบรอบเพื่อความแม่น · สแกนแล้ว $coverage/24 ทิศ", fontSize = 12.sp, color = pal.dim)
            } else {
                Text("หมุนตัวช้าๆ ให้ครบ 1 รอบ", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = pal.text)
                Text("ถือมือถือระดับอก เล็งด้านหลังเครื่องเข้าหาตัว · สแกนแล้ว $coverage/24 ทิศ", fontSize = 12.sp, color = pal.dim)
            }
            if (acc < 2) Text("⚠ เข็มทิศยังไม่แม่น — หมุนมือถือเป็นเลข 8 เพื่อคาลิเบรต", fontSize = 11.5.sp, color = pal.warn, modifier = Modifier.padding(top = 4.dp))
        }

        if (isJam) Text("หาทิศแหล่งรบกวน (แจม) — ใช้พลังงาน SDR ที่ย่านถูกแจม · ได้ผลดีเมื่อใช้เสาทิศทาง (ยากิ/แพตช์) หรือเคลื่อนที่ยิงเส้นหลายจุด", fontSize = 11.5.sp, color = pal.muted, modifier = Modifier.padding(top = 6.dp))

        // ===== 2) ไกเกอร์ (RF) / มิเตอร์ (เสียง/แจม) =====
        if (!isSound && !isJam) {
            val bars = Sweep.bars(level ?: Float.NaN)
            val (trendTxt, _) = Sweep.trend()
            Pane(Modifier.fillMaxWidth().padding(top = 10.dp), bg = pal.card) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Ic(Ico.waves, pal.accent, 18.dp); Spacer(Modifier.width(7.dp))
                    Text("ไกเกอร์ ร้อน–เย็น", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                    Spacer(Modifier.weight(1f))
                    Text(if (hunting) "■ ปิดเสียง" else "▶ เปิดเสียง", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = pal.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { HuntAudio.toggle() }.padding(horizontal = 8.dp, vertical = 4.dp))
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(5) { i ->
                        Box(Modifier.padding(end = 4.dp).height(16.dp).width(26.dp).clip(RoundedCornerShape(3.dp))
                            .background(if (i < bars) pal.accent else pal.track))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(level?.let { "${it.toInt()} dBm · $trendTxt" } ?: "ไม่พบสัญญาณขณะนี้", fontSize = 13.sp, color = pal.dim)
                }
            }
            Btn(if (hunting) "ปิดเสียงไกเกอร์" else "เปิดเสียงไกเกอร์", Ico.waves, if (hunting) 1 else 0, Modifier.fillMaxWidth().padding(top = 8.dp)) {
                HuntAudio.toggle()
            }
        } else {
            val sbars = level?.let { (((it - vmin) / (vmax - vmin).coerceAtLeast(1f)) * 5f).toInt().coerceIn(0, 5) } ?: 0
            Pane(Modifier.fillMaxWidth().padding(top = 10.dp), bg = pal.card) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Ic(Ico.mic, pal.accent, 18.dp); Spacer(Modifier.width(7.dp))
                    Text(if (isJam) "มิเตอร์พลังงานแจม (SDR)" else "มิเตอร์ความดัง (เสียง)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(5) { i ->
                        Box(Modifier.padding(end = 4.dp).height(16.dp).width(26.dp).clip(RoundedCornerShape(3.dp))
                            .background(if (i < sbars) pal.accent else pal.track))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(level?.let { "${it.toInt()} dB" } ?: "ยังไม่ได้ยินเสียง — เปิดสแกนเสียงไว้", fontSize = 13.sp, color = pal.dim)
                }
                Text("หมุนช้าๆ ให้ครบรอบ ทิศที่ดังสุดคือทิศของแหล่งเสียง", fontSize = 11.5.sp, color = pal.muted, modifier = Modifier.padding(top = 6.dp))
            }
        }

        // ===== 3) เดินตัดเส้น (LOB) =====
        Pane(Modifier.fillMaxWidth().padding(top = 10.dp), bg = pal.card) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ic(Ico.map, pal.accent, 18.dp); Spacer(Modifier.width(7.dp))
                Text("เดินตัดเส้นหาจุด (LOB)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Spacer(Modifier.weight(1f))
                Text("${lobs.size} เส้น", fontSize = 12.sp, color = pal.dim)
            }
            Text("ยืนจุดที่ 1 ยิงเส้นทิศ → ย้ายไปอีกจุดแล้วยิงอีกเส้น → จุดตัดคือเป้า", fontSize = 11.5.sp, color = pal.dim, modifier = Modifier.padding(top = 4.dp))
            fix?.let { (flat, flon) ->
                val d = me?.let { GeoStore.fmtDist(GeoStore.dist(it.lat, it.lon, flat, flon)) } ?: "—"
                val br = me?.let { GeoStore.bearing(it.lat, it.lon, flat, flon) }
                Box(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(10.dp)).background(pal.danger.copy(alpha = 0.12f)).border(1.dp, pal.danger.copy(alpha = 0.5f), RoundedCornerShape(10.dp)).padding(10.dp)) {
                    Column {
                        Text("จุดตัด (FIX): %.5f, %.5f".format(flat, flon), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.danger)
                        Text("ห่างจากเรา $d" + (br?.let { " · ทิศ ${GeoStore.compass(it)} (${it.toInt()}°)" } ?: ""), fontSize = 12.sp, color = pal.text)
                    }
                }
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("ยิงเส้นทิศจากจุดนี้", Ico.target, 0, Modifier.weight(1.4f), enabled = me != null && bearing != null && coverage >= 6) {
                    val m = me; val b = bearing
                    if (m != null && b != null) {
                        DF.addLob(DF.Lob(m.lat, m.lon, b))
                        // ส่งเส้นทิศเข้า Locator → แผนที่วาดเส้น LOB + จุดตัดให้อัตโนมัติ
                        val spread = (vmax - vmin).coerceIn(0f, 12f)
                        Locator.addBearing(mapKey, Bearing(m.lat, m.lon, b, spread, System.currentTimeMillis()))
                        GeoStore.target.value = mapKey
                    }
                }
                Btn("ล้างเส้น", Ico.flag, 1, Modifier.weight(1f), enabled = lobs.isNotEmpty()) { DF.clear(); Locator.clearBearings(mapKey) }
            }
        }

        Box(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(12.dp)).padding(12.dp)) {
            Text(
                "หมายเหตุ: หาทิศด้วยมือถือเป็นการประมาณ · RF (±20–45°) ได้ผลดีกับสัญญาณแรง/คงที่ (รีโมต/คอนโทรลเลอร์) · " +
                    "เสียง (±30–60°) ได้ผลเมื่อโดรนเข้าใกล้และสภาพแวดล้อมเงียบ · " +
                    "เมื่อยิงเส้นทิศ ระบบจะวาดเส้น LOB และจุดตัด (FIX) ให้อัตโนมัติที่แท็บแผนที่ · " +
                    "ถ้าโดรนส่ง Remote ID พร้อมพิกัดอยู่แล้ว ใช้ตำแหน่งจริงบนแผนที่แทน · รับสัญญาณอย่างเดียว ไม่ส่งคลื่น",
                fontSize = 11.5.sp, color = pal.muted,
            )
        }
        Btn("ปิดหน้าหาทิศ", Ico.flag, 1, Modifier.fillMaxWidth().padding(top = 12.dp)) { onClose() }
        Spacer(Modifier.height(8.dp))
    }
}
