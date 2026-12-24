package com.seen.jeoc

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.util.Calendar

/** ตัวเลือกรายงานสรุปภารกิจ 1 หน้า */
data class MissionOpts(
    val numbers: Boolean = true,
    val table: Boolean = true,
    val assess: Boolean = true,
    val actions: Boolean = true,
    val conclusion: Boolean = true,
    /** V7.6: หนทางการปฏิบัติ (COA) — ข้อเสนอแนวทางปฏิบัติ */
    val coa: Boolean = true,
    val conv: Boolean = false,
    /** ซ่อนพิกัด lat/lon (V6.1 ค่าเริ่มต้น: ใส่พิกัด) */
    val hideLoc: Boolean = false,
    /** ซ่อน MAC ของเป้าหมาย/อุปกรณ์ต้องสงสัย (V6.1 ค่าเริ่มต้น: ใส่ MAC) */
    val hideMac: Boolean = false,
    /** ใส่ MAC ของอุปกรณ์บุคคลทั่วไปในภาคผนวก (ค่าเริ่มต้นปิด) */
    val bystanderMac: Boolean = false,
    /** ภาคผนวก: สิ่งที่เจอทั้งหมด (สัญญาณ/อุปกรณ์ทุกตัว) */
    val appendix: Boolean = false,   // V6.4: ค่าเริ่มต้นปิด — ใช้ไฟล์ CSV แทน
    /** V6.3: หน้ารายละเอียดแยกกลุ่มคลื่น */
    val details: Boolean = true,
    /** V6.3: กลุ่มคลื่นที่ใส่รายละเอียด/ภาคผนวก */
    val groups: Set<RGroup> = Groups.selected(),
    /** V7.9.2: แนบหน้าอินโฟกราฟิกภาพรวม (แนวตั้ง) */
    val infographic: Boolean = true,
    /** V7.9.2: แนบหน้าอินโฟกราฟิกภาพรวม (แนวนอน) */
    val landscape: Boolean = true,
    /** V7.9.2: รายงานละเอียด (ลำดับเหตุการณ์ + ภาคผนวกสิ่งที่เจอทั้งหมด) */
    val detailed: Boolean = false,
)

/**
 * V6 — รายงานสำหรับผู้บังคับบัญชา
 *  - ด่วน: ข้อความสั้น 5 บรรทัด ส่งทันที
 *  - สรุปภารกิจ: A4 หน้าเดียว — สรุปสั้นบนสุด → ตัวเลขสำคัญ → ตาราง → ประเมิน/ปฏิบัติ → สรุป
 *  - เหตุการณ์: ใช้ IncidentReport (ฉบับละเอียดเดิม)
 */
object MissionReport {
    private val NAVY = Color.rgb(11, 42, 122)
    private val INK = Color.rgb(10, 30, 82)
    private val GREY = Color.rgb(62, 83, 133)
    private val LINE = Color.rgb(191, 205, 234)
    private val HAIR = Color.rgb(217, 226, 244)
    private val TINT = Color.rgb(234, 241, 252)
    private val RED = Color.rgb(215, 20, 30)
    private val SKY = Color.rgb(63, 160, 255)
    private val ROYAL = Color.rgb(31, 79, 209)
    private val GOLD = Color.rgb(184, 147, 63)

    private val tf = Analyzer::time

    // ------------------------------------------------------------ ข้อความอัตโนมัติ

    fun sessionFindings(): List<Finding> =
        Findings.log.value.values.filter { it.level != Level.INFO && !Review.cleared(it.id) }.sortedBy { it.firstSeen }

    fun maxLevel(): Level = sessionFindings().maxByOrNull { it.level.rank }?.level ?: Level.INFO

    private fun gone(f: Finding) = System.currentTimeMillis() - f.lastSeen > 60_000

    fun status(f: Finding): String = when {
        Review.confirmed(f.id) -> "ยืนยันแล้ว (เจ้าหน้าที่)"
        Review.cleared(f.id) -> "ตรวจแล้วไม่ใช่"
        f.friendly -> "ฝ่ายเรา"
        f.type == FType.EAVESDROP -> if (gone(f)) "ไม่พบแล้ว" else "รอตรวจสอบ"
        f.type == FType.DRONE -> if (gone(f)) "ออกนอกพื้นที่" else "ยังอยู่ในพื้นที่"
        else -> if (gone(f)) "คลี่คลาย" else "ยังพบอยู่"
    }

    private fun dur(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(1)
        return when { s < 60 -> "$s วินาที"; s < 3600 -> "${s / 60} นาที"; else -> "${s / 3600} ชม. ${(s / 60) % 60} นาที" }
    }

    fun sensorsOn(): Int {
        val now = System.currentTimeMillis()
        val sig = Hub.signals.value.values
        var n = 0
        if (sig.any { (it.band == Band.WIFI24 || it.band == Band.WIFI5 || it.band == Band.WIFI6) && now - it.seen < 90_000 }) n++
        if (sig.any { it.band == Band.BLE && now - it.seen < 30_000 }) n++
        if (Hub.sats.value.any { it.cn0 > 0 }) n++
        if (!Hub.audioLevel.value.isNaN()) n++
        if (Sdr.connected.value) n++
        return n
    }

    fun blufAuto(): List<String> {
        val fs = sessionFindings()
        if (fs.isEmpty()) return listOf(
            "ตลอดการเฝ้าระวัง ไม่พบสิ่งผิดปกติด้านคลื่นแม่เหล็กไฟฟ้า",
            "เซนเซอร์ทำงาน ${sensorsOn()}/5",
            "สถานการณ์ปกติ · เฝ้าระวังต่อเนื่อง",
        )
        val out = mutableListOf<String>()
        fs.groupBy { it.type }.entries.sortedByDescending { e -> e.value.maxOf { it.level.rank } }.take(2).forEach { (type, g) ->
            val f = g.first()
            out += when (type) {
                // V6.4: เขียนตามหลักฐานจริง — เสียงอย่างเดียว/วิทยุชนิดเดียว ไม่ใช้คำว่า "พบโดรนบิน"
                FType.DRONE -> {
                    val rid = g.any { d -> d.sources.any { it.kind == SrcKind.RID } }
                    val radio = g.any { d -> d.sources.any { it.kind == SrcKind.WIFI || it.kind == SrcKind.BLE } }
                    val span = "(${tf(f.firstSeen).take(5)}–${tf(f.lastSeen).take(5)})"
                    when {
                        rid -> "พบโดรน ${g.size} ลำ (Remote ID ยืนยัน) บินในพื้นที่ ${dur(f.lastSeen - f.firstSeen)} $span · ${status(f)}"
                        Review.confirmed(f.id) -> "พบโดรน ${g.size} รายการ (เจ้าหน้าที่ยืนยันแล้ว) $span · ${status(f)}"
                        !radio -> "ได้ยินเสียงคล้ายโดรน (ยังไม่ยืนยัน) $span — อาจเป็นเสียงเครื่องยนต์/เครื่องจักรในพื้นที่"
                        else -> "พบสัญญาณลักษณะโดรน ${g.size} รายการ (ยังไม่ยืนยัน) $span · ${status(f)}"
                    }
                }
                FType.INTERFERENCE -> "พบคลื่นแทรกแซง/รบกวน ช่วง ${dur(f.lastSeen - f.firstSeen)} · ${status(f)}"
                FType.GNSS -> "พบ GNSS ผิดปกติ (${f.title}) ช่วง ${dur(f.lastSeen - f.firstSeen)} · ${status(f)}"
                FType.EAVESDROP -> "พบอุปกรณ์ต้องสงสัย (ดักฟัง/กล้อง) ${g.size} รายการ · ${status(f)}"
                FType.TRACKER -> "พบอุปกรณ์ติดตามอยู่ใกล้ต่อเนื่อง ${g.size} รายการ"
                FType.NEWSIG -> "พบสัญญาณใหม่เข้ามาในพื้นที่ระหว่างตั้งรับ"
                FType.AIRCRAFT -> "พบ${f.title}"
            }
        }
        val alertNow = Findings.list.value.any { it.level == Level.ALERT }
        out += if (alertNow) "ยังมีเหตุระดับเตือนอยู่ · ติดตามต่อเนื่อง" else "ไม่มีความเสียหาย · สถานการณ์ควบคุมได้ · เฝ้าระวังต่อเนื่อง"
        return out
    }

