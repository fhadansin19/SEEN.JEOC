package com.seen.jeoc

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** สรุปรูปแบบสัญญาณ + ประเมินภัย + คำแนะนำการป้องกัน (ทำงานออฟไลน์) */
object Analyzer {

    data class Section(val title: String, val lines: List<String>)
    data class Report(val level: Sev, val headline: String, val sections: List<Section>, val advice: List<Pair<String, List<String>>>)

    private val tf = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US)
    fun time(t: Long): String = tf.format(Date(t))

    fun build(): Report {
        val now = System.currentTimeMillis()
        val all = Hub.seenEver.value.values.toList()
        val cur = Hub.signals.value.values.toList()
        val ev = Hub.events.value
        val dur = (now - Hub.sessionStart.value) / 60_000
        val sections = mutableListOf<Section>()

        // ภาพรวม
        sections += Section("ภาพรวม", buildList {
            add("ช่วงเวลา: ${df.format(Date(Hub.sessionStart.value))} ถึง ${tf.format(Date(now))} ($dur นาที)")
            add("พบสัญญาณทั้งหมด ${all.size} รายการ • กำลังเห็นอยู่ ${cur.size}")
            Band.entries.filter { it.rf }.forEach { b ->
                val l = all.filter { it.band == b }
                if (l.isNotEmpty()) add("• ${b.th}: ${l.size} รายการ • แรงสุด ${l.maxOf { it.maxLevel }.toInt()} dBm")
            }
        })

        // Wi-Fi
        val w24 = all.filter { it.band == Band.WIFI24 }
        val w5 = all.filter { it.band == Band.WIFI5 || it.band == Band.WIFI6 }
        if (w24.isNotEmpty() || w5.isNotEmpty()) sections += Section("Wi-Fi", buildList {
            val ch = w24.mapNotNull { s -> s.freqMHz?.let { if (it.toInt() == 2484) 14 else ((it - 2407) / 5).toInt() } }
                .groupingBy { it }.eachCount()
            if (ch.isNotEmpty()) {
                val busiest = ch.maxByOrNull { it.value }!!
                add("2.4 GHz: ช่องที่หนาแน่นที่สุด CH ${busiest.key} (${busiest.value} จุด) • CH1=${ch[1] ?: 0} CH6=${ch[6] ?: 0} CH11=${ch[11] ?: 0}")
            }
            val all5 = w5.size
            if (all5 > 0) add("5/6 GHz: $all5 จุด • กว้าง 80MHz ขึ้นไป ${w5.count { it.bwMHz >= 80 }} จุด")
            val wifi = w24 + w5
            wifi.groupingBy { it.cat }.eachCount().entries.sortedByDescending { it.value }
                .forEach { add("• ${it.key}: ${it.value}") }
            val open = wifi.count { it.security == "เปิด" }
            if (open > 0) add("เครือข่ายไม่เข้ารหัส (Open): $open")
            val weak = wifi.count { it.security == "WEP" || it.security == "WPA" }
            if (weak > 0) add("การเข้ารหัสอ่อน (WEP/WPA): $weak")
            val twins = wifi.filter { it.cat != "ซ่อนชื่อ" }.groupBy { it.name }
                .filter { (_, l) -> l.mapNotNull { it.security }.toSet().let { s -> s.size > 1 && "เปิด" in s } }
            if (twins.isNotEmpty()) add("⚠ SSID ซ้ำแต่ความปลอดภัยต่างกัน: ${twins.keys.joinToString()}")
        })

        // BLE
        val ble = all.filter { it.band == Band.BLE }
        if (ble.isNotEmpty()) sections += Section("Bluetooth LE", buildList {
            add("${ble.size} อุปกรณ์ • MAC สุ่ม ${ble.count { it.randomMac }} • มีชื่อ ${ble.count { !it.name.startsWith("BLE") && it.name != it.cat }}")
            ble.groupingBy { it.vendor ?: "ไม่ระบุผู้ผลิต" }.eachCount().entries.sortedByDescending { it.value }.take(8)
                .forEach { add("• ${it.key}: ${it.value}") }
            val trk = ble.filter { it.tracker }
            if (trk.isNotEmpty()) {
                add("อุปกรณ์ติดตาม ${trk.size} ตัว:")
                trk.sortedByDescending { it.seen - it.firstSeen }.take(6).forEach {
                    add("  - ${it.cat} • อยู่ใกล้ ${(it.seen - it.firstSeen) / 60_000} นาที • แรงสุด ${it.maxLevel.toInt()} dBm")
                }
            }
        })

        // Cell
        val cell = all.filter { it.band == Band.CELL }
        if (cell.isNotEmpty()) sections += Section("เซลลูลาร์", buildList {
            add("เครือข่ายที่ใช้อยู่: ${Hub.servingRat.value ?: "-"} • ${Hub.servingCell.value ?: "-"}")
            add("เห็นเซลล์ ${cell.size} เซลล์ • แรงสุด ${cell.maxOf { it.maxLevel }.toInt()} dBm")
            cell.groupingBy { it.name.substringBefore(" PCI").substringBefore(" CID").substringBefore(" PSC") }.eachCount()
                .forEach { add("• ${it.key}: ${it.value}") }
            if (cell.any { it.name.startsWith("2G") }) add("⚠ มีเซลล์ 2G ในพื้นที่")
        })

        // GNSS
        val sats = Hub.sats.value
        val gh = Hub.history.value[Band.GNSS].orEmpty().filter { !it.isNaN() }
        sections += Section("GNSS", buildList {
            if (sats.isEmpty()) add("ไม่มีข้อมูลดาวเทียม")
            else {
                add("ดาวเทียม ${sats.size} ดวง • ใช้คำนวณ ${sats.count { it.used }}")
                add(sats.groupingBy { it.constellation }.eachCount().entries.joinToString { "${it.key} ${it.value}" })
            }
            if (gh.isNotEmpty()) add("C/N0 เฉลี่ย %.1f • ต่ำสุด %.1f • สูงสุด %.1f dB-Hz".format(gh.average(), gh.min(), gh.max()))
        })

        // เสียง
        val ah = Hub.history.value[Band.AUDIO].orEmpty().filter { !it.isNaN() }
        if (ah.isNotEmpty()) sections += Section("เสียง", listOf(
            "ระดับเสียงเฉลี่ย %.0f dBFS • สูงสุด %.0f dBFS".format(ah.average(), ah.max()),
            "ความถี่เด่นล่าสุด %.0f Hz".format(Hub.audioPeakHz.value) + if (Hub.audioHum.value) " • ⚠ คล้ายใบพัด/มอเตอร์" else "",
        ))

        // เหตุการณ์
        sections += Section("เหตุการณ์", buildList {
            add("อันตราย ${ev.count { it.sev == Sev.HIGH }} • เฝ้าระวัง ${ev.count { it.sev == Sev.WARN }} • ข้อมูล ${ev.count { it.sev == Sev.INFO }}")
            ev.filter { it.sev != Sev.INFO }.take(10).forEach { add("${time(it.t)} [${it.sev.th}] ${it.title} — ${it.detail}") }
        })

        val advice = advice(all, ev)
        val level = when {
            Hub.drones.value.isNotEmpty() || ev.any { it.sev == Sev.HIGH && now - it.t < 600_000 } -> Sev.HIGH
            ev.any { it.sev == Sev.WARN && now - it.t < 600_000 } || all.any { it.kind != Kind.NORMAL } -> Sev.WARN
            else -> Sev.INFO
        }
        val headline = when (level) {
            Sev.HIGH -> "ระดับภัย: สูง — มีเหตุการณ์อันตรายใน 10 นาทีล่าสุด"
            Sev.WARN -> "ระดับภัย: ปานกลาง — มีสิ่งที่ควรเฝ้าระวัง"
            Sev.INFO -> "ระดับภัย: ต่ำ — ยังไม่พบความผิดปกติ"
        }
        return Report(level, headline, sections, advice)
    }

    /** คำแนะนำเชิงป้องกันตามสิ่งที่ตรวจพบ */
    private fun advice(all: List<Sig>, ev: List<Event>): List<Pair<String, List<String>>> {
        val out = mutableListOf<Pair<String, List<String>>>()
        val keys = ev.map { it.key }
        if (Hub.drones.value.isNotEmpty() || all.any { it.kind == Kind.DRONE } || Hub.audioHum.value) out += "พบโดรน / สัญญาณโดรน" to listOf(
            "บันทึกเวลา ตำแหน่งตัวเอง ทิศทาง และข้อมูล Remote ID (กดแชร์รายงาน)",
            "หาที่กำบังหรือใต้หลังคา หลีกเลี่ยงการรวมกลุ่มในที่โล่ง",
            "ใช้พิกัดผู้บังคับ (ถ้ามี) แจ้งหน่วยงานที่รับผิดชอบ ห้ามเข้าเผชิญเอง",
            "ห้ามส่งสัญญาณรบกวน/ปลอมสัญญาณ (jamming/spoofing) เพราะผิดกฎหมาย กสทช. และกระทบผู้อื่น",
        )
        if (keys.contains("gnss-drop") || Hub.gnssDrop.value) out += "สงสัย GNSS ถูกรบกวน" to listOf(
            "อย่าเชื่อพิกัด GPS ช่วงนี้ ตรวจกับแผนที่/จุดอ้างอิงจริงและเข็มทิศ",
            "จดเวลาเริ่ม-สิ้นสุด และตำแหน่งที่พบ เพื่อหาทิศทางแหล่งรบกวน (ลองเดินหลายจุดดูค่า C/N0)",
            "ใช้ระบบนำทางสำรอง: แผนที่ออฟไลน์ + จุดสังเกต, Wi-Fi/เซลลูลาร์ช่วยระบุตำแหน่ง",
            "รายงานหน่วยเหนือ/กสทช. พร้อมรายงานจากแอป",
        )
        if (keys.contains("downgrade") || Hub.servingRat.value == "GSM") out += "เครือข่ายถูกลดเป็น 2G" to listOf(
            "ตั้งค่ามือถือ ปิดการใช้ 2G (Android 12+: การตั้งค่า > เครือข่าย > อนุญาต 2G)",
            "หลีกเลี่ยงการโทร/SMS เรื่องสำคัญ ใช้แอปที่เข้ารหัสปลายทาง (E2EE) แทน",
            "ย้ายตำแหน่งแล้วดูว่ายังถูกดึงลง 2G หรือไม่",
        )
        if (all.any { it.tracker }) out += "พบอุปกรณ์ติดตาม" to listOf(
            "ถ้าตัวเดิมตามคุณหลายจุด/นานเกินปกติ ให้ค้นกระเป๋า รถ และสัมภาระ",
            "iPhone: แอป Find My แจ้งเตือนเอง • Android: การตั้งค่า > ความปลอดภัย > การแจ้งเตือนอุปกรณ์ติดตามที่ไม่รู้จัก",
            "พบแล้วอย่าทิ้งทันทีถ้าเป็นหลักฐาน ถ่ายรูปและแจ้งเจ้าหน้าที่",
        )
        if (keys.any { it.startsWith("twin-") } || all.any { it.security == "เปิด" }) out += "Wi-Fi ไม่ปลอดภัย / AP ปลอม" to listOf(
            "ไม่เชื่อมต่อ Wi-Fi สาธารณะหรือ Open สำหรับงานสำคัญ ใช้ VPN หรือเน็ตมือถือ",
            "ปิด Wi-Fi อัตโนมัติ และลบเครือข่ายที่เคยบันทึกที่ไม่ใช้แล้ว",
        )
        if (keys.any { it.startsWith("new-") || it.startsWith("rise-") }) out += "มีสัญญาณใหม่/เข้าใกล้" to listOf(
            "ดูรายการเหตุการณ์ว่าเป็นอุปกรณ์อะไร ย่านไหน แรงขึ้นต่อเนื่องหรือไม่",
            "เดินเปลี่ยนตำแหน่งแล้วดูค่า dBm เพื่อหาทิศทาง (ค่าเพิ่ม = ใกล้ขึ้น)",
        )
        out += "สุขอนามัยการแพร่คลื่น (EMCON) ของตัวเอง" to listOf(
            "ปิด Wi-Fi / Bluetooth / Hotspot เมื่อไม่ใช้ เพื่อลดการถูกตรวจจับและติดตาม",
            "ตั้งชื่อ Hotspot และชื่อเครื่องไม่ให้บอกตัวตน/หน่วย",
            "เปิดใช้ MAC แบบสุ่ม (ค่าเริ่มต้นของ Android 10+)",
            "ในพื้นที่อ่อนไหว พิจารณาโหมดเครื่องบิน และจำกัดการใช้ตำแหน่ง",
        )
        return out
    }

    fun reportText(r: Report = build()): String = buildString {
        appendLine("รายงาน SEEN.JEOC")
        appendLine(r.headline)
        r.sections.forEach { s ->
            appendLine(); appendLine("■ ${s.title}")
            s.lines.forEach { appendLine(it) }
        }
        appendLine(); appendLine("■ คำแนะนำการป้องกัน")
        r.advice.forEach { (t, l) -> appendLine("▸ $t"); l.forEach { appendLine("  - $it") } }
    }

    /** ข้อมูลส่งให้ AI วิเคราะห์ */
    fun snapshotForAi(): String = buildString {
        append(reportText())
        appendLine(); appendLine("■ สัญญาณแรงที่สุด 25 รายการตอนนี้")
        Hub.signals.value.values.sortedByDescending { it.level }.take(25).forEach {
            appendLine("${it.band.th} | ${it.name} | ${it.level.toInt()} dBm | ${it.cat} | ${it.kind} | ${it.detail}")
        }
        Hub.drones.value.values.forEach { appendLine("โดรน: $it") }
    }

    fun csv(): String = buildString {
        appendLine("band,name,category,vendor,freq_mhz,bw_mhz,level_dbm,max_dbm,security,random_mac,tracker,kind,first_seen,last_seen,hits,est_lat,est_lon,est_radius_m,registered,detail")
        Hub.seenEver.value.values.sortedBy { it.band.ordinal }.forEach {
            fun q(s: String?) = "\"" + (s ?: "").replace("\"", "'") + "\""
            appendLine(listOf<Any>(
                it.band.name, q(it.name), q(it.cat), q(it.vendor), it.freqMHz?.let { f -> "%.1f".format(f) } ?: "",
                it.bwMHz, it.level.toInt(), it.maxLevel.toInt(), q(it.security), it.randomMac, it.tracker, it.kind,
                q(df.format(Date(it.firstSeen))), q(df.format(Date(it.seen))), it.hits,
                *GeoStore.estimate(it)?.let { e -> arrayOf<Any>("%.6f".format(e.lat), "%.6f".format(e.lon), e.radiusM.toInt()) } ?: arrayOf<Any>("", "", ""),
                GeoStore.isRegistered(it.id), q(it.detail),
            ).joinToString(","))
        }
    }
}
