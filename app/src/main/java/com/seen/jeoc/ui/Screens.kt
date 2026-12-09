package com.seen.jeoc.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.Band
import com.seen.jeoc.Drone
import com.seen.jeoc.Hub
import com.seen.jeoc.Kind
import com.seen.jeoc.Sig
import com.seen.jeoc.Strength
import com.seen.jeoc.scan.AudioScanner
import kotlin.math.roundToInt

val Accent = Color(0xFF00E676)
val Danger = Color(0xFFFF1744)
val Dim = Color(0xFF8A99A8)

@Composable
fun JeocTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, background = Color(0xFF05080C), surface = Color(0xFF05080C),
            onPrimary = Color.Black,
        ),
        content = content,
    )
}

@Composable
fun MainScreen(onToggle: () -> Unit, onClear: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val running by Hub.running.collectAsState()
    val alerts by Hub.alerts.collectAsState()
    val tabs = listOf("ภาพรวม", "สเปกตรัม", "สัญญาณ", "โดรน", "GNSS")

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (running) Accent else Dim))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("SEEN.JEOC", fontWeight = FontWeight.Black, fontSize = 22.sp, color = Accent, fontFamily = FontFamily.Monospace)
                    Text("ตัวตรวจจับคลื่นด้วยมือถือ • รับอย่างเดียว", fontSize = 11.sp, color = Dim)
                }
                OutlinedButton(onClick = onClear, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("ล้าง", fontSize = 12.sp) }
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = onToggle,
                    colors = ButtonDefaults.buttonColors(containerColor = if (running) Danger else Accent),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) { Text(if (running) "หยุด" else "เริ่มสแกน", fontSize = 12.sp, color = Color.Black) }
            }
            alerts.forEach {
                Text(
                    "⚠ $it", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().background(Danger.copy(alpha = 0.75f)).padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp, containerColor = Color(0xFF05080C)) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> OverviewTab()
                1 -> SpectrumTab()
                2 -> SignalsTab()
                3 -> DroneTab()
                else -> GnssTab()
            }
        }
    }
}

@Composable
private fun Section(title: String, sub: String? = null) {
    Column(Modifier.padding(top = 14.dp, bottom = 6.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
        if (sub != null) Text(sub, fontSize = 11.sp, color = Dim)
    }
}

@Composable
private fun Legend(bands: List<Band>) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        bands.forEach {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(it.argb)))
                Spacer(Modifier.width(3.dp))
                Text(it.th, fontSize = 10.sp, color = Dim, maxLines = 1)
            }
        }
    }
}

/* ------------------------------------------------------------ ภาพรวม */
@Composable
fun OverviewTab() {
    val hist by Hub.history.collectAsState()
    val status by Hub.status.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        Section("ระดับสัญญาณแต่ละย่าน", "ค่าสูงสุดที่ตรวจพบตอนนี้ แบ่งเป็น แรง / กลาง / อ่อน")
        Band.entries.forEach { b ->
            val v = hist[b]?.lastOrNull { !it.isNaN() } ?: Float.NaN
            val st = Strength.of(b, v)
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(b.argb)))
                Text(b.th, fontSize = 12.sp, color = Color.White, modifier = Modifier.width(120.dp).padding(start = 6.dp), maxLines = 1)
                LevelBar(b.norm(v), Color(b.argb), Modifier.weight(1f).height(12.dp))
                Text(
                    if (v.isNaN()) "—" else "${v.roundToInt()} ${b.unit}",
                    fontSize = 11.sp, color = Dim, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.width(82.dp).padding(start = 6.dp), maxLines = 1,
                )
                Text(st.th, fontSize = 11.sp, color = Color(st.argb), fontWeight = FontWeight.Bold, modifier = Modifier.width(34.dp))
            }
        }

        val rf = listOf(Band.WIFI24, Band.WIFI5, Band.WIFI6, Band.BLE, Band.CELL)
        Section("กราฟเส้นคลื่นวิทยุ (RF) ย้อนหลัง 2 นาที", "แกนตั้ง = ความแรง dBm")
        LineGraph(rf.map { it to hist[it].orEmpty() }, -120f, -20f, "dBm", 220.dp)
        Legend(rf)

        Section("เส้นเสียงจากไมโครโฟน", "ระดับเสียงรวม dBFS")
        LineGraph(listOf(Band.AUDIO to hist[Band.AUDIO].orEmpty()), -100f, 0f, "dBFS", 130.dp)

        Section("GNSS C/N0 เฉลี่ย 4 ดวงที่แรงที่สุด", "ลดลงฉับพลัน = อาจถูกรบกวน (Jamming)")
        LineGraph(listOf(Band.GNSS to hist[Band.GNSS].orEmpty()), 0f, 55f, "dB-Hz", 130.dp)

        Section("สนามแม่เหล็ก", "ปกติราว 25-65 µT, สูงผิดปกติ = ใกล้มอเตอร์/แม่เหล็ก/สายไฟ")
        LineGraph(listOf(Band.MAG to hist[Band.MAG].orEmpty()), 0f, 200f, "µT", 120.dp)

        Section("สถานะตัวสแกน")
        status.forEach { (k, v) ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(k, fontSize = 12.sp, color = Accent, modifier = Modifier.width(100.dp))
                Text(v, fontSize = 12.sp, color = Dim)
            }
        }
        Text(
            "หมายเหตุ: มือถือรับได้เฉพาะย่านที่ชิปรองรับ (Wi-Fi, Bluetooth, เซลลูลาร์, GNSS, เสียง) " +
                "ลิงก์ควบคุมโดรนแบบเฉพาะ (เช่น OcuSync/O4, ELRS, Crossfire) จะไม่ปรากฏ ต้องใช้ SDR ภายนอก",
            fontSize = 11.sp, color = Dim, modifier = Modifier.padding(vertical = 16.dp),
        )
    }
}

