package com.seen.jeoc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.SdrId

/* =============================================================
 * วิเคราะห์สเปกตรัม + ระบุชนิดคลื่นให้ชัด (โน้ตกำกับ)
 * ใช้ในแท็บ "สเปกตรัม" และ "สเปกตรัม SDR"
 * ============================================================= */

/** ข้อมูลย่านความถี่: ชื่อ · ใช้ทำอะไร · เป็นย่านสำคัญ (GNSS) ไหม */
data class BandInfo(val name: String, val use: String, val critical: Boolean)

fun bandInfo(hz: Long): BandInfo {
    val m = hz / 1e6
    return when {
        m in 1565.0..1585.0 -> BandInfo("GNSS L1 (GPS/Galileo/BeiDou)", "นำทาง/บอกพิกัด — ถูกแจมแล้วหลงพิกัด", true)
        m in 1592.0..1610.0 -> BandInfo("GLONASS L1", "นำทางดาวเทียม (รัสเซีย)", true)
        m in 1197.0..1255.0 -> BandInfo("GNSS L2/L5", "นำทางความละเอียดสูง", true)
        m in 1080.0..1100.0 -> BandInfo("ADS-B 1090", "แจ้งตำแหน่งอากาศยาน", false)
        m in 2400.0..2483.5 -> BandInfo("2.4 GHz ISM", "Wi-Fi/BLE + รีโมต/telemetry โดรน", false)
        m in 5150.0..5350.0 -> BandInfo("5 GHz Wi-Fi (ย่านต่ำ)", "Wi-Fi", false)
        m in 5470.0..5725.0 -> BandInfo("5 GHz Wi-Fi (ย่านกลาง)", "Wi-Fi", false)
        m in 5725.0..5895.0 -> BandInfo("5.8 GHz", "วิดีโอลิงก์ FPV โดรน", false)
        m in 430.0..440.0 -> BandInfo("433 MHz ISM", "รีโมต/telemetry โดรนหลายรุ่น", false)
        m in 862.0..876.0 -> BandInfo("868 MHz", "ELRS/LoRa (EU)", false)
        m in 902.0..928.0 -> BandInfo("915 MHz ISM", "ELRS/Crossfire ลิงก์ควบคุมโดรนระยะไกล", false)
        m in 240.0..246.5 -> BandInfo("ว.ดำ 245", "วิทยุประชาชน", false)
        m in 136.0..174.0 -> BandInfo("VHF", "วิทยุสื่อสาร/ว.แดง", false)
        m in 400.0..470.0 -> BandInfo("UHF", "วิทยุสื่อสารราชการ/ธุรกิจ", false)
        m in 791.0..960.0 -> BandInfo("เซลลูลาร์ 850/900", "โทรศัพท์มือถือ", false)
        m in 1710.0..2170.0 -> BandInfo("เซลลูลาร์ 1800/2100", "โทรศัพท์มือถือ", false)
        m in 2496.0..2690.0 -> BandInfo("เซลลูลาร์ 2600 / 5G", "โทรศัพท์มือถือ", false)
        else -> BandInfo(SdrId.identify(hz), "ยังระบุการใช้งานไม่ชัด", false)
    }
}

/** ลักษณะการใช้คลื่นจากรูปสเปกตรัม */
enum class Act { JAM, CARRIER, BUSY, QUIET }
data class SpecAnalysis(val act: Act, val occ: Float, val span: Float, val floor: Float, val peak: Float)

/** วิเคราะห์ว่า ยกทั้งแถบ (กวน) · พีคแคบแรง (พาหะเดียว) · ใช้งานหนา · เงียบ */
fun analyzeSpec(spec: FloatArray): SpecAnalysis? {
    if (spec.size < 16) return null
    val sorted = spec.clone().also { it.sort() }
    val floor = sorted[sorted.size / 2]
    val peak = sorted.last()
    val span = peak - floor
    val occ = spec.count { it > floor + 8f }.toFloat() / spec.size
    val jamOcc = com.seen.jeoc.Prefs.jamOcc / 100f
    val jamSpan = com.seen.jeoc.Prefs.jamSpan.toFloat()
    val act = when {
        occ >= jamOcc && span <= jamSpan -> Act.JAM     // ยกทั้งแถบ ไม่พุ่งเป็นพีคเดียว → กวน/บรอดแบนด์
        span >= 18f && occ < 0.18f -> Act.CARRIER       // พีคแคบแรง → พาหะเดียว
        occ in 0.18f..jamOcc -> Act.BUSY
        else -> Act.QUIET
    }
    return SpecAnalysis(act, occ, span, floor, peak)
}

/**
 * เดาโปรโตคอล/ยี่ห้อ จาก "ลายเซ็นสเปกตรัม" (ย่าน + รูปพลังงาน)
 * ** เป็นการเดาจากลายเซ็น ไม่ใช่การถอดรหัสเนื้อหา — ต้องใช้ IQ demod จริงจึงจะยืนยันได้ **
 */
