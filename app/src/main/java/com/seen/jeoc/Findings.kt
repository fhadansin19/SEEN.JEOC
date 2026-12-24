package com.seen.jeoc

import com.seen.jeoc.scan.Acoustic
import kotlinx.coroutines.flow.MutableStateFlow

/** ระดับความรุนแรง — สีบอกระดับ (เตือน/เฝ้าระวัง/ต้องสงสัย/ปกติ) */
enum class Level(val th: String, val rank: Int) {
    ALERT("เตือน", 3), WATCH("เฝ้าระวัง", 2), SUSPECT("ต้องสงสัย", 1), INFO("ปกติ", 0)
}

/** ชนิดของสิ่งที่ตรวจพบ — ไอคอนบอกชนิด โดรนเป็นเพียงหนึ่งชนิด */
enum class FType(val th: String) {
    DRONE("โดรน"),
    INTERFERENCE("คลื่นแทรกแซง / รบกวน"),
    GNSS("GNSS ผิดปกติ"),
    EAVESDROP("อุปกรณ์ดักฟัง / กล้อง"),
    TRACKER("อุปกรณ์ติดตาม"),
    AIRCRAFT("อากาศยาน"),
    NEWSIG("สัญญาณใหม่ / ไม่รู้จัก"),
}

enum class SrcKind { WIFI, BLE, MIC, GNSS, SDR, AIR, RID }

data class FSource(val kind: SrcKind, val name: String, val detail: String, val t: Long)

/** สิ่งที่ตรวจพบหนึ่งรายการ = รวมหลายสัญญาณ/หลายเซนเซอร์ที่ชี้ไปที่เรื่องเดียวกัน */
data class Finding(
    val id: String,
    val type: FType,
    val level: Level,
    val title: String,
    val sub: String,
    val sources: List<FSource>,
    val firstSeen: Long,
    val lastSeen: Long,
    val packets: Int,
    val sigIds: List<String> = emptyList(),
    val targetId: String? = null,
    val dbm: Float? = null,
    val bearing: Float? = null,
    val range: String? = null,
    val confidence: String = "กลาง",
    val friendly: Boolean = false,
    /** ทำไมถึงอยู่ระดับนี้ */
    val why: String = "",
    /** ยังไม่มีหลักฐานยืนยัน (เช่น เสียงอย่างเดียว) */
    val unconfirmed: Boolean = false,
    /** พิกัดของสิ่งที่พบ + ที่มาของพิกัด */
    val lat: Double? = null,
    val lon: Double? = null,
    val posKind: String? = null,
    /** MAC ของสัญญาณที่เกี่ยวข้อง */
    val macs: List<String> = emptyList(),
    /** ค่าความถี่หลักของเสียง (ใช้ตอนผู้ใช้กด "แจ้งผิด") */
    val f0: Float = 0f,
)

object Findings {
    val list = MutableStateFlow<List<Finding>>(emptyList())
    /** ระดับรวมของพื้นที่ (ไม่นับรายการระดับปกติ) */
    val area = MutableStateFlow(Level.INFO)
    /** ทุกรายการที่เคยพบในรอบนี้ (ใช้ทำรายงาน) */
    val log = MutableStateFlow<Map<String, Finding>>(emptyMap())
    /** การเปลี่ยนระดับของแต่ละรายการ (เวลา, ระดับ) */
    val trail = MutableStateFlow<Map<String, List<Pair<Long, Level>>>>(emptyMap())
    val lastIncident = MutableStateFlow(0L)
    /** รายการที่ผู้ใช้กด "แจ้งผิด" ในรอบนี้ */
    val dismissed = MutableStateFlow<Set<String>>(emptySet())

    /** ค้างรายการที่หายไปไว้ช่วงสั้นๆ ก่อนเอาออก (ไม่ให้การ์ดโผล่-หายถี่) */
    private const val LINGER_MS = 12_000L
    /** เสียงที่ไม่ได้ยินซ้ำเกินเวลานี้ = หมดอายุ */
    private const val ACOUSTIC_TTL = 8_000L
    /** ระยะที่ถือว่า "ตามข้ามสถานที่" */
    private const val FOLLOW_M = 500.0
    /** สัญญาณคล้ายโดรนที่อยู่นิ่งนานเกินนี้ (ไม่มี Remote ID) = ลดระดับ "อยู่นิ่ง" */
    private const val STILL_MS = 10 * 60_000L
    /** ระยะที่ถือว่า "ที่เดิม" สำหรับสมุดจำโดรน */
    private const val SAME_PLACE_M = 300.0

