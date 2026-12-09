package com.seen.jeoc.ui

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.seen.jeoc.Band
import kotlin.math.ln

val PanelBg = Color(0xFF0B1118)
val GridColor = Color(0x22FFFFFF)

private val labelPaint = Paint().apply {
    color = 0xAAFFFFFF.toInt(); textSize = 26f; isAntiAlias = true
}
private val tagPaint = Paint().apply {
    color = 0xFFFFFFFF.toInt(); textSize = 24f; isAntiAlias = true; isFakeBoldText = true
}

private fun DrawScope.label(t: String, x: Float, y: Float, p: Paint = labelPaint) =
    drawContext.canvas.nativeCanvas.drawText(t, x, y, p)

/** กราฟเส้นตามเวลา (ลักษณะเหมือนเส้นเสียง) หลายย่านในกราฟเดียว */
@Composable
fun LineGraph(
    series: List<Pair<Band, List<Float>>>,
    minY: Float,
    maxY: Float,
    unit: String,
    height: Dp = 200.dp,
    points: Int = 120,
) {
    Canvas(
        Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(10.dp)).background(PanelBg)
    ) {
        val left = 70f; val bottom = size.height - 8f; val top = 10f
        val w = size.width - left - 8f
        val h = bottom - top
        val steps = 4
        for (i in 0..steps) {
            val v = maxY - (maxY - minY) * i / steps
            val y = top + h * i / steps
            drawLine(GridColor, Offset(left, y), Offset(size.width, y))
            label("%.0f".format(v), 6f, y + 9f)
        }
        label(unit, 6f, size.height - 10f)
        for ((band, data) in series) {
            if (data.isEmpty()) continue
            val col = Color(band.argb)
            val path = Path()
            var pen = false
            val start = points - data.size
            data.forEachIndexed { i, v ->
                if (v.isNaN()) { pen = false; return@forEachIndexed }
                val x = left + w * (start + i) / (points - 1).toFloat()
                val y = top + h * (1f - ((v - minY) / (maxY - minY)).coerceIn(0f, 1f))
                if (!pen) { path.moveTo(x, y); pen = true } else path.lineTo(x, y)
            }
            drawPath(path, col, style = Stroke(width = 4f))
        }
    }
}