    fun assessAuto(): List<String> {
        val fs = sessionFindings()
        if (fs.isEmpty()) return listOf("ไม่พบภัยคุกคามด้านคลื่นแม่เหล็กไฟฟ้าในช่วงเวลานี้")
        val out = mutableListOf<String>()
        fs.filter { it.type == FType.DRONE }.takeIf { it.isNotEmpty() }?.let { g ->
            out += if (g.any { s -> s.sources.any { it.kind == SrcKind.RID } }) "โดรนมี Remote ID สามารถระบุตัวตนได้"
            else "โดรนไม่มี Remote ID — ยังระบุผู้บังคับไม่ได้"
        }
        fs.firstOrNull { it.type == FType.INTERFERENCE }?.let { f ->
            out += if (f.lastSeen - f.firstSeen < 60_000) "คลื่นรบกวนสั้นเกินกว่าจะสรุปว่าตั้งใจรบกวน" else "คลื่นรบกวนต่อเนื่อง — มีแนวโน้มเป็นการรบกวนโดยเจตนา"
        }
        if (fs.any { it.type == FType.GNSS }) out += "GNSS ผิดปกติ — ควรตรวจพิกัดด้วยวิธีอื่นประกอบ"
        if (fs.any { it.type == FType.EAVESDROP }) out += "อุปกรณ์ต้องสงสัยยังระบุไม่ได้ ควรตรวจซ้ำด้วยเครื่องตรวจเฉพาะ"
        if (fs.any { it.type == FType.TRACKER }) out += "มีอุปกรณ์ติดตามอยู่ใกล้ต่อเนื่อง ควรตรวจสัมภาระ/ยานพาหนะ"
        return out.take(4)
    }

    fun actionsAuto(): List<String> {
        val start = Hub.sessionStart.value
        val out = mutableListOf("เฝ้าระวังด้วย SEEN.JEOC ช่วง ${tf(start).take(5)}–${tf(System.currentTimeMillis()).take(5)} น.")
        val keys = listOf("เปิดโหมดตั้งรับ" to "เปิดโหมดตั้งรับ แจ้งเตือนสัญญาณใหม่", "ทำเครื่องหมาย" to "ทำเครื่องหมายแหล่งสัญญาณที่ตรวจสอบแล้ว",
            "เริ่มตรวจหาดักฟัง" to "เดินตรวจหาอุปกรณ์ดักฟัง/กล้องในพื้นที่", "เฝ้าระวัง" to "เพิ่มเป้าหมายเข้ารายการเฝ้าระวัง",
            "รายงานด่วน" to "ส่งรายงานด่วนถึงผู้บังคับบัญชา")
        val ev = Hub.events.value
        keys.forEach { (k, text) -> if (ev.any { it.title.contains(k) } && out.size < 4) out += text }
        return out
    }

    fun conclusionAuto(): String {
        val fs = sessionFindings()
        val span = dur(System.currentTimeMillis() - Hub.sessionStart.value)
        if (fs.isEmpty()) return "ตลอดการเฝ้าระวัง $span ไม่พบสิ่งผิดปกติด้านคลื่นแม่เหล็กไฟฟ้า เซนเซอร์ทำงานตามปกติ ภาพรวมสถานการณ์อยู่ในระดับปกติ หน่วยยังคงเฝ้าระวังต่อเนื่อง"
        val alerts = fs.filter { it.level == Level.ALERT }
        val pending = fs.filter { it.type == FType.EAVESDROP && !gone(it) }
        val sb = StringBuilder("ตลอดการเฝ้าระวัง $span ตรวจพบสิ่งผิดปกติ ${fs.size} รายการ ระดับเตือน ${alerts.size} รายการ")
        alerts.firstOrNull()?.let { sb.append(" คือ${it.type.th}ที่${if (gone(it)) "ปรากฏในพื้นที่และ${status(it)}แล้ว" else "ยังอยู่ในพื้นที่"}") }
        fs.firstOrNull { it.type == FType.INTERFERENCE }?.let { sb.append(" ส่วนคลื่นรบกวน${if (gone(it)) "เกิดช่วงสั้นและคลี่คลายแล้ว" else "ยังพบอยู่"}") }
        if (pending.isNotEmpty()) sb.append(" ยังเหลืออุปกรณ์ต้องสงสัย ${pending.size} รายการที่อยู่ระหว่างตรวจสอบ")
        val lvl = maxLevel()
        sb.append(" ภาพรวมสถานการณ์อยู่ในระดับ${lvl.th}")
        sb.append(if (Findings.list.value.any { it.level == Level.ALERT }) " และต้องติดตามใกล้ชิด" else "และควบคุมได้")
        sb.append(" หน่วยยังคงเฝ้าระวังต่อเนื่อง")
        return sb.toString()
    }

    /**
     * V7.6 — หนทางการปฏิบัติ (COA) แบบออฟไลน์ ตามหลักนิยม (ระดับประเภท)
     * ใช้ได้ทันทีไม่ต้องมีเน็ต · เน้นตั้งรับ/เฝ้า/รายงาน · ไม่ระบุค่ากวน/ตัดสัญญาณ
     */
    fun coaAuto(): List<String> {
        val fs = sessionFindings()
        val out = mutableListOf<String>()
        val drones = fs.filter { it.type == FType.DRONE }
        val confirmed = drones.any { it.type == FType.DRONE && (it.sources.any { s -> s.kind == SrcKind.RID } || Review.confirmed(it.id)) }
        val soundOnly = drones.isNotEmpty() && !drones.any { d -> d.sources.any { it.kind == SrcKind.WIFI || it.kind == SrcKind.BLE || it.kind == SrcKind.RID } }
        val area = listOf("พื้นที่ชุมชน", "ที่ตั้งหน่วย", "แนวชายแดน").getOrElse(Prefs.areaMode) { "ที่ตั้งหน่วย" }

        when {
            confirmed -> {
                out += "ยืนยันพบโดรนแล้ว — แจ้งผู้บังคับบัญชาและศูนย์ควบคุมทันที ขอการตัดสินใจตามกฎการปะทะ (ROE)"
                out += "ถ้าได้รับอนุมัติตอบโต้: ส่งต่อให้ชุด C-UAS ที่ได้รับอนุญาตดำเนินการ (แอปนี้ไม่กวน/ไม่ตัดสัญญาณ)"
                out += "ระหว่างรอ: หาทิศ/จุดด้วยไกเกอร์+กล้อง EO บันทึกหลักฐาน และกำบัง/กระจายกำลังพลตามความเหมาะสม"
            }
            soundOnly -> {
                out += "ยังเป็นเพียงเสียงคล้ายโดรน (ยังไม่ยืนยัน) — ห้ามสรุปเป็นเหตุจริง ให้ยืนยันด้วยตา/เซนเซอร์อื่นก่อน"
                out += "เพิ่มจุดสังเกต/หมุนหาทิศ และตัดเสียงเครื่องยนต์/เครื่องจักรในพื้นที่ออกก่อน"
            }
            drones.isNotEmpty() -> {
                out += "พบสัญญาณลักษณะโดรน (ยังไม่ยืนยัน) — กดยืนยันเมื่อเห็นตัว/มีหลักฐานพอ แล้วจึงรายงาน"
                out += "เฝ้าติดตามทิศทาง/ความแรง และเตรียมเส้นทางอพยพ/กำบังไว้ล่วงหน้า"
            }
            else -> out += "ยังไม่พบภัยชัดเจน — คงเฝ้าระวังต่อเนื่อง สแกน 10–15 นาที และเปลี่ยนจุด 3 จุด"
        }
        if (fs.any { it.type == FType.INTERFERENCE }) out += "พบคลื่นรบกวน — ตรวจพิกัด/เวลาด้วยวิธีสำรอง และบันทึกช่วงเวลาที่รบกวนไว้เป็นหลักฐาน"
        if (fs.any { it.type == FType.GNSS }) out += "GNSS ผิดปกติ — ใช้แผนที่/เข็มทิศประกอบ อย่าพึ่ง GPS อย่างเดียว"
        if (fs.any { it.type == FType.EAVESDROP }) out += "มีอุปกรณ์ต้องสงสัย (ดักฟัง/กล้อง) — ใช้โหมดตามล่าหาอุปกรณ์เดินตรวจ และตรวจซ้ำด้วยเครื่องเฉพาะ"
        if (area == "พื้นที่ชุมชน") out += "อยู่ในชุมชน — เลี่ยงมาตรการที่กระทบพลเรือน/ฝ่ายเรา เน้นเฝ้า-รายงาน-อพยพ"
        out += "ก่อนเสนอตอบโต้ ตรวจ: ยืนยันตัวเป้า · มีอำนาจอนุมัติ/ROE · ผลกระทบข้างเคียง · ทางเลือกไม่ตอบโต้"
        return out.take(8)
    }

