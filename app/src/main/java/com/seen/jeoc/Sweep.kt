package com.seen.jeoc

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * V6 — คัดกรองเครื่องดักฟัง / กล้องแอบถ่าย จากสัญญาณวิทยุ (คัดกรองเบื้องต้น ไม่การันตี)
 *
 * ฮิวริสติก:
 *  - Wi‑Fi ชื่อเข้าข่ายกล้อง/โมดูล IoT ราคาถูก (IPC, CAM, DVR, V380, ESP- ฯลฯ)
 *  - Wi‑Fi ซ่อนชื่อ สัญญาณแรง อยู่นิ่งนาน
 *  - BLE ที่อยู่คงที่ (ไม่สุ่ม MAC) ไม่ทราบผู้ผลิต อยู่จุดเดิมนาน หรือชื่อเข้าข่ายเครื่องบันทึก
 * อุปกรณ์ที่บันทึกในตัวโดยไม่ส่งสัญญาณ หรือจับคู่ Bluetooth แล้วไม่โฆษณา — มือถือมองไม่เห็น
 */
object Sweep {
    enum class SKind(val th: String, val tag: String) { CAMERA("กล้องแอบถ่าย", "กล้อง?"), LISTEN("อุปกรณ์ดักฟัง", "ดักฟัง?"), WATCH("นาฬิกา / สายรัดข้อมือ", "นาฬิกา") }

    data class Suspect(
        val id: String, val kind: SKind, val band: Band, val name: String,
        val why: String, val level: Float, val since: Long,
    )

    val suspects = MutableStateFlow<List<Suspect>>(emptyList())
    val normalCount = MutableStateFlow(0)
    val active = MutableStateFlow(false)
    val startedAt = MutableStateFlow(0L)
    val selected = MutableStateFlow<String?>(null)
    /** ความแรงของสัญญาณที่เลือก (ย้อนหลัง ~60 วินาที) ใช้ทำมาตรวัดใกล้–ไกล */
    val trail = MutableStateFlow<List<Float>>(emptyList())

    val camName = Regex(
        // V6.4: CAM ไม่นับ CAMP/CAMPUS/CAMBODIA/CAMRY ฯลฯ · V6.3: เพิ่มยี่ห้อกล้อง/NVR/IoT ที่พบบ่อยในไทย (ฐานออฟไลน์ ปรับได้จากข้อมูลฝ่ายไซเบอร์)
        "HIK|DAHUA|IPC|CAM(?!P|BOD|EL|RY|ILLE|BRIDGE|ARO)|EZVIZ|IMOU|V380|TAPO|YI_|DVR|NVR|WYZE|YOOSEE|ICSEE|CAMHI|LOOKCAM|HDWIFI|HD-WIFI|HD_WIFI|MINIDV|SPY|P2P|JX-|BK72|ESP[-_]|" +
            "UNIVIEW|UNV[-_]|TIANDY|XMEYE|HIVIEW|JOOAN|EYE4|REOLINK|IMILAB|MIJIA|ANNKE|HISEEU|VICOHOME|AOSU|EUFY|CLOUDEDGE|LITOKAM|HIKVISION|WATASHI|PSI[-_]|INFOSAT|TUYA[-_]?CAM|SMARTLIFE[-_]?CAM",
    )
    private val recName = Regex("REC|VOICE|AUDIO|RECORDER|SPY|BUG|MIC|LISTEN|DICTA")
    private val knownBleCat = Regex("Apple|Samsung|Windows|Google|หูฟัง|สุขภาพ|ติดตาม|iBeacon|Eddystone|Remote ID")
    private val unknownVendors = setOf("Nordic", "Espressif", "Cypress", "Texas Instruments")

    private fun mins(now: Long, since: Long) = ((now - since) / 60_000).coerceAtLeast(0)
    private fun bandShort(b: Band) = when (b) { Band.WIFI24 -> "2.4 GHz"; Band.WIFI5 -> "5 GHz"; Band.WIFI6 -> "6 GHz"; else -> "BLE" }