/* ------------------------------------------------------------ สเปกตรัม */
@Composable
fun SpectrumTab() {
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
                    Kind.DRONE -> Danger
                    Kind.SUSPECT -> Color(0xFFFFC400)
                    else -> Color.hsv((it.id.hashCode().toUInt() % 360u).toFloat(), 0.6f, 1f)
                },
                it.kind != Kind.NORMAL,
            )
        }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        Section("Wi-Fi 2.4 GHz — ช่อง 1-14", "แต่ละเนิน = 1 จุดกระจายสัญญาณ สีแดง = เข้าข่ายโดรน")
        ChannelArcs(
            arcs(Band.WIFI24), Hub.W24_FROM, Hub.W24_TO,
            listOf(2412 to "1", 2437 to "6", 2462 to "11", 2484 to "14"),
        )
        Spacer(Modifier.height(6.dp))
        Waterfall(wf24, -100f, -30f, 120.dp)

        Section("Wi-Fi 5 GHz", "รวมย่าน 5.8 GHz ที่โดรนบางรุ่นใช้")
        ChannelArcs(
            arcs(Band.WIFI5), Hub.W5_FROM, Hub.W5_TO,
            listOf(5180 to "36", 5260 to "52", 5500 to "100", 5600 to "120", 5745 to "149", 5825 to "165"),
        )
        Spacer(Modifier.height(6.dp))
        Waterfall(wf5, -100f, -30f, 120.dp)

        Section("สเปกตรัมเสียง (FFT 20 Hz - 24 kHz)", "เส้นเหลือง = ความถี่เด่น • เสียงใบพัดโดรนมักเป็นฮาร์มอนิกเรียงเป็นชุด")
        AudioSpectrum(spec, { AudioScanner.binFreq(it) }, peak)
        Spacer(Modifier.height(6.dp))
        Waterfall(awf, -100f, -20f, 160.dp)
        Spacer(Modifier.height(20.dp))
    }
}

/* ------------------------------------------------------------ รายการสัญญาณ */
@Composable
fun SignalsTab() {
    val sigs by Hub.signals.collectAsState()
    var bandSel by remember { mutableStateOf<Band?>(null) }
    val list = sigs.values
        .filter { bandSel == null || it.band == bandSel }
        .sortedWith(compareByDescending<Sig> { it.kind.ordinal }.thenByDescending { it.level })
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val opts = listOf<Band?>(null, Band.WIFI24, Band.WIFI5, Band.BLE, Band.CELL)
            opts.forEach { b ->
                val sel = bandSel == b
                Text(
                    when (b) { null -> "ทั้งหมด"; Band.WIFI24 -> "2.4G"; Band.WIFI5 -> "5G"; Band.BLE -> "BLE"; else -> "Cell" },
                    fontSize = 12.sp,
                    color = if (sel) Color.Black else Color.White,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .background(if (sel) Accent else Color(0xFF1C252E))
                        .clickable { bandSel = b }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Text("พบ ${list.size} สัญญาณ", fontSize = 11.sp, color = Dim, modifier = Modifier.padding(horizontal = 14.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
            items(list, key = { it.id }) { SigRow(it) }
        }
    }
}

@Composable
fun SigRow(s: Sig) {
    val st = Strength.of(s.band, s.level)
    val bg = when (s.kind) {
        Kind.DRONE -> Danger.copy(alpha = 0.22f)
        Kind.SUSPECT -> Color(0x33FFC400)
        else -> Color(0xFF0B1118)
    }
    val age = ((System.currentTimeMillis() - s.seen) / 1000).toInt()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(8.dp)).background(bg).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 4.dp, height = 34.dp).background(Color(s.band.argb)))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                (if (s.kind == Kind.DRONE) "🚁 " else "") + s.name,
                fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text("${s.band.th} • ${s.detail} • ${age}s", fontSize = 10.sp, color = Dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 6.dp)) {
            Text("${s.level.roundToInt()} ${s.band.unit}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Color.White)
            LevelBar(s.band.norm(s.level), Color(st.argb), Modifier.width(64.dp).height(6.dp))
            Text(st.th, fontSize = 10.sp, color = Color(st.argb), fontWeight = FontWeight.Bold)
        }
    }
}

