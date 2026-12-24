package com.seen.jeoc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.OpLog
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun ReplayScreen() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val entries by OpLog.entries.collectAsState()
    val enabled by OpLog.enabled.collectAsState()
    val files = remember { OpLog.files() }
    var curFile by remember { mutableStateOf(files.firstOrNull()) }
    val fmtT = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val fmtFile = remember { SimpleDateFormat("d MMM", Locale("th")) }

    // สครับบาร์: 0..1 ของช่วงเวลา
    var scrub by remember(entries.size) { mutableFloatStateOf(1f) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(playing, entries.size) {
        while (playing && scrub < 1f) {
            kotlinx.coroutines.delay(300)
            scrub = (scrub + 0.02f).coerceAtMost(1f)
            if (scrub >= 1f) playing = false
        }
    }

    val t0 = entries.firstOrNull()?.t ?: 0L
    val t1 = entries.lastOrNull()?.t ?: 0L
    val cutoff = if (t1 > t0) (t0 + ((t1 - t0) * scrub).toLong()) else t1
    val shown = entries.filter { it.t <= cutoff }

    fun lvColor(l: String) = when (l) {
        "ALERT" -> pal.danger; "WATCH" -> pal.warn; "SUSPECT" -> pal.gold; else -> pal.dim
    }
    fun kindLabel(k: String) = when (k) {
        "detect" -> "พบ"; "escalate" -> "ยกระดับ"; "snapshot" -> "ภาพรวม"; "session" -> "เริ่ม"; "stop" -> "หยุด"; else -> k
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        // เลือกไฟล์วัน
        if (files.isNotEmpty()) {
            Text("ไฟล์บันทึก", fontSize = 12.sp, color = pal.dim)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScrollRow(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                files.forEach { f ->
                    val on = f == curFile
                    val day = runCatching { fmtFile.format(SimpleDateFormat("yyyyMMdd", Locale.US).parse(f.name.removePrefix("op-").removeSuffix(".jsonl"))!!) }.getOrDefault(f.name)
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (on) pal.accent.copy(alpha = 0.18f) else pal.card)
                            .border(1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(8.dp))
                            .clickable { curFile = f; OpLog.loadFile(f); scrub = 1f; playing = false }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) { Text(day, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (on) pal.accent else pal.dim) }
                }
            }
        }

        // สวิตช์เปิด/ปิดการบันทึก
        Pane(Modifier.fillMaxWidth().padding(top = 10.dp), bg = pal.card) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ic(Ico.watch, pal.accent, 18.dp); Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("บันทึกปฏิบัติการ (กันหาย)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                    Text(if (enabled) "กำลังบันทึกทุกเหตุการณ์ลงไฟล์ทันที" else "ปิดการบันทึกอยู่", fontSize = 11.5.sp, color = pal.dim)
                }
                Text(if (enabled) "เปิด" else "ปิด", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (enabled) pal.accent else pal.muted,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { OpLog.enabled.value = !enabled }.padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }

        if (entries.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                Text("ยังไม่มีบันทึกในไฟล์นี้ — เริ่มสแกนเพื่อบันทึกสิ่งที่พบ", fontSize = 13.sp, color = pal.dim)
            }
            return@Column
        }

        // ไทม์ไลน์ + สครับ
        Pane(Modifier.fillMaxWidth().padding(top = 10.dp), bg = pal.card) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("เล่นย้อนเวลา", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Spacer(Modifier.weight(1f))
                Text(fmtT.format(cutoff), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.accent)
            }
            Slider(
                value = scrub, onValueChange = { scrub = it; playing = false },
                colors = SliderDefaults.colors(thumbColor = pal.accent, activeTrackColor = pal.accent, inactiveTrackColor = pal.track),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${fmtT.format(t0)} – ${fmtT.format(t1)}", fontSize = 11.sp, color = pal.dim, modifier = Modifier.weight(1f))
                Text("แสดง ${shown.size}/${entries.size}", fontSize = 11.sp, color = pal.dim)
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn(if (playing) "หยุด" else "เล่น ▶", if (playing) Ico.stop else Ico.radar, if (playing) 1 else 0, Modifier.weight(1f)) {
                    if (scrub >= 1f) scrub = 0f
                    playing = !playing
                }
                Btn("ต้นทาง", Ico.back, 1, Modifier.weight(1f)) { scrub = 0f; playing = false }
            }
        }

        // รายการเหตุการณ์ (ใหม่สุดบนสุด ภายในช่วงที่สครับ)
        Spacer(Modifier.height(10.dp))
        shown.asReversed().take(400).forEach { e ->
            val col = lvColor(e.level)
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Box(Modifier.width(4.dp).height(38.dp).clip(RoundedCornerShape(2.dp)).background(col))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmtT.format(e.t), fontSize = 11.sp, color = pal.dim)
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.clip(RoundedCornerShape(4.dp)).background(col.copy(alpha = 0.18f)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                            Text(kindLabel(e.kind), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = col)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(e.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text, maxLines = 1)
                    }
                    if (e.detail.isNotBlank()) Text(e.detail, fontSize = 11.5.sp, color = pal.dim, maxLines = 2)
                }
            }
        }

        // เครื่องมือไฟล์
        Spacer(Modifier.height(12.dp))
        val f = curFile
        if (f != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("แชร์ไฟล์", Ico.export, 1, Modifier.weight(1f)) { shareFile(ctx, f, "text/plain") }
                var vr by remember(f) { mutableStateOf<Boolean?>(null) }
                Btn(when (vr) { true -> "ถูกต้อง ✓"; false -> "ถูกแก้ไข ✗"; else -> "ตรวจความถูกต้อง" },
                    Ico.shield, if (vr == false) 0 else 1, Modifier.weight(1f)) { vr = OpLog.verify(f) }
            }
            Text("ไฟล์มี hash ต่อเนื่องทุกบรรทัด — ตรวจได้ว่ามีการแก้ไขหรือไม่ · บันทึกอยู่ในเครื่อง ไม่ส่งออก",
                fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** ช่วยเลื่อนแนวนอนโดยไม่ต้อง import เพิ่ม (ใช้ scrollable row) */
@Composable
private fun Modifier.horizontalScrollRow(): Modifier = this.horizontalScroll(rememberScrollState())
