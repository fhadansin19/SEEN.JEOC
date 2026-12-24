package com.seen.jeoc.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.seen.jeoc.Ai
import com.seen.jeoc.Analyzer
import com.seen.jeoc.Event
import com.seen.jeoc.OverlayTx
import com.seen.jeoc.Guard
import com.seen.jeoc.Hub
import com.seen.jeoc.LANGS
import com.seen.jeoc.Findings
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Prefs
import com.seen.jeoc.Recorder
import com.seen.jeoc.Sdr
import com.seen.jeoc.SdrAudio
import com.seen.jeoc.SdrId
import com.seen.jeoc.Cot
import com.seen.jeoc.SdrScanner
import com.seen.jeoc.SdrWatch
import com.seen.jeoc.scan.Acoustic
import com.seen.jeoc.Sev
import com.seen.jeoc.Speech
import com.seen.jeoc.langName
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/* ------------------------------------------------------------ ตัวช่วย */

fun shareText(ctx: Context, text: String, subject: String = "SEEN.JEOC") {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
    runCatching { ctx.startActivity(Intent.createChooser(i, "แชร์").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

fun shareFile(ctx: Context, f: File, mime: String) {
    runCatching {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "แชร์ไฟล์").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
private fun EventRow(e: Event) {
    val pal = LocalPal.current
    val c = pal.of(e.sev.argb)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .background(c.copy(alpha = 0.12f)).padding(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 4.dp).size(10.dp).clip(CircleShape).background(c))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text("${Analyzer.time(e.t)}  ${e.title}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text)
            Text(e.detail, fontSize = 11.sp, color = pal.dim)
        }
        Text(e.sev.th, fontSize = 11.sp, color = c, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Bullets(items: List<String>) {
    val pal = LocalPal.current
    items.forEach { Text("• $it", fontSize = 13.sp, color = pal.text, modifier = Modifier.padding(vertical = 1.dp)) }
}

/* ------------------------------------------------------------ ตั้งรับ */
@Composable
fun GuardTab() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val on by Guard.enabled.collectAsState()
    val base by Guard.baseline.collectAsState()
    val baseT by Guard.baselineTime.collectAsState()
    val events by Hub.events.collectAsState()
    val running by Hub.running.collectAsState()
    var showGuide by rememberSaveable { mutableStateOf(false) }

    Scroll {
        Card(if (on) pal.warn.copy(alpha = 0.18f) else null) {
            Body(if (on) "🛡 โหมดตั้งรับ: ทำงาน" else "🛡 โหมดตั้งรับ: ปิด", size = 17, bold = true)
            Body(
                if (base == null) "ยังไม่ได้บันทึกฐานสภาพแวดล้อม"
                else "ฐานอ้างอิง ${base!!.size} สัญญาณ • บันทึกเมื่อ ${Analyzer.time(baseT)}",
                color = pal.dim, size = 12,
            )
            if (!running) Body("⚠ ยังไม่ได้เริ่มสแกน — กด เริ่มสแกน ด้านบน", color = pal.danger, size = 12)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { Guard.captureBaseline() }) { Text("บันทึกฐานตอนนี้", fontSize = 12.sp) }
                Button(
                    onClick = {
                        if (!on && Guard.baseline.value == null) Guard.captureBaseline()
                        Guard.enabled.value = !on
                        Hub.addEvent(Sev.INFO, if (!on) "เปิดโหมดตั้งรับ" else "ปิดโหมดตั้งรับ", "")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = if (on) pal.danger else pal.accent),
                ) { Text(if (on) "ปิดตั้งรับ" else "เปิดตั้งรับ", fontSize = 12.sp, color = Color.White) }
            }
            Body(
                "ตั้งรับจะเตือนด้วยเสียง/สั่น/แจ้งเตือนเมื่อ: พบโดรน • GNSS ถูกรบกวน • ถูกลดเป็น 2G • อุปกรณ์ติดตามอยู่ใกล้นาน • " +
                    "Wi-Fi ปลอม • สัญญาณใหม่แรงกว่า ${Prefs.newSigDbm} dBm • สัญญาณเดิมแรงขึ้น 20 dB • เสียงคล้ายใบพัด",
                color = pal.dim, size = 11,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Section("ขั้นตอนการตั้งรับ")
            Spacer(Modifier.weight(1f))
            Chip(if (showGuide) "ซ่อน" else "แสดง", showGuide) { showGuide = !showGuide }
        }
        if (showGuide) Outline {
            Bullets(listOf(
                "1. เลือกจุดวางเครื่อง: สูง โล่ง ห่างโลหะ/ผนังหนา หันไปทางที่คาดว่าภัยจะมา",
                "2. เสียบสายชาร์จหรือพาวเวอร์แบงก์ — การสแกนต่อเนื่องใช้แบตมาก",
                "3. รอ 2-3 นาทีให้เครื่องเห็นสัญญาณครบ แล้วกด \"บันทึกฐานตอนนี้\" ในช่วงที่ยังปกติ",
                "4. เปิดโหมดตั้งรับ — ปิดหน้าจอได้ แอปยังสแกนอยู่ (ดูการแจ้งเตือนค้าง)",
                "5. เมื่อมีเตือน: ดูรายการเหตุการณ์ด้านล่าง → แท็บ สรุป เพื่อดูคำแนะนำ → แชร์รายงาน",
                "6. ถ้าใช้หลายเครื่อง วางเป็นแนว/สามเหลี่ยม เทียบค่า dBm เพื่อหาทิศทางแหล่งสัญญาณ",
                "7. ต่อ SDR (แท็บ อุปกรณ์เสริม) เพื่อเฝ้าย่าน 433/868/915 MHz ที่มือถือรับเองไม่ได้",
                "8. ฝ่ายเราเอง: ปิด Wi-Fi/Bluetooth/Hotspot ที่ไม่จำเป็น เพื่อไม่ให้ถูกตรวจจับ",
            ))
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Section("บันทึกเหตุการณ์ (${events.size})")
            Spacer(Modifier.weight(1f))
            if (events.isNotEmpty()) Chip("แชร์", false) {
                shareText(ctx, events.joinToString("\n") { "${Analyzer.time(it.t)} [${it.sev.th}] ${it.title} — ${it.detail}" }, "เหตุการณ์ SEEN.JEOC")
            }
            Spacer(Modifier.width(6.dp))
            if (events.isNotEmpty()) Chip("ล้าง", false) { Hub.events.value = emptyList() }
        }
        if (events.isEmpty()) Body("ยังไม่มีเหตุการณ์", color = pal.dim)
        events.take(150).forEach { EventRow(it) }
    }
}

/* ------------------------------------------------------------ สรุป */
@Composable
fun SummaryTab() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rep by remember { mutableStateOf(Analyzer.build()) }
    val busy by Ai.busy.collectAsState()
    var aiText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { while (true) { delay(5000); rep = Analyzer.build() } }

    Scroll {
        val c = pal.of(rep.level.argb)
        Card(c.copy(alpha = 0.18f)) {
            Body(rep.headline, color = c, size = 16, bold = true)
            Body("อัปเดตอัตโนมัติทุก 5 วินาที", color = pal.dim, size = 11)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("แชร์รายงาน", false) { shareText(ctx, Analyzer.reportText(rep), "รายงาน SEEN.JEOC") }
            Chip("ส่งออก CSV", false) {
                val f = File(ctx.cacheDir, "SEEN_JEOC_signals.csv")
                f.writeText("﻿" + Analyzer.csv())
                shareFile(ctx, f, "text/csv")
            }
            Chip(if (busy) "AI กำลังคิด…" else "ให้ AI วิเคราะห์", false) {
                if (!Ai.hasKey()) aiText = "ยังไม่ได้ใส่ API key — ไปที่แท็บ ตั้งค่า"
                else if (!busy) scope.launch {
                    Ai.send("วิเคราะห์สถานการณ์จากรายงานนี้: สรุปรูปแบบสัญญาณ ประเมินภัย และแนะนำการตั้งรับ/การป้องกันที่ควรทำทันที", true)
                    aiText = Ai.chat.value.lastOrNull()?.second
                }
            }
        }
        aiText?.let { t -> Card(pal.accent.copy(alpha = 0.1f)) { Body("🤖 AI", bold = true); Body(t, size = 13) } }

        CompositionCard()

        rep.sections.forEach { s ->
            Section(s.title)
            Card { s.lines.forEach { Text(it, fontSize = 12.sp, color = pal.text, modifier = Modifier.padding(vertical = 1.dp)) } }
        }

        Section("วิธีป้องกัน / สิ่งที่ควรทำ", "สร้างจากสิ่งที่ตรวจพบ")
        rep.advice.forEach { (t, l) ->
            Outline {
                Body("▸ $t", bold = true, color = pal.accent)
                Bullets(l)
            }
        }
    }
}

/** แยกองค์ประกอบคลื่นในพื้นที่ตามลักษณะการใช้งาน: แถบสัดส่วน + รายการ */
@Composable
fun CompositionCard() {
    val pal = LocalPal.current
    var comps by remember { mutableStateOf(Analyzer.composition()) }
    LaunchedEffect(Unit) { while (true) { delay(3000); comps = Analyzer.composition() } }

    Section("องค์ประกอบคลื่นในพื้นที่", "แยกตามลักษณะการใช้งาน")
    if (comps.isEmpty()) {
        Card { Body("ยังไม่พบคลื่น — กดสแกนเพื่อเริ่มเก็บข้อมูล", color = pal.dim, size = 12) }
        return
    }
    // แถบสัดส่วน (เฉพาะอุปกรณ์ที่แพร่คลื่น pct>=0)
    val dev = comps.filter { it.pct >= 0 && it.count > 0 }
    if (dev.isNotEmpty()) Card {
        Row(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(6.dp))) {
            dev.forEach { c ->
                Box(
                    Modifier.weight(c.pct.coerceAtLeast(1).toFloat()).fillMaxHeight()
                        .background(pal.of(c.argb)),
                    contentAlignment = Alignment.Center,
                ) { if (c.pct >= 12) Text("${c.pct}%", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold) }
            }
        }
        Body("รวมอุปกรณ์ที่แพร่คลื่น ${dev.sumOf { it.count }} รายการ", color = pal.dim, size = 11)
    }
    comps.forEach { c ->
        val col = pal.of(c.argb)
        Row(
            Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp))
                .background(pal.panel).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(col.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Text(c.icon, fontSize = 20.sp)
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(c.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.text)
                Text(c.detail, fontSize = 11.sp, color = pal.dim, maxLines = 2)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "${c.count}" + if (c.pct >= 0) " • ${c.pct}%" else "",
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, color = col,
                )
                if (c.strongest != 1) Text(
                    "${c.strongest} ${if (c.icon == "🛰") "dB-Hz" else if (c.icon == "🔊") "dBFS" else "dBm"}",
                    fontSize = 11.sp, color = pal.dim, fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

/* ------------------------------------------------------------ AI */
@Composable
fun AiTab() {
    val pal = LocalPal.current
    val scope = rememberCoroutineScope()
    val chat by Ai.chat.collectAsState()
    val busy by Ai.busy.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }
    var attach by rememberSaveable { mutableStateOf(true) }
    val ctx = LocalContext.current

    fun send(t: String) { if (t.isNotBlank() && !busy) scope.launch { Ai.send(t, attach) } }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        if (!Ai.hasKey()) Card(pal.warn.copy(alpha = 0.15f)) {
            Body("ต้องใส่ API key ก่อนใช้งาน AI", bold = true)
            Body("1) สมัครและสร้างคีย์ที่ console.anthropic.com (มีค่าใช้จ่ายตามการใช้งาน)\n2) ไปที่แท็บ ตั้งค่า → วางคีย์\nข้อมูลสแกนจะถูกส่งไปประมวลผลที่เซิร์ฟเวอร์ AI เมื่อกดส่งเท่านั้น", size = 12)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "วิเคราะห์สถานการณ์ตอนนี้",
                "ประเมินภัยและวิธีป้องกัน",
                "วางแผนการตั้งรับสำหรับพื้นที่นี้",
                "สัญญาณไหนผิดปกติ เพราะอะไร",
                "ร่างรายงานส่งหน่วยเหนือ",
                "แนะนำอุปกรณ์เสริมที่ควรติดตั้ง",
            ).forEach { q -> Chip(q, false) { send(q) } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (chat.isEmpty()) Body("ถามอะไรก็ได้เกี่ยวกับสัญญาณที่ตรวจพบ แอปจะแนบข้อมูลสแกนล่าสุดไปให้ AI อัตโนมัติ", color = pal.dim)
            chat.forEach { (role, text) ->
                val me = role == "user"
                Card(if (me) pal.track else pal.accent.copy(alpha = 0.10f)) {
                    Body(if (me) "คุณ" else "🤖 AI", bold = true, size = 12, color = if (me) pal.dim else pal.accent)
                    Body(text, size = 13)
                    if (!me) Text(
                        "แชร์", fontSize = 11.sp, color = pal.accent,
                        modifier = Modifier.padding(top = 4.dp).clickable { shareText(ctx, text, "AI SEEN.JEOC") },
                    )
                }
            }
            if (busy) Body("🤖 กำลังคิด…", color = pal.dim)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = attach, onCheckedChange = { attach = it })
            Text(" แนบข้อมูลสแกน", fontSize = 12.sp, color = pal.dim)
            Spacer(Modifier.weight(1f))
            if (chat.isNotEmpty()) Chip("ล้างแชต", false) { Ai.chat.value = emptyList() }
        }
        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("พิมพ์คำถาม…") }, maxLines = 4)
            Spacer(Modifier.width(6.dp))
            Button(onClick = { send(input); input = "" }, enabled = !busy && input.isNotBlank()) { Text("ส่ง") }
        }
    }
}