/* ------------------------------------------------------------ โดรน */
@Composable
fun DroneTab() {
    val drones by Hub.drones.collectAsState()
    val sigs by Hub.signals.collectAsState()
    val other = sigs.values.filter { it.kind != Kind.NORMAL && !it.id.startsWith("rid-") }.sortedByDescending { it.level }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp)) {
        item {
            Section("Remote ID (ข้อมูลระบุตัวตนโดรน)", "โดรนที่ส่ง Remote ID ผ่าน Bluetooth หรือ Wi-Fi Beacon")
            if (drones.isEmpty()) Text("ยังไม่พบ", color = Dim, fontSize = 13.sp)
        }
        items(drones.values.sortedByDescending { it.seen }, key = { it.key }) { DroneCard(it) }
        item {
            Section("สัญญาณที่เข้าข่ายโดรน / รีโมต", "จับจากชื่อ SSID/BLE หรือรหัสผู้ผลิต (OUI) ของ MAC")
            if (other.isEmpty()) Text("ยังไม่พบ", color = Dim, fontSize = 13.sp)
        }
        items(other, key = { "o-" + it.id }) { SigRow(it) }
    }
}

@Composable
fun DroneCard(d: Drone) {
    val ctx = LocalContext.current
    val age = ((System.currentTimeMillis() - d.seen) / 1000).toInt()
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp))
            .background(Danger.copy(alpha = 0.18f)).padding(10.dp)
    ) {
        Text("🚁 " + (d.uasId ?: d.key), fontWeight = FontWeight.Bold, color = Color.White, fontSize = 15.sp)
        Text("${d.source} • RSSI ${d.rssi} dBm • ${age}s ที่แล้ว", fontSize = 11.sp, color = Dim)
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
                Text(k, fontSize = 12.sp, color = Dim, modifier = Modifier.width(130.dp))
                Text(v, fontSize = 12.sp, color = Color.White, fontFamily = FontFamily.Monospace)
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
    val sats by Hub.sats.collectAsState()
    val hist by Hub.history.collectAsState()
    val colors = mapOf(
        "GPS" to Color(0xFF00E5FF), "GLONASS" to Color(0xFFFF9100), "BeiDou" to Color(0xFFFF4081),
        "Galileo" to Color(0xFF76FF03), "QZSS" to Color(0xFFFFEA00), "SBAS" to Color(0xFFBDBDBD), "NavIC" to Color(0xFFE040FB),
    )
    val sorted = sats.sortedWith(compareBy<com.seen.jeoc.Sat> { it.constellation }.thenBy { it.svid })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        Section("ความแรงดาวเทียมแต่ละดวง (C/N0)", "สีเต็ม = ใช้คำนวณตำแหน่ง • สีจาง = เห็นแต่ไม่ได้ใช้")
        SatBars(sorted.map { s ->
            val c = colors[s.constellation] ?: Color.Gray
            Triple(s.svid.toString(), s.cn0, if (s.used) c else c.copy(alpha = 0.35f))
        })
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            colors.forEach { (k, c) ->
                val n = sats.count { it.constellation == k }
                if (n > 0) Text("$k $n", fontSize = 11.sp, color = c)
            }
        }
        Section("C/N0 เฉลี่ยย้อนหลัง", "ค่าปกติกลางแจ้ง ~35-50 dB-Hz • ลดพร้อมกันทุกดวงอย่างฉับพลัน = สงสัยการรบกวน")
        LineGraph(listOf(Band.GNSS to hist[Band.GNSS].orEmpty()), 0f, 55f, "dB-Hz", 180.dp)
        Section("ย่านความถี่ที่เห็น")
        sats.mapNotNull { it.freqMHz }.map { "%.2f".format(it) }.distinct().sorted().forEach {
            Text("$it MHz", fontSize = 12.sp, color = Color.White, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(20.dp))
    }
}
