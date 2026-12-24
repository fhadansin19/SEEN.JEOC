package com.seen.jeoc.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.seen.jeoc.R
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.Band
import com.seen.jeoc.Drone
import com.seen.jeoc.Guard
import com.seen.jeoc.Hub
import com.seen.jeoc.Kind
import com.seen.jeoc.Prefs
import com.seen.jeoc.Sat
import com.seen.jeoc.Sig
import com.seen.jeoc.Strength
import com.seen.jeoc.scan.AudioScanner
import kotlin.math.roundToInt

/* ---------------------------------------------------------- ชิ้นส่วนร่วม */

@Composable
fun Section(title: String, sub: String? = null) {
    val pal = LocalPal.current
    Column(Modifier.padding(top = 14.dp, bottom = 6.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = pal.text)
        if (sub != null) Text(sub, fontSize = 11.sp, color = pal.dim)
    }
}

@Composable
fun Card(bg: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val pal = LocalPal.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp))
            .background(bg ?: pal.panel).padding(10.dp),
        content = content,
    )
}

@Composable
fun Outline(content: @Composable ColumnScope.() -> Unit) {
    val pal = LocalPal.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).border(1.dp, pal.grid, RoundedCornerShape(10.dp)).padding(10.dp),
        content = content,
    )
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val pal = LocalPal.current
    Text(
        text, fontSize = 12.sp,
        color = if (selected) (if (pal.dark) Color.Black else Color.White) else pal.text,
        modifier = Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) pal.accent else pal.track)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
fun Body(text: String, color: Color? = null, size: Int = 13, bold: Boolean = false, mono: Boolean = false) {
    val pal = LocalPal.current
    Text(
        text, fontSize = size.sp, color = color ?: pal.text,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
    )
}

@Composable
fun Scroll(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Legend(bands: List<Band>) {
    val pal = LocalPal.current
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        bands.forEach {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(pal.band(it)))
                Spacer(Modifier.width(3.dp))
                Text(it.th, fontSize = 10.sp, color = pal.dim, maxLines = 1)
            }
        }
    }
}

/* ---------------------------------------------------------- หน้าหลัก */

@Composable
fun LegacyMainScreen(onToggle: () -> Unit, onClear: () -> Unit) {
    val pal = LocalPal.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val running by Hub.running.collectAsState()
    val alerts by Hub.alerts.collectAsState()
    val guard by Guard.enabled.collectAsState()
    val tabs = listOf("ภาพรวม", "แผนที่", "ตั้งรับ", "สเปกตรัม", "สัญญาณ", "โดรน", "GNSS", "สรุป", "AI", "เสียง/แปล", "อุปกรณ์เสริม", "ตั้งค่า")

    Surface(Modifier.fillMaxSize(), color = pal.bg) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (running) pal.accent else pal.dim))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("SEEN.JEOC", fontWeight = FontWeight.Black, fontSize = 22.sp, color = pal.accent, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.width(6.dp))
                        Image(
                            painter = painterResource(R.drawable.unit_logo),
                            contentDescription = "ตราหน่วย",
                            modifier = Modifier.height(28.dp),
                        )
                    }
                    Text(
                        if (guard) "🛡 โหมดตั้งรับทำงาน" else "ตัวตรวจจับคลื่นด้วยมือถือ • รับอย่างเดียว",
                        fontSize = 11.sp, color = if (guard) pal.warn else pal.dim, maxLines = 1,
                    )
                }
                Text(
                    if (pal.dark) "☀" else "☾", fontSize = 20.sp, color = pal.text,
                    modifier = Modifier.clip(CircleShape).clickable { Prefs.setSkin(if (pal.dark) 4 else 0) }.padding(8.dp),
                )
                OutlinedButton(onClick = onClear, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("ล้าง", fontSize = 12.sp) }
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = onToggle,
                    colors = ButtonDefaults.buttonColors(containerColor = if (running) pal.danger else pal.accent),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) { Text(if (running) "หยุด" else "เริ่มสแกน", fontSize = 12.sp, color = if (running || !pal.dark) Color.White else Color.Black) }
            }
            alerts.forEach {
                Text(
                    "⚠ $it", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().background(pal.danger.copy(alpha = 0.85f))
                        .clickable { tab = 2 }.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp, containerColor = pal.bg, contentColor = pal.accent) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> OverviewTab()
                1 -> MapTab()
                2 -> GuardTab()
                3 -> SpectrumTab()
                4 -> SignalsTab()
                5 -> DroneTab()
                6 -> GnssTab()
                7 -> SummaryTab()
                8 -> AiTab()
                9 -> VoiceTab()
                10 -> SdrTab()
                else -> SettingsTab()
            }
        }
    }
}