/* ------------------------------------------------------------ โมดูลเสียง v5 */

/** การ์ดจำแนกชนิดโดรนจากเสียง (ใช้ซ้ำได้ทั้งหน้าภาพรวมและหน้าเสียง) */
@Composable
fun AcousticCard(compact: Boolean = false) {
    val pal = LocalPal.current
    val r by Acoustic.result.collectAsState()
    val running by Hub.running.collectAsState()
    val c = pal.of(r.cls.argb)
    val isDrone = r.cls == Acoustic.Cls.SHAHED || r.cls == Acoustic.Cls.FPV || r.cls == Acoustic.Cls.FIXEDWING
    Card(if (isDrone) c.copy(alpha = 0.14f) else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (isDrone) "🔊" else if (r.speech) "🗣" else "🎧", fontSize = 26.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(r.cls.th, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (isDrone) c else pal.text)
                Text(
                    if (!running) "กดสแกนเพื่อเริ่มฟัง"
                    else if (isDrone) "f0 ${r.f0.toInt()} Hz • ${r.harmonics} ฮาร์มอนิก • ${r.trend.th}"
                    else "กำลังฟัง… ยังไม่พบลายเสียงโดรน",
                    fontSize = 12.sp, color = pal.dim,
                )
            }
            if (isDrone) Column(horizontalAlignment = Alignment.End) {
                Text("${r.conf}%", fontSize = 20.sp, fontWeight = FontWeight.Black, color = c)
                if (r.needsConfirm) Text("ต้องยืนยัน", fontSize = 10.sp, color = pal.warn, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun AcousticTab() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val r by Acoustic.result.collectAsState()
    val wf by Hub.audioWaterfall.collectAsState()
    val cal by Acoustic.calibrating.collectAsState()
    val samples by Acoustic.samples.collectAsState()
    Scroll {
        Section("จำแนกชนิดโดรนจากเสียง", "ฟังก่อนเห็น • เสียงอย่างเดียวต้องยืนยันด้วยสายตา/วิทยุเสมอ")
        AcousticCard()
        val acNote by Acoustic.note.collectAsState()
        var veh by remember { mutableStateOf(com.seen.jeoc.Prefs.onVehicle) }
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("อยู่บนยานพาหนะ", color = pal.text, fontSize = 14.sp)
                    Text(
                        "เปิดไว้เมื่อนั่งในรถ — เสียงเครื่องยนต์จะไม่ถูกนับเป็นโดรน (ระบบเปิดให้เองเมื่อ GPS บอกว่ากำลังเคลื่อนที่)",
                        color = pal.dim, fontSize = 11.sp,
                    )
                }
                Switch(checked = veh, onCheckedChange = { veh = it; com.seen.jeoc.Prefs.onVehicle = it })
            }
            acNote?.let { Text("ไม่นับเป็นโดรน: $it", color = pal.warn, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
        }

        Card {
            Row {
                col("ความถี่หลัก", "${r.f0.toInt()} Hz", pal.text, Modifier.weight(1f))
                col("ฮาร์มอนิก", "${r.harmonics}", pal.text, Modifier.weight(1f))
                col("แนวโน้ม", r.trend.th, if (r.trend == Acoustic.Trend.CLOSING) pal.danger else pal.text, Modifier.weight(1f))
            }
        }

        Section("สเปกตรัมน้ำตก (20 Hz – 24 kHz)", "ลายเสียงโดรน = ฮาร์มอนิกเรียงเป็นชุดคงที่")
        Waterfall(wf, -100f, -20f, 170.dp)

        Section("สอบเทียบ และ คลังเสียง")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(if (cal) "กำลังสอบเทียบ…" else "สอบเทียบเสียงพื้นหลัง", cal) { Acoustic.calibrate() }
            Chip("บันทึก: โดรนจริง", false) { Acoustic.capture("โดรนจริง") }
            Chip("บันทึก: เสียงรบกวน", false) { Acoustic.capture("เสียงรบกวน") }
        }
        Body("เก็บตัวอย่างไว้ ${samples.size} รายการ (เก็บเฉพาะสเปกตรัม ไม่เก็บเสียงพูด) ใช้สร้างฐานข้อมูลฝึกโมเดลในอนาคต", color = pal.dim, size = 12)
        if (samples.isNotEmpty()) Chip("ส่งออกคลังเสียง (CSV)", false) {
            runCatching {
                val f = File(ctx.cacheDir, "acoustic_samples.csv")
                f.writeText(Acoustic.exportCsv())
                shareFile(ctx, f, "text/csv")
            }
        }
        Body(
            "หมายเหตุ: กฎจำแนกเป็นค่าเริ่มต้นจากหลักฟิสิกส์ของเสียง ควรสอบเทียบกับเสียงจริงของพื้นที่ " +
                "การแยก Shahed จากมอเตอร์ไซค์ด้วยเสียงอย่างเดียวยังไม่สมบูรณ์ จึงมีสถานะ \"ต้องยืนยัน\" ช่วง 5 วินาทีแรก",
            color = pal.dim, size = 11,
        )
    }
}

