package com.seen.jeoc.ui

import android.app.Activity
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.Analyzer
import com.seen.jeoc.Controller
import com.seen.jeoc.Findings
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Hub
import com.seen.jeoc.Level
import com.seen.jeoc.Mgrs
import kotlinx.coroutines.flow.MutableStateFlow

/** สวิตช์โหมดสนาม (session) — ไม่ persist */
object FieldMode { val on = MutableStateFlow(false) }

/**
 * Stage 4 โหมดสนาม/สเตลธ์ — จอมืดลดแสงรบกวน ปุ่มใหญ่ ข้อมูลเท่าที่จำเป็น
 * เตือนด้วยสั่น/เสียง (ผ่าน Guard เดิม) · เหมาะซุ่มเฝ้ากลางคืน
 */
@Composable
fun FieldModeScreen(onExit: () -> Unit) {
    val ctx = LocalContext.current
    val running by Hub.running.collectAsState()
    val area by Findings.area.collectAsState()
    val list by Findings.list.collectAsState()
    val me by GeoStore.me.collectAsState()
    var bright by remember { mutableStateOf(false) }

    // หรี่จอให้มืดมาก (ลดแสงเปิดเผยตำแหน่ง) — กดสว่างชั่วคราวได้
    DisposableEffect(bright) {
        val w = (ctx as? Activity)?.window
        val lp = w?.attributes
        val old = lp?.screenBrightness ?: -1f
        if (lp != null) { lp.screenBrightness = if (bright) 0.45f else 0.015f; w.attributes = lp }
        onDispose { if (lp != null) { lp.screenBrightness = old; w.attributes = lp } }
    }

    val active = list.filter { it.level != Level.INFO }
    val alert = area == Level.ALERT
    val col = when {
        !running -> Color(0xFF3A3A3A)
        area == Level.ALERT -> Color(0xFFB00020)
        area == Level.WATCH -> Color(0xFF9A6B00)
        area == Level.SUSPECT -> Color(0xFF6B5900)
        else -> Color(0xFF1E5A33)
    }
    val dim = Color(0xFF5A5A5A)
    val inf = rememberInfiniteTransition(label = "fm")
    val pulse by inf.animateFloat(0.25f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "p")

    Surface(Modifier.fillMaxSize(), color = Color.Black) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (alert) Box(Modifier.size(22.dp).alpha(pulse).clip(CircleShape).background(Color(0xFFB00020)))
            Spacer(Modifier.height(18.dp))
            Text(if (running) area.th else "หยุดสแกน", fontSize = 46.sp, fontWeight = FontWeight.Black, color = col)
            Text("${active.size} รายการเฝ้าระวัง", fontSize = 18.sp, color = dim, modifier = Modifier.padding(top = 6.dp))
            me?.let {
                Text(Mgrs.of(it.lat, it.lon, 5) ?: "", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D4F), modifier = Modifier.padding(top = 18.dp))
            } ?: Text("รอ GPS", fontSize = 14.sp, color = dim, modifier = Modifier.padding(top = 18.dp))
            Text(Analyzer.time(System.currentTimeMillis()).take(5), fontSize = 13.sp, color = dim, modifier = Modifier.padding(top = 4.dp))

            Spacer(Modifier.height(40.dp))
            // ปุ่มเริ่ม/หยุด ใหญ่
            Box(
                Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(16.dp))
                    .border(2.dp, if (running) Color(0xFF7A1520) else Color(0xFF1E5A33), RoundedCornerShape(16.dp))
                    .background(Color(0xFF0A0A0A)).clickable { if (running) Controller.stop() else Controller.start(ctx) },
                contentAlignment = Alignment.Center,
            ) { Text(if (running) "หยุดสแกน" else "เริ่มสแกน", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (running) Color(0xFFB00020) else Color(0xFF2E7D4F)) }

            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FmBtn(if (bright) "หรี่จอ" else "สว่างชั่วคราว", Modifier.weight(1f)) { bright = !bright }
                FmBtn("ออกโหมดสนาม", Modifier.weight(1f)) { onExit() }
            }
            Text("จอหรี่เพื่อลดแสง · เตือนด้วยสั่น/เสียงตามตั้งค่า", fontSize = 11.sp, color = dim, modifier = Modifier.padding(top = 16.dp))
        }
    }
}

@Composable
private fun FmBtn(t: String, modifier: Modifier, on: () -> Unit) {
    Box(
        modifier.height(54.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF111111))
            .border(1.dp, Color(0xFF333333), RoundedCornerShape(12.dp)).clickable { on() },
        contentAlignment = Alignment.Center,
    ) { Text(t, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF8A8A8A)) }
}
