package com.seen.jeoc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.BuildingSurvey
import com.seen.jeoc.Hub
import com.seen.jeoc.scan.ApGroup
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * V6.2 — โหมดสำรวจอาคาร: วัดทีละจุดตรวจ (30 วินาที) → ตารางกลุ่ม AP × จุด → จำแนก → ส่งออก CSV
 * รับสัญญาณอย่างเดียว ไม่เชื่อมต่อเครือข่ายใดๆ
 */
@Composable
fun BuildingTab() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sigs by Hub.signals.collectAsState()
    val cps by BuildingSurvey.checkpoints.collectAsState()
    val cls by BuildingSurvey.classes.collectAsState()
    val running by Hub.running.collectAsState()
    var cpName by rememberSaveable { mutableStateOf("") }
    var measuring by remember { mutableStateOf(false) }
    var left by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var cat by rememberSaveable { mutableIntStateOf(0) }
    var owner by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var maskMac by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(Unit) { BuildingSurvey.load() }
    val groups = ApGroup.group(sigs.values.toList())

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("โหมดสำรวจอาคาร", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = pal.text)
        Text(
            "ยืนวัดที่แต่ละจุด ${BuildingSurvey.SAMPLE_SECONDS} วินาที → ได้ค่าเฉลี่ยสัญญาณของ AP แต่ละกลุ่ม · ตำแหน่ง AP เป็นค่าประมาณจากจุดที่แรงสุดเท่านั้น · รับสัญญาณอย่างเดียว ไม่เชื่อมต่อเครือข่าย",
            fontSize = 11.5.sp, color = pal.dim, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )

        Pane {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("จุดตรวจ (${cps.size})", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text)
                OutlinedTextField(cpName, { cpName = it }, label = { Text("ชื่อจุด เช่น หน้าห้องธุรการ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Btn(
                    if (measuring) "กำลังวัด… เหลือ $left วินาที" else if (!running) "เริ่มสแกนก่อน (แท็บตรวจจับ)" else "วัดจุดนี้ ${BuildingSurvey.SAMPLE_SECONDS} วินาที",
                    Ico.pin, 0, Modifier.fillMaxWidth(), enabled = running && !measuring,
                ) {
                    measuring = true
                    scope.launch {
                        val acc = mutableMapOf<String, MutableList<Float>>()
                        for (i in BuildingSurvey.SAMPLE_SECONDS downTo 1) {
                            left = i
                            ApGroup.group(Hub.signals.value.values.toList()).forEach { g -> acc.getOrPut(g.key) { mutableListOf() }.add(g.best.level) }
                            delay(1000)
                        }
                        BuildingSurvey.addCheckpoint(cpName, acc)
                        cpName = ""; measuring = false; left = 0
                    }
                }
                cps.forEachIndexed { i, c ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${i + 1}. ${c.name} · ${c.dbm.size} กลุ่ม", fontSize = 12.sp, color = pal.text, modifier = Modifier.weight(1f))
                        Text("ลบ", fontSize = 12.sp, color = pal.danger, modifier = Modifier.clickable { BuildingSurvey.removeCheckpoint(i) }.padding(4.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("กลุ่ม AP ที่พบ (${groups.size})", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text, modifier = Modifier.padding(bottom = 6.dp))
        groups.forEach { g ->
            val on = g.key in selected
            val c = cls[g.key]
            Column(
                Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (on) pal.accent.copy(alpha = 0.12f) else pal.card)
                    .border(1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(12.dp))
                    .clickable { selected = if (on) selected - g.key else selected + g.key }.padding(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(BuildingSurvey.label(g), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("%.0f dBm".format(g.best.level), fontSize = 12.sp, color = pal.dim)
                }
                Text(
                    "${g.securityLabel} · ${g.members.size} BSSID" + (g.best.vendor?.let { " · $it" } ?: ""),
                    fontSize = 11.sp, color = if (g.risk >= 2) pal.danger else pal.dim,
                )
                BuildingSurvey.strongestAt(g.key)?.let { (n, v) -> Text("แรงสุดที่จุด “$n” (%.0f dBm)".format(v), fontSize = 11.sp, color = pal.muted) }
                if (c != null) Text("จำแนก: ${c.cat}" + (if (c.owner.isNotBlank()) " · ${c.owner}" else ""), fontSize = 11.sp, color = pal.gold)
                if (g.securities.size > 1) Text("ชนิดเข้ารหัสไม่ตรงกันในกลุ่ม — ตรวจซ้ำว่าเป็น AP เดียวกันจริงหรือไม่", fontSize = 10.5.sp, color = pal.warn)
            }
        }

        Spacer(Modifier.height(10.dp))
        Pane {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("จำแนก (${selected.size} กลุ่มที่เลือก)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text)
                SegRow(listOf("หน่วย", "ภายนอก", "ไม่ทราบ"), when (cat) { 0 -> 0; 1 -> 1; else -> 2 }, { cat = it })
                Text("ประเภท: ${BuildingSurvey.CATS[cat.coerceIn(0, 2)]}", fontSize = 11.sp, color = pal.dim)
                OutlinedTextField(owner, { owner = it }, label = { Text("ผู้ถือครอง/ห้อง (ถ้าทราบ)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("หมายเหตุ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Btn("จำแนก", Ico.check, 0, Modifier.fillMaxWidth(), enabled = selected.isNotEmpty()) {
                    BuildingSurvey.classify(selected, BuildingSurvey.CATS[cat.coerceIn(0, 2)], owner, note)
                    selected = emptySet()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("ต้องตรวจเพิ่ม", null, 1, Modifier.weight(1f), enabled = selected.isNotEmpty()) {
                        BuildingSurvey.classify(selected, "ต้องตรวจเพิ่ม", owner, note); selected = emptySet()
                    }
                    Btn("เฝ้าระวัง", null, 2, Modifier.weight(1f), enabled = selected.isNotEmpty()) {
                        BuildingSurvey.classify(selected, "เฝ้าระวัง", owner, note); selected = emptySet()
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        ToggleRow("ซ่อน MAC ในไฟล์ส่งออก", maskMac, "แนะนำให้เปิด — ใช้เฉพาะกลุ่ม AP ในพื้นที่ที่ได้รับอนุญาตสำรวจ", true) { maskMac = it }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("ส่งออก CSV", Ico.doc, 1, Modifier.weight(1f), enabled = cps.isNotEmpty()) {
                val f = java.io.File(ctx.cacheDir, "building_survey_${System.currentTimeMillis()}.csv")
                f.writeText("\uFEFF" + BuildingSurvey.csv(groups, maskMac))
                shareFile(ctx, f, "text/csv")
            }
            Btn("ล้างผลสำรวจ", Ico.trash, 2, Modifier.weight(1f)) { BuildingSurvey.clearAll() }
        }
        Text("หมายเหตุ: ผลนี้บอกได้เฉพาะสัญญาณวิทยุที่รับได้ ไม่ใช่สายแลน/ระบบปิด — ส่วนนั้นต้องตรวจร่วมกับฝ่ายระบบ", fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(vertical = 12.dp))
    }
}