@Composable
private fun col(label: String, value: String, c: Color, modifier: Modifier) {
    val pal = LocalPal.current
    Column(modifier) {
        Text(label, fontSize = 11.sp, color = pal.dim)
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c)
    }
}

/* ------------------------------------------------------------ เสียง / แปล */
@Composable
fun VoiceTab() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val rec by Recorder.recording.collectAsState()
    val recStart by Recorder.startedAt.collectAsState()
    val files by Recorder.files.collectAsState()
    val listening by Speech.listening.collectAsState()
    val partial by Speech.partial.collectAsState()
    val lines by Speech.lines.collectAsState()
    val err by Speech.error.collectAsState()
    var msg by remember { mutableStateOf<String?>(null) }
    var src by rememberSaveable { mutableStateOf(Prefs.speechSrc) }
    var dst by rememberSaveable { mutableStateOf(Prefs.speechDst) }
    var playing by remember { mutableStateOf<String?>(null) }
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    var tick by remember { mutableStateOf(0L) }

    LaunchedEffect(Unit) { Recorder.refresh(ctx) }
    LaunchedEffect(rec) { while (rec) { tick = System.currentTimeMillis(); delay(500) } }
    DisposableEffect(Unit) { onDispose { player[0]?.release(); player[0] = null } }

    fun play(f: File) {
        player[0]?.release(); player[0] = null
        if (playing == f.name) { playing = null; return }
        runCatching {
            val mp = MediaPlayer()
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener { playing = null }
            mp.prepare(); mp.start()
            player[0] = mp; playing = f.name
        }.onFailure { msg = "เล่นไม่ได้: ${it.message}" }
    }

    Scroll {
        Section("บันทึกเสียงรอบตัว", "บันทึกจากไมค์ที่ใช้วิเคราะห์ (48 kHz WAV) — เก็บหลักฐานเสียงโดรน/เหตุการณ์")
        Card(if (rec) pal.danger.copy(alpha = 0.15f) else null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(if (rec) pal.danger else pal.dim))
                Spacer(Modifier.width(8.dp))
                Body(
                    if (rec) "กำลังบันทึก %d:%02d".format(((tick - recStart) / 60000), ((tick - recStart) / 1000) % 60)
                    else "พร้อมบันทึก", bold = true,
                )
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { if (rec) Recorder.stop(ctx) else msg = Recorder.start(ctx) },
                    colors = ButtonDefaults.buttonColors(containerColor = if (rec) pal.danger else pal.accent),
                ) { Text(if (rec) "■ หยุด" else "● บันทึก", color = Color.White) }
            }
            msg?.let { Body(it, color = pal.danger, size = 12) }
        }
        files.take(30).forEach { f ->
            val secs = ((f.length() - 44).coerceAtLeast(0) / 96_000)
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Body(f.name, size = 12, mono = true)
                    Body("%d:%02d • %.1f MB".format(secs / 60, secs % 60, f.length() / 1e6), color = pal.dim, size = 11)
                }
                Chip(if (playing == f.name) "■" else "▶", playing == f.name) { play(f) }
                Spacer(Modifier.width(4.dp))
                Chip("แชร์", false) { shareFile(ctx, f, "audio/wav") }
                Spacer(Modifier.width(4.dp))
                Chip("ลบ", false) { f.delete(); Recorder.refresh(ctx) }
            }
        }

        Section("ฟังและแปลภาษา", "แปลงเสียงพูดเป็นข้อความ แล้วแปลทันที (ระหว่างฟัง กราฟเสียงจะหยุดชั่วคราว)")
        if (!Speech.available(ctx)) Body("เครื่องนี้ไม่มีระบบรู้จำเสียง — ติดตั้ง/อัปเดตแอป Google", color = pal.danger, size = 12)
        Body("ภาษาที่ได้ยิน", color = pal.dim, size = 12)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LANGS.forEach { (tag, name) -> Chip(name, src == tag) { src = tag; Prefs.speechSrc = tag } }
        }
        Body("แปลเป็น", color = pal.dim, size = 12)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LANGS.forEach { (tag, name) ->
                val t = tag.substringBefore('-')
                Chip(name, dst == t) { dst = t; Prefs.speechDst = t }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
            Button(
                onClick = { if (listening) Speech.stop() else Speech.start(ctx) },
                colors = ButtonDefaults.buttonColors(containerColor = if (listening) pal.danger else pal.accent),
            ) { Text(if (listening) "■ หยุดฟัง" else "🎤 เริ่มฟัง ${langName(src)} → ${langName(dst)}", color = Color.White) }
            Spacer(Modifier.width(8.dp))
            if (lines.isNotEmpty()) Chip("แชร์", false) {
                shareText(ctx, lines.reversed().joinToString("\n\n") { "${Analyzer.time(it.t)} [${langName(it.lang)}] ${it.text}\n→ ${it.translated ?: ""}" }, "บันทึกการแปล")
            }
            Spacer(Modifier.width(6.dp))
            if (lines.isNotEmpty()) Chip("ล้าง", false) { Speech.clear() }
        }
        err?.let { Body(it, color = pal.danger, size = 12) }
        if (listening && partial.isNotBlank()) Card(pal.track) { Body("… $partial", color = pal.dim) }
        lines.forEach { l ->
            Card {
                Body("${Analyzer.time(l.t)} • ${langName(l.lang)}", color = pal.dim, size = 11)
                Body(l.text, size = 14)
                Body("→ " + (l.translated ?: "กำลังแปล…"), color = pal.accent, size = 14, bold = true)
            }
        }
        Body(
            "การแปลออฟไลน์ใช้ Google ML Kit (ครั้งแรกต้องต่อเน็ตเพื่อโหลดชุดภาษา ~30 MB) " +
                "ภาษาที่ ML Kit ไม่รองรับ เช่น พม่า เขมร ลาว จะใช้ Google Cloud แปล (ใส่คีย์ในแท็บ ตั้งค่า)",
            color = pal.dim, size = 11,
        )
    }
}

