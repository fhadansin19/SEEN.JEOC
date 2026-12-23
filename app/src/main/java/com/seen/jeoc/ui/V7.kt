package com.seen.jeoc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.seen.jeoc.Prefs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val GREEN = Color(0xFF7FE0A3)
private val GOLDC = Color(0xFFE9C46A)

/* ============================================================ แนวทางตอบโต้ (ตั้งรับ · ช่วยตัดสินใจ) */

/**
 * V7: หน้าช่วยตัดสินใจตอบโต้ — รับสัญญาณอย่างเดียว แอป "แนะนำ + บันทึก" เท่านั้น
 * ไม่กดกวน ไม่ตัดสัญญาณ · การดำเนินการจริงเป็นของชุด C-UAS ใต้คำสั่งผู้บังคับบัญชา
 */
@Composable
fun ResponseGuideScreen() {
    val pal = LocalPal.current
    val checks = remember { mutableStateListOf(false, false, false, false, false) }
    val checkLabels = listOf(
        "ยืนยันตัวเป้า (positive ID)",
        "มีอำนาจอนุมัติ / กฎการปะทะ",
        "ประเมินผลข้างเคียงฝ่ายเรา (วิทยุ/GPS/การบิน)",
        "ประสานห้วงอากาศ",
        "บันทึกหลักฐานครบ (เวลา/พิกัด/ชนิดสัญญาณ)",
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))

        // แถบย้ำขอบเขต
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.gold.copy(alpha = 0.10f))
                .border(1.dp, pal.gold.copy(alpha = 0.45f), RoundedCornerShape(14.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ic(Ico.warn, pal.gold, 20.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                "แอปแนะนำเท่านั้น ไม่กดกวนเอง · การกวน/ตัดสัญญาณจริงเป็นของชุด C-UAS ที่ได้รับอนุมัติ ภายใต้คำสั่งผู้บังคับบัญชาและกฎการปะทะ",
                fontSize = 11.5.sp, lineHeight = 16.sp, color = pal.text,
            )
        }

        Text("โดรนที่พบมักพึ่งพา", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GChip("ลิงก์ 2.4/5.8 GHz"); GChip("GNSS"); GChip("Remote ID")
        }

        Text("แนวทางตามหลักนิยม (ระดับประเภท)", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        ResponseCard("SOFT KILL", pal.gold, "ปฏิเสธลิงก์บังคับ", "กระทบ Wi‑Fi/วิทยุ/กล้องฝ่ายเราในรัศมี · โดรนบางแบบตั้งบินกลับอัตโนมัติ")
        ResponseCard("SOFT KILL", pal.gold, "ปฏิเสธ GNSS", "กระทบ GPS/นำทาง/เวลาฝ่ายเรา · กระทบการบินพลเรือนในพื้นที่")
        ResponseCard("ไม่ตอบโต้", GREEN, "เฝ้า / รายงาน / อพยพ", "เมื่อยังไม่ยืนยันเป้า หรืออยู่ในชุมชน — เลี่ยงกวนโดนพลเรือน/ฝ่ายเรา")

        Pane(Modifier.padding(top = 10.dp), bg = pal.card, pad = 14.dp) {
            Column {
                Text("ก่อนเสนอ — ตรวจ 5 ข้อ", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.gold)
                Spacer(Modifier.height(6.dp))
                checkLabels.forEachIndexed { i, lbl ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 42.dp).clickable { checks[i] = !checks[i] },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(22.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (checks[i]) GREEN else Color.Transparent)
                                .border(1.5.dp, if (checks[i]) GREEN else pal.border, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) { if (checks[i]) Ic(Ico.check, pal.bg, 16.dp) }
                        Spacer(Modifier.width(11.dp))
                        Text(lbl, fontSize = 12.5.sp, color = pal.text, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        Text(
            "ผลลัพธ์นี้เป็นข้อเสนอต่อผู้บังคับบัญชา / ชุด C-UAS — ไม่ใช่การสั่งการ · ก่อนตอบโต้ต้องยืนยันเป้าและได้รับอนุมัติ",
            fontSize = 11.sp, color = pal.muted, lineHeight = 16.sp, modifier = Modifier.padding(top = 12.dp, bottom = 20.dp),
        )
    }
}

@Composable
private fun ResponseCard(tag: String, tagColor: Color, title: String, sideEffect: String) {
    val pal = LocalPal.current
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(pal.card)
            .border(1.dp, pal.border, RoundedCornerShape(14.dp)),
    ) {
        Box(Modifier.width(3.dp).heightIn(min = 64.dp).background(tagColor))
        Column(Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tag, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = pal.bg,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(tagColor).padding(horizontal = 7.dp, vertical = 2.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
            }
            Spacer(Modifier.height(5.dp))
            Row {
                Text("ผลข้างเคียง: ", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = pal.warn)
                Text(sideEffect, fontSize = 11.sp, color = pal.dim, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
private fun GChip(text: String) {
    val pal = LocalPal.current
    Text(
        text, fontSize = 11.sp, color = pal.accent,
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(pal.accent.copy(alpha = 0.12f))
            .border(1.dp, pal.accent.copy(alpha = 0.35f), RoundedCornerShape(999.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/* ============================================================ คู่มือเสาอากาศ (RTL‑SDR) */

/** V7: ตารางปรับความยาวเสาไดโพลตามย่าน + เคล็ดหาทิศ + ข้อควรระวัง */
@Composable
fun AntennaGuideScreen() {
    val pal = LocalPal.current
    val rows = listOf(
        "433 MHz · รีโมต/ELRS" to "16–17 ซม.",
        "868 / 915 MHz" to "8–9 ซม.",
        "FM 88–108" to "70–75 ซม.",
        "ADS‑B 1090 (ถ้าลอง)" to "6.5 ซม.",
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(14.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(Ico.waves, pal.accent.copy(alpha = 0.12f), pal.accent, 42.dp, 22.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("เสาไดโพลยืดได้ (รูปตัว V)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Text("ตั้งสองขาเท่ากัน ≈ ¼ ความยาวคลื่นของย่าน", fontSize = 11.sp, color = pal.dim)
            }
        }

        Pane(Modifier.padding(top = 12.dp), bg = pal.card, pad = 0.dp) {
            Column {
                Row(Modifier.fillMaxWidth().background(pal.panel).padding(horizontal = 14.dp, vertical = 9.dp)) {
                    Text("ย่าน", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = pal.dim, modifier = Modifier.weight(1.4f))
                    Text("ความยาวต่อขา", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = pal.dim, modifier = Modifier.weight(1f))
                }
                rows.forEach { (band, len) ->
                    Box(Modifier.fillMaxWidth().height(1.dp).background(pal.border))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(band, fontSize = 13.sp, color = pal.text, modifier = Modifier.weight(1.4f))
                        Text(len, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.gold, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(14.dp)).padding(12.dp),
        ) {
            Ic(Ico.target, pal.accent, 18.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                "กาง V ~90–120° = รับรอบทิศ · ไดโพลมี “จุดบอด” ด้านข้าง — หมุนเสาให้สัญญาณเบาที่สุดเพื่อชี้ทิศคลื่น (ใช้คู่กับเสียงตามแรงสัญญาณ)",
                fontSize = 12.sp, color = pal.text, lineHeight = 17.sp,
            )
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).background(pal.gold.copy(alpha = 0.10f))
                .border(1.dp, pal.gold.copy(alpha = 0.40f), RoundedCornerShape(14.dp)).padding(12.dp),
        ) {
            Ic(Ico.warn, pal.gold, 18.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                "ปิด Bias‑T ไว้ (ใช้เฉพาะตอนต่อ LNA มีไฟเลี้ยง) · เกน 40 dB กำลังดี ถ้าสัญญาณล้น/เพี้ยนให้ลดลง 20–30 dB",
                fontSize = 12.sp, color = pal.text, lineHeight = 17.sp,
            )
        }

        Text(
            "2.4 / 5.8 GHz (OcuSync, วิดีโอ FPV) เกินพิกัดตัวรับ R828D → ย่านนี้ยังใช้ Wi‑Fi ของมือถือ",
            fontSize = 11.5.sp, color = pal.muted, lineHeight = 16.sp, modifier = Modifier.padding(top = 10.dp, bottom = 20.dp),
        )
    }
}

/* ============================================================ อุปกรณ์เสริม & ส่วนเสริม (V7.4) */

/** V7.4: รวม plugin (ฟีเจอร์ซอฟต์แวร์) และฮาร์ดแวร์ที่ต่อเพิ่มได้ · อัปเดตตามเวอร์ชัน */
@Composable
fun AddonsScreen() {
    val pal = LocalPal.current
    val green = GREEN
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))

        Text("ส่วนเสริมซอฟต์แวร์ (Plugin)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.gold, modifier = Modifier.padding(bottom = 2.dp))
        Text("ฟีเจอร์ในแอป เพิ่มขึ้นตามเวอร์ชัน", fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(bottom = 8.dp))
        AddonRow(Ico.sdr, "เสียงจากคลื่น SDR", "ไกเกอร์หาทิศ · ถอดเสียง NFM/FM/AM", "V7.1", green)
        AddonRow(Ico.cam, "กล้องสังเกตการณ์ EO", "เส้นเล็ง · ทิศ · MGRS · ถ่ายหลักฐาน", "V7.2", green)
        AddonRow(Ico.cam, "โหมดกล้อง IR / เขียว", "ตัวกรองภาพช่วยสังเกตกลางคืน", "V7.4", green)
        AddonRow(Ico.target, "แนวทางตอบโต้ (ตั้งรับ)", "ช่วยตัดสินใจ · รับอย่างเดียว", "V7.0", green)
        AddonRow(Ico.waves, "คู่มือเสาอากาศ", "ปรับความยาวตามย่าน", "V7.0", green)
        AddonRow(Ico.detect, "สเปกตรัม SDR ในหน้าตรวจจับ", "สแกนคลื่นจากหน้าตรวจจับ", "V7.3", green)

        Spacer(Modifier.height(16.dp))
        Text("ฮาร์ดแวร์ที่ต่อเพิ่มได้", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.gold, modifier = Modifier.padding(bottom = 2.dp))
        Text("อุปกรณ์เสริมภายนอก · รับอย่างเดียว ถูกกฎหมาย", fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(bottom = 8.dp))
        AddonRow(Ico.sdr, "RTL‑SDR Blog V4", "24 MHz–1.7 GHz · ต่อ USB‑OTG", "รองรับแล้ว", green)
        AddonRow(Ico.waves, "เสาไดโพล / ADS‑B 1090 / GNSS active", "เลือกเสาตามย่าน · GNSS ต้องเปิด bias‑tee", "รองรับแล้ว", green)
        AddonRow(Ico.cam, "กล้องเทอร์มอล USB‑C", "InfiRay / Topdon / Seek — วัดความร้อนจริง", "เร็วๆ นี้", pal.gold)
        AddonRow(Ico.sdr, "HackRF / AntSDR", "2.4 / 5.8 GHz (วิดีโอ FPV, ลิงก์ DJI)", "ยังไม่รองรับ", pal.muted)

        Text(
            "หน้านี้อัปเดตทุกเวอร์ชัน · Plugin = ฟีเจอร์ซอฟต์แวร์ในแอป · ฮาร์ดแวร์ = อุปกรณ์ที่ต่อเพิ่มภายนอก",
            fontSize = 11.sp, color = pal.muted, lineHeight = 16.sp, modifier = Modifier.padding(top = 14.dp, bottom = 20.dp),
        )
    }
}

@Composable
private fun AddonRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, status: String, statusColor: Color) {
    val pal = LocalPal.current
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(13.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(13.dp)).padding(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(pal.gold.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) { Ic(icon, pal.gold, 19.dp) }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
            Text(sub, fontSize = 11.sp, color = pal.dim, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            status, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = statusColor,
            modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(statusColor.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/* ============================================================ มีอะไรใหม่ (What's New) */

@Composable
fun WhatsNewScreen() {
    val pal = LocalPal.current
    val rels = com.seen.jeoc.WhatsNew.releases
    val upcoming = com.seen.jeoc.WhatsNew.upcoming
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("มีอะไรใหม่", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.text, modifier = Modifier.padding(top = 8.dp))
        Text("สิ่งที่เพิ่ม/แก้ในแต่ละเวอร์ชัน · อัปเดตทุกครั้งที่ออกรุ่นใหม่", fontSize = 11.5.sp, color = pal.dim, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))

        // เวอร์ชันล่าสุด — เน้น
        rels.firstOrNull()?.let { r ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(GOLDC.copy(alpha = 0.10f)).border(1.5.dp, GOLDC.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("เวอร์ชันล่าสุด", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = GOLDC)
                    Spacer(Modifier.weight(1f))
                    Text(r.ver, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.bg, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(GOLDC).padding(horizontal = 9.dp, vertical = 3.dp))
                }
                Spacer(Modifier.height(8.dp))
                r.items.forEach { WnBullet(it, GOLDC, pal.text) }
            }
        }

        Text("กำลังจะมา (รุ่นหน้า)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(14.dp)).padding(12.dp),
        ) { upcoming.forEach { WnBullet(it, pal.accent, pal.dim) } }

        Text("ประวัติเวอร์ชัน", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
        rels.drop(1).forEach { r ->
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(14.dp)).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.ver, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.accent)
                    Spacer(Modifier.width(8.dp))
                    Text(r.date, fontSize = 10.5.sp, color = pal.muted)
                }
                Spacer(Modifier.height(6.dp))
                r.items.forEach { WnBullet(it, pal.accent, pal.text) }
            }
        }
        Text("SEEN.JEOC · รับสัญญาณอย่างเดียว ไม่ส่งคลื่นรบกวน", fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(vertical = 14.dp))
    }
}

@Composable
private fun WnBullet(text: String, dot: Color, textColor: Color) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Box(Modifier.padding(top = 6.dp, end = 8.dp).size(6.dp).clip(RoundedCornerShape(3.dp)).background(dot))
        Text(text, fontSize = 13.sp, color = textColor, lineHeight = 19.sp)
    }
}

/* ============================================================ V7.9 คลังลายเซ็นสัญญาณ */

@Composable
fun SignatureScreen() {
    val pal = LocalPal.current
    var dn by remember { mutableStateOf(Prefs.sigDroneNames) }
    var oui by remember { mutableStateOf(Prefs.sigDroneOuis) }
    var nd by remember { mutableStateOf(Prefs.sigNotDrone) }
    var saved by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("คลังลายเซ็นสัญญาณ", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.text, modifier = Modifier.padding(top = 8.dp))
        Text("เพิ่ม/แก้รายการจำแนกเองเพื่อสอบเทียบกับของจริงในพื้นที่ · 1 รายการต่อบรรทัด · มีผลทันทีหลังบันทึก", fontSize = 11.5.sp, color = pal.dim, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))

        SigField("ชื่อที่ให้ถือว่าเป็นโดรน", "เช่น ชื่อ SSID/BLE ของโดรนรุ่นใหม่ที่พบ (พิมพ์บางส่วนได้ เช่น X-UAV)", dn, GOLDC) { dn = it }
        SigField("OUI ผู้ผลิตโดรน (3 ไบต์แรก MAC)", "เช่น AA:BB:CC — ใส่ได้หลายบรรทัด", oui, Color(0xFF4FA3FF)) { oui = it }
        SigField("ยกเว้น — ไม่ใช่โดรน", "ชื่อที่ไม่ให้นับเป็นโดรน (เช่น ชื่ออุปกรณ์ฝ่ายเราที่ชนรูปแบบ)", nd, GREEN) { nd = it }

        Button(
            onClick = { Prefs.sigDroneNames = dn; Prefs.sigDroneOuis = oui; Prefs.sigNotDrone = nd; saved = true },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        ) { Text("บันทึกคลังลายเซ็น") }
        if (saved) Text("✓ บันทึกแล้ว — ใช้ทันทีกับการสแกนครั้งต่อไป", fontSize = 12.sp, color = GREEN, modifier = Modifier.padding(top = 8.dp))

        Text("ค่าพื้นฐานในระบบ (แก้ไม่ได้ที่นี่ แต่ของที่เพิ่มด้านบนจะถูกนำมารวม):", fontSize = 11.5.sp, color = pal.dim, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.card).border(1.dp, pal.border, RoundedCornerShape(12.dp)).padding(12.dp)) {
            InfoLine("โดรน (ชื่อ)", "DJI · Mavic · Phantom · Tello · Parrot · Autel · FPV · UAV …")
            InfoLine("OUI โดรน", "DJI · Parrot · Skydio · Autel")
            InfoLine("ยกเว้นอัตโนมัติ", "กิมบอล/กล้อง DJI (RS/Ronin/Osmo) · มือถือ (TECNO/Galaxy/iPhone …)")
        }
        Text("หมายเหตุ: Remote ID และ OUI เป็นหลักฐานที่น่าเชื่อถือกว่าการจับชื่อ · ควรทดสอบกับอุปกรณ์จริงก่อนใช้งานภารกิจ", fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(vertical = 14.dp))
    }
}

@Composable
private fun SigField(title: String, hint: String, value: String, accent: Color, onChange: (String) -> Unit) {
    val pal = LocalPal.current
    Column(Modifier.padding(bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(accent)); Spacer(Modifier.width(8.dp))
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
        }
        Text(hint, fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
        OutlinedTextField(value, onChange, modifier = Modifier.fillMaxWidth().heightIn(min = 92.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp))
    }
}

@Composable
private fun InfoLine(k: String, v: String) {
    val pal = LocalPal.current
    Row(Modifier.padding(vertical = 4.dp)) {
        Text("$k: ", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.accent)
        Text(v, fontSize = 12.sp, color = pal.dim, modifier = Modifier.weight(1f))
    }
}