    /** V7.6 — สรุปสถานการณ์แบบ "ปิดบัง" สำหรับส่งให้ AI ออนไลน์ (ไม่มี MAC/พิกัด/ชื่อ/SSID) */
    fun coaBrief(): String {
        val fs = sessionFindings()
        val by = fs.groupBy { it.type }
        val span = dur(System.currentTimeMillis() - Hub.sessionStart.value)
        val area = listOf("พื้นที่ชุมชน", "ที่ตั้งหน่วย", "แนวชายแดน").getOrElse(Prefs.areaMode) { "ที่ตั้งหน่วย" }
        val drones = by[FType.DRONE].orEmpty()
        val confirmed = drones.any { it.sources.any { s -> s.kind == SrcKind.RID } || Review.confirmed(it.id) }
        return buildString {
            appendLine("บริบท: $area · ระยะเฝ้าระวัง $span · ระดับรวม ${maxLevel().th}")
            appendLine("โดรน: ${drones.size} รายการ (ยืนยัน: ${if (confirmed) "มี" else "ยังไม่ยืนยัน"})")
            appendLine("คลื่นรบกวน: ${by[FType.INTERFERENCE].orEmpty().size} · GNSS ผิดปกติ: ${by[FType.GNSS].orEmpty().size}")
            appendLine("ต้องสงสัยดักฟัง/กล้อง: ${by[FType.EAVESDROP].orEmpty().size} · อุปกรณ์ติดตาม: ${by[FType.TRACKER].orEmpty().size}")
            appendLine("อากาศยาน: ${by[FType.AIRCRAFT].orEmpty().size} · สัญญาณใหม่: ${by[FType.NEWSIG].orEmpty().size}")
            append("(ข้อมูลปิดบัง: ไม่มี MAC/พิกัด/ชื่อ/SSID)")
        }
    }

    // ------------------------------------------------------------ รายงานด่วน

    fun quickText(f: Finding?, reporter: String, hideLoc: Boolean, groups: Boolean = Prefs.quickGroups): String {
        val head = "[ด่วน] SEEN.JEOC · ${Prefs.mission}"
        val gl = if (groups) Groups.quickLine().takeIf { it.isNotBlank() }?.let { "\nกลุ่มคลื่น: $it" } ?: "" else ""
        if (f == null) return "$head\n${tf(System.currentTimeMillis()).take(5)} เฝ้าระวังปกติ ไม่พบสิ่งผิดปกติ$gl\nผู้รายงาน: ${reporter.ifBlank { "[ยศ ชื่อ]" }}"
        val what = when (f.type) {
            FType.DRONE -> "พบโดรน 1 ลำ"
            FType.INTERFERENCE -> "พบคลื่นแทรกแซง/รบกวน"
            FType.GNSS -> "พบ GNSS ผิดปกติ"
            FType.EAVESDROP -> "พบอุปกรณ์ต้องสงสัย (${f.title})"
            FType.TRACKER -> "พบอุปกรณ์ติดตามอยู่ใกล้ต่อเนื่อง"
            FType.NEWSIG -> "พบสัญญาณใหม่ในพื้นที่"
            FType.AIRCRAFT -> "พบ${f.title}"
        }
        val where = listOfNotNull(
            f.bearing?.let { "ทิศ %.0f°".format(it) },
            f.range?.let { "ระยะ $it" },
        ).joinToString(" ").let { if (it.isBlank()) f.sub else "$it จากจุดตั้ง" }
        val me = GeoStore.fresh()
        val loc = if (hideLoc) "" else buildString {
            if (f.lat != null && f.lon != null) {
                append("\nพิกัด: %.5f, %.5f (${f.posKind ?: "จุดที่พบ"})".format(f.lat, f.lon))
                Mgrs.of(f.lat, f.lon)?.let { append("\nMGRS: $it") }
            }
            else if (me != null) append("\nพิกัดจุดตั้ง: %.5f, %.5f".format(me.lat, me.lon))
            if (f.macs.isNotEmpty()) append("\nMAC: " + f.macs.distinct().take(3).joinToString(", "))
        }
        val st = if (f.type == FType.DRONE && !gone(f)) "กำลังติดตาม" else status(f)
        return "$head\n${tf(f.firstSeen).take(5)} $what (ระดับ${f.level.th})\n$where$loc\nสถานะ: $st$gl\nผู้รายงาน: ${reporter.ifBlank { "[ยศ ชื่อ]" }}"
    }

    // ------------------------------------------------------------ PDF หน้าเดียว

    private fun paint(size: Float, bold: Boolean = false, color: Int = INK) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun lay(t: String, p: TextPaint, w: Float, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL): StaticLayout =
        StaticLayout.Builder.obtain(t, 0, t.length, p, w.toInt().coerceAtLeast(10)).setAlignment(align).setLineSpacing(1.5f, 1f).build()

    private fun lay1(t: String, p: TextPaint, w: Float): StaticLayout =
        StaticLayout.Builder.obtain(t, 0, t.length, p, w.toInt().coerceAtLeast(10)).setMaxLines(1)
            .setEllipsize(android.text.TextUtils.TruncateAt.END).build()

    private fun Canvas.draw(l: StaticLayout, x: Float, y: Float) { save(); translate(x, y); l.draw(this); restore() }

    private fun fill(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c; style = Paint.Style.FILL }
    private fun stroke(c: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c; style = Paint.Style.STROKE; strokeWidth = w }

    /** ป้ายระดับ: เตือน = แดงทึบ · เฝ้าระวัง = กรอบแดง · ต้องสงสัย = กรอบน้ำเงิน · ปกติ = กรอบฟ้า (พิมพ์ขาวดำยังแยกได้) */
    private fun chip(c: Canvas, l: Level, x: Float, y: Float, size: Float): Float {
        val p = paint(size, true, when (l) { Level.ALERT -> Color.WHITE; Level.WATCH -> RED; Level.SUSPECT -> NAVY; Level.INFO -> ROYAL })
        val w = p.measureText(l.th) + size * 1.2f
        val h = size * 1.55f
        val r = RectF(x, y, x + w, y + h)
        when (l) {
            Level.ALERT -> c.drawRoundRect(r, h / 2, h / 2, fill(RED))
            Level.WATCH -> c.drawRoundRect(r, h / 2, h / 2, stroke(RED, 1.1f))
            Level.SUSPECT -> c.drawRoundRect(r, h / 2, h / 2, stroke(NAVY, 1.1f))
            Level.INFO -> c.drawRoundRect(r, h / 2, h / 2, stroke(ROYAL, 1.1f))
        }
        c.drawText(l.th, x + size * 0.6f, y + h * 0.72f, p)
        return w
    }

    private fun bullets(lines: List<String>) = lines.joinToString("\n") { "•  $it" }