/* ------------------------------------------------------------ อุปกรณ์เสริม (SDR) */
private val SDR_PRESETS = listOf(
    433_920_000L to "433.92 รีโมต/ISM",
    868_000_000L to "868 LoRa/ELRS EU",
    915_000_000L to "915 ELRS/Crossfire",
    1_090_000_000L to "1090 ADS-B",
    125_000_000L to "125 วิทยุการบิน",
    146_000_000L to "146 สมัครเล่น VHF",
    100_000_000L to "100 FM (ทดสอบ)",
)
private val SWEEPS = listOf(
    Triple(420_000_000L, 450_000_000L, "กวาด 420-450"),
    Triple(860_000_000L, 930_000_000L, "กวาด 860-930"),
    Triple(88_000_000L, 108_000_000L, "กวาด FM 88-108"),
    Triple(1_150_000_000L, 1_610_000_000L, "กวาด GNSS 1.15-1.61G"),
)

/** V7.3: แผงสเปกตรัม SDR ในหน้าตรวจจับ — สแกนคลื่นจริงจากอุปกรณ์เสริมได้เลยในแท็บตรวจจับ */
@Composable
fun SdrSpectrumTab() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val connected by Sdr.connected.collectAsState()
    val center by Sdr.centerHz.collectAsState()
    val spec by Sdr.spectrum.collectAsState()
    val wf by Sdr.waterfall.collectAsState()
    val peak by Sdr.peak.collectAsState()
    val sweep by Sdr.sweep.collectAsState()
    val fDb by Sdr.floorDb.collectAsState()
    val watching by SdrWatch.active.collectAsState()
    val watchStatus by SdrWatch.status.collectAsState()
    val watchHits by SdrWatch.hits.collectAsState()
    Scroll {
        if (!connected) {
            Card(null) {
                Body("○ ยังไม่ได้เชื่อมต่อ RTL‑SDR", bold = true, color = pal.dim)
                Body("ไปที่แท็บ \"SDR\" ด้านล่างเพื่อเชื่อมต่ออุปกรณ์ แล้วสเปกตรัมจะมาแสดงที่นี่", color = pal.dim, size = 12)
            }
            return@Scroll
        }
        Section("สแกนคลื่นด้วย SDR", "แตะย่านเพื่อจูน แล้วดูสเปกตรัม/น้ำตก")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SDR_PRESETS.forEach { (hz, n) -> Chip(n, sweep == null && center == hz) { Sdr.setFreq(hz); SdrAudio.suggestFor(hz) } }
        }
        if (sweep == null) {
            Section("สเปกตรัม %.3f MHz".format(center / 1e6), peak?.let { "จุดสูงสุด %.4f MHz • %.0f dB".format(it.first / 1e6, it.second) })
            val loDb = fDb - 6f; val hiDb = maxOf(fDb + 30f, (peak?.second ?: fDb) + 6f)
            LinearSpectrum(spec, center - Sdr.RATE / 2, center + Sdr.RATE / 2, loDb, hiDb, peak?.first)
            Spacer(Modifier.height(6.dp))
            Waterfall(wf, fDb - 4f, fDb + 26f, 180.dp)
            SdrBandVerdict(center, spec, peak?.first, peak?.second)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Section("เฝ้าย่านโดรนอัตโนมัติ", "กวาด 433/868/915 MHz วนหาลิงก์ควบคุม")
            Spacer(Modifier.weight(1f))
            Chip(if (watching) "■ หยุดเฝ้า" else "▶ เริ่มเฝ้า", watching) { SdrWatch.toggle(ctx) }
        }
        if (watchStatus.isNotBlank()) Body(watchStatus, color = pal.accent, size = 12)
        watchHits.sortedByDescending { it.level }.forEach { h ->
            Card(if (h.droneLikely) pal.danger.copy(alpha = 0.12f) else null) {
                Body((if (h.droneLikely) "⚠ " else "• ") + "%.3f MHz".format(h.freqHz / 1e6) + " — " + h.band,
                    bold = true, color = if (h.droneLikely) pal.danger else pal.text, size = 13)
                Body(h.type + " • %.0f dB".format(h.level), color = pal.dim, size = 12)
            }
        }
    }
}