    /** เรียกทุกวินาทีจาก Hub.tick() */
    fun update() {
        val now = System.currentTimeMillis()
        val reg = GeoStore.registry.value
        val sigs = Hub.signals.value.values.filter { now - it.seen < Hub.windowOf(it.band) * 2 }
        val out = mutableListOf<Suspect>()
        var considered = 0
        for (s in sigs) {
            val wifi = s.band == Band.WIFI24 || s.band == Band.WIFI5 || s.band == Band.WIFI6
            if (!wifi && s.band != Band.BLE) continue
            considered++
            if (s.id in reg || s.kind == Kind.DRONE || s.tracker) continue
            val up = s.name.uppercase()
            val st = Strength.of(s.band, s.level).th
            val m = mins(now, s.firstSeen)
            if (wifi) {
                val hidden = s.name == "(ซ่อนชื่อ)"
                when {
                    !hidden && camName.containsMatchIn(up) -> out += Suspect(
                        s.id, SKind.CAMERA, s.band, "Wi‑Fi “${s.name}”",
                        "ชื่อเข้าข่ายกล้อง IP/IoT · ${bandShort(s.band)} · สัญญาณ$st", s.level, s.firstSeen,
                    )
                    hidden && s.level > -60 && m >= 5 -> out += Suspect(
                        s.id, SKind.CAMERA, s.band, "Wi‑Fi ซ่อนชื่อ",
                        "ซ่อนชื่อ สัญญาณแรง อยู่นิ่ง $m นาที · ${bandShort(s.band)}", s.level, s.firstSeen,
                    )
                }
            } else {
                val named = s.name.isNotBlank() && s.name != s.cat
                when {
                    SigClass.of(s, reg, emptyList()).cat == SigCat.WATCH -> out += Suspect(
                        s.id, SKind.WATCH, s.band, if (named) "นาฬิกา “${s.name}”" else "นาฬิกา / สายรัดข้อมือ",
                        "นาฬิกา/สายรัดข้อมือ · สัญญาณ$st · เลือกเพื่อตามล่า", s.level, s.firstSeen,
                    )
                    named && recName.containsMatchIn(up) -> out += Suspect(
                        s.id, SKind.LISTEN, s.band, "BLE “${s.name}”",
                        "ชื่อเข้าข่ายเครื่องบันทึกเสียง · สัญญาณ$st", s.level, s.firstSeen,
                    )
                    !s.randomMac && (s.vendor == null || s.vendor in unknownVendors || s.vendor.startsWith("ผู้ผลิต 0x")) &&
                        !knownBleCat.containsMatchIn(s.cat) && s.level > -72 && m >= 8 -> out += Suspect(
                        s.id, SKind.LISTEN, s.band, if (named) "BLE “${s.name}”" else "อุปกรณ์ BLE ไม่รู้จัก",
                        "อยู่นิ่งจุดเดิม $m นาที · " + (if (named) "ผู้ผลิตไม่ทราบ" else "ไม่มีชื่อ"), s.level, s.firstSeen,
                    )
                }
            }
        }
        suspects.value = out.sortedByDescending { it.level }
        normalCount.value = (considered - out.size).coerceAtLeast(0)

        if (active.value) {
            if (selected.value == null || out.none { it.id == selected.value }) {
                val keep = selected.value?.let { id -> Hub.signals.value[id] }
                if (keep == null) selected.value = out.firstOrNull()?.id
            }
            val lv = selected.value?.let { id -> Hub.signals.value[id]?.takeIf { now - it.seen < Hub.windowOf(it.band) * 2 }?.level } ?: Float.NaN
            trail.value = (trail.value + lv).takeLast(60)
        }
    }

    fun start(id: String? = null) {
        active.value = true; startedAt.value = System.currentTimeMillis()
        selected.value = id ?: suspects.value.firstOrNull()?.id; trail.value = emptyList()
        Hub.addEvent(Sev.INFO, "เริ่มตรวจหาดักฟัง/กล้อง", "")
    }

    fun stop() { active.value = false; runCatching { HuntAudio.stop() } }

    fun select(id: String) { selected.value = id; trail.value = emptyList() }

    fun markSafe(id: String) {
        if (!GeoStore.isRegistered(id)) GeoStore.toggleRegistry(id)
        val n = Hub.signals.value[id]?.name ?: id
        Hub.addEvent(Sev.INFO, "ทำเครื่องหมายปลอดภัย", n)
        if (selected.value == id) selected.value = null
    }

    /** 0–5 แท่ง จากความแรง −90…−35 dBm */
    fun bars(level: Float): Int = if (level.isNaN()) 0 else (((level + 90f) / 55f) * 5f).toInt().coerceIn(0, 5)

    /** "ใกล้ขึ้น / ห่างออก / คงที่" เทียบ 5 วินาทีล่าสุดกับ 10 วินาทีก่อนหน้า */
    fun trend(): Pair<String, Float> {
        val t = trail.value.filter { !it.isNaN() }
        if (t.size < 6) return "กำลังวัด…" to 0f
        val now = t.takeLast(5).average().toFloat()
        val before = t.dropLast(5).takeLast(10).average().toFloat()
        val d = now - before
        return when { d >= 3f -> "ใกล้ขึ้น"; d <= -3f -> "ห่างออก"; else -> "คงที่" } to d
    }

    fun reset() { suspects.value = emptyList(); active.value = false; selected.value = null; trail.value = emptyList() }
}