/* ------------------------------------------------------------ ภาพรวม */
@Composable
fun OverviewTab() {
    val pal = LocalPal.current
    val hist by Hub.history.collectAsState()
    val status by Hub.status.collectAsState()
    Scroll {
        Section("ระดับสัญญาณแต่ละย่าน", "ค่าสูงสุดที่ตรวจพบตอนนี้ แบ่งเป็น แรง / กลาง / อ่อน")
        Band.entries.forEach { b ->
            val v = hist[b]?.lastOrNull { !it.isNaN() } ?: Float.NaN
            val st = Strength.of(b, v)
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(pal.band(b)))
                Text(b.th, fontSize = 12.sp, color = pal.text, modifier = Modifier.width(120.dp).padding(start = 6.dp), maxLines = 1)
                LevelBar(b.norm(v), pal.band(b), Modifier.weight(1f).height(12.dp))
                Text(
                    if (v.isNaN()) "—" else "${v.roundToInt()} ${b.unit}",
                    fontSize = 11.sp, color = pal.dim, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.width(82.dp).padding(start = 6.dp), maxLines = 1,
                )
                Text(st.th, fontSize = 11.sp, color = pal.of(st.argb), fontWeight = FontWeight.Bold, modifier = Modifier.width(34.dp))
            }
        }

        val rf = listOf(Band.WIFI24, Band.WIFI5, Band.WIFI6, Band.BLE, Band.CELL)
        Section("กราฟเส้นคลื่นวิทยุ (RF) ย้อนหลัง 2 นาที", "แกนตั้ง = ความแรง dBm")
        LineGraph(rf.map { it to hist[it].orEmpty() }, -120f, -20f, "dBm", 220.dp)
        Legend(rf)

        Section("เส้นเสียงจากไมโครโฟน", "ระดับเสียงรวม dBFS")
        LineGraph(listOf(Band.AUDIO to hist[Band.AUDIO].orEmpty()), -100f, 0f, "dBFS", 140.dp)

        Section("GNSS C/N0 เฉลี่ย 4 ดวงที่แรงที่สุด", "ลดลงฉับพลัน = อาจถูกรบกวน (Jamming)")
        LineGraph(listOf(Band.GNSS to hist[Band.GNSS].orEmpty()), 0f, 55f, "dB-Hz", 140.dp)

        Section("สนามแม่เหล็ก", "ปกติราว 25-65 µT, สูงผิดปกติ = ใกล้มอเตอร์/แม่เหล็ก/สายไฟ")
        LineGraph(listOf(Band.MAG to hist[Band.MAG].orEmpty()), 0f, 200f, "µT", 130.dp)

        Section("สถานะตัวสแกน")
        status.forEach { (k, v) ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(k, fontSize = 12.sp, color = pal.accent, modifier = Modifier.width(100.dp))
                Text(v, fontSize = 12.sp, color = pal.dim)
            }
        }
        Text(
            "หมายเหตุ: มือถือรับได้เฉพาะย่านที่ชิปรองรับ (Wi-Fi, Bluetooth, เซลลูลาร์, GNSS, เสียง) " +
                "ลิงก์ควบคุมโดรนแบบเฉพาะ (OcuSync/O4, ELRS, Crossfire) จะไม่ปรากฏ — ดูแท็บ อุปกรณ์เสริม",
            fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(vertical = 16.dp),
        )
    }
}