/** ไล่สี heatmap: น้ำเงิน → ฟ้า → เขียว → เหลือง → แดง */
fun heat(v: Float): Int {
    val stops = floatArrayOf(0f, 0.25f, 0.5f, 0.7f, 0.85f, 1f)
    val cols = intArrayOf(
        0xFF03070C.toInt(), 0xFF0039A6.toInt(), 0xFF00C8C8.toInt(),
        0xFF7CFC00.toInt(), 0xFFFFD600.toInt(), 0xFFFF1744.toInt(),
    )
    val x = v.coerceIn(0f, 1f)
    var i = 0
    while (i < stops.size - 2 && x > stops[i + 1]) i++
    val t = (x - stops[i]) / (stops[i + 1] - stops[i])
    val a = cols[i]; val b = cols[i + 1]
    fun ch(s: Int) = (((a shr s) and 0xFF) + (((b shr s) and 0xFF) - ((a shr s) and 0xFF)) * t).toInt()
    return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

/** Waterfall: แต่ละแถวคือหนึ่งช่วงเวลา (ใหม่สุดด้านบน) สีแทนความแรง */
@Composable
fun Waterfall(rows: List<FloatArray>, minV: Float, maxV: Float, height: Dp = 160.dp) {
    val bmp = remember(rows) {
        if (rows.isEmpty() || rows[0].isEmpty()) null else {
            val w = rows[0].size; val hgt = rows.size
            val px = IntArray(w * hgt)
            rows.forEachIndexed { r, row ->
                for (c in 0 until minOf(w, row.size)) px[r * w + c] = heat((row[c] - minV) / (maxV - minV))
            }
            Bitmap.createBitmap(px, w, hgt, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
    Canvas(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(10.dp)).background(Color.Black)) {
        if (bmp != null) {
            drawImage(
                image = bmp,
                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                filterQuality = FilterQuality.None,
            )
        } else label("รอข้อมูล…", 20f, size.height / 2)
    }
}

data class Arc(val centerMHz: Double, val bwMHz: Int, val level: Float, val label: String, val color: Color, val bold: Boolean)

/** กราฟเนินช่องสัญญาณ Wi-Fi (แบบ Wi-Fi Analyzer) */
@Composable
fun ChannelArcs(arcs: List<Arc>, fromMHz: Int, toMHz: Int, ticks: List<Pair<Int, String>>, height: Dp = 200.dp) {
    Canvas(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(10.dp)).background(PanelBg)) {
        val left = 60f; val top = 12f; val bottom = size.height - 34f
        val w = size.width - left - 8f; val h = bottom - top
        val minY = -100f; val maxY = -20f
        fun x(f: Double) = left + (w * (f - fromMHz) / (toMHz - fromMHz)).toFloat()
        fun y(v: Float) = top + h * (1f - ((v - minY) / (maxY - minY)).coerceIn(0f, 1f))
        for (v in listOf(-20f, -40f, -60f, -80f, -100f)) {
            drawLine(GridColor, Offset(left, y(v)), Offset(size.width, y(v)))
            label("%.0f".format(v), 4f, y(v) + 9f)
        }
        for ((f, t) in ticks) {
            drawLine(GridColor, Offset(x(f.toDouble()), top), Offset(x(f.toDouble()), bottom))
            label(t, x(f.toDouble()) - 12f, size.height - 6f)
        }
        for (a in arcs.sortedBy { it.level }) {
            val half = maxOf(a.bwMHz, 20) / 2.0
            val x0 = x(a.centerMHz - half); val x1 = x(a.centerMHz + half); val xc = x(a.centerMHz)
            val yb = y(minY); val yp = y(a.level)
            val p = Path().apply {
                moveTo(x0, yb)
                quadraticBezierTo(xc, 2 * yp - yb, x1, yb)
            }
            drawPath(p, a.color.copy(alpha = 0.18f))
            drawPath(p, a.color, style = Stroke(width = if (a.bold) 6f else 3f))
            label(a.label.take(14), xc - 30f, yp - 6f, tagPaint.apply { color = a.color.toArgbInt() })
        }
    }
}

private fun Color.toArgbInt(): Int =
    ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()

/** สเปกตรัมเสียงแบบสเกล log (Hz) */
@Composable
fun AudioSpectrum(bins: FloatArray, binFreq: (Int) -> Float, peakHz: Float, height: Dp = 200.dp) {
    Canvas(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(10.dp)).background(PanelBg)) {
        val left = 60f; val top = 10f; val bottom = size.height - 34f
        val w = size.width - left - 8f; val h = bottom - top
        val fMin = binFreq(0); val fMax = binFreq(bins.size.coerceAtLeast(1))
        fun x(f: Float) = left + w * (ln(f / fMin) / ln(fMax / fMin))
        fun y(v: Float) = top + h * (1f - ((v + 100f) / 100f).coerceIn(0f, 1f))
        for (v in listOf(0f, -25f, -50f, -75f, -100f)) {
            drawLine(GridColor, Offset(left, y(v)), Offset(size.width, y(v)))
            label("%.0f".format(v), 4f, y(v) + 9f)
        }
        for ((f, t) in listOf(50f to "50", 100f to "100", 500f to "500", 1000f to "1k", 5000f to "5k", 10000f to "10k", 20000f to "20k")) {
            drawLine(GridColor, Offset(x(f), top), Offset(x(f), bottom))
            label(t, x(f) - 14f, size.height - 6f)
        }
        if (bins.isEmpty()) return@Canvas
        val line = Path(); val fill = Path()
        fill.moveTo(x(binFreq(0)), bottom)
        bins.forEachIndexed { i, v ->
            val px = x(binFreq(i)); val py = y(v)
            if (i == 0) line.moveTo(px, py) else line.lineTo(px, py)
            fill.lineTo(px, py)
        }
        fill.lineTo(x(binFreq(bins.size - 1)), bottom); fill.close()
        drawPath(fill, Color(0x55FF4081))
        drawPath(line, Color(0xFFFF4081), style = Stroke(width = 3f))
        if (peakHz in fMin..fMax) {
            drawLine(Color.Yellow, Offset(x(peakHz), top), Offset(x(peakHz), bottom), strokeWidth = 2f)
            label("%.0f Hz".format(peakHz), x(peakHz) + 6f, top + 24f, tagPaint.apply { color = 0xFFFFEB3B.toInt() })
        }
    }
}

/** แถบระดับแนวนอน */
@Composable
fun LevelBar(frac: Float, color: Color, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFF1C252E))) {
        drawRect(color, size = Size(size.width * frac.coerceIn(0f, 1f), size.height))
    }
}

/** กราฟแท่งความแรงดาวเทียม */
@Composable
fun SatBars(values: List<Triple<String, Float, Color>>, height: Dp = 180.dp) {
    Canvas(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(10.dp)).background(PanelBg)) {
        val top = 10f; val bottom = size.height - 30f; val h = bottom - top
        for (v in listOf(10f, 20f, 30f, 40f, 50f)) {
            val y = top + h * (1f - v / 55f)
            drawLine(GridColor, Offset(0f, y), Offset(size.width, y))
            label("%.0f".format(v), 2f, y - 2f)
        }
        if (values.isEmpty()) { label("ยังไม่พบดาวเทียม — ออกไปที่โล่ง", 40f, size.height / 2); return@Canvas }
        val bw = (size.width - 40f) / values.size
        values.forEachIndexed { i, (lbl, v, c) ->
            val x = 40f + i * bw
            val bh = h * (v / 55f).coerceIn(0f, 1f)
            drawRect(c, Offset(x + 2f, bottom - bh), Size(bw - 4f, bh))
            if (bw > 22f) label(lbl, x, size.height - 6f, labelPaint)
        }
    }
}
