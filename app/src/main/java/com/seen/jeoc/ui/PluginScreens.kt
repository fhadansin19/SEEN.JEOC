package com.seen.jeoc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.plugin.CotExportPlugin
import com.seen.jeoc.plugin.GnssRawPlugin
import com.seen.jeoc.plugin.P3
import com.seen.jeoc.plugin.P3Kind
import com.seen.jeoc.plugin.PluginRegistry
import com.seen.jeoc.plugin.Sky3DPlugin
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/* ================================================================ ปลั๊กอิน (Grid Hub) */

@Composable
fun PluginsScreen(onOpen: (String) -> Unit) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    remember { PluginRegistry.init(ctx); true }
    val enabled by PluginRegistry.enabled.collectAsState()
    var exportMsg by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text(
            "ปลั๊กอินทุกตัวเป็นแบบรับสัญญาณอย่างเดียว · ปลั๊กอินเซนเซอร์เริ่มทำงานพร้อมการสแกนครั้งถัดไป",
            fontSize = 11.5.sp, color = pal.dim, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
        )
        PluginRegistry.all.forEach { p ->
            val m = p.manifest
            val st by p.status.collectAsState()
            val on = m.id in enabled
            Column(
                Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(14.dp)).background(pal.card)
                    .border(1.dp, pal.border, RoundedCornerShape(14.dp)).padding(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                            Spacer(Modifier.width(6.dp))
                            Text("v${m.version}", fontSize = 10.sp, color = pal.muted)
                            if (m.experimental) {
                                Spacer(Modifier.width(6.dp))
                                Text("ทดลอง", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = pal.bg,
                                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(pal.gold).padding(horizontal = 5.dp, vertical = 1.dp))
                            }
                        }
                        Text("${m.kind.th} · ${m.desc}", fontSize = 11.sp, color = pal.dim)
                        Text("รับอย่างเดียว ✓ · ${m.platforms.joinToString(" / ")}", fontSize = 10.sp, color = pal.muted)
                    }
                    Switch(checked = on, onCheckedChange = { PluginRegistry.setOn(ctx, m.id, it) })
                }
                Text("สถานะ: $st", fontSize = 11.sp, color = pal.accent, modifier = Modifier.padding(top = 4.dp))
                if (on) when (m.id) {
                    "gnss-raw" -> GnssRawPanel()
                    "sky-3d" -> Btn("เปิดท้องฟ้า 3 มิติ", Ico.radar, 0, Modifier.fillMaxWidth().padding(top = 8.dp)) { onOpen("sky3d") }
                    "cot-export" -> {
                        Btn("ส่งออกแพ็ก TAK (.zip)", Ico.export, 0, Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            val f = runCatching { CotExportPlugin.export(ctx) }.getOrElse { e -> exportMsg = "ส่งออกไม่สำเร็จ: ${e.message}"; null }
                            if (f != null) { exportMsg = null; shareFile(ctx, f, "application/zip") }
                        }
                        exportMsg?.let { Text(it, fontSize = 11.sp, color = pal.danger, modifier = Modifier.padding(top = 4.dp)) }
                        Text("นำเข้าใน ATAK: Import → เลือกไฟล์ zip · ตรวจ OPSEC ก่อนส่งออกนอกหน่วย", fontSize = 10.5.sp, color = pal.muted, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        Text(
            "แผนต่อไป: ADS‑B 1090 ในเครื่อง · OpenDroneID (BLE LR / NAN) · โมเดลเสียง LiteRT · ย้ายแกนกลางไป Kotlin Multiplatform (Windows/Linux/iOS)",
            fontSize = 10.5.sp, color = pal.muted, modifier = Modifier.padding(vertical = 14.dp),
        )
    }
}

@Composable
private fun GnssRawPanel() {
    val pal = LocalPal.current
    val rows by GnssRawPlugin.rows.collectAsState()
    val hint by GnssRawPlugin.hint.collectAsState()
    Column(Modifier.padding(top = 6.dp)) {
        hint?.let { Text(it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.danger, modifier = Modifier.padding(bottom = 4.dp)) }
        if (rows.isEmpty()) Text("ยังไม่มีข้อมูล — เริ่มสแกนเพื่อรับค่าดิบ", fontSize = 11.sp, color = pal.dim)
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text(r.constellation, fontSize = 11.sp, color = pal.text, modifier = Modifier.width(70.dp))
                Text("${r.n} ดวง", fontSize = 11.sp, color = pal.dim, modifier = Modifier.width(52.dp))
                Text("C/N0 ${"%.1f".format(r.cn0Mean)}" + (r.cn0Base?.let { " (ฐาน ${"%.0f".format(it)})" } ?: ""), fontSize = 11.sp, color = pal.dim, modifier = Modifier.weight(1f))
                Text(r.agcDb?.let { "AGC ${"%.1f".format(it)} dB" } ?: "AGC –", fontSize = 11.sp, color = pal.dim)
            }
        }
    }
}