    private val acDrone = setOf(Acoustic.Cls.SHAHED, Acoustic.Cls.FPV, Acoustic.Cls.FIXEDWING)

    fun active(): List<Finding> = list.value.filter { it.level != Level.INFO }

    private fun bandShort(b: Band) = when (b) {
        Band.WIFI24 -> "Wi‑Fi 2.4 GHz"; Band.WIFI5 -> "Wi‑Fi 5 GHz"; Band.WIFI6 -> "Wi‑Fi 6 GHz"; Band.BLE -> "Bluetooth"; else -> b.th
    }

    private fun bearingTo(lat: Double?, lon: Double?): Float? {
        val me = GeoStore.me.value ?: return null
        if (lat == null || lon == null) return null
        return GeoStore.bearing(me.lat, me.lon, lat, lon)
    }

    private fun rangeTo(lat: Double?, lon: Double?): String? {
        val me = GeoStore.me.value ?: return null
        if (lat == null || lon == null) return null
        return GeoStore.fmtDist(GeoStore.dist(me.lat, me.lon, lat, lon))
    }

    fun distWord(dbm: Float) = when { dbm >= -60 -> "ใกล้มาก"; dbm >= -72 -> "ใกล้"; dbm >= -85 -> "กลาง"; else -> "ไกล" }

    private fun macOf(id: String) = SigClass.mac(id)

    /** พิกัด + ที่มา · real = เป็นตำแหน่งของแหล่งสัญญาณจริง/ประมาณจากหลายจุด (ไม่ใช่ตำแหน่งเราเอง) */
    private data class Pos(val lat: Double, val lon: Double, val kind: String, val real: Boolean)

    /** ตำแหน่งของแหล่งสัญญาณ: ค่าประมาณจากหลายจุด หรือจุดที่เราพบครั้งแรก */
    private fun posOf(s: Sig): Pos? {
        GeoStore.estimate(s)?.let { e -> if (e.located && GeoStore.samplesOf(s.id).size >= 3) return Pos(e.lat, e.lon, "ตำแหน่งประมาณ", true) }
        GeoStore.samplesOf(s.id).firstOrNull()?.let { return Pos(it.lat, it.lon, "จุดที่พบ (ตำแหน่งเรา)", false) }
        GeoStore.fresh()?.let { return Pos(it.lat, it.lon, "จุดที่พบ (ตำแหน่งเรา)", false) }
        return null
    }

    /** แรงสัญญาณนิ่ง (ส่วนเบี่ยงเบนต่ำ) ในช่วง ~4 นาทีล่าสุด */
    private fun rssiSteady(id: String): Boolean {
        val h = Fusion.levelHist.value[id].orEmpty().filter { !it.isNaN() }
        if (h.size < 30) return false
        val m = h.average()
        val sd = kotlin.math.sqrt(h.sumOf { (it - m) * (it - m) } / h.size)
        return sd < 5.0
    }

    /** เราอยู่จุดเดิม (ตัวอย่างพิกัดช่วง 10 นาทีล่าสุดกระจายไม่เกิน 60 ม.) — ไม่มี GPS ถือว่าอยู่นิ่ง */
    private fun weStayed(id: String, now: Long): Boolean {
        val ss = GeoStore.samplesOf(id).filter { now - it.t < STILL_MS }
        if (ss.size < 2) return true
        val a = ss.first()
        return ss.all { GeoStore.dist(a.lat, a.lon, it.lat, it.lon) < 60 }
    }

    // ---------------------------------------------------------- สมุดจำโดรนข้ามรอบสแกน (V6.2)

    private data class Seen(val id: String, val first: Long, var last: Long, val lat: Double, val lon: Double, val label: String)
    private var seenMem: MutableMap<String, Seen>? = null
    private var seenDirty = 0L

    private fun seenMap(): MutableMap<String, Seen> = seenMem ?: run {
        val cut = System.currentTimeMillis() - 30L * 86_400_000
        Prefs.droneSeen.lines().mapNotNull { l ->
            val p = l.split('|'); if (p.size < 6) null
            else Seen(p[0], p[1].toLongOrNull() ?: 0, p[2].toLongOrNull() ?: 0, p[3].toDoubleOrNull() ?: 0.0, p[4].toDoubleOrNull() ?: 0.0, p[5])
        }.filter { it.last > cut }.associateBy { it.id }.toMutableMap().also { seenMem = it }
    }