/* ------------------------------------------------------------ สเปกตรัม */
@Composable
fun SpectrumTab() {
    val pal = LocalPal.current
    val sigs by Hub.signals.collectAsState()
    val wf24 by Hub.wf24.collectAsState()
    val wf5 by Hub.wf5.collectAsState()
    val spec by Hub.audioSpectrum.collectAsState()
    val awf by Hub.audioWaterfall.collectAsState()
    val peak by Hub.audioPeakHz.collectAsState()
    val now = System.currentTimeMillis()

    fun arcs(b: Band) = sigs.values
        .filter { it.band == b && it.freqMHz != null && now - it.seen < Hub.windowOf(b) }
        .map {
            Arc(
                it.freqMHz!!, it.bwMHz, it.level, it.name,
                when (it.kind) {
                    Kind.DRONE -> pal.danger
                    Kind.SUSPECT -> pal.warn
                    else -> Color.hsv((it.id.hashCode().toUInt() % 360u).toFloat(), 0.65f, if (pal.dark) 1f else 0.7f)
                },
                it.kind != Kind.NORMAL,
            )
        }

    Scroll {
        Section("Wi-Fi 2.4 GHz — ช่อง 1-14", "แต่ละเนิน = 1 จุดกระจายสัญญาณ สีแดง = เข้าข่ายโดรน")
        ChannelArcs(arcs(Band.WIFI24), Hub.W24_FROM, Hub.W24_TO, listOf(2412 to "1", 2437 to "6", 2462 to "11", 2484 to "14"))
        Spacer(Modifier.height(6.dp))
        Waterfall(wf24, -100f, -30f, 120.dp)
        RfBandVerdict("Wi-Fi/BLE + รีโมต/telemetry โดรน (2.4G)", arcs(Band.WIFI24), wf24)

        Section("Wi-Fi 5 GHz", "รวมย่าน 5.8 GHz ที่โดรนบางรุ่นใช้")
        ChannelArcs(
            arcs(Band.WIFI5), Hub.W5_FROM, Hub.W5_TO,
            listOf(5180 to "36", 5260 to "52", 5500 to "100", 5600 to "120", 5745 to "149", 5825 to "165"),
        )
        Spacer(Modifier.height(6.dp))
        Waterfall(wf5, -100f, -30f, 120.dp)
        RfBandVerdict("Wi-Fi + วิดีโอลิงก์ FPV โดรน (5.8G)", arcs(Band.WIFI5), wf5)

        Section("สเปกตรัมเสียง (FFT 20 Hz - 24 kHz)", "เส้นเหลือง = ความถี่เด่น • เสียงใบพัดโดรนมักเป็นฮาร์มอนิกเรียงเป็นชุด")
        AudioSpectrum(spec, { AudioScanner.binFreq(it) }, peak)
        Spacer(Modifier.height(6.dp))
        Waterfall(awf, -100f, -20f, 160.dp)
        run {
            val ac = com.seen.jeoc.scan.Acoustic.result.value
            val drone = ac.harmonics >= 3 || ac.conf >= 55
            val head = when {
                drone -> "เข้าข่ายเสียงใบพัดโดรน — ฮาร์มอนิกเรียงเป็นชุด"
                peak > 0f -> "ความถี่เด่น ${peak.toInt()} Hz (ยังไม่เข้ารูปใบพัดโดรน)"
                else -> "ยังไม่ได้ยินเสียงเด่น"
            }
            val col = if (drone) pal.danger else if (peak > 0f) pal.accent else pal.dim
            VerdictCard(head, "f0 ${ac.f0.toInt()} Hz · ฮาร์มอนิก ${ac.harmonics} · มั่นใจ ${ac.conf}%", col)
        }
    }
}

/* ------------------------------------------------------------ รายการสัญญาณ */
private fun Sig.isNoiseBle() = band == Band.BLE && randomMac && !tracker && kind == Kind.NORMAL && vendor == null

@Composable
fun SignalsTab() {
    val pal = LocalPal.current
    val sigs by Hub.signals.collectAsState()
    var bandSel by remember { mutableStateOf<Band?>(null) }
    var hideRandom by rememberSaveable { mutableStateOf(true) }
    val all = sigs.values.filter { bandSel == null || it.band == bandSel }
    val hidden = all.count { it.isNoiseBle() }
    val list = all
        .filter { !hideRandom || !it.isNoiseBle() }
        .sortedWith(compareByDescending<Sig> { it.kind.ordinal }.thenByDescending { it.tracker }.thenByDescending { it.level })
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf<Band?>(null, Band.WIFI24, Band.WIFI5, Band.BLE, Band.CELL).forEach { b ->
                Chip(
                    when (b) { null -> "ทั้งหมด"; Band.WIFI24 -> "2.4G"; Band.WIFI5 -> "5G"; Band.BLE -> "BLE"; else -> "Cell" },
                    bandSel == b,
                ) { bandSel = b }
            }
            Chip(if (hideRandom) "ซ่อน BLE สุ่ม ✓" else "ซ่อน BLE สุ่ม", hideRandom) { hideRandom = !hideRandom }
        }
        Text(
            "แสดง ${list.size} จาก ${all.size} สัญญาณ" + if (hideRandom && hidden > 0) " (ซ่อน BLE MAC สุ่มไม่ระบุผู้ผลิต $hidden)" else "",
            fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(horizontal = 14.dp),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
            items(list, key = { it.id }) { SigRow(it) }
        }
    }
}