/* ================================================================ ท้องฟ้า 3 มิติ */

private data class V3(val x: Double, val y: Double, val z: Double)

@Composable
fun Sky3DScreen() {
    val pal = LocalPal.current
    val ranges = listOf(1_000.0, 5_000.0, 20_000.0, 80_000.0)
    var rIdx by remember { mutableIntStateOf(1) }
    var yaw by remember { mutableFloatStateOf(0f) }
    var elev by remember { mutableFloatStateOf(35f) }
    var pts by remember { mutableStateOf<List<P3>?>(null) }
    LaunchedEffect(Unit) { while (true) { pts = Sky3DPlugin.points(); delay(1000) } }
    val tm = rememberTextMeasurer()
    val range = ranges[rIdx]
    // ความสูงสูงสุดของแกนตั้ง: ใกล้ = โดรน (ร้อยเมตร), ไกล = อากาศยาน (หมื่นเมตร)
    val altMax = when (rIdx) { 0 -> 500.0; 1 -> 2_000.0; 2 -> 8_000.0; else -> 12_000.0 }

    fun colorOf(k: P3Kind): Color = when (k) {
        P3Kind.DRONE -> pal.red
        P3Kind.OPERATOR -> pal.warn
        P3Kind.AIRCRAFT -> pal.accent
        P3Kind.AIRCRAFT_MIL -> pal.gold
        P3Kind.FINDING_ALERT -> pal.danger
        P3Kind.FINDING -> pal.royal
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            SegRow(listOf("1 กม.", "5 กม.", "20 กม.", "80 กม."), rIdx, { rIdx = it })
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).background(pal.panel)
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        yaw = (yaw + drag.x * 0.35f) % 360f
                        elev = (elev + drag.y * 0.25f).coerceIn(5f, 90f)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height * 0.56f
                val s = min(size.width, size.height) * 0.42f
                val yr = yaw * PI / 180.0
                val ar = elev * PI / 180.0
                fun proj(v: V3): Offset? {
                    val x1 = v.x * cos(yr) - v.y * sin(yr)
                    val y1 = v.x * sin(yr) + v.y * cos(yr)
                    val sy = y1 * sin(ar) + v.z * cos(ar)
                    val d = y1 * cos(ar) - v.z * sin(ar)
                    val den = 2.6 + d
                    if (den < 0.2) return null
                    val f = 2.6 / den
                    return Offset((cx + x1 * f * s).toFloat(), (cy - sy * f * s).toFloat())
                }
                val gridC = pal.grid
                // วงระยะบนพื้น
                for (ring in listOf(0.25, 0.5, 0.75, 1.0)) {
                    val path = Path()
                    var first = true
                    for (i in 0..64) {
                        val a = i / 64.0 * 2 * PI
                        val o = proj(V3(ring * sin(a), ring * cos(a), 0.0)) ?: continue
                        if (first) { path.moveTo(o.x, o.y); first = false } else path.lineTo(o.x, o.y)
                    }
                    drawPath(path, gridC, style = Stroke(width = if (ring == 1.0) 2f else 1f))
                }
                // แกน เหนือ-ใต้ / ตะวันออก-ตะวันตก
                val axes = listOf(V3(0.0, -1.0, 0.0) to V3(0.0, 1.0, 0.0), V3(-1.0, 0.0, 0.0) to V3(1.0, 0.0, 0.0))
                axes.forEach { (a, b) -> val pa = proj(a); val pb = proj(b); if (pa != null && pb != null) drawLine(gridC, pa, pb, 1f) }
                // แกนตั้ง (ความสูง) ที่ตำแหน่งเรา
                val top = proj(V3(0.0, 0.0, 0.6)); val base = proj(V3(0.0, 0.0, 0.0))
                if (top != null && base != null) drawLine(gridC, base, top, 1.5f)
                val lblStyle = TextStyle(color = pal.dim, fontSize = 10.sp)
                listOf("N" to V3(0.0, 1.1, 0.0), "E" to V3(1.1, 0.0, 0.0), "S" to V3(0.0, -1.1, 0.0), "W" to V3(-1.1, 0.0, 0.0)).forEach { (t, v) ->
                    proj(v)?.let { drawText(tm, t, it - Offset(4f, 7f), TextStyle(color = if (t == "N") pal.gold else pal.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)) }
                }
                val altLbl = if (altMax < 1000.0) "${altMax.toInt()} ม." else "${(altMax / 1000.0).toInt()} กม."
                top?.let { drawText(tm, altLbl, it + Offset(4f, -6f), lblStyle) }
                // เรา
                base?.let { drawCircle(pal.accent, 7f, it); drawCircle(pal.accent.copy(alpha = 0.25f), 16f, it) }

                val list = pts.orEmpty()
                // เรียงจากไกลไปใกล้ (วาดตัวใกล้ทับตัวไกล)
                val placed = list.mapNotNull { p ->
                    val hx = p.e / range; val hy = p.n / range
                    if (sqrt(hx * hx + hy * hy) > 1.15) return@mapNotNull null
                    val z = (p.u / altMax).coerceIn(0.0, 0.8) * 0.75
                    val y1 = hx * sin(yr) + hy * cos(yr)
                    Triple(p, V3(hx, hy, z), y1 * cos(ar) - z * sin(ar))
                }.sortedByDescending { it.third }
                placed.forEach { (p, v, _) ->
                    val c = colorOf(p.kind)
                    val g = proj(V3(v.x, v.y, 0.0)) ?: return@forEach
                    val o = proj(v) ?: return@forEach
                    if (v.z > 0.0) {
                        drawLine(c.copy(alpha = 0.55f), g, o, 1.5f)
                        drawCircle(c.copy(alpha = 0.35f), 3f, g)
                    }
                    val r = when (p.kind) { P3Kind.DRONE -> 9f; P3Kind.AIRCRAFT, P3Kind.AIRCRAFT_MIL -> 7f; else -> 6f }
                    if (p.altKnown) drawCircle(c, r, o) else drawCircle(c, r, o, style = Stroke(width = 2.5f))
                    val alt = if (p.kind == P3Kind.DRONE || p.kind == P3Kind.AIRCRAFT || p.kind == P3Kind.AIRCRAFT_MIL) " ${p.u.toInt()} ม." else ""
                    drawText(tm, p.label + alt, o + Offset(r + 3f, -8f), TextStyle(color = c, fontSize = 10.sp))
                }
            }
            val list = pts
            val msg = when {
                list == null -> "ยังไม่มีตำแหน่งของเรา — เปิดตำแหน่งแล้วเริ่มสแกน"
                list.isEmpty() -> "ยังไม่มีเป้าที่มีพิกัดในรัศมีนี้"
                else -> null
            }
            msg?.let {
                Text(it, fontSize = 12.sp, color = pal.dim, modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp))
            }
        }
        // คำอธิบายสัญลักษณ์
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(P3Kind.DRONE to "โดรน", P3Kind.OPERATOR to "ผู้ควบคุม", P3Kind.AIRCRAFT to "อากาศยาน", P3Kind.AIRCRAFT_MIL to "ทหาร", P3Kind.FINDING_ALERT to "เป้าภัย").forEach { (k, t) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(colorOf(k)))
                    Spacer(Modifier.width(4.dp))
                    Text(t, fontSize = 10.sp, color = pal.dim)
                }
            }
        }
        Text(
            "ลากนิ้วเพื่อหมุน/เอียง · จุดทึบ = รู้ความสูง · วงกลวง = ไม่รู้ความสูง (วางบนพื้น) · แกนตั้งขยายความสูงเพื่อให้เห็นชัด",
            fontSize = 10.5.sp, color = pal.muted, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        )
        Spacer(Modifier.height(2.dp))
    }
}