    private fun saveSeen(now: Long, force: Boolean = false) {
        if (!force && now - seenDirty < 60_000) return
        seenDirty = now
        Prefs.droneSeen = seenMap().values.sortedBy { it.last }.takeLast(200)
            .joinToString("\n") { "${it.id}|${it.first}|${it.last}|${it.lat}|${it.lon}|${it.label}" }
    }

    /** คืนเวลาที่พบครั้งแรกในที่เดิม (ถ้าเคยพบก่อนรอบนี้) และบันทึกการพบครั้งนี้ */
    private fun seenBefore(keys: List<String>, label: String, now: Long, me: MyLoc?): Long? {
        val m = seenMap()
        val hit = keys.firstNotNullOfOrNull { m[it] }
        val same = hit != null && (me == null || (hit.lat == 0.0 && hit.lon == 0.0) || GeoStore.dist(hit.lat, hit.lon, me.lat, me.lon) < SAME_PLACE_M)
        val key = keys.minOrNull() ?: return null
        if (hit != null && same) {
            hit.last = now
            keys.forEach { k -> if (m[k] == null) m[k] = hit.copy(id = k) }
        } else {
            m[key] = Seen(key, now, now, me?.lat ?: 0.0, me?.lon ?: 0.0, label.replace('|', ' ').replace('\n', ' '))
            saveSeen(now, force = true)
        }
        saveSeen(now)
        return if (same) hit!!.first else null
    }

    fun forgetSeen() { seenMem = mutableMapOf(); Prefs.droneSeen = "" }
    fun seenCount(): Int = seenMap().size

    /** ระยะที่อุปกรณ์ "ตามเรามา": ห่างระหว่างจุดแรกที่พบกับตำแหน่งเราตอนนี้ (ขณะยังได้ยินอยู่) */
    fun followMeters(s: Sig): Double {
        val me = GeoStore.fresh() ?: return 0.0
        val first = GeoStore.samplesOf(s.id).firstOrNull() ?: return 0.0
        return GeoStore.dist(first.lat, first.lon, me.lat, me.lon)
    }

    // ---------------------------------------------------------- สมุดจดจำอุปกรณ์ที่ตามมา

    private fun memEntries(): List<Triple<String, Long, String>> =
        Prefs.followMem.lines().mapNotNull { l -> l.split('|').takeIf { it.size >= 3 }?.let { Triple(it[0], it[1].toLongOrNull() ?: 0L, it[2]) } }

    private fun remember(id: String, label: String) {
        val m = memEntries().filter { it.first != id } + Triple(id, System.currentTimeMillis(), label.replace('|', ' ').replace('\n', ' '))
        Prefs.followMem = m.takeLast(100).joinToString("\n") { "${it.first}|${it.second}|${it.third}" }
    }

    fun forget(id: String) { Prefs.followMem = memEntries().filter { it.first != id }.joinToString("\n") { "${it.first}|${it.second}|${it.third}" } }

    fun memory(): List<Triple<String, Long, String>> = memEntries()

    // ---------------------------------------------------------- อัปเดตทุกวินาที

