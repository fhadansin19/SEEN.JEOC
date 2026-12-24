package com.seen.jeoc.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.material3.Text
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Hub
import com.seen.jeoc.Sdr

@Composable
fun SelfCheckScreen() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val status by Hub.status.collectAsState()
    val sdr by Sdr.connected.collectAsState()
    val sats by Hub.sats.collectAsState()
    val running by Hub.running.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }

    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    val loc = granted(Manifest.permission.ACCESS_FINE_LOCATION)
    val mic = granted(Manifest.permission.RECORD_AUDIO)
    val btScan = if (Build.VERSION.SDK_INT >= 31) granted(Manifest.permission.BLUETOOTH_SCAN) else true
    val notif = if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.POST_NOTIFICATIONS) else true
    val gpsFix = GeoStore.fresh() != null

    @Composable
    fun Line(label: String, ok: Boolean, note: String, warn: Boolean = false) {
        val col = if (ok) pal.accent else if (warn) pal.warn else pal.danger
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (ok) "●" else "●", color = col, fontSize = 16.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                Text(note, fontSize = 11.5.sp, color = pal.dim)
            }
            Text(if (ok) "พร้อม" else if (warn) "เฝ้าดู" else "ไม่พร้อม", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = col)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        refresh.let { }
        Text("ตรวจความพร้อมระบบ", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = pal.text)
        Text("ตรวจสิทธิ์ · เซนเซอร์ · ตำแหน่ง · SDR ก่อนออกปฏิบัติ", fontSize = 12.sp, color = pal.dim, modifier = Modifier.padding(bottom = 6.dp))

        Pane(Modifier.fillMaxWidth().padding(top = 8.dp), bg = pal.card) {
            Column {
                Text("สิทธิ์", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.accent)
                Line("ตำแหน่ง (GPS)", loc, if (loc) "อนุญาตแล้ว" else "ต้องอนุญาตเพื่อหาพิกัด/หาทิศ")
                Line("ไมโครโฟน", mic, if (mic) "อนุญาตแล้ว — ตรวจเสียงโดรนได้" else "ต้องอนุญาตเพื่อตรวจเสียง")
                Line("บลูทูธ (สแกน)", btScan, if (btScan) "อนุญาตแล้ว" else "ต้องอนุญาตเพื่อตรวจ BLE/อุปกรณ์ติดตาม")
                Line("การแจ้งเตือน", notif, if (notif) "อนุญาตแล้ว" else "เปิดเพื่อรับเตือนขณะอยู่เบื้องหลัง", warn = !notif)
            }
        }

        Pane(Modifier.fillMaxWidth().padding(top = 10.dp), bg = pal.card) {
            Column {
                Text("ตำแหน่ง & SDR", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.accent)
                Line("GPS fix", gpsFix, if (gpsFix) "มีพิกัดสด (${sats.count { it.used }} ดาวเทียมใช้คำนวณ)" else "ยังไม่ล็อกพิกัด — ออกที่โล่ง", warn = !gpsFix)
                Line("ดาวเทียมที่เห็น", sats.isNotEmpty(), "${sats.size} ดวง · ใช้ fix ${sats.count { it.used }}", warn = sats.isEmpty())
                Line("SDR (RTL-SDR)", sdr, if (sdr) "เชื่อมต่อแล้ว ${Sdr.tuner.value}" else "ไม่ได้เชื่อมต่อ (ใช้งานได้โดยไม่มี SDR)", warn = !sdr)
            }
        }

        Pane(Modifier.fillMaxWidth().padding(top = 10.dp), bg = pal.card) {
            Column {
                Text("เซนเซอร์ (${if (running) "กำลังสแกน" else "หยุด"})", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.accent)
                if (status.isEmpty()) Text("ยังไม่มีสถานะ — เริ่มสแกนเพื่อตรวจ", fontSize = 12.sp, color = pal.dim)
                status.toSortedMap().forEach { (k, v) ->
                    val ok = !v.contains("ผิดพลาด") && !v.contains("ปิด")
                    Line(k, ok, v, warn = !ok)
                }
            }
        }

        Btn("ตรวจอีกครั้ง", Ico.radar, 1, Modifier.fillMaxWidth().padding(top = 12.dp)) { refresh++ }
        Spacer(Modifier.width(8.dp))
    }
}