    /** V6.3: หน้ารายละเอียดแยกกลุ่มคลื่น — แต่ละกลุ่มมีหัวข้อของตัวเอง ไม่ปนกัน · คืนเลขหน้าถัดไป */
    private fun detailPages(doc: PdfDocument, o: MissionOpts, firstNo: Int): Int {
        val W = 595f; val H = 842f; val M = 45f; val CW = W - 2 * M; val seg = W / 3
        val sums = Groups.summary(true).filter { it.g in o.groups }
        if (sums.isEmpty()) return firstNo
        val targetIds = Findings.log.value.values.flatMap { it.sigIds }.toSet()
        var no = firstNo
        var pg: PdfDocument.Page? = null
        var cv: Canvas? = null
        var y = 0f
        fun newPage() {
            val cont = pg != null
            pg?.let { doc.finishPage(it) }
            val np = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), no++).create())
            pg = np; val c = np.canvas; cv = c
            c.drawRect(0f, 0f, seg, 5f, fill(RED)); c.drawRect(seg, 0f, 2 * seg, 5f, fill(NAVY)); c.drawRect(2 * seg, 0f, W, 5f, fill(SKY))
            y = 38f
            c.drawText(if (cont) "รายละเอียดแยกกลุ่มคลื่น (ต่อ)" else "รายละเอียดแยกกลุ่มคลื่น", M, y, paint(if (cont) 11f else 14f, true, NAVY))
            y += 8; c.drawRect(M, y, M + 90, y + 1.5f, fill(GOLD)); y += 12
        }
        fun need(h: Float) { if (pg == null || y + h > H - 40) newPage() }
        val hp = paint(8.8f, true, NAVY); val cp = paint(8.8f); val mp = paint(7.8f, color = GREY)

        sums.forEachIndexed { i, gs ->
            need(64f)
            var c = cv!!
            c.drawRoundRect(RectF(M, y, W - M, y + 21), 4f, 4f, fill(TINT))
            c.drawText("${i + 1}) ${gs.g.th} · ${gs.count}", M + 8, y + 14.5f, paint(11f, true, NAVY))
            if (gs.count > 0 && gs.level != Level.INFO) chip(c, gs.level, W - M - 62, y + 4, 8.5f)
            y += 27
            if (gs.count == 0) { c.drawText("ไม่พบ (ตรวจแล้ว)", M + 8, y + 8, paint(9.5f, color = GREY)); y += 20; return@forEachIndexed }
            val fs = gs.findings
            if (fs.isEmpty() || gs.g == RGroup.WIFI || gs.g == RGroup.BLE || gs.g == RGroup.CELL || gs.g == RGroup.UNKNOWN) {
                val nl = lay(gs.note, paint(9f, color = GREY), CW - 16); need(nl.height + 6f); c = cv!!
                c.draw(nl, M + 8, y); y += nl.height + 6
            }
            if (gs.g == RGroup.CAMERA) {
                val hl = lay("หมายเหตุ: " + Groups.CAMERA_HINT, paint(8.5f, color = GOLD), CW - 16); need(hl.height + 6f); c = cv!!
                c.draw(hl, M + 8, y); y += hl.height + 6
            }
            if (fs.isNotEmpty()) {
                val pct = floatArrayOf(0.09f, 0.2f, 0.13f, 0.28f, 0.19f, 0.11f)
                val xs = FloatArray(7).also { a -> a[0] = M; for (k in 0 until 6) a[k + 1] = a[k] + CW * pct[k] }
                fun head() {
                    val c2 = cv!!
                    c2.drawRect(M, y, W - M, y + 16, fill(HAIR))
                    listOf("เวลา", "ชื่อ / ชนิด", "ระดับ", "รายละเอียด", "พิกัด / MAC", "สถานะ").forEachIndexed { k, h -> c2.drawText(h, xs[k] + 4, y + 11.5f, hp) }
                    y += 16
                }
                need(34f); head()
                fs.forEach { f ->
                    val detail = (if (o.hideMac) IncidentReport.scrubPublic(f.sub) else f.sub) + if (f.why.isNotBlank()) "\nเหตุผล: ${f.why}" else ""
                    val posMac = buildString {
                        if (!o.hideLoc && f.lat != null && f.lon != null) {
                            append("%.5f, %.5f".format(f.lat, f.lon))
                            Mgrs.of(f.lat, f.lon)?.let { append("\nMGRS $it") }
                            append("\n(${f.posKind ?: "จุดที่พบ"})")
                        }
                        if (!o.hideMac && f.macs.isNotEmpty()) { if (isNotEmpty()) append("\n"); append(f.macs.distinct().take(3).joinToString("\n")) }
                    }.ifBlank { if (o.hideLoc && o.hideMac) "ซ่อน" else "—" }
                    val cells = listOf(
                        lay(tf(f.firstSeen).take(5), cp, xs[1] - xs[0] - 8),
                        lay(f.title, paint(8.8f, true), xs[2] - xs[1] - 8),
                        null,
                        lay(detail, cp, xs[4] - xs[3] - 8),
                        lay(posMac, mp, xs[5] - xs[4] - 6),
                        lay(status(f), cp, xs[6] - xs[5] - 8),
                    )
                    val rh = maxOf(cells.filterNotNull().maxOf { it.height }.toFloat(), 14f) + 10
                    if (pg == null || y + rh > H - 40) { newPage(); head() }
                    val c2 = cv!!
                    cells.forEachIndexed { k, l -> if (l != null) c2.draw(l, xs[k] + 4, y + 5) }
                    chip(c2, f.level, xs[2] + 4, y + 4, 8f)
                    y += rh
                    c2.drawLine(M, y, W - M, y, stroke(HAIR, 0.7f))
                }
            } else if (gs.devices.isNotEmpty()) {
                val pct = floatArrayOf(0.27f, 0.2f, 0.12f, 0.08f, 0.33f)
                val xs = FloatArray(6).also { a -> a[0] = M; for (k in 0 until 5) a[k + 1] = a[k] + CW * pct[k] }
                fun head() {
                    val c2 = cv!!
                    c2.drawRect(M, y, W - M, y + 16, fill(HAIR))
                    listOf("ชื่อ", "MAC", "ย่าน", "dBm", "ประเภท / เหตุผล").forEachIndexed { k, h -> c2.drawText(h, xs[k] + 4, y + 11.5f, hp) }
                    y += 16
                }
                need(34f); head()
                val cap = if (gs.g.threat) 20 else 5   // V6.4: กลุ่มสภาพแวดล้อมแสดงแค่ 5 อันดับแรก
                if (!gs.g.threat) { need(14f); cv!!.drawText("5 อันดับแรก (แรงสุด)", M + 4, y + 10, paint(8.5f, true, GREY)); y += 13 }
                gs.devices.take(cap).forEach { v ->
                    if (pg == null || y + 14 > H - 40) { newPage(); head() }
                    val c2 = cv!!
                    val sg = v.sig
                    val isT = sg.id in targetIds || SigClass.isTarget(v)
                    val mac = SigClass.mac(sg.id).let { m -> if ((isT && !o.hideMac) || o.bystanderMac) m else "xx:xx:xx:xx:" + m.takeLast(5) }
                    listOf(if (o.bystanderMac) sg.name.ifBlank { sg.cat } else Privacy.name(sg.name, v.cat).ifBlank { sg.cat }, mac, sg.band.th.replace("Bluetooth / BLE", "BLE").replace("Wi-Fi ", ""),
                        "${sg.maxLevel.toInt()}", "${v.cat.th} · ${v.why}").forEachIndexed { k, t ->
                        c2.draw(lay1(t, if (k == 0 && v.level != Level.INFO) paint(8.8f, true, RED) else cp, xs[k + 1] - xs[k] - 6), xs[k] + 4, y + 2)
                    }
                    y += 14
                    c2.drawLine(M, y, W - M, y, stroke(HAIR, 0.6f))
                }
                if (gs.devices.size > cap) {
                    need(14f); cv!!.drawText("… และอีก ${gs.devices.size - cap} รายการ (ดูภาคผนวก / CSV)", M + 4, y + 11, paint(8.5f, color = GREY)); y += 14
                }
            }
            y += 10
        }
        pg?.let { doc.finishPage(it) }
        return no
    }

    // ============================================================ V7.9.2: อินโฟกราฟิก + รายละเอียดจุดที่พบ (จากผลจริง)
    data class InfoRow(val type: String, val ident: String, val year: String, val freq: String, val evid: String, val level: Level)

    // ปีผลิต (โดยประมาณ จากปีเปิดตัวรุ่นที่เผยแพร่ทั่วไป) — ใช้ประกอบเมื่อระบุรุ่นได้
    private val RELEASE_YEARS = listOf(
        "MAVIC 3" to "2021", "MAVIC 2" to "2018", "MAVIC AIR 2" to "2020", "MAVIC AIR" to "2018", "MAVIC PRO" to "2016", "MAVIC" to "2016",
        "MINI 4" to "2023", "MINI 3" to "2022", "MINI 2" to "2020", "MINI SE" to "2021", "MINI" to "2019",
        "AIR 3" to "2023", "AIR 2S" to "2021", "AIR 2" to "2020", "PHANTOM 4" to "2016", "PHANTOM 3" to "2015",
        "AVATA 2" to "2024", "AVATA" to "2022", "NEO" to "2024", "FPV" to "2021", "INSPIRE" to "2016",
        "TELLO" to "2018", "ANAFI" to "2018", "BEBOP" to "2015", "EVO 2" to "2020", "EVO LITE" to "2021", "EVO NANO" to "2021",
        "TYPHOON" to "2015", "SHAHED" to "2021", "ORLAN" to "2016",
        "IPHONE 16" to "2024", "IPHONE 15" to "2023", "IPHONE 14" to "2022", "IPHONE 13" to "2021", "IPHONE 12" to "2020",
        "GALAXY S24" to "2024", "GALAXY S23" to "2023", "GALAXY S22" to "2022", "GALAXY S21" to "2021",
    )

    private fun yearOf(name: String): String {
        val up = name.uppercase()
        return RELEASE_YEARS.firstOrNull { up.contains(it.first) }?.second ?: "—"
    }

    /** รายละเอียดจุดที่พบจากผลจริง: ชนิด · ยี่ห้อ/รุ่น (หรือ MAC) · ปีผลิต · ย่านคลื่น/ความถี่ · ลักษณะ/หลักฐาน */
    private fun infoRows(o: MissionOpts): List<InfoRow> {
        val ever = Hub.seenEver.value
        return sessionFindings().map { f ->
            val sig = f.sigIds.firstNotNullOfOrNull { ever[it] }
            val type = when (f.type) {
                FType.DRONE -> "โดรน / รีโมต"; FType.EAVESDROP -> "กล้อง / ดักฟัง"; FType.TRACKER -> "อุปกรณ์ติดตาม"
                FType.INTERFERENCE -> "คลื่นรบกวน"; FType.GNSS -> "GNSS ผิดปกติ"; FType.AIRCRAFT -> "อากาศยาน"; FType.NEWSIG -> "สัญญาณใหม่"
            }
            val model = ModelDb.match(sig?.name ?: f.title)
            val nm = sig?.name?.takeIf { it.isNotBlank() && it != "(ซ่อนชื่อ)" }
            val ident = when {
                model != null -> model.name
                nm != null -> (sig?.vendor?.let { "$it " } ?: "") + nm
                sig != null -> {
                    val m = SigClass.mac(sig.id)
                    "MAC " + (if (o.hideMac) "xx:xx:xx:" + m.takeLast(5) else m)
                }
                else -> f.title
            }
            val year = yearOf(model?.name ?: nm ?: f.title)
            val fmhz = sig?.freqMHz
            val freq = when {
                model != null -> model.bands
                fmhz != null -> "%.0f MHz (%s)".format(fmhz, sig!!.band.th.replace("Wi-Fi ", "").replace("Bluetooth / BLE", "BLE"))
                sig != null -> sig.band.th
                else -> "—"
            }
            val evid = f.sub.ifBlank { f.why }.ifBlank { "—" }
            InfoRow(type, ident, year, freq, evid, f.level)
        }
    }

    private fun consColor(con: String) = when {
        con.startsWith("GPS") -> SKY; con.startsWith("GLO") -> RED; con.startsWith("Gal") -> Color.rgb(70, 190, 130)
        con.startsWith("Bei") -> GOLD; con.startsWith("QZ") -> Color.rgb(57, 200, 210); else -> GREY
    }

    /** ผังดาวเทียม GNSS แบบโพลาร์ (กลาง=เหนือศีรษะ, ขอบ=ขอบฟ้า, ทิศจากเหนือ) */
    private fun satSkyPlot(c: Canvas, cx: Float, cy: Float, R: Float, sats: List<Sat>) {
        c.drawCircle(cx, cy, R, fill(Color.rgb(248, 250, 253)))
        listOf(1f, 0.66f, 0.33f).forEach { k -> c.drawCircle(cx, cy, R * k, stroke(LINE, 1f)) }
        c.drawLine(cx - R, cy, cx + R, cy, stroke(HAIR, 0.8f)); c.drawLine(cx, cy - R, cx, cy + R, stroke(HAIR, 0.8f))
        val lp = paint(8.5f, color = GREY)
        c.drawText("N", cx - 3, cy - R - 3, lp); c.drawText("S", cx - 3, cy + R + 10, lp)
        c.drawText("E", cx + R + 3, cy + 3, lp); c.drawText("W", cx - R - 11, cy + 3, lp)
        sats.forEach { s ->
            val r = R * ((90f - s.el.coerceIn(0f, 90f)) / 90f)
            val a = Math.toRadians(s.az.toDouble())
            val x = (cx + r * Math.sin(a)).toFloat(); val y = (cy - r * Math.cos(a)).toFloat()
            val rad = 2.5f + (s.cn0.coerceIn(10f, 45f) - 10f) / 35f * 3.5f
            val col = consColor(s.constellation)
            if (s.used) { c.drawCircle(x, y, rad + 2.5f, stroke(col, 1.6f)); c.drawCircle(x, y, rad, fill(col)) } else c.drawCircle(x, y, rad, fill(col))
        }
    }

    private fun fillA(c: Int, a: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c; alpha = a; style = Paint.Style.FILL }
    private fun lvlInt(l: Level) = when (l) { Level.ALERT -> RED; Level.WATCH -> Color.rgb(224, 122, 80); Level.SUSPECT -> NAVY; Level.INFO -> SKY }
    private fun rgInt(g: RGroup) = when (g) {
        RGroup.DRONE -> Color.rgb(229, 77, 87); RGroup.JAM -> Color.rgb(255, 138, 143); RGroup.TRACKER -> GOLD
        RGroup.CAMERA -> Color.rgb(224, 122, 80); RGroup.PHONE -> SKY; RGroup.WIFI -> Color.rgb(57, 200, 210)
        RGroup.BLE -> Color.rgb(140, 110, 220); RGroup.WATCH -> Color.rgb(90, 200, 150); RGroup.CELL -> GREY
        RGroup.AIR -> Color.rgb(70, 190, 130); RGroup.UNKNOWN -> GREY
    }

    /** วาดอินโฟกราฟิกภาพรวมลงในกรอบที่กำหนด: ป้ายสถานะพื้นที่ · แท่งภัย · เรดาร์ย่อ */
    private fun drawInfographic(c: Canvas, x: Float, y: Float, w: Float, h: Float, sums: List<GroupSum>, lvl: Level) {
        c.drawRoundRect(RectF(x, y, x + w, y + h), 9f, 9f, fill(Color.rgb(248, 250, 253)))
        c.drawRoundRect(RectF(x, y, x + w, y + h), 9f, 9f, stroke(LINE, 1f))
        val pad = 14f
        val ac = lvlInt(lvl)
        val bw = w * 0.24f
        c.drawRoundRect(RectF(x + pad, y + pad, x + bw, y + h - pad), 8f, 8f, fillA(ac, 26))
        c.drawRoundRect(RectF(x + pad, y + pad, x + bw, y + h - pad), 8f, 8f, stroke(ac, 1.2f))
        c.drawText("สถานะพื้นที่", x + pad + 12, y + pad + 20, paint(9f, color = GREY))
        c.drawText(lvl.th, x + pad + 12, y + pad + 48, paint(22f, true, ac))
        val tot = sums.sumOf { it.count }
        c.drawText("$tot", x + pad + 12, y + h - 32, paint(24f, true, INK))
        c.drawText("สัญญาณที่พบ", x + pad + 12, y + h - 16, paint(9f, color = GREY))
        // แท่งภัยที่ต้องดู
        val mx = x + bw + 18; val mw = w * 0.42f
        c.drawText("ภัยที่ต้องดู", mx, y + pad + 12, paint(10f, true, RED))
        var by = y + pad + 26
        val rowh = ((h - pad * 2 - 30) / 4f).coerceIn(18f, 34f)
        listOf(RGroup.DRONE, RGroup.JAM, RGroup.TRACKER, RGroup.CAMERA).forEach { g ->
            val gs = sums.firstOrNull { it.g == g }
            val cnt = gs?.count ?: 0; val gl = gs?.level ?: Level.INFO
            c.drawText(g.short, mx, by + 10, paint(9f, color = INK))
            val bx = mx + 62; val bwid = (mw - 62).coerceAtLeast(30f)
            c.drawRoundRect(RectF(bx, by + 1, bx + bwid, by + 11), 5f, 5f, fill(HAIR))
            val fr = if (cnt > 0) (cnt / 6f).coerceIn(0.08f, 1f) else 0f
            if (fr > 0) c.drawRoundRect(RectF(bx, by + 1, bx + bwid * fr, by + 11), 5f, 5f, fill(lvlInt(gl)))
            c.drawText("$cnt", bx + bwid + 6, by + 10, paint(9f, true, INK))
            by += rowh
        }
        // เรดาร์ย่อ
        val rx = mx + mw + 18; val rw = (x + w - pad - rx).coerceAtLeast(60f)
        val cx = rx + rw / 2; val cy = y + h / 2; val R = (minOf(rw, h - pad * 2) / 2).coerceAtLeast(20f)
        listOf(1f, 0.62f, 0.3f).forEach { k -> c.drawCircle(cx, cy, R * k, stroke(if (k == 1f) LINE else HAIR, 1f)) }
        val cats = RGroup.entries
        cats.forEach { g -> val a = Math.toRadians(-90.0 + cats.indexOf(g) * 360.0 / cats.size); c.drawLine(cx, cy, (cx + Math.cos(a) * R).toFloat(), (cy + Math.sin(a) * R).toFloat(), stroke(HAIR, 0.6f)) }
        sums.filter { it.count > 0 }.forEach { gs ->
            val a = Math.toRadians(-90.0 + cats.indexOf(gs.g) * 360.0 / cats.size)
            val fr = 0.35 + 0.55 * (1.0 - gs.level.rank / 3.0)
            c.drawCircle((cx + Math.cos(a) * R * fr).toFloat(), (cy + Math.sin(a) * R * fr).toFloat(), if (gs.level != Level.INFO) 4.2f else 3f, fill(if (gs.level != Level.INFO) lvlInt(gs.level) else rgInt(gs.g)))
        }
        c.drawCircle(cx, cy, 3f, fill(SKY))
        val cap = "สนามคลื่นรอบจุด"
        c.drawText(cap, cx - paint(8f).measureText(cap) / 2, cy + R + 12, paint(8f, color = GREY))
    }

    /** หน้าอินโฟกราฟิกภาพรวม (แนวตั้ง/แนวนอน) + สรุปประมวลผล + รายละเอียดจุดที่พบจากผลจริง · คืนเลขหน้าถัดไป */
    private fun infoPage(doc: PdfDocument, no: Int, land: Boolean, o: MissionOpts, bluf: List<String>): Int {
        val W = if (land) 842f else 595f; val H = if (land) 595f else 842f; val M = 42f; val CW = W - 2 * M
        val p = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), no).create())
        val c = p.canvas; val seg = W / 3
        c.drawRect(0f, 0f, seg, 6f, fill(RED)); c.drawRect(seg, 0f, 2 * seg, 6f, fill(NAVY)); c.drawRect(2 * seg, 0f, W, 6f, fill(SKY))
        var y = 40f
        c.drawText("ภาพรวมสนามคลื่น (อินโฟกราฟิก)" + if (land) " — แนวนอน" else " — แนวตั้ง", M, y, paint(15f, true, NAVY)); y += 11
        c.drawText("ประมวลจากผลตรวจจริง · สถานะพื้นที่ · ภัยที่ต้องดู · สนามคลื่นรอบจุด", M, y, paint(9f, color = GREY)); y += 14
        val sums = Groups.summary(true); val lvl = maxLevel()
        val ih = if (land) 215f else 185f
        drawInfographic(c, M, y, CW, ih, sums, lvl); y += ih + 14
        val bl = lay(bullets(bluf.filter { it.isNotBlank() }.ifEmpty { blufAuto() }), paint(10.5f), CW - 24)
        c.drawRoundRect(RectF(M, y, W - M, y + bl.height + 32f), 7f, 7f, stroke(INK, 1.1f))
        c.drawText("สรุปประมวลผลการปฏิบัติ", M + 12, y + 17, paint(10.5f, true)); c.draw(bl, M + 12, y + 25); y += bl.height + 32f + 12
        // รายละเอียดจุดที่พบ (จากผลจริง) — ชนิด · ยี่ห้อ/รุ่น หรือ MAC · ปีผลิต · ย่านคลื่น · ลักษณะ/หลักฐาน
        c.drawText("รายละเอียดจุดที่พบ (จากผลตรวจจริง)", M, y + 11, paint(11f, true)); y += 18
        val rows = infoRows(o)
        val pct = floatArrayOf(0.15f, 0.24f, 0.08f, 0.20f, 0.23f)
        val xs = FloatArray(6).also { a -> a[0] = M; for (i in 0 until 5) a[i + 1] = a[i] + CW * pct[i] }
        val hp = paint(9f, true, NAVY); c.drawRect(M, y, W - M, y + 17, fill(TINT))
        listOf("ชนิด", "ยี่ห้อ / รุ่น (หรือ MAC)", "ปีผลิต", "ย่านคลื่น / ความถี่", "ลักษณะ / หลักฐาน", "ระดับ").forEachIndexed { i, hh -> c.drawText(hh, xs[i] + 5, y + 12, hp) }
        y += 17
        if (rows.isEmpty()) { c.drawText("ไม่พบสิ่งผิดปกติระหว่างการเฝ้าระวัง — พื้นที่ปกติ", M + 5, y + 12, paint(9f, color = GREY)); y += 16 }
        rows.forEach { r ->
            if (y + 16 > H - 38) return@forEach
            c.draw(lay1(r.type, paint(8.6f, r.level != Level.INFO, if (r.level != Level.INFO) RED else INK), xs[1] - xs[0] - 8), xs[0] + 5, y + 1)
            c.draw(lay1(r.ident, paint(8.6f), xs[2] - xs[1] - 8), xs[1] + 5, y + 1)
            c.drawText(r.year, xs[2] + 5, y + 11, paint(8.6f, color = GREY))
            c.draw(lay1(r.freq, paint(8.6f), xs[4] - xs[3] - 8), xs[3] + 5, y + 1)
            c.draw(lay1(r.evid, paint(8.4f, color = GREY), xs[5] - xs[4] - 8), xs[4] + 5, y + 1)
            chip(c, r.level, xs[5] + 5, y + 1, 7.5f)
            y += 16; c.drawLine(M, y, W - M, y, stroke(HAIR, 0.6f))
        }
        // ผังดาวเทียม GNSS (เมื่อสแกนเจอดาวเทียมที่มีตำแหน่ง)
        val sats = Hub.sats.value.filter { it.el > 0f || it.az != 0f }
        if (sats.isNotEmpty() && y + 180 < H - 30) {
            y += 12
            c.drawText("ผังดาวเทียม GNSS (ขณะสแกน) · ใช้คำนวณ ${sats.count { it.used }} จาก ${sats.size} ดวง", M, y + 11, paint(11f, true)); y += 18
            val R = 70f; val cx = M + R + 6; val cy = y + R
            satSkyPlot(c, cx, cy, R, sats)
            var ly = y + 8
            listOf("GPS" to SKY, "GLONASS" to RED, "Galileo" to Color.rgb(70, 190, 130), "BeiDou" to GOLD).forEach { (nm, col) ->
                c.drawCircle(cx + R + 30, ly - 3f, 4f, fill(col)); c.drawText(nm, cx + R + 40, ly, paint(9f, color = INK)); ly += 15
            }
            c.drawText("● วงใน = ใช้ในการ fix", cx + R + 30, ly + 2, paint(8.5f, color = GREY))
            c.drawText("กลาง=เหนือศีรษะ · ขอบ=ขอบฟ้า", cx + R + 30, ly + 16, paint(8.5f, color = GREY))
            y += R * 2 + 12
        }
        doc.finishPage(p); return no + 1
    }

    fun buildPdf(
        ctx: Context, o: MissionOpts, reporter: String, place: String, mission: String,
        bluf: List<String>, assess: List<String>, actions: List<String>, conclusion: String,
        coa: List<String> = emptyList(),
    ): File {
        val W = 595f; val H = 842f; val M = 45f; val CW = W - 2 * M
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), 1).create())
        val c = page.canvas
        val now = System.currentTimeMillis()
        val start = Hub.sessionStart.value
        val fs = sessionFindings()
        val year = Calendar.getInstance().get(Calendar.YEAR) + 543

        // แถบสีธงด้านบน
        val seg = W / 3
        c.drawRect(0f, 0f, seg, 7.5f, fill(RED)); c.drawRect(seg, 0f, 2 * seg, 7.5f, fill(NAVY)); c.drawRect(2 * seg, 0f, W, 7.5f, fill(SKY))

        var y = 34f
        // บรรทัดบน: หน่วย · ชั้นความลับ · เลขที่
        val small = paint(9f, color = GREY)
        c.drawText(Prefs.unit.ifBlank { "[หน่วย]" }, M, y, small)
        val no = "เลขที่ ……… / $year"
        c.drawText(no, W - M - small.measureText(no), y, small)
        Prefs.classification.takeIf { it.isNotBlank() }?.let { cls ->
            val cp = paint(9.5f, true, RED)
            val w = cp.measureText(cls) + 22
            val r = RectF(W / 2 - w / 2, y - 11, W / 2 + w / 2, y + 4)
            c.drawRoundRect(r, 3f, 3f, stroke(RED, 1.1f))
            c.drawText(cls, W / 2 - cp.measureText(cls) / 2, y, cp)
        }
        y += 14
        val h1 = lay("รายงานสรุปสถานการณ์ด้านคลื่นแม่เหล็กไฟฟ้า", paint(17f, true, NAVY), CW)
        c.draw(h1, M, y); y += h1.height + 2
        val meta = lay(
            "$mission · ${IncidentReport.thaiDate(start)} · ${tf(start).take(5)}–${tf(now).take(5)} น. · พื้นที่ ${place.ifBlank { "[ชื่อพื้นที่]" }} · ผู้รายงาน ${reporter.ifBlank { "[ยศ ชื่อ]" }}",
            paint(9.5f, color = GREY), CW,
        )
        c.draw(meta, M, y); y += meta.height + 2
        // V6.4: บริบทพื้นที่ + พิกัด MGRS + เตือนเมื่อสแกนสั้น
        run {
            val me = GeoStore.fresh() ?: GeoStore.me.value
            val mg = me?.let { Mgrs.of(it.lat, it.lon) }
            val n = Hub.seenEver.value.size
            val mins = ((now - start) / 60_000).toInt()
            val mode = listOf("พื้นที่ชุมชน", "ที่ตั้งหน่วย", "แนวชายแดน").getOrElse(Prefs.areaMode) { "ที่ตั้งหน่วย" }
            val ctxLine = "บริบท: $mode · พบอุปกรณ์/สัญญาณ $n รายการใน ${if (mins < 1) "ไม่ถึง 1" else "$mins"} นาที" +
                (if (mg != null && !o.hideLoc) " · จุดตั้ง MGRS $mg" else "")
            val cl = lay(ctxLine, paint(9f, color = GREY), CW); c.draw(cl, M, y); y += cl.height + 1
            if (now - start < 5 * 60_000) {
                val wl = lay("หมายเหตุ: ระยะเวลาสแกนสั้น (ไม่ถึง 5 นาที) — ผลอาจยังไม่ครบ ควรสแกน 10–15 นาทีและเปลี่ยนจุด 3 จุด", paint(9f, true, RED), CW)
                c.draw(wl, M, y); y += wl.height + 1
            }
        }
        y += 3
        c.drawRect(M, y, M + 90, y + 1.5f, fill(GOLD)); y += 11

        // ---------- สรุปสั้น (BLUF) ----------
        val lvl = maxLevel()
        val badgeW = 78f
        val bl = lay(bullets(bluf.filter { it.isNotBlank() }.ifEmpty { blufAuto() }), paint(10.5f), CW - badgeW - 30)
        val boxH = maxOf(bl.height + 30f, 62f)
        c.drawRoundRect(RectF(M, y, W - M, y + boxH), 7f, 7f, stroke(INK, 1.2f))
        c.drawText("สถานการณ์", M + 12, y + 18, paint(8.5f, color = GREY))
        chip(c, lvl, M + 12, y + 24, 12f)
        c.drawText("สรุปประมวลผลการปฏิบัติ", M + badgeW + 14, y + 16, paint(10f, true))
        c.draw(bl, M + badgeW + 14, y + 22)
        y += boxH + 10

        // ---------- ตัวเลขสำคัญ ----------
        if (o.numbers) {
            val span = now - start
            val nums = listOf(
                "%d:%02d ชม.".format(span / 3_600_000, (span / 60_000) % 60) to "เวลาเฝ้าระวัง",
                "${fs.size}" to "สิ่งผิดปกติที่พบ",
                "${fs.count { it.level == Level.ALERT }}" to "ระดับ “เตือน”",
                "${sensorsOn()}/5" to "เซนเซอร์ทำงาน",
            )
            val gap = 8f; val bw = (CW - 3 * gap) / 4
            nums.forEachIndexed { i, (v, l) ->
                val x = M + i * (bw + gap)
                c.drawRoundRect(RectF(x, y, x + bw, y + 44), 6f, 6f, stroke(LINE, 1f))
                c.drawText(v, x + 9, y + 21, paint(15f, true, if (i == 2 && fs.any { it.level == Level.ALERT }) RED else INK))
                c.drawText(l, x + 9, y + 36, paint(9f, color = GREY))
            }
            y += 44 + 12
        }

        // ---------- วัดความสูงส่วนท้ายก่อน เพื่อให้ตารางพอดีหน้าเดียว ----------
        var secNo = 1
        val colGap = 14f
        val both = o.assess && o.actions
        val colW = if (both) (CW - colGap) / 2 else CW
        val bodyP = paint(10f)
        val aL = if (o.assess) lay(bullets(assess.filter { it.isNotBlank() }.ifEmpty { listOf("—") }), bodyP, colW - 4) else null
        val pL = if (o.actions) lay(bullets(actions.filter { it.isNotBlank() }.ifEmpty { listOf("—") }), bodyP, colW - 4) else null
        val colsH = if (aL != null || pL != null) maxOf(aL?.height ?: 0, pL?.height ?: 0) + 22f + 12 else 0f
        val cL = if (o.conclusion) lay(conclusion.ifBlank { conclusionAuto() }, paint(10.5f), CW - 24) else null
        val concH = if (cL != null) cL.height + 40f + 10 else 0f
        val footH = 50f
        val limit = H - 30f - footH - colsH - concH

        // ---------- V6.3: ตารางสรุปตามกลุ่มคลื่น (รายละเอียดแยกกลุ่มอยู่หน้าถัดไป) ----------
        if (o.table) {
            c.drawText("${secNo++}. สรุปตามกลุ่มคลื่น", M, y + 11, paint(11f, true))
            if (o.details) { val hint = "รายละเอียดแยกกลุ่มอยู่หน้าถัดไป"; val hp0 = paint(8.5f, color = GREY); c.drawText(hint, W - M - hp0.measureText(hint), y + 11, hp0) }
            y += 18
            val sums = Groups.summary(true)
            val pct = floatArrayOf(0.27f, 0.09f, 0.15f, 0.49f)
            val xs = FloatArray(5).also { a -> a[0] = M; for (i in 0 until 4) a[i + 1] = a[i] + CW * pct[i] }
            val hp = paint(9.5f, true, NAVY); val cp = paint(9.5f); val np = paint(8.8f, color = GREY)
            val headH = 19f
            val top = y
            c.drawRect(M, y, W - M, y + headH, fill(TINT))
            listOf("กลุ่มคลื่น", "จำนวน", "ระดับสูงสุด", "หมายเหตุ").forEachIndexed { i, h -> c.drawText(h, xs[i] + 6, y + 13.5f, hp) }
            y += headH
            val rowH = ((limit - y - 8) / (sums.size + 2)).coerceIn(14f, 19f)
            sums.forEachIndexed { i, gs ->
                if (i == 0 || gs.g.threat != sums[i - 1].g.threat) {
                    c.drawRect(M, y, W - M, y + rowH * 0.85f, fill(if (gs.g.threat) Color.rgb(253, 236, 238) else TINT))
                    c.drawText(if (gs.g.threat) "ภัยที่ต้องดู" else "สภาพแวดล้อมคลื่น (ข้อมูลประกอบ)", M + 6, y + rowH * 0.62f, paint(8.8f, true, if (gs.g.threat) RED else NAVY))
                    y += rowH * 0.85f
                }
                val has = gs.count > 0
                val nameP = paint(9.5f, gs.g.threat && has, if (has) INK else GREY)
                c.draw(lay1(gs.g.th, nameP, xs[1] - xs[0] - 10), xs[0] + 6, y + (rowH - 13) / 2)
                c.drawText(if (has) "${gs.count}" else "0", xs[1] + 6, y + rowH / 2 + 4, if (has) paint(9.5f, true) else np)
                if (has && gs.level != Level.INFO) chip(c, gs.level, xs[2] + 6, y + (rowH - 13) / 2, 8.5f)
                else c.drawText(if (has) "ปกติ" else "ไม่พบ", xs[2] + 6, y + rowH / 2 + 4, np)
                val note = gs.note + if (has && gs.g !in o.groups) " · ไม่แสดงรายละเอียด" else ""
                c.draw(lay1(note, if (has) cp else np, xs[4] - xs[3] - 10), xs[3] + 6, y + (rowH - 13) / 2)
                y += rowH
                if (i < sums.size - 1) c.drawLine(M, y, W - M, y, stroke(HAIR, 0.8f))
            }
            c.drawRoundRect(RectF(M, top, W - M, y), 6f, 6f, stroke(LINE, 1f))
            y += 12
        }

        // ---------- การประเมิน / การปฏิบัติ ----------
        if (aL != null || pL != null) {
            var x = M
            if (aL != null) {
                c.drawText("${secNo++}. การประเมิน", x, y + 11, paint(11f, true)); c.draw(aL, x, y + 20)
                x += colW + colGap
            }
            if (pL != null) {
                c.drawText("${secNo++}. การปฏิบัติที่ดำเนินการแล้ว", x, y + 11, paint(11f, true)); c.draw(pL, x, y + 20)
            }
            y += colsH
        }

        // ---------- สรุป ----------
        if (cL != null) {
            val h = cL.height + 40f
            c.drawRoundRect(RectF(M, y, W - M, y + h), 7f, 7f, fill(TINT))
            c.drawRoundRect(RectF(M, y, W - M, y + h), 7f, 7f, stroke(LINE, 1f))
            c.drawText("${secNo++}. สรุป", M + 12, y + 18, paint(11f, true))
            c.draw(cL, M + 12, y + 26)
            y += h + 10
        }

        // ---------- ท้ายหน้า ----------
        val fy = H - 30f - footH + 8
        c.drawLine(M, fy, W - M, fy, stroke(LINE, 1f))
        val note = lay(
            "จัดทำจากข้อมูลแอป SEEN.JEOC ${BuildConfig.VERSION_NAME} (รับสัญญาณอย่างเดียว)" +
                (if (o.hideLoc) " · ซ่อนพิกัด" else " · พิกัดระบุที่มา (Remote ID = พิกัดจริง · อื่นๆ = ประมาณ/จุดที่พบ)") +
                (if (o.bystanderMac) " · มี MAC บุคคลทั่วไป — ใช้ภายในหน่วยเท่านั้น" else " · MAC บุคคลทั่วไปถูกปิดบัง") +
                " · รายการที่ \"ยังไม่ยืนยัน\" ต้องยืนยันก่อนสรุปเป็นเหตุจริง",
            paint(8.5f, color = GREY), CW - 175,
        )
        c.draw(note, M, fy + 8)
        val sx = W - M - 150
        c.drawLine(sx, fy + 26, W - M, fy + 26, stroke(GREY, 0.8f).apply { pathEffect = DashPathEffect(floatArrayOf(1.5f, 2f), 0f) })
        val sig = "(${reporter.ifBlank { "ยศ ชื่อ" }}) ผู้รายงาน"
        val sp = paint(9.5f)
        c.drawText(sig, sx + 75 - sp.measureText(sig) / 2, fy + 40, sp)
        doc.finishPage(page)

        var pageNo = 2
        // ---------- V7.6: หนทางการปฏิบัติ (COA) — หน้าแยก ----------
        val coaList = coa.filter { it.isNotBlank() }.ifEmpty { if (o.coa) coaAuto() else emptyList() }
        if (o.coa && coaList.isNotEmpty()) {
            val p2 = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), pageNo++).create())
            val c2 = p2.canvas
            c2.drawRect(0f, 0f, seg, 5f, fill(RED)); c2.drawRect(seg, 0f, 2 * seg, 5f, fill(NAVY)); c2.drawRect(2 * seg, 0f, W, 5f, fill(SKY))
            var yy = 40f
            c2.drawText("หนทางการปฏิบัติ (ข้อเสนอ)", M, yy, paint(15f, true, NAVY)); yy += 16
            val warn = lay("ข้อเสนอระดับหลักนิยมเพื่อประกอบการตัดสินใจของผู้บังคับบัญชา · แอปรับสัญญาณอย่างเดียว ไม่กวน/ไม่ตัดสัญญาณ · การตอบโต้จริงเป็นของชุด C-UAS ที่ได้รับอนุมัติภายใต้ ROE", paint(9f, color = GREY), CW)
            c2.draw(warn, M, yy); yy += warn.height + 8
            c2.drawRect(M, yy, M + 90, yy + 1.5f, fill(GOLD)); yy += 10
            val body = lay(bullets(coaList), paint(11f), CW)
            c2.draw(body, M, yy); yy += body.height + 14
            val chk = lay(bullets(listOf("ยืนยันตัวเป้า (positive ID)", "มีอำนาจอนุมัติ / กฎการปะทะ (ROE)", "ประเมินผลกระทบข้างเคียง", "พิจารณาทางเลือก “ไม่ตอบโต้”")), paint(10.5f), CW - 24)
            c2.drawRoundRect(RectF(M, yy, W - M, yy + chk.height + 36), 7f, 7f, stroke(LINE, 1f))
            c2.drawText("ก่อนเสนอตอบโต้ — ตรวจ 4 ข้อ", M + 12, yy + 18, paint(11f, true))
            c2.draw(chk, M + 12, yy + 26)
            doc.finishPage(p2)
        }
        // V7.9.2: หน้าอินโฟกราฟิกภาพรวม (แนวตั้ง + แนวนอน) + รายละเอียดจุดที่พบจากผลจริง
        if (o.infographic) pageNo = infoPage(doc, pageNo, false, o, bluf)
        if (o.landscape) pageNo = infoPage(doc, pageNo, true, o, bluf)
        if (o.details) pageNo = detailPages(doc, o, pageNo)

        // ---------- ภาคผนวก: สิ่งที่เจอทั้งหมด (V6.1) ----------
        if (o.appendix) {
            val targetIds = Findings.log.value.values.flatMap { it.sigIds }.toSet()
            val reg = GeoStore.registry.value
            val all = Hub.seenEver.value.values.map { SigClass.of(it, reg, emptyList()) }
                .filter { Groups.of(it) in o.groups }
                .sortedWith(compareBy<SigView> { Groups.of(it).ordinal }.thenBy { it.cat.ordinal }.thenByDescending { it.sig.maxLevel })
            val cap = 400
            val rows = all.take(cap)
            val pct = floatArrayOf(0.15f, 0.21f, 0.19f, 0.11f, 0.07f, 0.12f, 0.15f)
            val xs = FloatArray(8).also { a -> a[0] = M; for (i in 0 until 7) a[i + 1] = a[i] + CW * pct[i] }
            val head = listOf("ประเภท", "ชื่อ", "MAC", "ย่าน", "dBm", "พบ (แรก–ล่าสุด)", "พิกัดจุดที่พบ")
            val cp = paint(8f); val hp = paint(8.5f, true, NAVY)
            var pg: PdfDocument.Page? = null
            var cv: Canvas? = null
            var yy = 0f
            fun newPage(first: Boolean) {
                pg?.let { doc.finishPage(it) }
                val np = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), pageNo++).create())
                pg = np; val c2 = np.canvas; cv = c2
                c2.drawRect(0f, 0f, seg, 5f, fill(RED)); c2.drawRect(seg, 0f, 2 * seg, 5f, fill(NAVY)); c2.drawRect(2 * seg, 0f, W, 5f, fill(SKY))
                yy = 36f
                if (first) {
                    c2.drawText("ภาคผนวก: สิ่งที่เจอทั้งหมด (${all.size} รายการ)", M, yy, paint(13f, true, NAVY)); yy += 14
                    c2.drawText(
                        (if (all.size > cap) "แสดง $cap รายการแรก — ฉบับเต็มดูไฟล์ CSV" else "แยกตามกลุ่มคลื่น แล้วเรียงตามความแรงสูงสุด") +
                            " · เฉพาะกลุ่มที่เลือก",
                        M, yy, paint(8.5f, color = GREY),
                    ); yy += 10
                } else { c2.drawText("ภาคผนวก: สิ่งที่เจอทั้งหมด (ต่อ)", M, yy, paint(10f, true, NAVY)); yy += 8 }
                c2.drawRect(M, yy, W - M, yy + 16, fill(TINT))
                head.forEachIndexed { i, h -> c2.drawText(h, xs[i] + 4, yy + 11.5f, hp) }
                yy += 16
            }
            newPage(true)
            var lastG: RGroup? = null
            rows.forEach { v ->
                val g = Groups.of(v)
                if (g != lastG) {
                    if (yy + 32 > H - 36) newPage(false)
                    val c3 = cv!!
                    val n = all.count { Groups.of(it) == g }
                    c3.drawRect(M, yy + 2, W - M, yy + 16, fill(HAIR))
                    c3.drawText("▸ ${g.th} · $n", M + 4, yy + 13, paint(8.8f, true, NAVY))
                    yy += 17; lastG = g
                }
                if (yy + 14 > H - 36) newPage(false)
                val c2 = cv!!
                val s = v.sig
                val isT = s.id in targetIds || SigClass.isTarget(v)
                val mac = SigClass.mac(s.id).let { m -> if ((isT && !o.hideMac) || o.bystanderMac) m else "xx:xx:xx:xx:" + m.takeLast(5) }
                val p0 = GeoStore.samplesOf(s.id).firstOrNull()
                val pos = if (o.hideLoc || p0 == null) (if (o.hideLoc) "ซ่อน" else "—") else "%.5f, %.5f".format(p0.lat, p0.lon)
                val cells = listOf(
                    v.cat.th, (if (o.bystanderMac || isT) s.name else Privacy.name(s.name, v.cat)).ifBlank { s.cat }, mac, s.band.th.replace("Bluetooth / BLE", "BLE").replace("Wi-Fi ", ""),
                    "${s.maxLevel.toInt()}", "${tf(s.firstSeen).take(5)}–${tf(s.seen).take(5)}", pos,
                )
                cells.forEachIndexed { i, txt ->
                    val pp = if (i == 0 && v.level != Level.INFO) paint(8f, true, RED) else cp
                    c2.draw(lay1(txt, pp, xs[i + 1] - xs[i] - 6), xs[i] + 4, yy + 2)
                }
                yy += 14
                c2.drawLine(M, yy, W - M, yy, stroke(HAIR, 0.6f))
            }
            pg?.let { doc.finishPage(it) }
        }

        // ---------- ภาคผนวก: บทสนทนาแปลภาษา ----------
        val lines = Conv.lines.value
        if (o.conv && lines.isNotEmpty()) {
            val p2 = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), pageNo++).create())
            val c2 = p2.canvas
            var yy = 44f
            c2.drawText("ภาคผนวก: บทสนทนาแปลภาษา", M, yy, paint(14f, true, NAVY)); yy += 18
            for (l in lines) {
                val who = if (l.top) "คู่สนทนา (${langName(Conv.topLang.value)})" else "เจ้าหน้าที่"
                val t = lay("${tf(l.t)}  $who: ${l.text}\n      → ${l.translated ?: ""}", paint(9.5f), CW)
                if (yy + t.height > H - 40) break
                c2.draw(t, M, yy); yy += t.height + 6
            }
            doc.finishPage(p2)
        }

        val f = File(IncidentReport.dir(ctx), "SEEN_JEOC_summary_${java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(now)}.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        Hub.addEvent(Sev.INFO, "สร้างรายงานสรุปภารกิจ", f.name)
        return f
    }
}