    /** เรียกทุกวินาทีจาก Hub.tick() หลัง Fusion.update() */
    fun update() {
        val now = System.currentTimeMillis()
        val reg = GeoStore.registry.value
        val prev = log.value
        val gone = dismissed.value
        val out = mutableListOf<Finding>()
        fun first(id: String, fallback: Long) = minOf(prev[id]?.firstSeen ?: fallback, fallback)
        val me = GeoStore.fresh()

        // ---------- โดรน (วิทยุ + Remote ID + เสียง) ----------
        val ac = Acoustic.result.value
        val acFresh = now - Acoustic.lastDetect < ACOUSTIC_TTL
        val acOn = acFresh && ac.cls in acDrone && ac.conf >= 45
        val acSrc = if (acOn) FSource(SrcKind.MIC, "เสียงคล้ายโดรน", "${ac.cls.th} · f0 ${ac.f0.toInt()} Hz · มั่นใจ ${ac.conf}%", now) else null
        var acUsed = false
        val fixes = Locator.fixes.value
        Fusion.targets.value.forEach { t ->
            val src = mutableListOf<FSource>()
            t.sigs.forEach { s ->
                src += FSource(
                    if (s.band == Band.BLE) SrcKind.BLE else SrcKind.WIFI,
                    if (s.band == Band.BLE) "Bluetooth “${s.name}”" else "Wi‑Fi “${s.name}”",
                    "${bandShort(s.band)} · ${s.level.toInt()} dBm · MAC ${macOf(s.id)}", s.firstSeen,
                )
            }
            t.drone?.let { d -> src += FSource(SrcKind.RID, "Remote ID", "${d.source} · ${d.uasId ?: "ไม่ระบุ ID"}", d.seen) }
            if (acSrc != null && !acUsed) { src += acSrc; acUsed = true }
            val known = t.sigs.isNotEmpty() && t.sigs.all { it.id in reg }
            val fx = t.sigs.firstNotNullOfOrNull { fixes[it.id] }
            val bestSig = t.best
            val dLat = t.drone?.lat; val dLon = t.drone?.lon
            val pos: Pos? = when {
                dLat != null && dLon != null -> Pos(dLat, dLon, "Remote ID (พิกัดจริง)", true)
                fx != null -> Pos(fx.lat, fx.lon, "ตำแหน่งประมาณ (หาทิศ)", true)
                bestSig != null -> posOf(bestSig)
                else -> null
            }
            // V6.2: นับหลักฐานตาม "ชนิดเซนเซอร์" — MAC ติดกัน (…:70/…:71) หรือหลายย่าน = เครื่องเดียว นับเป็นวิทยุ 1 ชนิด
            val radioSig = t.sigs.isNotEmpty()
            val micOk = acSrc != null && src.contains(acSrc)
            val kinds = listOfNotNull(
                if (radioSig) "วิทยุ (Wi‑Fi/BLE)" else null,
                if (t.drone != null) "Remote ID" else null,
                if (micOk) "เสียง" else null,
            )
            val id = "drone-" + t.id
            val label = t.model?.name ?: t.title
            val before = if (radioSig && t.drone == null) seenBefore(t.sigs.map { it.id }, label, now, me) else null
            val sessionFirst = first(id, t.firstSeen)
            val stillFor = now - minOf(sessionFirst, before ?: sessionFirst)
            val still = t.drone == null && bestSig != null && stillFor >= STILL_MS && weStayed(bestSig.id, now) &&
                (rssiSteady(bestSig.id) || (before != null && before < sessionFirst - 60_000))
            val stillMin = stillFor / 60_000
            val fmtB = java.text.SimpleDateFormat("d/M HH:mm", java.util.Locale("th", "TH"))
            val beforeTxt = before?.takeIf { it < sessionFirst - 60_000 }?.let { " · เคยพบที่นี่ตั้งแต่ ${fmtB.format(it)}" } ?: ""
            val (lvl, why) = when {
                known -> Level.INFO to "อยู่ในทะเบียนฝ่ายเรา/รู้จักแล้ว"
                t.drone != null -> Level.ALERT to "มี Remote ID ยืนยันว่าเป็นโดรน"
                still -> Level.WATCH to "อุปกรณ์ลักษณะโดรนอยู่นิ่ง $stillMin นาที แรงสัญญาณคงที่ ไม่มี Remote ID — " +
                    "อาจเปิดวางไว้/ไม่ได้บิน หรือจัดประเภทผิด$beforeTxt · ถ้าเป็นของหน่วยกด “ฝ่ายเรา” ถ้าไม่ใช่โดรนกด “แจ้งผิด”"
                radioSig && micOk -> Level.ALERT to "ยืนยัน 2 ชนิดเซนเซอร์: วิทยุ + เสียงโดรนตรงกัน"
                radioSig && t.bands >= 2 -> Level.WATCH to "วิทยุชนิดเดียว (เครื่องเดียวกัน ${t.bands} ย่าน · ${t.sigs.size} MAC) — ยังไม่ยืนยัน$beforeTxt"
                t.sigs.size >= 2 -> Level.WATCH to "วิทยุชนิดเดียว (${t.sigs.size} MAC ของเครื่องเดียวกัน) — ชื่อ/ผู้ผลิตตรงรูปแบบโดรน ยังไม่ยืนยัน$beforeTxt"
                else -> Level.WATCH to "หลักฐานแหล่งเดียว (ชื่อ/ผู้ผลิตตรงรูปแบบโดรน) — ยังไม่ยืนยัน$beforeTxt"
            }
            out += Finding(
                id, FType.DRONE, lvl, FType.DRONE.th,
                listOfNotNull(label, if (t.drone != null) "Remote ID" else null, if (still) "อยู่นิ่ง" else null, if (known) "รู้จัก/ฝ่ายเรา" else null).joinToString(" · "),
                src, sessionFirst, t.lastSeen,
                t.sigs.sumOf { it.hits } + (if (t.drone != null) 1 else 0) + (if (acSrc != null && src.contains(acSrc)) 1 else 0),
                t.sigs.map { it.id }, t.id, t.best?.level,
                // ทิศ/ระยะคำนวณเฉพาะเมื่อมีตำแหน่งจริงของแหล่งสัญญาณ (ไม่ใช่ตำแหน่งเราเอง)
                if (pos?.real == true) bearingTo(pos.lat, pos.lon) else null,
                (if (pos?.real == true) rangeTo(pos.lat, pos.lon) else null) ?: t.best?.let { "~" + distWord(it.level) },
                if (still) "ต่ำ" else t.confidence, known,
                why = why + (if (kinds.isNotEmpty()) " [หลักฐาน: ${kinds.joinToString(" + ")}]" else ""), unconfirmed = lvl == Level.WATCH,
                lat = pos?.lat, lon = pos?.lon, posKind = pos?.kind, macs = t.sigs.map { macOf(it.id) },
            )
        }
        if (acOn && !acUsed) {
            // เสียงอย่างเดียว → สูงสุด "เฝ้าระวัง · ต้องยืนยัน" เสมอ
            out += Finding(
                "drone-ac", FType.DRONE, Level.WATCH, "เสียงคล้ายโดรน (ยังไม่ยืนยัน)",
                "${ac.cls.th} · ${ac.trend.th} · ยืนยันด้วยสายตา/วิทยุ",
                listOf(acSrc!!), first("drone-ac", now), now, 1, confidence = "ต่ำ",
                why = "ได้ยินจากเสียงอย่างเดียว — เครื่องยนต์รถ/มอเตอร์ไซค์/เครื่องปั่นไฟให้เสียงคล้ายกันได้",
                unconfirmed = true, lat = me?.lat, lon = me?.lon, posKind = me?.let { "จุดที่ได้ยิน (ตำแหน่งเรา)" }, f0 = ac.f0,
            )
        }
        SdrWatch.hits.value.filter { it.droneLikely && now - it.t < 120_000 }.take(3).forEach { h ->
            val id = "sdr-" + h.band
            out += Finding(
                id, FType.DRONE, Level.WATCH, "สัญญาณควบคุมโดรน (SDR)", "ย่าน ${h.band} · %.3f MHz · ${h.type}".format(h.freqHz / 1e6),
                listOf(FSource(SrcKind.SDR, "RTL‑SDR", "%.3f MHz · %.0f dB".format(h.freqHz / 1e6, h.level), h.t)),
                first(id, h.t), h.t, 1, confidence = "ต่ำ",
                why = "รูปแบบกระโดดความถี่คล้ายรีโมตโดรน — แหล่งเดียว ยังไม่ยืนยัน", unconfirmed = true,
                lat = me?.lat, lon = me?.lon, posKind = me?.let { "จุดที่รับได้ (ตำแหน่งเรา)" },
            )
        }

        // ---------- คลื่นแทรกแซง / GNSS ----------
        val st = Interference.state.value
        if (st.kind != Interference.Kind.NONE) {
            val gnssType = st.kind == Interference.Kind.GNSS_JAM || st.kind == Interference.Kind.SPOOFING
            val type = if (gnssType) FType.GNSS else FType.INTERFERENCE
            val id = "intf-" + type.name
            val since = first(id, now)
            val lasting = now - since >= 20_000
            val (lvl, why) = when {
                st.friendly -> Level.INFO to "ทำเครื่องหมายว่าเป็นฝ่ายเรา"
                (st.kind == Interference.Kind.JAMMING || st.kind == Interference.Kind.GNSS_JAM) && lasting ->
                    Level.ALERT to "สัญญาณหายพร้อมกันต่อเนื่องเกิน 20 วินาที"
                st.kind == Interference.Kind.JAMMING || st.kind == Interference.Kind.GNSS_JAM ->
                    Level.WATCH to "เพิ่งเริ่ม — ต้องต่อเนื่อง 20 วินาทีจึงยกเป็นเตือน"
                else -> Level.WATCH to st.detail
            }
            val src = mutableListOf<FSource>()
            if (!gnssType) {
                src += FSource(SrcKind.WIFI, "Wi‑Fi", "อุปกรณ์หายพร้อมกัน", now)
                src += FSource(SrcKind.BLE, "Bluetooth", "อุปกรณ์หายพร้อมกัน", now)
            }
            if (gnssType || st.kind == Interference.Kind.JAMMING) src += FSource(SrcKind.GNSS, "GNSS", Fusion.gnss.value.detail, now)
            out += Finding(
                id, type, lvl, st.kind.th, st.detail + if (st.friendly) " · ฝ่ายเรา" else "",
                src, since, now, src.size, confidence = "${st.conf}%", friendly = st.friendly,
                why = why, unconfirmed = !lasting, lat = me?.lat, lon = me?.lon, posKind = me?.let { "จุดที่พบ (ตำแหน่งเรา)" },
            )
        }

        // ---------- ดักฟัง / กล้องแอบถ่าย ----------
        // V6.4: รวม BSSID ของเครื่องเดียวกัน (ชื่อเดียวกันต่างย่าน / MAC ติดกัน) เป็นรายการเดียว
        fun devKey(x: Sweep.Suspect): String {
            val base = x.name.uppercase().replace(Regex("[ _-]?(2\\.?4\\s?G(HZ)?|5\\s?G(HZ)?|6\\s?G(HZ)?|EXT)$"), "").trim()
            return if (base.isNotBlank() && !base.startsWith("(")) "n:$base" else "m:" + macOf(x.id).drop(3).dropLast(3)
        }
        Sweep.suspects.value.groupBy { devKey(it) }.values.forEach { grp ->
            val s = grp.maxByOrNull { it.level }!!
            val id = "bug-" + grp.minOf { it.id }
            val sig = Hub.signals.value[s.id]
            val pos = sig?.let { posOf(it) }
            // V6.2: ชื่อเข้าข่ายกล้องแต่สัญญาณอ่อนมาก = น่าจะเป็นกล้องบ้าน/ร้านใกล้เคียง → ข้อมูลทั่วไป
            val weakCam = s.kind == Sweep.SKind.CAMERA && s.level < -78
            val multi = if (grp.size > 1) " · ${grp.size} สัญญาณของเครื่องเดียวกัน" else ""
            out += Finding(
                id, FType.EAVESDROP, if (weakCam) Level.INFO else Level.SUSPECT, s.kind.th, s.why + multi,
                grp.map { x -> FSource(if (x.band == Band.BLE) SrcKind.BLE else SrcKind.WIFI, x.name, "${x.why} · MAC ${macOf(x.id)}", x.since) },
                first(id, grp.minOf { it.since }), now, sig?.hits ?: 1, grp.map { it.id }, dbm = s.level,
                range = "~" + distWord(s.level), confidence = "ต่ำ",
                why = if (weakCam) "ชื่อเข้าข่ายกล้อง แต่สัญญาณอ่อน (${s.level.toInt()} dBm) อยู่ไกล — น่าจะเป็นกล้องของบ้าน/ร้านใกล้เคียง ถ้าแรงขึ้นเมื่อเข้าใกล้ห้อง ให้ตรวจหาจุด"
                    else "คัดกรองจากชื่อ/รูปแบบสัญญาณ — ยังไม่ยืนยัน ต้องตรวจด้วยสายตา/เครื่องตรวจเฉพาะ", unconfirmed = true,
                lat = pos?.lat, lon = pos?.lon, posKind = pos?.kind, macs = grp.map { macOf(it.id) },
            )
        }

        // ---------- อุปกรณ์ติดตาม: อยู่ใกล้นาน / ตามข้ามสถานที่ / เคยตามมาก่อน ----------
        val trkMs = Prefs.trackerMin * 60_000L
        val mem = memEntries().associateBy { it.first }
        val fmt = java.text.SimpleDateFormat("d/M HH:mm", java.util.Locale("th", "TH"))
        Hub.signals.value.values.filter { it.band == Band.BLE && it.id !in reg && now - it.seen < 20_000 && out.none { f -> it.id in f.sigIds } }
            .forEach { s ->
                val cat = SigClass.of(s, reg, emptyList()).cat
                // V6.4: อุปกรณ์ Find My ทั่วไปยังถูกเฝ้าดูว่า "ตามเรามา" หรือไม่ (เผื่อเป็นแท็กที่จัดประเภทไม่ได้)
                val candidate = s.tracker || s.cat.contains("Find My") || ((cat == SigCat.UNKNOWN || cat == SigCat.CAMERA) && !s.randomMac)
                if (!candidate) return@forEach
                val m = (now - s.firstSeen) / 60_000
                val moved = followMeters(s)
                val memo = mem[s.id]
                val (lvl, why) = when {
                    moved >= FOLLOW_M && s.tracker -> Level.ALERT to "แท็กติดตามตามเรามา ${GeoStore.fmtDist(moved)} ข้ามสถานที่"
                    moved >= FOLLOW_M -> Level.SUSPECT to "อุปกรณ์ BLE ตามเรามา ${GeoStore.fmtDist(moved)} — ถ้าเป็นของเรา ให้ทำเครื่องหมายฝ่ายเรา"
                    memo != null -> Level.WATCH to "เคยตามเรามาเมื่อ ${fmt.format(memo.second)} และกลับมาอีก"
                    s.tracker && now - s.firstSeen >= trkMs -> Level.WATCH to "แท็กติดตามอยู่ใกล้ต่อเนื่อง $m นาที"
                    else -> return@forEach
                }
                if (moved >= FOLLOW_M && memo == null) {
                    remember(s.id, s.cat)
                    Hub.addEvent(if (lvl == Level.ALERT) Sev.HIGH else Sev.WARN, "อุปกรณ์ตามข้ามสถานที่", "${s.cat} · ${GeoStore.fmtDist(moved)}", "follow-${s.id}")
                }
                val id = "trk-" + s.id
                val pos = posOf(s)
                out += Finding(
                    id, FType.TRACKER, lvl, if (moved >= FOLLOW_M) "อุปกรณ์ตามเรามา" else FType.TRACKER.th,
                    "${s.cat} · " + if (moved >= FOLLOW_M) "ตามมา ${GeoStore.fmtDist(moved)}" else "อยู่ใกล้ $m นาที",
                    listOf(FSource(SrcKind.BLE, s.cat, "${s.level.toInt()} dBm · MAC ${macOf(s.id)}", s.firstSeen)),
                    first(id, s.firstSeen), s.seen, s.hits, listOf(s.id), dbm = s.level, range = "~" + distWord(s.level),
                    confidence = if (s.tracker) "สูง" else "ต่ำ", why = why, unconfirmed = lvl != Level.ALERT,
                    lat = pos?.lat, lon = pos?.lon, posKind = pos?.kind, macs = listOf(macOf(s.id)),
                )
            }

        // ---------- สัญญาณใหม่ (เฉพาะโหมดตั้งรับ) ----------
        if (Guard.enabled.value) {
            val base = Guard.baseline.value.orEmpty()
            val fresh = Hub.signals.value.values.filter {
                it.id !in base && it.id !in reg && it.kind == Kind.NORMAL && !it.tracker &&
                    // V6.4: เสาโทรศัพท์ใหม่ = ปกติเมื่อเคลื่อนที่ · โหมดชุมชนไม่นับอุปกรณ์ส่วนตัว/Find My ที่เดินผ่าน
                    it.band != Band.CELL && !it.cat.contains("Find My") &&
                    !(Prefs.areaMode == 0 && (it.band == Band.BLE || SigClass.of(it, reg, emptyList()).cat == SigCat.PERSONAL)) &&
                    !(it.band == Band.BLE && it.randomMac) && it.level >= Prefs.newSigDbm &&
                    now - it.firstSeen < 600_000 && now - it.seen < Hub.windowOf(it.band) &&
                    out.none { f -> it.id in f.sigIds }
            }.sortedByDescending { it.level }
            if (fresh.isNotEmpty()) {
                out += Finding(
                    "new", FType.NEWSIG, Level.WATCH, FType.NEWSIG.th,
                    "เข้ามาใหม่ ${fresh.size} รายการ · แรงสุด ${fresh.first().level.toInt()} dBm",
                    fresh.take(5).map { s ->
                        FSource(if (s.band == Band.BLE) SrcKind.BLE else SrcKind.WIFI, s.name.ifBlank { s.cat }, "${bandShort(s.band)} · ${s.level.toInt()} dBm", s.firstSeen)
                    },
                    first("new", fresh.minOf { it.firstSeen }), now, fresh.size, fresh.map { it.id }, dbm = fresh.first().level,
                    why = "ไม่อยู่ในฐานสภาพแวดล้อมตอนเริ่มตั้งรับ", unconfirmed = true,
                    lat = me?.lat, lon = me?.lon, posKind = me?.let { "จุดที่พบ (ตำแหน่งเรา)" }, macs = fresh.take(5).map { macOf(it.id) },
                )
            }
        }

        // ---------- อากาศยาน (ข้อมูลทั่วไป) ----------
        val planes = Air.planes.value
        if (planes.isNotEmpty()) {
            val mil = planes.filter { it.mil }
            out += Finding(
                "air", FType.AIRCRAFT, if (mil.isNotEmpty()) Level.WATCH else Level.INFO,
                FType.AIRCRAFT.th + " ${planes.size} ลำ",
                (if (mil.isNotEmpty()) "อากาศยานทหาร ${mil.size} ลำ · " else "") +
                    planes.take(3).joinToString(" · ") { p -> p.label + (p.altFt?.let { " ${it / 1000}k ft" } ?: "") },
                planes.take(5).map { p -> FSource(SrcKind.AIR, p.label, (p.type ?: "ADS‑B") + (p.altFt?.let { " · $it ft" } ?: ""), now) },
                first("air", now), now, planes.size,
                why = if (mil.isNotEmpty()) "มีอากาศยานทหารในรัศมี" else "เที่ยวบินปกติที่ส่ง ADS‑B",
            )
        }

        // ---------- กิจกรรม RF จาก SDR (ADS-B 1090 / รีโมต 433·915) — ตรวจกิจกรรม ไม่ถอดรหัส ----------
        RfBandWatch.hits.value.forEach { h ->
            val lvl = if (h.jam) Level.ALERT else if (h.margin >= 20f) Level.WATCH else Level.SUSPECT
            val detail = if (h.jam) "%.0f MHz · ครอบคลุม %.0f%% · ยกทั้งแถบ (ลักษณะการแจม)".format(h.hz / 1e6, h.occ * 100)
            else "%.0f MHz · แรง %.0f dBm · เหนือพื้น %.0f dB".format(h.hz / 1e6, h.db, h.margin)
            out += Finding(
                h.key, h.type, lvl, h.label, detail,
                listOf(FSource(SrcKind.SDR, "SDR ${"%.3f".format(h.hz / 1e6)} MHz", if (h.jam) "ตรวจการแจม (ยกทั้งแถบ)" else "กิจกรรม (ยังไม่ถอดรหัส)", h.t)),
                first(h.key, h.t), h.t, 1,
                dbm = h.db, confidence = if (h.jam) "กลาง" else "ต่ำ", why = h.why, unconfirmed = true,
                lat = me?.lat, lon = me?.lon, posKind = me?.let { "หาทิศแหล่งรบกวนได้ที่ปุ่มหาทิศ" },
            )
        }

        // ---------- ตัดรายการที่ผู้ใช้แจ้งผิด · ค้างรายการที่เพิ่งหายไว้ช่วงสั้น ----------
        val live = out.filter { it.id !in gone }
        val liveIds = live.map { it.id }.toSet()
        val linger = list.value.filter { it.id !in liveIds && it.id !in gone && now - it.lastSeen < LINGER_MS }
        // เรียงแบบคงที่: ระดับก่อน แล้วตามเวลาที่พบครั้งแรก (ไม่กระโดดทุกวินาที)
        val sorted = (live + linger).sortedWith(compareByDescending<Finding> { it.level.rank }.thenBy { it.firstSeen }.thenBy { it.id })
        list.value = sorted
        area.value = sorted.filter { it.level != Level.INFO }.maxByOrNull { it.level.rank }?.level ?: Level.INFO
        if (area.value != Level.INFO) lastIncident.value = now
        OpLog.onUpdate(sorted, area.value, now)

        if (live.isNotEmpty()) {
            log.value = prev + live.associateBy { it.id }
            val tr = trail.value.toMutableMap()
            live.forEach { f ->
                val l = tr[f.id].orEmpty()
                if (l.isEmpty() || l.last().second != f.level) tr[f.id] = (l + (now to f.level)).takeLast(50)
            }
            trail.value = tr
        }
    }