fun protoGuess(hz: Long, a: SpecAnalysis?): String? {
    val m = hz / 1e6
    val wide = a != null && a.occ > 0.35f      // ครอบคลุมกว้าง = บรอดแบนด์/วิดีโอ
    val narrow = a != null && a.span >= 16f && a.occ < 0.18f  // พีคแคบแรง = พาหะ/FHSS
    return when {
        m in 2400.0..2483.5 && wide -> "อาจเป็น DJI OcuSync / Wi-Fi FPV (บรอดแบนด์ 2.4G)"
        m in 2400.0..2483.5 && narrow -> "อาจเป็นลิงก์ควบคุม FHSS (ELRS/DJI 2.4G)"
        m in 5725.0..5895.0 && wide -> "อาจเป็นวิดีโอ FPV อนาล็อก 5.8G (บรอดแบนด์)"
        m in 5725.0..5895.0 -> "อาจเป็นวิดีโอลิงก์ดิจิทัล 5.8G"
        m in 430.0..440.0 -> "อาจเป็น ELRS/telemetry 433 (FSK/LoRa)"
        m in 902.0..928.0 -> "อาจเป็น ELRS/Crossfire 915 (FHSS)"
        m in 862.0..876.0 -> "อาจเป็น ELRS/LoRa 868"
        m in 1080.0..1100.0 -> "พัลส์ ADS-B/ทรานสปอนเดอร์ 1090 (ต้องถอด Mode S เพื่อได้ทะเบียน)"
        else -> null
    }
}

/** การ์ดโน้ตผลวิเคราะห์ (สี/หัวข้อ/รายละเอียด) */
@Composable
fun VerdictCard(headline: String, detail: String, col: Color) {
    val pal = LocalPal.current
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp))
            .background(col.copy(alpha = 0.12f)).border(1.dp, col.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("◤", color = col, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(headline, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = col)
            if (detail.isNotBlank()) Text(detail, fontSize = 11.5.sp, color = pal.dim)
        }
    }
}

/** โน้ตย่าน SDR ที่กำลังจูน — ชื่อย่าน · ใช้ทำอะไร · แจม/ใช้งานหนา/เงียบ */
@Composable
fun SdrBandVerdict(centerHz: Long, spec: FloatArray, peakHz: Long?, peakDb: Float?) {
    val pal = LocalPal.current
    val b = bandInfo(centerHz)
    val a = analyzeSpec(spec)
    val pkTxt = peakHz?.let { " · พีค %.3f MHz".format(it / 1e6) } ?: ""
    val (head, col) = when {
        a?.act == Act.JAM && b.critical -> "⚠ สงสัยถูกแจม ${b.name} — พลังงานยกทั้งแถบ" to pal.danger
        a?.act == Act.JAM -> "⚠ สงสัยการกวน/บรอดแบนด์ในย่าน ${b.name} — ยกทั้งแถบ" to pal.warn
        a?.act == Act.CARRIER -> "พบคลื่นแรงเฉพาะจุดในย่าน ${b.name}$pkTxt" to pal.gold
        a?.act == Act.BUSY -> "ย่าน ${b.name} มีการใช้งานหนา" to pal.accent
        else -> "ย่าน ${b.name} — พื้นปกติ/เงียบ" to pal.dim
    }
    val margin = a?.let { "เหนือพื้น %.0f dB · ครอบคลุม %.0f%%".format(it.span, it.occ * 100) } ?: ""
    val proto = if (a?.act == Act.CARRIER || a?.act == Act.BUSY || a?.act == Act.JAM) protoGuess(centerHz, a) else null
    val detail = buildString {
        append("ย่านนี้ใช้: ${b.use}")
        if (margin.isNotBlank()) append(" · $margin")
        if (proto != null) append("\n↳ $proto")
    }
    VerdictCard(head, detail, col)
}

/** โน้ตย่าน RF (Wi-Fi 2.4/5G) จากพีคในภาพ + น้ำตก */
@Composable
fun RfBandVerdict(use: String, arcs: List<Arc>, rows: List<FloatArray>) {
    val pal = LocalPal.current
    val a = rows.lastOrNull()?.let { analyzeSpec(it) }
    val top = arcs.maxByOrNull { it.level }
    val threat = arcs.any { it.bold }
    val (head, col) = when {
        a?.act == Act.JAM -> "⚠ สงสัยการกวนย่านนี้ — พลังงานยกทั้งแถบ" to pal.danger
        threat -> "พบสัญญาณเข้าข่ายโดรน: ${top?.label ?: "-"}" to pal.danger
        arcs.isNotEmpty() -> "ใช้งาน ${arcs.size} จุด · แรงสุด ${top?.label ?: "-"} ${top?.level?.toInt() ?: 0} dBm" to pal.accent
        else -> "พื้นปกติ/เงียบ" to pal.dim
    }
    VerdictCard(head, "ย่านนี้ใช้: $use", col)
}
