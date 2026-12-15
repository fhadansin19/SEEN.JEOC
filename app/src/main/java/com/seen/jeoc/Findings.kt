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

    /** เรียกทุกวินาทีจาก Hub.tick() หลัง Fusion.update() */
    fun update() {
        val now = System.currentTimeMillis()
        val reg = GeoStore.registry.value
        val prev = log.value
        val out = mutableListOf<Finding>()
        fun first(id: String, fallback: Long) = minOf(prev[id]?.firstSeen ?: fallback, fallback)

        // ---------- โดรน (วิทยุ + Remote ID + เสียง) ----------
        val ac = Acoustic.result.value
        val acOn = ac.cls in acDrone && ac.conf >= 50
        val acSrc = if (acOn) FSource(SrcKind.MIC, "เสียงใบพัด/เครื่องยนต์", "${ac.cls.th} · f0 ${ac.f0.toInt()} Hz · มั่นใจ ${ac.conf}%", now)
        else if (Hub.audioHum.value) FSource(SrcKind.MIC, "เสียงใบพัด", "โทนเด่น ${Hub.audioPeakHz.value.toInt()} Hz", now) else null
        var acUsed = false
        val fixes = Locator.fixes.value
        Fusion.targets.value.forEach { t ->
            val src = mutableListOf<FSource>()
            t.sigs.forEach { s ->
                src += FSource(
                    if (s.band == Band.BLE) SrcKind.BLE else SrcKind.WIFI,
                    if (s.band == Band.BLE) "Bluetooth “${s.name}”" else "Wi‑Fi “${s.name}”",
                    "${bandShort(s.band)} · ${s.level.toInt()} dBm · MAC ซ่อนไว้", s.firstSeen,
                )
            }
            t.drone?.let { d -> src += FSource(SrcKind.RID, "Remote ID", "${d.source} · ${d.uasId ?: "ไม่ระบุ ID"}", d.seen) }
            if (acSrc != null && !acUsed) { src += acSrc; acUsed = true }
            val known = t.sigs.isNotEmpty() && t.sigs.all { it.id in reg }
            val fx = t.sigs.firstNotNullOfOrNull { fixes[it.id] }
            val lat = t.drone?.lat ?: fx?.lat
            val lon = t.drone?.lon ?: fx?.lon
            val lvl = when { known -> Level.INFO; t.drone != null || t.sources >= 2 -> Level.ALERT; else -> Level.WATCH }
            val id = "drone-" + t.id
            out += Finding(
                id, FType.DRONE, lvl, FType.DRONE.th,
                listOfNotNull(t.model?.name ?: t.title, if (t.drone != null) "Remote ID" else null, if (known) "รู้จัก/ฝ่ายเรา" else null).joinToString(" · "),
                src, first(id, t.firstSeen), t.lastSeen,
                t.sigs.sumOf { it.hits } + (if (t.drone != null) 1 else 0) + (if (acSrc != null && src.contains(acSrc)) 1 else 0),
                t.sigs.map { it.id }, t.id, t.best?.level, bearingTo(lat, lon),
                rangeTo(lat, lon) ?: t.best?.let { "~" + distWord(it.level) }, t.confidence, known,
            )
        }
        if (acOn && !acUsed) {
            val lvl = if (ac.cls == Acoustic.Cls.SHAHED && ac.conf >= 70) Level.ALERT else Level.WATCH
            out += Finding(
                "drone-ac", FType.DRONE, lvl, "โดรน (จากเสียง)", "${ac.cls.th} · ${ac.trend.th} · ยังไม่ยืนยันทางวิทยุ",
                listOf(acSrc!!), first("drone-ac", now), now, 1, confidence = if (ac.conf >= 75) "กลาง" else "ต่ำ",
            )
        }
        SdrWatch.hits.value.filter { it.droneLikely && now - it.t < 120_000 }.take(3).forEach { h ->
            val id = "sdr-" + h.band
            out += Finding(
                id, FType.DRONE, Level.WATCH, "สัญญาณควบคุมโดรน (SDR)", "ย่าน ${h.band} · %.3f MHz · ${h.type}".format(h.freqHz / 1e6),
                listOf(FSource(SrcKind.SDR, "RTL‑SDR", "%.3f MHz · %.0f dB".format(h.freqHz / 1e6, h.level), h.t)),
                first(id, h.t), h.t, 1, dbm = null, confidence = "ต่ำ",
            )
        }

        // ---------- คลื่นแทรกแซง / GNSS ----------
        val st = Interference.state.value
        if (st.kind != Interference.Kind.NONE) {
            val gnssType = st.kind == Interference.Kind.GNSS_JAM || st.kind == Interference.Kind.SPOOFING
            val type = if (gnssType) FType.GNSS else FType.INTERFERENCE
            val lvl = when {
                st.friendly -> Level.INFO
                st.kind == Interference.Kind.JAMMING || st.kind == Interference.Kind.GNSS_JAM -> Level.ALERT
                else -> Level.WATCH
            }
            val src = mutableListOf<FSource>()
            if (!gnssType) {
                src += FSource(SrcKind.WIFI, "Wi‑Fi", "อุปกรณ์หายพร้อมกัน", now)
                src += FSource(SrcKind.BLE, "Bluetooth", "อุปกรณ์หายพร้อมกัน", now)
            }
            if (gnssType || st.kind == Interference.Kind.JAMMING) {
                src += FSource(SrcKind.GNSS, "GNSS", Fusion.gnss.value.detail, now)
            }
            val id = "intf-" + type.name
            out += Finding(
                id, type, lvl, st.kind.th, st.detail + if (st.friendly) " · ฝ่ายเรา" else "",
                src, first(id, now), now, src.size, confidence = "${st.conf}%", friendly = st.friendly,
            )
        }

        // ---------- ดักฟัง / กล้องแอบถ่าย ----------
        Sweep.suspects.value.forEach { s ->
            val id = "bug-" + s.id
            out += Finding(
                id, FType.EAVESDROP, Level.SUSPECT, s.kind.th, s.why,
                listOf(FSource(if (s.band == Band.BLE) SrcKind.BLE else SrcKind.WIFI, s.name, s.why, s.since)),
                first(id, s.since), now, Hub.signals.value[s.id]?.hits ?: 1, listOf(s.id), dbm = s.level,
                range = "~" + distWord(s.level), confidence = "ต่ำ",
            )
        }

        // ---------- อุปกรณ์ติดตามที่ตามมานาน ----------
        val trkMs = Prefs.trackerMin * 60_000L
        Hub.signals.value.values.filter { it.tracker && it.id !in reg && now - it.firstSeen >= trkMs && now - it.seen < 20_000 }
            .forEach { s ->
                val id = "trk-" + s.id
                val m = (now - s.firstSeen) / 60_000
                out += Finding(
                    id, FType.TRACKER, Level.WATCH, FType.TRACKER.th, "${s.cat} · อยู่ใกล้ต่อเนื่อง $m นาที",
                    listOf(FSource(SrcKind.BLE, s.cat, "${s.level.toInt()} dBm · MAC ซ่อนไว้", s.firstSeen)),
                    first(id, s.firstSeen), s.seen, s.hits, listOf(s.id), dbm = s.level, range = "~" + distWord(s.level),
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
                val id = "new"
                out += Finding(
                    id, FType.NEWSIG, Level.WATCH, FType.NEWSIG.th,
                    "เข้ามาใหม่ ${fresh.size} รายการ · แรงสุด ${fresh.first().level.toInt()} dBm",
                    fresh.take(5).map { s ->
                        FSource(if (s.band == Band.BLE) SrcKind.BLE else SrcKind.WIFI, s.name.ifBlank { s.cat }, "${bandShort(s.band)} · ${s.level.toInt()} dBm", s.firstSeen)
                    },
                    first(id, fresh.minOf { it.firstSeen }), now, fresh.size, fresh.map { it.id }, dbm = fresh.first().level,
                )
            }
        }

        // ---------- อากาศยาน (ข้อมูลทั่วไป) ----------
        val planes = Air.planes.value
        if (planes.isNotEmpty()) {
            val mil = planes.filter { it.mil }
            val id = "air"
            out += Finding(
                id, FType.AIRCRAFT, if (mil.isNotEmpty()) Level.WATCH else Level.INFO,
                FType.AIRCRAFT.th + " ${planes.size} ลำ",
                (if (mil.isNotEmpty()) "อากาศยานทหาร ${mil.size} ลำ · " else "") +
                    planes.take(3).joinToString(" · ") { p -> p.label + (p.altFt?.let { " ${it / 1000}k ft" } ?: "") },
                planes.take(5).map { p -> FSource(SrcKind.AIR, p.label, (p.type ?: "ADS‑B") + (p.altFt?.let { " · $it ft" } ?: ""), now) },
                first(id, now), now, planes.size,
            )
        }

        val sorted = out.sortedWith(compareByDescending<Finding> { it.level.rank }.thenByDescending { it.lastSeen })
        list.value = sorted
        area.value = sorted.filter { it.level != Level.INFO }.maxByOrNull { it.level.rank }?.level ?: Level.INFO
        if (area.value != Level.INFO) lastIncident.value = now

        if (sorted.isNotEmpty()) {
            log.value = prev + sorted.associateBy { it.id }
            val tr = trail.value.toMutableMap()
            sorted.forEach { f ->
                val l = tr[f.id].orEmpty()
                if (l.isEmpty() || l.last().second != f.level) tr[f.id] = (l + (now to f.level)).takeLast(50)
            }
            trail.value = tr
        }
    }

    fun clear() {
        list.value = emptyList(); area.value = Level.INFO; log.value = emptyMap(); trail.value = emptyMap(); lastIncident.value = 0
    }
}