    /** ผู้ใช้แจ้งว่า "ไม่ใช่ของจริง" — ซ่อนในรอบนี้ และเก็บเป็นตัวอย่างไว้ปรับกฎ */
    fun dismiss(f: Finding) {
        dismissed.value = dismissed.value + f.id
        list.value = list.value.filter { it.id != f.id }
        log.value = log.value - f.id
        area.value = list.value.filter { it.level != Level.INFO }.maxByOrNull { it.level.rank }?.level ?: Level.INFO
        if (f.id == "drone-ac") {
            Acoustic.suppress(f.f0)
            Acoustic.capture("แจ้งผิด")
        }
        Prefs.falseCount = Prefs.falseCount + 1
        Hub.addEvent(Sev.INFO, "ผู้ใช้แจ้งผิด", "${f.title} — ${f.sub}", "fp-${f.id}")
    }

    /** หยุดสแกน: เลิกแสดงสถานะสด (ประวัติใน log ยังอยู่สำหรับรายงาน) */
    fun stopped() {
        seenMem?.let { saveSeen(System.currentTimeMillis(), force = true) }
        list.value = emptyList(); area.value = Level.INFO
        OpLog.session(false)
    }

    fun clear() {
        Review.clear()
        seenMem?.let { saveSeen(System.currentTimeMillis(), force = true) }
        list.value = emptyList(); area.value = Level.INFO; log.value = emptyMap(); trail.value = emptyMap()
        lastIncident.value = 0; dismissed.value = emptySet()
    }
}