@Composable
fun SigRow(s: Sig) {
    val pal = LocalPal.current
    val st = Strength.of(s.band, s.level)
    val bg = when {
        s.kind == Kind.DRONE -> pal.danger.copy(alpha = 0.18f)
        s.kind == Kind.SUSPECT || s.tracker -> pal.warn.copy(alpha = 0.18f)
        else -> pal.panel
    }
    val now = System.currentTimeMillis()
    val age = ((now - s.seen) / 1000).toInt()
    val stay = ((now - s.firstSeen) / 60_000).toInt()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(8.dp)).background(bg).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 4.dp, height = 34.dp).background(pal.band(s.band)))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                (if (s.kind == Kind.DRONE) "🚁 " else if (s.tracker) "📍 " else "") + s.name,
                fontWeight = FontWeight.Bold, fontSize = 13.sp, color = pal.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${s.band.th} • ${s.detail} • ${age}s" + if (stay >= 1) " • อยู่ $stay นาที" else "",
                fontSize = 10.sp, color = pal.dim, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 6.dp)) {
            Text("${s.level.roundToInt()} ${s.band.unit}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = pal.text)
            LevelBar(s.band.norm(s.level), pal.of(st.argb), Modifier.width(64.dp).height(6.dp))
            Text(st.th, fontSize = 10.sp, color = pal.of(st.argb), fontWeight = FontWeight.Bold)
        }
    }
}

/* ------------------------------------------------------------ โดรน */
@Composable
fun DroneTab() {
    val pal = LocalPal.current
    val drones by Hub.drones.collectAsState()
    val sigs by Hub.signals.collectAsState()
    val hum by Hub.audioHum.collectAsState()
    val other = sigs.values.filter { it.kind != Kind.NORMAL && !it.id.startsWith("rid-") }.sortedByDescending { it.level }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp)) {
        item {
            if (hum) Card(pal.warn.copy(alpha = 0.2f)) { Body("🔊 ไมค์จับเสียงคล้ายใบพัด/มอเตอร์ต่อเนื่อง", bold = true) }
            Section("Remote ID (ข้อมูลระบุตัวตนโดรน)", "โดรนที่ส่ง Remote ID ผ่าน Bluetooth หรือ Wi-Fi Beacon")
            if (drones.isEmpty()) Text("ยังไม่พบ", color = pal.dim, fontSize = 13.sp)
        }
        items(drones.values.sortedByDescending { it.seen }, key = { it.key }) { DroneCard(it) }
        item {
            Section("สัญญาณที่เข้าข่ายโดรน / รีโมต", "จับจากชื่อ SSID/BLE หรือรหัสผู้ผลิต (OUI) ของ MAC")
            if (other.isEmpty()) Text("ยังไม่พบ", color = pal.dim, fontSize = 13.sp)
        }
        items(other, key = { "o-" + it.id }) { SigRow(it) }
        if (drones.isEmpty() && other.isEmpty()) item {
            Card(pal.warn.copy(alpha = 0.12f)) {
                Body("ℹ️ ทำไมบางโดรนจับไม่ได้บนมือถือ", bold = true, size = 13)
                Body(
                    "• โดรนที่ใช้ลิงก์ OcuSync (เช่น DJI Mavic 3 / Air ที่ใช้ O3/O4) ลิงก์ควบคุมเป็นคลื่นเฉพาะ ไม่ใช่ Wi-Fi/Bluetooth มือถือมองไม่เห็น ต้องใช้ RTL-SDR/HackRF\n" +
                        "• จับได้เฉพาะโดรนที่ใช้ Wi-Fi (เช่น Neo/Tello/Mini โหมด Wi-Fi) หรือที่ออกอากาศ Remote ID\n" +
                        "• DJI Mavic/Mini ส่ง Remote ID ผ่าน Wi-Fi Beacon (ไม่ใช่ Bluetooth) และมักเริ่มส่ง \"เมื่อติดเครื่อง/บินขึ้น\" ไม่ใช่ตอนวางเฉย ๆ บนพื้น\n" +
                        "• ลองสั่งอาร์มมอเตอร์หรือบินขึ้น แล้วดูว่ามีเครือข่ายชื่อขึ้นต้น \"RID-\" โผล่มาไหม • ปิดการจำกัดสแกน Wi-Fi ในตัวเลือกนักพัฒนา • การรับ Remote ID แบบ Wi-Fi ขึ้นกับรุ่นมือถือด้วย",
                    color = pal.dim, size = 12,
                )
            }
        }
    }
}