@Composable
fun SdrTab() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val connected by Sdr.connected.collectAsState()
    val state by Sdr.state.collectAsState()
    val center by Sdr.centerHz.collectAsState()
    val spec by Sdr.spectrum.collectAsState()
    val wf by Sdr.waterfall.collectAsState()
    val peak by Sdr.peak.collectAsState()
    val sweep by Sdr.sweep.collectAsState()
    val gain by Sdr.gainDb.collectAsState()
    val amode by SdrAudio.mode.collectAsState()
    val avol by SdrAudio.vol.collectAsState()
    val asq by SdrAudio.squelch.collectAsState()
    val cDb by Sdr.centerDb.collectAsState()
    val fDb by Sdr.floorDb.collectAsState()
    val scanning by SdrScanner.scanning.collectAsState()
    val scanHeld by SdrScanner.held.collectAsState()
    val scanGroup by SdrScanner.group.collectAsState()
    val scanHz by SdrScanner.curHz.collectAsState()
    val scanHits by SdrScanner.hits.collectAsState()
    val scanMarks by SdrScanner.bookmarks.collectAsState()
    val listening by SdrScanner.listening.collectAsState()
    var chText by remember { mutableStateOf("") }
    var host by rememberSaveable { mutableStateOf(Prefs.sdrHost) }
    var port by rememberSaveable { mutableStateOf(Prefs.sdrPort.toString()) }
    var mhz by rememberSaveable { mutableStateOf("433.92") }
    var guide by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) Sdr.connect("127.0.0.1", 14423)
        else Sdr.state.value = "ไดรเวอร์ไม่เริ่มทำงาน — ตรวจว่าเสียบ RTL-SDR และกดอนุญาต USB แล้ว"
    }

    Scroll {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Section("เชื่อมต่อ SDR", "จูน · สเปกตรัม · รายละเอียดอุปกรณ์เสริมอยู่ที่ เพิ่มเติม › อุปกรณ์เสริม")
            Spacer(Modifier.weight(1f))
            Chip(if (guide) "ซ่อนวิธีต่อ" else "วิธีต่อ", guide) { guide = !guide }
        }
        if (guide) {
            Outline {
                Body("▸ ชุดแนะนำ (รับอย่างเดียว ถูกกฎหมาย)", bold = true, color = pal.accent)
                Bullets(listOf(
                    "RTL-SDR Blog V4 (24 MHz – 1.7 GHz) ราว 1,500-2,000 บาท",
                    "สาย/หัวแปลง USB-OTG (USB-C) — มือถือต้องรองรับ OTG",
                    "เสาไดโพลแบบยืดได้ (มากับชุด) ปรับยาว ~17 ซม. ต่อข้างสำหรับ 433 MHz, ~8 ซม. สำหรับ 868-915 MHz",
                    "เสาย่าน 1090 MHz สำหรับ ADS-B, ถ้าจะดู GNSS ต้องใช้เสาแอคทีฟ + เปิด bias-tee",
                    "ย่าน 2.4/5.8 GHz (วิดีโอ FPV, ลิงก์ DJI) ต้องใช้ HackRF/AntSDR — ยังไม่รองรับในแอปนี้",
                ))
            }
            Outline {
                Body("▸ วิธีต่อ", bold = true, color = pal.accent)
                Bullets(listOf(
                    "1. ติดตั้งแอป \"RTL-SDR driver\" (Martin Marinov) จาก Play Store",
                    "2. เสียบ RTL-SDR ผ่าน OTG → กดอนุญาตการเข้าถึง USB",
                    "3. กด \"เชื่อมต่อ USB\" ด้านล่าง แล้วเลือกความถี่หรือการกวาด",
                    "หรือ: รัน rtl_tcp -a 0.0.0.0 บน Raspberry Pi/คอมพิวเตอร์ แล้วใส่ IP กด \"เชื่อมต่อเครือข่าย\" (ตั้งเครื่องรับไว้จุดสูงได้)",
                ))
            }
        }

        Card(if (connected) pal.accent.copy(alpha = 0.12f) else null) {
            Body(if (connected) "● เชื่อมต่อแล้ว" else "○ ไม่ได้เชื่อมต่อ", bold = true, color = if (connected) pal.accent else pal.dim)
            Body(state, color = pal.dim, size = 12)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!connected) {
                    Button(onClick = {
                        val i = Intent(Intent.ACTION_VIEW).setData(Uri.parse("iqsrc://-a 127.0.0.1 -p 14423 -n 1 -s ${Sdr.RATE}"))
                        try { launcher.launch(i) } catch (e: ActivityNotFoundException) {
                            Sdr.state.value = "ยังไม่ได้ติดตั้งแอป RTL-SDR driver"
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=marto.rtl_tcp_andro")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    }) { Text("เชื่อมต่อ USB") }
                    OutlinedButton(onClick = {
                        Prefs.sdrHost = host; Prefs.sdrPort = port.toIntOrNull() ?: 1234
                        Sdr.connect(host, port.toIntOrNull() ?: 1234)
                    }) { Text("เชื่อมต่อเครือข่าย") }
                } else OutlinedButton(onClick = { Sdr.disconnect() }) { Text("ตัดการเชื่อมต่อ") }
            }
            if (!connected) Row(Modifier.padding(top = 6.dp)) {
                OutlinedTextField(host, { host = it }, Modifier.weight(2f), label = { Text("IP rtl_tcp") }, singleLine = true)
                Spacer(Modifier.width(6.dp))
                OutlinedTextField(port, { port = it }, Modifier.weight(1f), label = { Text("พอร์ต") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        }

        Section("ความถี่", "แตะเพื่อจูน • แต่ละหน้าจอกว้าง ${Sdr.RATE / 1000} kHz")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SDR_PRESETS.forEach { (hz, n) -> Chip(n, sweep == null && center == hz) { Sdr.setFreq(hz); mhz = "%.3f".format(hz / 1e6); SdrAudio.suggestFor(hz) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            OutlinedTextField(mhz, { mhz = it }, Modifier.weight(1f), label = { Text("MHz") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            Spacer(Modifier.width(6.dp))
            Button(onClick = { mhz.toDoubleOrNull()?.let { val hz = (it * 1e6).toLong(); Sdr.setFreq(hz); SdrAudio.suggestFor(hz) } }) { Text("จูน") }
        }
        // V7.5: ปุ่ม +/− เลื่อนความถี่ทีละขั้น (ไม่ต้องพิมพ์ใหม่)
        fun step(d: Long) { Sdr.nudge(d); mhz = "%.4f".format(Sdr.centerHz.value / 1e6); SdrAudio.suggestFor(Sdr.centerHz.value) }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Body("ขยับ:", color = pal.dim, size = 12)
            OutlinedButton(onClick = { step(-1_000_000L) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("−1") }
            OutlinedButton(onClick = { step(-100_000L) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("−0.1") }
            OutlinedButton(onClick = { step(-12_500L) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("−") }
            OutlinedButton(onClick = { step(12_500L) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("+") }
            OutlinedButton(onClick = { step(100_000L) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("+0.1") }
            OutlinedButton(onClick = { step(1_000_000L) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("+1") }
        }
        Body("− + ปุ่มนอกสุด = ±1/±0.1 MHz · ปุ่มกลาง = ±12.5 kHz (ทีละช่อง)", color = pal.muted, size = 11)
        Body("เสาตัว V: ขาละ ~${SdrScanner.vLegCm(center)} ซม. (¼λ ที่ %.3f MHz) · รวม 2 ขา ~${SdrScanner.vLegCm(center) * 2} ซม. กางมุม ~90–120°".format(center / 1e6), color = pal.muted, size = 11)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Body("เกน:", color = pal.dim, size = 12)
            listOf(-1, 10, 20, 30, 40, 49).forEach { g -> Chip(if (g < 0) "อัตโนมัติ" else "$g dB", gain == g) { Sdr.setGain(g) } }
        }

        if (sweep == null) {
            Section("สเปกตรัม %.3f MHz".format(center / 1e6), peak?.let { "จุดสูงสุด %.4f MHz • %.0f dB".format(it.first / 1e6, it.second) })
            val loDb = fDb - 6f; val hiDb = maxOf(fDb + 30f, (peak?.second ?: fDb) + 6f)
            LinearSpectrum(spec, center - Sdr.RATE / 2, center + Sdr.RATE / 2, loDb, hiDb, peak?.first)
            Spacer(Modifier.height(6.dp))
            Waterfall(wf, fDb - 4f, fDb + 26f, 180.dp)
            SdrBandVerdict(center, spec, peak?.first, peak?.second)
        }

        // V7.5: ตรวจจับคลื่นอัตโนมัติ — มีพีคโผล่เหนือพื้นสัญญาณกี่ dB + เดาชนิด
        if (connected && sweep == null) {
            val pk = peak
            val snr = if (pk != null) pk.second - fDb else -1f
            val detected = pk != null && snr >= 10f
            Card(if (detected) pal.accent.copy(alpha = 0.12f) else null) {
                if (detected && pk != null) {
                    Body("◉ ตรวจพบคลื่น %.4f MHz".format(pk.first / 1e6), bold = true, color = pal.accent, size = 14)
                    Body("%s · แรงกว่าพื้น %.0f dB (%.0f dB)".format(SdrId.identify(pk.first), snr, pk.second), color = pal.text, size = 12)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { Sdr.setFreq(pk.first); mhz = "%.4f".format(pk.first / 1e6); SdrAudio.suggestFor(pk.first) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("จูนไปที่พีค") }
                        OutlinedButton(onClick = { Hub.addEvent(Sev.WARN, "ตรวจพบคลื่น (SDR)", "%.4f MHz · %s · %.0f dB".format(pk.first / 1e6, SdrId.identify(pk.first), pk.second)) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("บันทึกเหตุการณ์") }
                    }
                } else {
                    Body("◌ ยังไม่พบคลื่นเด่น — พื้นสัญญาณ %.0f dB".format(fDb), color = pal.dim, size = 12)
                    Body("เลื่อนจูนหาจุดที่มีพีคสูงกว่าพื้น ≥ 10 dB แล้วระบบจะแจ้งเอง", color = pal.muted, size = 11)
                }
            }
        }

        // V8.4: เฝ้าฟังกิจกรรม ADS-B 1090 / รีโมต 433·915 (SDR หมุนย่านเอง)
        if (connected) {
            var rfw by remember { mutableStateOf(com.seen.jeoc.Prefs.rfWatch) }
            val rfHits by com.seen.jeoc.RfBandWatch.hits.collectAsState()
            Section("เฝ้าฟัง ADS-B / รีโมต / แจม GNSS (SDR)", "หมุนย่าน 1575(GNSS)·1090·433·915 · ตรวจกิจกรรม + จับการแจม (ยกทั้งแถบ)")
            ToggleRow("เปิดเฝ้าฟังย่าน (SDR จะหมุนจูนเนอร์เอง)", rfw, if (rfw) "กำลังหมุนย่าน — หยุดใช้ SDR มือเพื่อให้ได้ผล" else "ปิดอยู่ (ใช้ SDR มือได้ตามปกติ)", last = true) {
                rfw = it; com.seen.jeoc.Prefs.rfWatch = it
            }
            if (rfw && rfHits.isNotEmpty()) rfHits.forEach { h ->
                Body((if (h.jam) "⚠ " else "• ") + "${h.label} — %.0f MHz".format(h.hz / 1e6) + if (h.jam) " · ครอบคลุม %.0f%%".format(h.occ * 100) else " · แรง %.0f dBm".format(h.db), color = if (h.jam) pal.danger else pal.warn, size = 11)
            }
            // ปรับเกณฑ์ตรวจการแจม (คาลิเบรตในสนาม)
            var jo by remember { mutableStateOf(com.seen.jeoc.Prefs.jamOcc) }
            var js by remember { mutableStateOf(com.seen.jeoc.Prefs.jamSpan) }
            Stepper("เกณฑ์ครอบคลุมขั้นต่ำ (แจม)", "$jo%", { jo = (jo - 5).coerceIn(20, 90); com.seen.jeoc.Prefs.jamOcc = jo }, { jo = (jo + 5).coerceIn(20, 90); com.seen.jeoc.Prefs.jamOcc = jo })
            Stepper("span สูงสุดที่ถือว่ายกทั้งแถบ", "$js dB", { js = (js - 2).coerceIn(8, 40); com.seen.jeoc.Prefs.jamSpan = js }, { js = (js + 2).coerceIn(8, 40); com.seen.jeoc.Prefs.jamSpan = js })
            Body("ครอบคลุมสูง + span ต่ำ = ยกทั้งแถบ (ลักษณะการแจม) · ปรับให้ไว/เข้มตามตัวแจมที่เจอจริง", size = 10, color = pal.dim)
        }

        // V7.5: เฝ้าฟังวิทยุ (Scanner) — ว.ดำ/ว.แดง/การบิน/สมัครเล่น
        if (connected && sweep == null) {
            Section("เฝ้าฟังวิทยุ ว.ดำ/ว.แดง", "เลือกย่าน → สแกนช่อง หยุดเองเมื่อมีคนพูด · รับอย่างเดียว")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SdrScanner.GROUPS.forEach { g ->
                    Chip(g.name, scanning && scanGroup?.name == g.name) {
                        if (scanning && scanGroup?.name == g.name) SdrScanner.stop() else SdrScanner.start(g)
                    }
                }
            }
            val g0 = scanGroup ?: SdrScanner.GROUPS.first()
            scanGroup?.let { g -> Body("${g.channels} ช่อง · ${g.note} · ขั้น ${g.stepHz / 1000.0} kHz", color = pal.dim, size = 11) }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { if (scanning) SdrScanner.stop() else SdrScanner.start(g0) }) { Text(if (scanning) "■ หยุดสแกน" else "สแกนหาช่อง ▶") }
                OutlinedButton(onClick = { SdrScanner.stepChannel(-1) }, enabled = connected, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("◀ ช่อง") }
                OutlinedButton(onClick = { SdrScanner.stepChannel(1) }, enabled = connected, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("ช่อง ▶") }
            }
            if (SdrScanner.hasChannels(g0)) {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(chText, { chText = it.filter { c -> c.isDigit() }.take(2) }, Modifier.weight(1f),
                        label = { Text("ช่อง ว.ดำ (1–${g0.channels})") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = { chText.toIntOrNull()?.let { SdrScanner.goChannel(g0, it) } }, enabled = connected && chText.isNotBlank()) { Text("ไป") }
                }
            }
            if (scanning || listening) {
                Card(if (scanHeld || listening) pal.accent.copy(alpha = 0.14f) else null) {
                    Body(if (scanHeld) "● พบสัญญาณ — กำลังฟัง" else if (listening) "● กำลังฟังช่องนี้" else "⟳ กำลังสแกน…", bold = true, color = if (scanHeld || listening) pal.accent else pal.dim, size = 13)
                    val chLbl = if (SdrScanner.hasChannels(scanGroup)) scanGroup?.let { SdrScanner.channelOf(it, scanHz) }?.let { "ช่อง $it · " } ?: "" else ""
                    Body("$chLbl%.4f MHz · %s · %.0f dB".format(scanHz / 1e6, SdrId.identify(scanHz), cDb), color = pal.text, size = 12)
                    Body("เสาตัว V ขาละ ~${SdrScanner.vLegCm(scanHz)} ซม. (¼λ)", color = pal.muted, size = 11)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (scanning) {
                            OutlinedButton(onClick = { SdrScanner.holdToggle() }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text(if (scanHeld) "เล่นต่อ ▶" else "ค้างช่องนี้") }
                            OutlinedButton(onClick = { SdrScanner.skip() }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("ข้าม ▸") }
                        } else {
                            OutlinedButton(onClick = { SdrScanner.start(g0) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("สแกนต่อ ▶") }
                            OutlinedButton(onClick = { SdrScanner.stepChannel(1) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("ช่องถัดไป ▸") }
                        }
                        OutlinedButton(onClick = { SdrScanner.bookmark() }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("★ บันทึก") }
                    }
                }
                if (scanning) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Body("เกณฑ์จับ:", color = pal.dim, size = 11)
                    val th = SdrScanner.thresholdDb.collectAsState().value
                    Chip("ไว (−60)", th <= -58f) { SdrScanner.thresholdDb.value = -60f }
                    Chip("กลาง (−55)", th > -58f && th <= -52f) { SdrScanner.thresholdDb.value = -55f }
                    Chip("เข้ม (−48)", th > -52f) { SdrScanner.thresholdDb.value = -48f }
                }
            }
            if (scanHits.isNotEmpty()) {
                Body("ช่องที่ได้ยินล่าสุด", color = pal.dim, size = 12, bold = true)
                scanHits.take(6).forEach { h ->
                    val cl = if (h.hz in 245_000_000L..245_987_500L) SdrScanner.channelOf(SdrScanner.GROUPS.first(), h.hz)?.let { "ช่อง $it · " } ?: "" else ""
                    Body("• $cl%.4f MHz · %s · %.0f dB".format(h.hz / 1e6, h.name, h.db), color = pal.text, size = 12)
                }
            }
            if (scanMarks.isNotEmpty()) {
                Body("★ ช่องที่บันทึกไว้", color = pal.dim, size = 12, bold = true)
                scanMarks.forEach { h ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Body("%.4f MHz · %s".format(h.hz / 1e6, h.name), color = pal.text, size = 12) }
                        OutlinedButton(onClick = { SdrScanner.tuneTo(h.hz); mhz = "%.4f".format(h.hz / 1e6) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("ฟัง") }
                    }
                }
            }
            Body("ช่องที่เข้ารหัส/ดิจิทัล (DMR ฯลฯ) จะได้ยินเป็นเสียงซ่า · ฟังการสื่อสารผู้อื่นภายใต้ภารกิจที่ได้รับอนุมัติเท่านั้น", color = pal.muted, size = 11)
        }

        // V7.1: เสียงจากคลื่น SDR (รับอย่างเดียว — แปลงสัญญาณที่รับเข้ามาเป็นเสียง ไม่ส่งคลื่น)
        if (connected && sweep == null) {
            Section("เสียงจากคลื่น", "แปลงสัญญาณที่จุดจูนเป็นเสียง · รับอย่างเดียว ไม่ส่งคลื่น")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("ปิดเสียง", amode == SdrAudio.Mode.OFF) { SdrAudio.setMode(SdrAudio.Mode.OFF) }
                Chip("ไกเกอร์ · หาทิศ", amode == SdrAudio.Mode.GEIGER) { SdrAudio.setMode(SdrAudio.Mode.GEIGER) }
                Chip("NFM", amode == SdrAudio.Mode.NFM) { SdrAudio.setMode(SdrAudio.Mode.NFM) }
                Chip("FM", amode == SdrAudio.Mode.FM) { SdrAudio.setMode(SdrAudio.Mode.FM) }
                Chip("AM", amode == SdrAudio.Mode.AM) { SdrAudio.setMode(SdrAudio.Mode.AM) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Body("ความดัง:", color = pal.dim, size = 12)
                Chip("เบา", avol <= 0.4f) { SdrAudio.vol.value = 0.35f }
                Chip("กลาง", avol > 0.4f && avol <= 0.8f) { SdrAudio.vol.value = 0.65f }
                Chip("ดัง", avol > 0.8f) { SdrAudio.vol.value = 1.0f }
                Spacer(Modifier.width(4.dp))
                Chip(if (asq) "สควелช ✓" else "สควелช", asq) { SdrAudio.squelch.value = !asq }
            }
            if (amode == SdrAudio.Mode.GEIGER)
                Body("หมุนเสาให้เสียงเบาที่สุด = เล็งจุดบอดเข้าหาเป้า (เสียงยิ่งสูง สัญญาณยิ่งแรง)", color = pal.accent, size = 12)
            Body("แนะนำใช้หูฟังในสนาม (OPSEC) · ลิงก์โดรนดิจิทัล เช่น ELRS/OcuSync จะได้ยินเป็นเสียงซ่า ไม่ใช่คำพูด · ฟังการสื่อสารผู้อื่นภายใต้ภารกิจที่ได้รับอนุมัติเท่านั้น", color = pal.muted, size = 11)
        }

        Section("กวาดย่านกว้าง", "ไล่จูนทีละ 0.8 MHz เพื่อหาว่ามีสัญญาณที่ไหนบ้าง")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SWEEPS.forEach { (a, b, n) -> Chip(n, sweep?.startHz == a) { Sdr.startSweep(a, b) } }
            if (sweep != null) Chip("หยุดกวาด", false) { Sdr.setFreq(center) }
        }
        sweep?.let { sw ->
            Spacer(Modifier.height(6.dp))
            LinearSpectrum(sw.data, sw.startHz, sw.stopHz, -90f, -10f)
            val pk = sw.data.indices.maxByOrNull { sw.data[it] }
            if (pk != null) {
                val f = sw.startHz + (sw.stopHz - sw.startHz) * pk / sw.data.size
                Body("สูงสุด ≈ %.3f MHz (%.0f dB)".format(f / 1e6, sw.data[pk]), color = pal.accent, size = 12)
            }
        }
        // v5.2: เฝ้าย่านโดรนอัตโนมัติ
        val watching by SdrWatch.active.collectAsState()
        val watchStatus by SdrWatch.status.collectAsState()
        val watchHits by SdrWatch.hits.collectAsState()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Section("เฝ้าย่านโดรนอัตโนมัติ", "กวาด 433/868/915 MHz วนหาลิงก์ควบคุม/เทเลเมทรี แล้วเตือนเอง")
            Spacer(Modifier.weight(1f))
            Chip(if (watching) "■ หยุดเฝ้า" else "▶ เริ่มเฝ้า", watching) { SdrWatch.toggle(ctx) }
        }
        if (watchStatus.isNotBlank()) Body(watchStatus, color = pal.accent, size = 12)
        if (!connected) Body("ต้องเชื่อมต่อ RTL-SDR ก่อนจึงจะเฝ้าได้", color = pal.dim, size = 12)
        watchHits.sortedByDescending { it.level }.forEach { h ->
            Card(if (h.droneLikely) pal.danger.copy(alpha = 0.12f) else null) {
                Body((if (h.droneLikely) "⚠ " else "• ") + "%.3f MHz".format(h.freqHz / 1e6) + " — " + h.band,
                    bold = true, color = if (h.droneLikely) pal.danger else pal.text, size = 13)
                Body(h.type + " • %.0f dB".format(h.level), color = pal.dim, size = 12)
            }
        }
        Body(
            "หมายเหตุ: ค่าเป็น dB สัมพัทธ์ (ไม่ได้สอบเทียบ) • ELRS/LoRa เป็นแบบกระโดดความถี่ จะเห็นเป็นจุดกะพริบกระจายบน waterfall • " +
                "ย่านวิดีโอ FPV และ DJI OcuSync (2.4/5.8 GHz) อยู่นอกช่วง RTL-SDR ต้องใช้ HackRF",
            color = pal.dim, size = 11,
        )
    }
}

/* ------------------------------------------------------------ ตั้งค่า */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsTab() {
    val pal = LocalPal.current
    val skin by Prefs.skin.collectAsState()
    var key by rememberSaveable { mutableStateOf(Prefs.aiKey) }
    var model by rememberSaveable { mutableStateOf(Prefs.aiModel) }
    var th by remember { mutableFloatStateOf(Prefs.newSigDbm.toFloat()) }
    var trk by remember { mutableFloatStateOf(Prefs.trackerMin.toFloat()) }
    var snd by remember { mutableStateOf(Prefs.alertSound) }
    var vib by remember { mutableStateOf(Prefs.alertVibrate) }
    var scr by remember { mutableStateOf(Prefs.keepScreenOn) }
    var ttsA by remember { mutableStateOf(Prefs.ttsAlerts) }
    var pwr by remember { mutableStateOf(Prefs.powerSave) }
    var saved by remember { mutableStateOf(false) }

    @Composable
    fun Toggle(label: String, v: Boolean, on: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Body(label, size = 13); Spacer(Modifier.weight(1f)); Switch(checked = v, onCheckedChange = on)
        }
    }

    Scroll {
        Section("ชุดสี (Tactical)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SKIN_NAMES.forEachIndexed { i, nm -> Chip(nm, skin == i) { Prefs.setSkin(i) } }
        }
        Body("Dark HUD = ค่าเริ่มต้น · NVG Night สำหรับกลางคืน/ซุ่ม · สลับได้ทันที", size = 11, color = pal.dim)

        Section("โหมดตั้งรับ")
        Body("เตือนสัญญาณใหม่เมื่อแรงกว่า ${th.toInt()} dBm", size = 13)
        Slider(th, { th = it; Prefs.newSigDbm = it.toInt() }, valueRange = -95f..-40f)
        Body("เตือนอุปกรณ์ติดตามเมื่ออยู่ใกล้เกิน ${trk.toInt()} นาที", size = 13)
        Slider(trk, { trk = it; Prefs.trackerMin = it.toInt() }, valueRange = 3f..60f)
        Toggle("เสียงเตือน", snd) { snd = it; Prefs.alertSound = it }
        Toggle("สั่นเตือน", vib) { vib = it; Prefs.alertVibrate = it }
        Toggle("หน้าจอไม่ดับขณะเปิดแอป", scr) { scr = it; Prefs.keepScreenOn = it }
        Toggle("อ่านแจ้งเตือนออกเสียง (TTS)", ttsA) { ttsA = it; Prefs.ttsAlerts = it }
        Toggle("โหมดประหยัดพลังงาน/ลดความร้อน", pwr) { pwr = it; Prefs.powerSave = it }
        if (pwr) Body("ลดจังหวะสแกนเหลือทุก 3 วินาที — ประหยัดแบตและลดความร้อนเมื่อเฝ้านาน", size = 11, color = pal.dim)

        Section("ความปลอดภัย (PIN & ลบฉุกเฉิน)", "ล็อกแอปด้วย PIN · ลบข้อมูลทั้งหมดเมื่อจำเป็น")
        var pinSet by remember { mutableStateOf(Prefs.pinLock.isNotEmpty()) }
        var pinIn by remember { mutableStateOf("") }
        var wipeArm by remember { mutableStateOf(false) }
        if (pinSet) {
            Body("ตั้ง PIN ไว้แล้ว — แอปจะถามเมื่อเปิด", size = 12, color = pal.accent)
            Button(onClick = { Prefs.pinLock = ""; pinSet = false; pinIn = "" }) { Text("ปิด PIN") }
        } else {
            OutlinedTextField(pinIn, { pinIn = it.filter { c -> c.isDigit() }.take(6) }, Modifier.fillMaxWidth(), label = { Text("ตั้ง PIN 4–6 หลัก") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            Button(onClick = { if (pinIn.length in 4..6) { Prefs.pinLock = com.seen.jeoc.PinUtil.hash(pinIn); pinSet = true; pinIn = "" } }, enabled = pinIn.length in 4..6) { Text("ตั้ง PIN") }
        }
        Spacer(Modifier.height(8.dp))
        Body("ลบฉุกเฉิน: ลบบันทึกปฏิบัติการ สิ่งที่พบ และฐานข้อมูลที่ลงทะเบียนทั้งหมด (กู้คืนไม่ได้)", size = 11, color = pal.danger)
        Button(onClick = {
            if (!wipeArm) wipeArm = true else {
                com.seen.jeoc.OpLog.files().forEach { it.delete() }; com.seen.jeoc.OpLog.reload()
                Findings.clear(); GeoStore.clearRegistry(); wipeArm = false
            }
        }) { Text(if (wipeArm) "⚠ กดอีกครั้งเพื่อลบถาวร" else "ลบฉุกเฉิน") }

        Section("ส่งเป้าขึ้น ATAK / TAK (CoT)", "ข้อมูลเครือข่าย ไม่ใช่การส่งคลื่น · เปิดเองเท่านั้น · ใช้ในเครือข่ายหน่วย")
        val cotScope = rememberCoroutineScope()
        var cot by remember { mutableStateOf(Prefs.cotEnabled) }
        var cotHost by rememberSaveable { mutableStateOf(Prefs.cotHost) }
        var cotPort by rememberSaveable { mutableStateOf(Prefs.cotPort.toString()) }
        val cotStatus by Cot.status.collectAsState()
        val cotSent by Cot.sentCount.collectAsState()
        Toggle("ส่ง CoT ให้ ATAK/TAK", cot) { cot = it; Prefs.cotEnabled = it }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(cotHost, { cotHost = it; Prefs.cotHost = it }, Modifier.weight(2f), label = { Text("IP (239.2.3.1 = multicast)") }, singleLine = true)
            OutlinedTextField(cotPort, { cotPort = it.filter { c -> c.isDigit() }; cotPort.toIntOrNull()?.let { p -> Prefs.cotPort = p } }, Modifier.weight(1f), label = { Text("พอร์ต") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { Cot.test(cotScope) }) { Text("ส่งทดสอบ") }
            Body("ส่งสะสม $cotSent เป้า", size = 11, color = pal.dim)
        }
        if (cotStatus.isNotBlank()) Body(cotStatus, size = 11, color = pal.muted)
        val cotRx by Cot.rxStatus.collectAsState()
        val cotPeers by Cot.peers.collectAsState()
        if (cot) Body("รับ (COP): ${cotRx.ifBlank { "กำลังเริ่ม…" }} · หน่วย/เป้าที่เห็น ${cotPeers.size} — เปิดเลเยอร์ “หน่วยอื่น (CoT)” บนแผนที่", size = 11, color = pal.accent)
        Body("ค่าเริ่มต้น 239.2.3.1:6969 (SA ของ ATAK) · ตั้ง IP เซิร์ฟเวอร์ TAK ได้ · รับ-ส่งสองทาง · ส่งเฉพาะเป้าที่มีพิกัด ไม่ส่ง MAC/ชื่อดิบ", size = 11, color = pal.dim)

        Section("อากาศยาน (ADS-B)", "แสดงเครื่องบินบนแท็บแผนที่")
        var airSrc by remember { mutableStateOf(Prefs.airSource) }
        var airUrl by rememberSaveable { mutableStateOf(Prefs.airLocalUrl) }
        var airR by remember { mutableFloatStateOf(Prefs.airRadiusNm.toFloat()) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ออนไลน์", "เครื่องรับในหน่วย", "ปิด").forEachIndexed { i, n -> Chip(n, airSrc == i) { airSrc = i; Prefs.airSource = i } }
        }
        Body("รัศมีค้นหา ${airR.toInt()} ไมล์ทะเล (~${(airR * 1.852f).toInt()} กม.)", size = 13)
        Slider(airR, { airR = it; Prefs.airRadiusNm = it.toInt() }, valueRange = 5f..100f)
        OutlinedTextField(airUrl, { airUrl = it; Prefs.airLocalUrl = it }, Modifier.fillMaxWidth(),
            label = { Text("URL เครื่องรับในหน่วย (aircraft.json ของ readsb/dump1090/tar1090)") }, singleLine = true)
        Body(
            "ออนไลน์: ใช้เครือข่ายเครื่องรับ ADS-B ชุมชน (airplanes.live, สำรอง adsb.fi) สำหรับใช้งานที่ไม่ใช่เชิงพาณิชย์ • " +
                "เครื่องรับในหน่วย: Raspberry Pi + RTL-SDR + เสา 1090 MHz รัน readsb ใช้ได้แม้ไม่มีอินเทอร์เน็ต",
            color = pal.dim, size = 11,
        )

        Section("แปลภาษา (Google Cloud)", "สำหรับ เขมร/ลาว/พม่า ที่แปลในเครื่องไม่ได้")
        var gkey by rememberSaveable { mutableStateOf(Prefs.gtKey) }
        var gsaved by remember { mutableStateOf(false) }
        OutlinedTextField(gkey, { gkey = it; gsaved = false }, Modifier.fillMaxWidth(),
            label = { Text("Google Cloud Translation API key") },
            singleLine = true, visualTransformation = PasswordVisualTransformation())
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { Prefs.gtKey = gkey; gsaved = true }) { Text("บันทึก") }
            Spacer(Modifier.width(8.dp))
            if (gsaved) Body("บันทึกแล้ว ✓", color = pal.accent, size = 12)
        }
        Body(
            "มลายู/จีน/อังกฤษ/ไทย แปลในเครื่องแบบออฟไลน์ (ML Kit) ไม่ต้องใส่คีย์ ไม่ส่งข้อมูลออก • " +
                "เขมร/ลาว/พม่า ต้องใส่คีย์นี้และต่อเน็ต ข้อความจะถูกส่งไปเซิร์ฟเวอร์ Google เพื่อแปล\n" +
                "วิธีสร้างคีย์: Google Cloud Console → เปิด Cloud Translation API → สร้าง API key (จำกัดสิทธิ์เฉพาะ Translation)",
            color = pal.dim, size = 11,
        )

        Section("โหมดแปลลอยทับแอปอื่น", "กล่องแปลลอยอยู่ ใช้ได้ขณะเปิดแอปอื่น")
        val ctxOv = LocalContext.current
        val overlayOn by OverlayTx.running.collectAsState()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { OverlayTx.toggle(ctxOv) }) { Text(if (overlayOn) "ปิดกล่องลอย" else "เปิดกล่องลอย") }
            Spacer(Modifier.width(8.dp))
            if (overlayOn) Body("กำลังทำงาน ●", color = pal.accent, size = 12)
        }
        Body(
            "ครั้งแรกต้องอนุญาต \"แสดงทับแอปอื่น\" ให้ SEEN.JEOC ในหน้าตั้งค่าที่เด้งขึ้น • " +
                "ลากกล่องย้ายตำแหน่งได้ กดปุ่มไมค์เพื่อพูด แตะคำแปลเพื่อให้อ่านออกเสียง",
            color = pal.dim, size = 11,
        )

        Section("ผู้ช่วย AI (Claude)", "คีย์ถูกเก็บในเครื่องนี้เท่านั้น")
        OutlinedTextField(key, { key = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("API key (sk-ant-…)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation())
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(model, { model = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("รุ่นโมเดล") }, singleLine = true)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { Prefs.aiKey = key; Prefs.aiModel = model; saved = true }) { Text("บันทึก") }
            Spacer(Modifier.width(8.dp))
            if (saved) Body("บันทึกแล้ว ✓", color = pal.accent, size = 12)
        }

        Section("เกี่ยวกับ")
        Body(
            "SEEN.JEOC $APP_VERSION • ระบบเฝ้าระวังสัญญาณ • รับสัญญาณอย่างเดียว ไม่มีการส่งคลื่นรบกวน\n" +
                "การรบกวน/ปลอมสัญญาณวิทยุ (jamming/spoofing) เป็นความผิดตาม พ.ร.บ.วิทยุคมนาคม — แอปนี้ไม่มีฟังก์ชันดังกล่าว",
            color = pal.dim, size = 12,
        )
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val pal = LocalPal.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp, color = pal.text)
        StepBtn("−", onMinus)
        Box(Modifier.width(66.dp), contentAlignment = Alignment.Center) { Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.accent) }
        StepBtn("+", onPlus)
    }
}

@Composable
private fun StepBtn(t: String, on: () -> Unit) {
    val pal = LocalPal.current
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(pal.card)
            .border(1.dp, pal.border, RoundedCornerShape(8.dp)).clickable { on() },
        contentAlignment = Alignment.Center,
    ) { Text(t, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.accent) }
}
