package com.seen.jeoc.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private val SP_BG = Color(0xFF07080B)
private val SP_GOLD = Color(0xFFD4AF61)
private val SP_CHAMP = Color(0xFFF3E6C4)
private val SP_BLUE = Color(0xFF4AA8FF)

/**
 * หน้าเปิดแอป V7 — กราฟิกคลื่นแม่เหล็กไฟฟ้า:
 * สนามไฟฟ้า (ทอง) + สนามแม่เหล็ก (ฟ้า) วิ่งขวางจอ · วงคลื่นแผ่จากตราหน่วย · ลำแสงเรดาร์กวาด · แถบสเปกตรัม
 * โลโก้หน่วยปรากฏ → แสงทองกวาดผ่านตรา → ชื่อแอป + แถบโหลด · ~2.6 วินาที · แตะเพื่อข้าม
 * ถ้าเครื่องตั้ง "ปิดภาพเคลื่อนไหว" จะแสดงแบบนิ่งสั้นๆ
 */
@Composable
fun SplashV6(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val reduce = remember {
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val logoA = remember { Animatable(if (reduce) 1f else 0f) }
    val logoS = remember { Animatable(if (reduce) 1f else 0.9f) }
    val glow = remember { Animatable(if (reduce) 1f else 0f) }
    val sheen = remember { Animatable(-0.7f) }
    val titleA = remember { Animatable(if (reduce) 1f else 0f) }
    val fieldA = remember { Animatable(if (reduce) 0.5f else 0f) }
    val bar = remember { Animatable(0f) }

    val inf = rememberInfiniteTransition(label = "em")
    val ring by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "ring")
    val phase by inf.animateFloat(0f, (2f * PI).toFloat(), infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    val sweep by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart), label = "sweep")

    LaunchedEffect(Unit) {
        if (reduce) { bar.animateTo(1f, tween(450)); delay(150); onDone(); return@LaunchedEffect }
        launch { delay(100); logoA.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
        launch { delay(100); logoS.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
        launch { delay(200); glow.animateTo(1f, tween(1200)) }
        launch { delay(500); fieldA.animateTo(1f, tween(1100)) }
        launch { delay(750); sheen.animateTo(1.7f, tween(900, easing = FastOutSlowInEasing)) }
        launch { delay(1200); titleA.animateTo(1f, tween(600)) }
        delay(1450)
        bar.animateTo(1f, tween(1150, easing = FastOutSlowInEasing))
        delay(150)
        onDone()
    }

    Box(
        Modifier.fillMaxSize().background(SP_BG)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDone() },
    ) {
        // ชั้นสนามแม่เหล็กไฟฟ้าเต็มจอ — คลื่นวิ่ง + ลำแสงกวาด + กริดจาง
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val cx = w / 2f; val cy = h * 0.40f
            val fa = fieldA.value

            // กริดจางๆ
            val gridA = 0.05f * fa
            if (gridA > 0f) {
                var gx = 0f
                while (gx <= w) { drawLine(Color.White.copy(alpha = gridA), Offset(gx, 0f), Offset(gx, h), 1f); gx += 44.dp.toPx() }
                var gy = 0f
                while (gy <= h) { drawLine(Color.White.copy(alpha = gridA), Offset(0f, gy), Offset(w, gy), 1f); gy += 44.dp.toPx() }
            }

            // ลำแสงเรดาร์กวาดจากตราหน่วย
            if (!reduce) {
                rotate(sweep, pivot = Offset(cx, cy)) {
                    drawRect(
                        Brush.sweepGradient(
                            0f to Color.Transparent,
                            0.04f to SP_GOLD.copy(alpha = 0.16f * fa),
                            0.10f to Color.Transparent,
                            1f to Color.Transparent,
                            center = Offset(cx, cy),
                        ),
                    )
                }
            }

            // คลื่น EM วิ่งขวางจอ: สนามไฟฟ้า (ทอง) + สนามแม่เหล็ก (ฟ้า เฟสต่าง 90°)
            val midY = h * 0.66f
            val amp = 24.dp.toPx() * fa
            val k = (2.0 * PI / (w / 1.35f)).toFloat()
            val ePath = Path(); val bPath = Path()
            var x = 0f
            ePath.moveTo(0f, midY)
            bPath.moveTo(0f, midY)
            while (x <= w) {
                ePath.lineTo(x, midY + amp * sin(k * x + phase))
                bPath.lineTo(x, midY + amp * 0.62f * sin(k * x + phase + (PI / 2.0).toFloat()))
                x += 6f
            }
            drawPath(bPath, SP_BLUE.copy(alpha = 0.22f * fa), style = Stroke(6.dp.toPx()))
            drawPath(bPath, SP_BLUE.copy(alpha = 0.55f * fa), style = Stroke(1.6.dp.toPx()))
            drawPath(ePath, SP_GOLD.copy(alpha = 0.28f * fa), style = Stroke(7.dp.toPx()))
            drawPath(ePath, SP_GOLD.copy(alpha = 0.95f * fa), style = Stroke(2.2.dp.toPx()))
            // เส้นแกนศูนย์กลางคลื่น
            drawLine(Color.White.copy(alpha = 0.10f * fa), Offset(0f, midY), Offset(w, midY), 1f)

            // วงคลื่นแผ่จากตราหน่วย (wavefront)
            if (!reduce && logoA.value > 0.5f) {
                for (kk in 0 until 4) {
                    val ph = (ring + kk / 4f) % 1f
                    val a = (if (ph < 0.12f) ph / 0.12f else 1f - (ph - 0.12f) / 0.88f).coerceIn(0f, 1f) * 0.55f * fa
                    val col = if (kk % 2 == 0) SP_GOLD else SP_BLUE
                    drawCircle(col.copy(alpha = a), radius = h * 0.10f + h * 0.42f * ph, center = Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
                }
            }
        }

        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.82f))
            Box(Modifier.size(340.dp), contentAlignment = Alignment.Center) {
                // แสงทองนุ่มๆ ด้านหลังตรา
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension * 0.66f
                    drawCircle(
                        Brush.radialGradient(
                            listOf(SP_GOLD.copy(alpha = 0.22f * glow.value), SP_GOLD.copy(alpha = 0.06f * glow.value), Color.Transparent),
                            center = center, radius = r,
                        ),
                        radius = r,
                    )
                }
                Box(
                    Modifier.size(width = 200.dp, height = 310.dp)
                        .graphicsLayer(alpha = logoA.value, scaleX = logoS.value, scaleY = logoS.value, compositingStrategy = CompositingStrategy.Offscreen)
                        .blur(((1f - logoA.value) * 8f).dp)
                        .drawWithContent {
                            drawContent()
                            val cx2 = size.width * sheen.value
                            drawRect(
                                Brush.linearGradient(
                                    listOf(Color.Transparent, Color(0xA6FFF0C8), Color.Transparent),
                                    start = Offset(cx2 - size.width * 0.32f, 0f), end = Offset(cx2 + size.width * 0.32f, size.height * 0.35f),
                                ),
                                blendMode = BlendMode.SrcAtop,
                            )
                        },
                ) {
                    Image(painterResource(R.drawable.unit_splash), contentDescription = "ตราหน่วย วิชชุพลาธิปติ", modifier = Modifier.fillMaxSize())
                }
            }
            Column(Modifier.padding(top = 10.dp).graphicsLayer(alpha = titleA.value, translationY = (1f - titleA.value) * 30f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("SEEN.JEOC", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = SP_CHAMP, letterSpacing = 6.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        APP_VERSION, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = SP_BG,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(SP_GOLD).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Box(Modifier.padding(vertical = 11.dp).width(56.dp).height(1.dp).background(SP_GOLD.copy(alpha = 0.6f)))
                Text("ระบบเฝ้าระวังสัญญาณ · รับสัญญาณอย่างเดียว", fontSize = 12.5.sp, color = Color(0xFF9AA3B2))
            }
            Spacer(Modifier.weight(1f))
            // แถบสเปกตรัมเคลื่อนไหวเล็กๆ เหนือแถบโหลด
            Canvas(Modifier.width(188.dp).height(26.dp)) {
                val n = 13
                val gap = 3.dp.toPx()
                val bw = (size.width - gap * (n - 1)) / n
                for (i in 0 until n) {
                    val base = 0.30f + 0.70f * ((sin(phase * 1.6f + i * 0.7f) + 1f) / 2f)
                    val hh = size.height * base * (if (reduce) 0.5f else fieldA.value.coerceAtLeast(0.2f))
                    val left = i * (bw + gap)
                    drawRoundedBar(left, size.height - hh, bw, hh, if (i % 4 == 0) SP_GOLD else SP_BLUE.copy(alpha = 0.8f))
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.width(170.dp).height(2.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF1E222C))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(bar.value).background(SP_GOLD))
            }
            Text(
                if (bar.value < 0.5f) "กำลังเตรียมเซนเซอร์…" else "ตรวจเซนเซอร์ · Wi‑Fi  Bluetooth  GNSS  เสียง",
                fontSize = 11.sp, color = Color(0xFF737D8E), modifier = Modifier.padding(top = 10.dp),
            )
            Spacer(Modifier.height(34.dp))
            Row(Modifier.width(60.dp).height(3.dp).clip(RoundedCornerShape(2.dp))) {
                Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFFE5141E)))
                Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF1F4FD1)))
                Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF4AA8FF)))
            }
            Spacer(Modifier.height(36.dp))
        }
    }
}

private fun DrawScope.drawRoundedBar(left: Float, top: Float, w: Float, h: Float, color: Color) {
    drawRoundRect(
        color,
        topLeft = Offset(left, top),
        size = androidx.compose.ui.geometry.Size(w, h),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f, w / 2f),
    )
}
