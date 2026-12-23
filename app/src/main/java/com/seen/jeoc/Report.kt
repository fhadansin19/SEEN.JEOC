package com.seen.jeoc

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.util.Calendar

/** ตัวเลือกการสร้างรายงานเหตุการณ์ */
data class ReportOpts(
    val summary: Boolean = true,
    val targets: Boolean = true,
    val timeline: Boolean = true,
    val gnss: Boolean = true,
    val signals: Boolean = true,
    val models: Boolean = true,
    val hideMac: Boolean = true,
    val hideLoc: Boolean = false,
)

/** สร้างรายงานเหตุการณ์เป็น PDF (A4) และ CSV จากข้อมูลในเครื่อง */
object IncidentReport {
    private val MONTHS = listOf("ม.ค.", "ก.พ.", "มี.ค.", "เม.ย.", "พ.ค.", "มิ.ย.", "ก.ค.", "ส.ค.", "ก.ย.", "ต.ค.", "พ.ย.", "ธ.ค.")
    private val MAC = Regex("(?i)\\b([0-9a-f]{2}:){5}[0-9a-f]{2}\\b")

    fun thaiDate(t: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = t }
        return "${c.get(Calendar.DAY_OF_MONTH)} ${MONTHS[c.get(Calendar.MONTH)]} ${c.get(Calendar.YEAR) + 543}"
    }

    fun dir(ctx: Context): File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "Reports").apply { mkdirs() }

    /** ปิดบัง MAC ทั้งหมด (ใช้กับข้อความที่จะเผยแพร่) */
    fun scrubPublic(text: String): String = MAC.replace(text, "xx:xx:xx:xx:xx:xx")

    /** MAC ของเป้าหมายจะคงไว้ ส่วน MAC อื่น (อุปกรณ์บุคคลทั่วไป) ถูกปิดบัง */
    private fun scrub(text: String, keep: Set<String>, on: Boolean): String =
        if (!on) text else MAC.replace(text) { m -> if (m.value.lowercase() in keep) m.value else "xx:xx:xx:xx:xx:xx" }

    private class Pen(val ctx: Context) {
        val doc = PdfDocument()
        val W = 595; val H = 842; val M = 42f
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f
        var n = 0

        fun paint(size: Float, bold: Boolean = false, color: Int = Color.rgb(22, 33, 44)) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

        fun newPage() {
            finish()
            n++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, n).create())
            c = page!!.canvas
            y = M
        }

        fun finish() {
            val p = page ?: return
            val f = paint(8f, color = Color.rgb(91, 107, 122))
            p.canvas.drawText("SEEN.JEOC • รายงานเหตุการณ์ • ใช้ภายในหน่วย", M, H - 22f, f)
            p.canvas.drawText("หน้า $n", W - M - 30f, H - 22f, f)
            doc.finishPage(p); page = null
        }

        fun text(t: String, size: Float = 10.5f, bold: Boolean = false, color: Int = Color.rgb(22, 33, 44), indent: Float = 0f, after: Float = 4f) {
            val w = (W - 2 * M - indent).toInt()
            val lay = StaticLayout.Builder.obtain(t, 0, t.length, paint(size, bold, color), w)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1f).build()
            if (y + lay.height > H - 50) newPage()
            c!!.save(); c!!.translate(M + indent, y); lay.draw(c!!); c!!.restore()
            y += lay.height + after
        }

        fun heading(t: String) {
            if (y > H - 120) newPage()
            y += 8f
            text(t, 14f, true, Color.rgb(11, 31, 51), after = 2f)
            c!!.drawRect(M, y, W - M, y + 1.6f, Paint().apply { color = Color.rgb(11, 42, 122) })
            y += 8f
        }

        fun box(lines: List<String>, bg: Int) {
            val w = (W - 2 * M - 20).toInt()
            val lays = lines.map {
                StaticLayout.Builder.obtain(it, 0, it.length, paint(10.5f), w).setLineSpacing(2f, 1f).build()
            }
            val h = lays.sumOf { it.height + 3 } + 16f
            if (y + h > H - 50) newPage()
            c!!.drawRect(RectF(M, y, W - M, y + h), Paint().apply { color = bg })
            c!!.drawRect(RectF(M, y, M + 4, y + h), Paint().apply { color = Color.rgb(11, 42, 122) })
            var yy = y + 8f
            lays.forEach { l -> c!!.save(); c!!.translate(M + 12, yy); l.draw(c!!); c!!.restore(); yy += l.height + 3 }
            y += h + 6f
        }
    }

    fun buildPdf(ctx: Context, o: ReportOpts, reporter: String, place: String, mission: String): File {
        val now = System.currentTimeMillis()
        val start = Hub.sessionStart.value
        val targets = Fusion.targets.value
        val keep = targets.flatMap { t -> t.sigs.map { it.id.substringAfter('-').lowercase() } }.toSet()
        val events = Hub.events.value.sortedBy { it.t }
        val sats = Hub.sats.value.filter { it.cn0 > 0 }
        val tf = Analyzer::time

        val p = Pen(ctx)
        p.newPage()
        // หัวรายงาน
        val c = p.c!!
        c.drawRect(RectF(p.M, p.y, p.W - p.M, p.y + 78), Paint().apply { color = Color.rgb(11, 31, 51) })
        runCatching {
            val bmp = BitmapFactory.decodeResource(ctx.resources, R.drawable.unit_logo)
            val h = 62f; val w = h * bmp.width / bmp.height
            c.drawBitmap(bmp, null, RectF(p.M + 10, p.y + 8, p.M + 10 + w, p.y + 8 + h), null)
        }
        c.drawText("ใช้ภายในหน่วย", p.M + 64, p.y + 22, p.paint(9f, true, Color.rgb(255, 120, 120)))
        c.drawText("รายงานเหตุการณ์ด้านคลื่นแม่เหล็กไฟฟ้า — SEEN.JEOC", p.M + 64, p.y + 44, p.paint(15f, true, Color.WHITE))
        c.drawText("$mission • สร้างจากแอปอัตโนมัติ ${thaiDate(now)} ${tf(now)} น.", p.M + 64, p.y + 64, p.paint(10f, color = Color.rgb(191, 217, 204)))
        p.y += 92

        val loc = GeoStore.fresh()
        listOfNotNull(
            "วันที่เกิดเหตุ" to thaiDate(start),
            "เวลา" to "${tf(start).take(5)} – ${tf(now).take(5)} น.",
            "สถานที่" to place.ifBlank { "……………………" },
            if (!o.hideLoc && loc != null) "พิกัดจุดตรวจ" to "%.5f, %.5f".format(loc.lat, loc.lon) else null,
            "ผู้รายงาน" to reporter.ifBlank { "……………………" },
            "เครื่องมือ" to "SEEN.JEOC ${BuildConfig.VERSION_NAME} บนมือถือ Android • รับสัญญาณอย่างเดียว ไม่ส่งคลื่นรบกวน",
        ).forEach { (k, v) -> p.text("$k:  $v", 10.5f, after = 1f) }

        if (o.summary) {
            p.heading("1. สรุปสำหรับผู้บังคับบัญชา")
            val lines = mutableListOf("สถานการณ์: ${MissionReport.maxLevel().th}")
            MissionReport.sessionFindings().forEach { f ->
                lines += "• [${f.level.th}] ${f.type.th} — ${scrub(f.sub, keep, o.hideMac)} — ${MissionReport.status(f)} (${tf(f.firstSeen).take(5)})"
            }
            targets.forEach { t ->
                val b = t.best
                lines += "• ${t.title}: ความเชื่อมั่น${t.confidence} (${t.sources} แหล่งยืนยัน) • " +
                    (b?.let { "${it.band.th} ${it.level.toInt()} dBm • " } ?: "") +
                    "Remote ID: ${t.remoteIdText} • อยู่ ${((t.lastSeen - t.firstSeen) / 60_000).coerceAtLeast(1)} นาที"
            }
            lines += "GNSS: ${Fusion.gnss.value.th} — ${Fusion.gnss.value.detail}"
            val intf = Interference.state.value
            if (intf.kind != Interference.Kind.NONE) {
                lines += "การรบกวน: ${intf.kind.th} • ${intf.bands} • มั่นใจ ${intf.conf}%" +
                    (if (intf.friendly) " (ทำเครื่องหมายฝ่ายเรา)" else " (ไม่ทราบฝ่าย)")
            }
            SdrWatch.hits.value.filter { it.droneLikely }.forEach { h ->
                lines += "SDR: พบกิจกรรมย่าน ${h.band} ที่ %.3f MHz • ${h.type}".format(h.freqHz / 1e6)
            }
            val ac = com.seen.jeoc.scan.Acoustic.result.value
            if (ac.cls == com.seen.jeoc.scan.Acoustic.Cls.SHAHED || ac.cls == com.seen.jeoc.scan.Acoustic.Cls.FPV || ac.cls == com.seen.jeoc.scan.Acoustic.Cls.FIXEDWING) {
                lines += "เสียง: จำแนกเป็น ${ac.cls.th} • f0 ${ac.f0.toInt()} Hz • มั่นใจ ${ac.conf}% • ${ac.trend.th}" +
                    (if (ac.needsConfirm) " (ต้องยืนยัน)" else "")
            } else if (Hub.audioHum.value) lines += "ไมโครโฟน: ได้ยินเสียงคล้ายใบพัด/มอเตอร์ต่อเนื่อง"
            p.box(lines, Color.rgb(234, 241, 252))
        }

        if (o.targets) {
            p.heading("2. เป้าหมายที่ตรวจพบ")
            if (targets.isEmpty()) p.text("ไม่พบเป้าหมายที่เข้าข่ายโดรนในช่วงเวลานี้")
            targets.forEachIndexed { i, t ->
                p.text("เป้าหมาย #${i + 1}: ${t.title}", 12f, true, after = 2f)
                p.text("พบครั้งแรก ${tf(t.firstSeen)} • ล่าสุด ${tf(t.lastSeen)} • ความเชื่อมั่น${t.confidence} • ระดับภัย${t.threat.th}", 10f, indent = 8f)
                t.sigs.forEach { s ->
                    p.text("• ${s.band.th} \"${s.name}\" — ${scrub(s.detail, keep, o.hideMac)} • ${s.level.toInt()} dBm (แรงสุด ${s.maxLevel.toInt()})", 9.5f, indent = 8f, after = 2f)
                }
                if (t.sigs.size > 1) p.text("เชื่อมโยงเป็นเป้าเดียวจาก MAC ที่เรียงติดกัน/ชื่อเดียวกัน", 9.5f, color = Color.rgb(91, 107, 122), indent = 8f)
                t.drone?.let { d ->
                    p.text("Remote ID: ${d.uasId ?: "-"} • ${d.source}" +
                        (if (!o.hideLoc) d.lat?.let { " • โดรน %.5f, %.5f".format(it, d.lon ?: 0.0) } ?: "" else "") +
                        (if (!o.hideLoc) d.opLat?.let { " • ผู้บังคับ %.5f, %.5f".format(it, d.opLon ?: 0.0) } ?: "" else ""), 9.5f, indent = 8f)
                }
                if (!o.hideLoc) t.sigs.firstNotNullOfOrNull { Locator.fixes.value[it.id] }?.let { f ->
                    p.text("ตำแหน่งแหล่งกำเนิดโดยประมาณ: %.5f, %.5f • คลาดเคลื่อน ±%.0f ม. • ${f.quality} • วิธี ${f.method}".format(f.lat, f.lon, f.radiusM), 9.5f, indent = 8f)
                }
                if (o.models) t.model?.let { m ->
                    p.text("ข้อมูลรุ่น: น้ำหนัก ${m.weight} • ลิงก์ ${m.link} • ย่าน ${m.bands} • Remote ID ${m.remoteId} • ระยะ ${m.range} (อ้างอิง ${m.source})", 9.5f, indent = 8f)
                }
                p.y += 4
            }
        }

        if (o.timeline) {
            p.heading("3. เหตุการณ์ (แยกตามประเภท)")
            val ev = events.filter { it.sev != Sev.INFO || targets.isNotEmpty() }.takeLast(60)
            if (ev.isEmpty()) p.text("ไม่มีเหตุการณ์")
            else {
                // V7.9 จัดกลุ่มตามประเภทก่อน แล้วเรียงเวลาในกลุ่ม
                fun bucket(e: Event): String {
                    val s = (e.title + " " + e.detail)
                    return when {
                        s.contains("อากาศยาน") || s.contains("ADS-B") || s.contains("เครื่องบิน") -> "อากาศยาน"
                        s.contains("โดรน") || s.contains("Remote ID") || s.contains("FPV") || s.contains("Shahed") -> "โดรน"
                        s.contains("รบกวน") || s.contains("GNSS") || s.contains("spoof") || s.contains("กวน") -> "คลื่นรบกวน / GNSS"
                        s.contains("กล้อง") || s.contains("ดักฟัง") -> "ดักฟัง / กล้อง"
                        s.contains("คลื่น") || s.contains("วิทยุ") || s.contains("SDR") || s.contains("MHz") -> "คลื่นวิทยุ / SDR"
                        else -> "อื่น ๆ"
                    }
                }
                val order = listOf("อากาศยาน", "โดรน", "คลื่นรบกวน / GNSS", "ดักฟัง / กล้อง", "คลื่นวิทยุ / SDR", "อื่น ๆ")
                ev.groupBy { bucket(it) }.toList()
                    .sortedBy { order.indexOf(it.first).let { i -> if (i < 0) 99 else i } }
                    .forEach { (b, list) ->
                        p.text("■ $b (${list.size})", 11f, after = 2f)
                        list.sortedBy { it.t }.forEach { e -> p.text("${tf(e.t)}  [${e.sev.th}] ${e.title} — ${scrub(e.detail, keep, o.hideMac)}", 9.5f, indent = 10f, after = 2f) }
                    }
            }
        }

        if (o.gnss) {
            p.heading("4. สถานะ GNSS")
            val mean = if (sats.isEmpty()) 0.0 else sats.sortedByDescending { it.cn0 }.take(4).map { it.cn0 }.average()
            p.text("สถานะ: ${Fusion.gnss.value.th} — ${Fusion.gnss.value.detail}")
            p.text("เห็นดาวเทียม ${sats.size} ดวง (ใช้คำนวณ ${sats.count { it.used }}) • C/N0 เฉลี่ย 4 ดวงแรง %.0f dB-Hz".format(mean))
            sats.groupingBy { it.constellation }.eachCount().let { m -> p.text(m.entries.joinToString(" • ") { "${it.key} ${it.value}" }, 9.5f) }
        }

        if (o.signals) {
            val other = Hub.seenEver.value.values.filter { it.kind != Kind.NORMAL && targets.none { t -> t.sigs.any { s -> s.id == it.id } } }
            if (other.isNotEmpty()) {
                p.heading("5. สัญญาณที่น่าสงสัยอื่น")
                other.take(30).forEach { s -> p.text("• ${s.band.th} \"${s.name}\" — ${scrub(s.detail, keep, o.hideMac)} • แรงสุด ${s.maxLevel.toInt()} dBm", 9.5f, after = 2f) }
            }
        }

        p.heading("หมายเหตุ")
        p.text("• ระยะประเมินจากความแรงสัญญาณ (RSSI) เท่านั้น ไม่ใช่ตำแหน่งแน่นอน", 9.5f)
        p.text("• ลิงก์ควบคุมเฉพาะ (เช่น DJI O4, ELRS) มือถือรับไม่ได้ ต้องใช้อุปกรณ์เสริม", 9.5f)
        if (o.hideMac) p.text("• MAC ของอุปกรณ์บุคคลทั่วไปถูกปิดบังตามหลักคุ้มครองข้อมูลส่วนบุคคล", 9.5f)
        p.finish()

        val f = File(dir(ctx), "SEEN_JEOC_report_${java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(now)}.pdf")
        f.outputStream().use { p.doc.writeTo(it) }
        p.doc.close()
        return f
    }

    fun buildCsv(ctx: Context, o: ReportOpts): File {
        val targets = Fusion.targets.value
        val keep = targets.flatMap { t -> t.sigs.map { it.id.substringAfter('-').lowercase() } }.toSet()
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        fun ll(v: Double?) = v?.let { "%.6f".format(java.util.Locale.US, it) } ?: ""
        val targetIds = Findings.log.value.values.flatMap { it.sigIds }.toSet()
        val reg = GeoStore.registry.value
        // V6.1: แยก "สิ่งที่พบ" (finding) กับ "สิ่งที่เจอทั้งหมด" (device) · มีหมวด MAC และพิกัด
        val sb = StringBuilder("\uFEFFtype,group,time,level,category,name,band,freq_mhz,level_dbm,mac,lat,lon,position_source,first_seen,last_seen,detail\n")
        Findings.log.value.values.sortedBy { it.firstSeen }.forEach { f ->
            sb.append(listOf(
                "finding", q(Groups.of(f).th), Analyzer.time(f.firstSeen), q(f.level.th), q(f.type.th), q(f.title), "", "", f.dbm?.toInt()?.toString() ?: "",
                q(if (o.hideMac) "" else f.macs.distinct().joinToString(" ")), ll(f.lat), ll(f.lon), q(f.posKind ?: ""),
                Analyzer.time(f.firstSeen), Analyzer.time(f.lastSeen), q(f.sub + if (f.why.isNotBlank()) " · เหตุผล: ${f.why}" else ""),
            ).joinToString(",")).append('\n')
        }
        Hub.seenEver.value.values.sortedBy { it.firstSeen }.forEach { s ->
            val v = SigClass.of(s, reg, emptyList())
            val isT = s.id in targetIds || SigClass.isTarget(v)
            val mac = SigClass.mac(s.id).let { m -> if ((isT && !o.hideMac) || Prefs.bystanderMac) m else "" }
            val p0 = GeoStore.samplesOf(s.id).firstOrNull()
            sb.append(listOf(
                "device", q(Groups.of(v).th), Analyzer.time(s.seen), q(v.level.th), q(v.cat.th), q(s.name), q(s.band.th), s.freqMHz?.toString() ?: "",
                s.maxLevel.toInt().toString(), q(mac), ll(p0?.lat), ll(p0?.lon), q(if (p0 != null) "จุดที่พบครั้งแรก" else ""),
                Analyzer.time(s.firstSeen), Analyzer.time(s.seen), q(scrub(s.detail, keep, !isT && !Prefs.bystanderMac)),
            ).joinToString(",")).append('\n')
        }
        Hub.events.value.sortedBy { it.t }.forEach { e ->
            sb.append(listOf("event", "", Analyzer.time(e.t), q(e.sev.th), "", q(e.title), "", "", "", "", "", "", "", "", "", q(scrub(e.detail, keep, o.hideMac))).joinToString(",")).append('\n')
        }
        val f = File(dir(ctx), "SEEN_JEOC_${java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(System.currentTimeMillis())}.csv")
        f.writeText(sb.toString())
        return f
    }
}