@Composable
fun DroneCard(d: Drone) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val age = ((System.currentTimeMillis() - d.seen) / 1000).toInt()
    Card(pal.danger.copy(alpha = 0.15f)) {
        Text("🚁 " + (d.uasId ?: d.key), fontWeight = FontWeight.Bold, color = pal.text, fontSize = 15.sp)
        Text("${d.source} • RSSI ${d.rssi} dBm • ${age}s ที่แล้ว", fontSize = 11.sp, color = pal.dim)
        val rows = listOfNotNull(
            d.lat?.let { "ตำแหน่งโดรน" to "%.6f, %.6f".format(it, d.lon ?: 0.0) },
            d.altM?.let { "ความสูง (ภูมิศาสตร์)" to "%.0f m".format(it) },
            d.heightM?.let { "ความสูงจากจุดขึ้น" to "%.0f m".format(it) },
            d.speed?.let { "ความเร็ว" to "%.1f m/s".format(it) },
            d.heading?.let { "ทิศทาง" to "$it°" },
            d.opLat?.let { "ตำแหน่งผู้บังคับ" to "%.6f, %.6f".format(it, d.opLon ?: 0.0) },
            d.operatorId?.let { "Operator ID" to it },
            d.selfId?.let { "คำอธิบาย" to it },
        )
        rows.forEach { (k, v) ->
            Row(Modifier.padding(top = 2.dp)) {
                Text(k, fontSize = 12.sp, color = pal.dim, modifier = Modifier.width(130.dp))
                Text(v, fontSize = 12.sp, color = pal.text, fontFamily = FontFamily.Monospace)
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            d.lat?.let { la ->
                OutlinedButton(onClick = { openMap(ctx, la, d.lon ?: 0.0, "Drone") }) { Text("แผนที่โดรน", fontSize = 12.sp) }
            }
            d.opLat?.let { la ->
                OutlinedButton(onClick = { openMap(ctx, la, d.opLon ?: 0.0, "Pilot") }) { Text("แผนที่ผู้บังคับ", fontSize = 12.sp) }
            }
        }
    }
}

private fun openMap(ctx: android.content.Context, lat: Double, lon: Double, label: String) {
    val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon($label)")
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/* ------------------------------------------------------------ GNSS */
@Composable
fun GnssTab() {
    val pal = LocalPal.current
    val sats by Hub.sats.collectAsState()
    val hist by Hub.history.collectAsState()
    val colors = mapOf(
        "GPS" to 0xFF00E5FF, "GLONASS" to 0xFFFF9100, "BeiDou" to 0xFFFF4081,
        "Galileo" to 0xFF76FF03, "QZSS" to 0xFFFFC400, "SBAS" to 0xFF9E9E9E, "NavIC" to 0xFFE040FB,
    ).mapValues { pal.of(it.value) }
    val sorted = sats.sortedWith(compareBy<Sat> { it.constellation }.thenBy { it.svid })
    Scroll {
        Section("ความแรงดาวเทียมแต่ละดวง (C/N0)", "สีเต็ม = ใช้คำนวณตำแหน่ง • สีจาง = เห็นแต่ไม่ได้ใช้")
        SatBars(sorted.map { s ->
            val c = colors[s.constellation] ?: Color.Gray
            Triple(s.svid.toString(), s.cn0, if (s.used) c else c.copy(alpha = 0.35f))
        })
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            colors.forEach { (k, c) ->
                val n = sats.count { it.constellation == k }
                if (n > 0) Text("$k $n", fontSize = 11.sp, color = c)
            }
        }
        Section("C/N0 เฉลี่ยย้อนหลัง", "ค่าปกติกลางแจ้ง ~35-50 dB-Hz • ลดพร้อมกันทุกดวงอย่างฉับพลัน = สงสัยการรบกวน")
        LineGraph(listOf(Band.GNSS to hist[Band.GNSS].orEmpty()), 0f, 55f, "dB-Hz", 180.dp)
        Section("ย่านความถี่ที่เห็น")
        sats.mapNotNull { it.freqMHz }.map { "%.2f".format(it) }.distinct().sorted().forEach {
            Text("$it MHz", fontSize = 12.sp, color = pal.text, fontFamily = FontFamily.Monospace)
        }
    }
}
