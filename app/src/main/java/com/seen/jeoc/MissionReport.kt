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
    val conv: Boolean = false,
    /** ซ่อนพิกัด lat/lon (V6.1 ค่าเริ่มต้น: ใส่พิกัด) */
    val hideLoc: Boolean = false,
    /** ซ่อน MAC ของเป้าหมาย/อุปกรณ์ต้องสงสัย (V6.1 ค่าเริ่มต้น: ใส่ MAC) */
    val hideMac: Boolean = false,
    /** ใส่ MAC ของอุปกรณ์บุคคลทั่วไปในภาคผนวก (ค่าเริ่มต้นปิด) */
    val bystanderMac: Boolean = false,
    /** ภาคผนวก: สิ่งที่เจอทั้งหมด (สัญญาณ/อุปกรณ์ทุกตัว) */
    val appendix: Boolean = true,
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
        Findings.log.value.values.filter { it.level != Level.INFO }.sortedBy { it.firstSeen }

    fun maxLevel(): Level = sessionFindings().maxByOrNull { it.level.rank }?.level ?: Level.INFO

    private fun gone(f: Finding) = System.currentTimeMillis() - f.lastSeen > 60_000

    fun status(f: Finding): String = when {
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
                FType.DRONE -> "พบโดรน ${g.size} รายการ บินในพื้นที่ ${dur(f.lastSeen - f.firstSeen)} (${tf(f.firstSeen).take(5)}–${tf(f.lastSeen).take(5)}) · ${status(f)}"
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

    // ------------------------------------------------------------ รายงานด่วน

    /** บรรทัดตำแหน่ง/หน่วยของผู้รายงาน + พิกัด ณ เวลาสร้างรายงาน (ถ้าเปิดและมี GNSS ล่าสุด) */
    fun reporterBlock(reporter: String): String? {
        val parts = mutableListOf<String>()
        if (Prefs.position.isNotBlank()) parts += "ตำแหน่ง ${Prefs.position}"
        if (Prefs.reportPos) {
            val me = GeoStore.fresh()
            parts += if (me != null) "ตำแหน่งผู้รายงาน %.5f, %.5f (±%.0f ม.) ณ %s น. — ค่า ณ เวลาสร้างรายงาน".format(me.lat, me.lon, me.acc, tf(me.t).take(5))
            else "ตำแหน่งผู้รายงาน: ไม่มีสัญญาณ GNSS ล่าสุด"
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    fun quickText(f: Finding?, reporter: String, hideLoc: Boolean): String {
        val head = "[ด่วน] SEEN.JEOC · ${Prefs.mission}"
        if (f == null) return "$head\n${tf(System.currentTimeMillis()).take(5)} เฝ้าระวังปกติ ไม่พบสิ่งผิดปกติ\nผู้รายงาน: ${reporter.ifBlank { "[ยศ ชื่อ]" }}"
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
            if (f.lat != null && f.lon != null) append("\nพิกัด: %.5f, %.5f (${f.posKind ?: "จุดที่พบ"})".format(f.lat, f.lon))
            else if (me != null) append("\nพิกัดจุดตั้ง: %.5f, %.5f".format(me.lat, me.lon))
            if (f.macs.isNotEmpty()) append("\nMAC: " + f.macs.distinct().take(3).joinToString(", "))
        }
        val st = if (f.type == FType.DRONE && !gone(f)) "กำลังติดตาม" else status(f)
        return "$head\n${tf(f.firstSeen).take(5)} $what (ระดับ${f.level.th})\n$where$loc\nสถานะ: $st\nผู้รายงาน: ${reporter.ifBlank { "[ยศ ชื่อ]" }}"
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

    fun buildPdf(
        ctx: Context, o: MissionOpts, reporter: String, place: String, mission: String,
        bluf: List<String>, assess: List<String>, actions: List<String>, conclusion: String,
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
        c.draw(meta, M, y); y += meta.height + 5
        reporterBlock(reporter)?.let { txt ->
            val rb = lay(txt, paint(9f, color = GREY), CW)
            c.draw(rb, M, y); y += rb.height + 5
        }
        c.drawRect(M, y, M + 90, y + 1.5f, fill(GOLD)); y += 11

        // ---------- สรุปสั้น (BLUF) ----------
        val lvl = maxLevel()
        val badgeW = 78f
        val bl = lay(bullets(bluf.filter { it.isNotBlank() }), paint(10.5f), CW - badgeW - 30)
        val boxH = maxOf(bl.height + 30f, 62f)
        c.drawRoundRect(RectF(M, y, W - M, y + boxH), 7f, 7f, stroke(INK, 1.2f))
        c.drawText("สถานการณ์", M + 12, y + 18, paint(8.5f, color = GREY))
        chip(c, lvl, M + 12, y + 24, 12f)
        c.drawText("สรุปสั้น", M + badgeW + 14, y + 16, paint(10f, true))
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

        // ---------- ตารางสิ่งที่ตรวจพบ ----------
        if (o.table) {
            c.drawText("${secNo++}. สิ่งที่ตรวจพบ", M, y + 11, paint(11f, true)); y += 18
            val pct = floatArrayOf(0.085f, 0.17f, 0.125f, 0.28f, 0.225f, 0.115f)
            val xs = FloatArray(7).also { a -> a[0] = M; for (i in 0 until 6) a[i + 1] = a[i] + CW * pct[i] }
            val hp = paint(9.5f, true, NAVY); val cp = paint(9.5f); val mp = paint(8f, color = GREY)
            val head = listOf("เวลา", "ชนิด", "ความรุนแรง", "รายละเอียด", "พิกัด / MAC", "สถานะ")
            val headH = 20f
            val top = y
            c.drawRect(M, y, W - M, y + headH, fill(TINT))
            head.forEachIndexed { i, h -> c.drawText(h, xs[i] + 6, y + 14, hp) }
            y += headH
            c.drawLine(M, y, W - M, y, stroke(LINE, 1f))
            if (fs.isEmpty()) {
                c.drawText("ไม่พบสิ่งผิดปกติในช่วงเวลานี้", M + 6, y + 15, cp); y += 22
            } else {
                var shown = 0
                for ((i, f) in fs.withIndex()) {
                    val detail = if (o.hideMac) IncidentReport.scrubPublic(f.sub) else f.sub
                    val posMac = buildString {
                        if (!o.hideLoc && f.lat != null && f.lon != null) append("%.5f, %.5f".format(f.lat, f.lon))
                        if (!o.hideMac && f.macs.isNotEmpty()) { if (isNotEmpty()) append("\n"); append(f.macs.distinct().take(2).joinToString("\n")) }
                    }.ifBlank { if (o.hideLoc && o.hideMac) "ซ่อน" else "—" }
                    val cells = listOf(
                        lay(tf(f.firstSeen).take(5), cp, xs[1] - xs[0] - 10),
                        lay(f.type.th + if (f.title != f.type.th && f.type != FType.AIRCRAFT) "\n(${f.title})" else "", paint(9.5f, true), xs[2] - xs[1] - 10),
                        null,
                        lay(detail, cp, xs[4] - xs[3] - 10),
                        lay(posMac, mp, xs[5] - xs[4] - 8),
                        lay(status(f), cp, xs[6] - xs[5] - 10),
                    )
                    val rh = maxOf(cells.filterNotNull().maxOf { it.height }.toFloat(), 14f) + 12
                    val remaining = fs.size - i
                    if (y + rh > limit - (if (remaining > 1) 16 else 0)) {
                        c.drawText("… และอีก ${fs.size - shown} รายการ (ดูรายงานเหตุการณ์ฉบับเต็ม)", M + 6, y + 13, paint(9f, color = GREY))
                        y += 18; break
                    }
                    cells.forEachIndexed { ci, l -> if (l != null) c.draw(l, xs[ci] + 6, y + 6) }
                    chip(c, f.level, xs[2] + 6, y + 5, 8.5f)
                    y += rh; shown++
                    if (i < fs.size - 1) c.drawLine(M, y, W - M, y, stroke(HAIR, 0.8f))
                }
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

        // ---------- ภาคผนวก: สิ่งที่เจอทั้งหมด (V6.1) ----------
        if (o.appendix) {
            val targetIds = Findings.log.value.values.flatMap { it.sigIds }.toSet()
            val reg = GeoStore.registry.value
            val all = Hub.seenEver.value.values.map { SigClass.of(it, reg, emptyList()) }
                .sortedWith(compareBy<SigView> { it.cat.ordinal }.thenByDescending { it.sig.maxLevel })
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
                        if (all.size > cap) "แสดง $cap รายการแรก เรียงตามประเภท/ความแรง — ฉบับเต็มดูไฟล์ CSV" else "เรียงตามประเภท แล้วตามความแรงสูงสุด",
                        M, yy, paint(8.5f, color = GREY),
                    ); yy += 10
                } else { c2.drawText("ภาคผนวก: สิ่งที่เจอทั้งหมด (ต่อ)", M, yy, paint(10f, true, NAVY)); yy += 8 }
                c2.drawRect(M, yy, W - M, yy + 16, fill(TINT))
                head.forEachIndexed { i, h -> c2.drawText(h, xs[i] + 4, yy + 11.5f, hp) }
                yy += 16
            }
            newPage(true)
            rows.forEach { v ->
                if (yy + 14 > H - 36) newPage(false)
                val c2 = cv!!
                val s = v.sig
                val isT = s.id in targetIds || SigClass.isTarget(v)
                val mac = SigClass.mac(s.id).let { m -> if ((isT && !o.hideMac) || o.bystanderMac) m else "xx:xx:xx:xx:" + m.takeLast(5) }
                val p0 = GeoStore.samplesOf(s.id).firstOrNull()
                val pos = if (o.hideLoc || p0 == null) (if (o.hideLoc) "ซ่อน" else "—") else "%.5f, %.5f".format(p0.lat, p0.lon)
                val cells = listOf(
                    v.cat.th, s.name.ifBlank { s.cat }, mac, s.band.th.replace("Bluetooth / BLE", "BLE").replace("Wi-Fi ", ""),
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
