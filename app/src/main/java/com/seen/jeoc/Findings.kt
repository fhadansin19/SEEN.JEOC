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

    /** ตำแหน่งที่ได้มาจากตัวเราเอง ไม่ใช่ตำแหน่งของเป้าหมาย → ห้ามคำนวณทิศ/ระยะจากจุดนี้ */
    private fun ownPos(kind: String?) = kind != null && kind.contains("ตำแหน่งเรา")

    fun distWord(dbm: Float) = when { dbm >= -60 -> "ใกล้มาก"; dbm >= -72 -> "ใกล้"; dbm >= -85 -> "กลาง"; else -> "ไกล" }

    private fun macOf(id: String) = SigClass.mac(id)

    /** ตำแหน่งของแหล่งสัญญาณ: ค่าประมาณจากหลายจุด หรือจุดที่เราพบครั้งแรก */
    private fun posOf(s: Sig): Triple<Double, Double, String>? {
        GeoStore.estimate(s)?.let { e -> if (GeoStore.samplesOf(s.id).size >= 3) return Triple(e.lat, e.lon, "ตำแหน่งประมาณ") }
        GeoStore.samplesOf(s.id).firstOrNull()?.let { return Triple(it.lat, it.lon, "จุดที่พบ (ตำแหน่งเรา)") }
        GeoStore.fresh()?.let { return Triple(it.lat, it.lon, "จุดที่พบ (ตำแหน่งเรา)") }
        return null
    }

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
            val pos: Triple<Double?, Double?, String>? = when {
                dLat != null && dLon != null -> Triple(dLat, dLon, "Remote ID (พิกัดจริง)")
                fx != null -> Triple(fx.lat, fx.lon, "ตำแหน่งประมาณ (หาทิศ)")
                bestSig != null -> posOf(bestSig)
                else -> null
            }
            val radio = t.sigs.isNotEmpty() || t.drone != null
            val sourcesN = t.sources + (if (acSrc != null && src.contains(acSrc)) 1 else 0)
            val (lvl, why) = when {
                known -> Level.INFO to "อยู่ในทะเบียนฝ่ายเรา/รู้จักแล้ว"
                t.drone != null -> Level.ALERT to "มี Remote ID ยืนยันว่าเป็นโดรน"
                radio && sourcesN >= 2 -> Level.ALERT to "ยืนยันจาก $sourcesN แหล่งต่างชนิด (Wi‑Fi + Bluetooth/เสียง)"
                else -> Level.WATCH to "หลักฐานแหล่งเดียว (ชื่อ/ผู้ผลิตตรงรูปแบบโดรน ไม่มี Remote ID) — ยังไม่ยืนยัน"
            }
            val id = "drone-" + t.id
            out += Finding(
                id, FType.DRONE, lvl, FType.DRONE.th,
                listOfNotNull(t.model?.name ?: t.title, if (t.drone != null) "Remote ID" else null, if (known) "รู้จัก/ฝ่ายเรา" else null).joinToString(" · "),
                src, first(id, t.firstSeen), t.lastSeen,
                t.sigs.sumOf { it.hits } + (if (t.drone != null) 1 else 0) + (if (acSrc != null && src.contains(acSrc)) 1 else 0),
                t.sigs.map { it.id }, t.id, t.best?.level, if (ownPos(pos?.third)) null else bearingTo(pos?.first, pos?.second),
                (if (ownPos(pos?.third)) null else rangeTo(pos?.first, pos?.second)) ?: t.best?.let { "~" + distWord(it.level) }, t.confidence, known,
                why = why, unconfirmed = lvl == Level.WATCH,
                lat = pos?.first, lon = pos?.second, posKind = pos?.third, macs = t.sigs.map { macOf(it.id) },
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
        Sweep.suspects.value.forEach { s ->
            val id = "bug-" + s.id
            val sig = Hub.signals.value[s.id]
            val pos = sig?.let { posOf(it) }
            out += Finding(
                id, FType.EAVESDROP, Level.SUSPECT, s.kind.th, s.why,
                listOf(FSource(if (s.band == Band.BLE) SrcKind.BLE else SrcKind.WIFI, s.name, "${s.why} · MAC ${macOf(s.id)}", s.since)),
                first(id, s.since), now, sig?.hits ?: 1, listOf(s.id), dbm = s.level,
                range = "~" + distWord(s.level), confidence = "ต่ำ",
                why = "คัดกรองจากรูปแบบสัญญาณ — ยังไม่ยืนยัน ต้องตรวจด้วยเครื่องตรวจเฉพาะ", unconfirmed = true,
                lat = pos?.first, lon = pos?.second, posKind = pos?.third, macs = listOf(macOf(s.id)),
            )
        }

        // ---------- อุปกรณ์ติดตาม: อยู่ใกล้นาน / ตามข้ามสถานที่ / เคยตามมาก่อน ----------
        val trkMs = Prefs.trackerMin * 60_000L
        val mem = memEntries().associateBy { it.first }
        val fmt = java.text.SimpleDateFormat("d/M HH:mm", java.util.Locale("th", "TH"))
        Hub.signals.value.values.filter { it.band == Band.BLE && it.id !in reg && now - it.seen < 20_000 && out.none { f -> it.id in f.sigIds } }
            .forEach { s ->
                val cat = SigClass.of(s, reg, emptyList()).cat
                val candidate = s.tracker || ((cat == SigCat.UNKNOWN || cat == SigCat.CAMERA) && !s.randomMac)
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
                    lat = pos?.first, lon = pos?.second, posKind = pos?.third, macs = listOf(macOf(s.id)),
                )
            }

        // ---------- สัญญาณใหม่ (เฉพาะโหมดตั้งรับ) ----------
        if (Guard.enabled.value) {
            val base = Guard.baseline.value.orEmpty()
            val fresh = Hub.signals.value.values.filter {
                it.id !in base && it.id !in reg && it.kind == Kind.NORMAL && !it.tracker &&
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

        // ---------- ตัดรายการที่ผู้ใช้แจ้งผิด · ค้างรายการที่เพิ่งหายไว้ช่วงสั้น ----------
        val live = out.filter { it.id !in gone }
        val liveIds = live.map { it.id }.toSet()
        val linger = list.value.filter { it.id !in liveIds && it.id !in gone && now - it.lastSeen < LINGER_MS }
        // เรียงแบบคงที่: ระดับก่อน แล้วตามเวลาที่พบครั้งแรก (ไม่กระโดดทุกวินาที)
        val sorted = (live + linger).sortedWith(compareByDescending<Finding> { it.level.rank }.thenBy { it.firstSeen }.thenBy { it.id })
        list.value = sorted
        area.value = sorted.filter { it.level != Level.INFO }.maxByOrNull { it.level.rank }?.level ?: Level.INFO
        if (area.value != Level.INFO) lastIncident.value = now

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
        list.value = emptyList(); area.value = Level.INFO
    }

    fun clear() {
        list.value = emptyList(); area.value = Level.INFO; log.value = emptyMap(); trail.value = emptyMap()
        lastIncident.value = 0; dismissed.value = emptySet()
    }
}
