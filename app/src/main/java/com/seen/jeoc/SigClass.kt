package com.seen.jeoc

/**
 * V6.1 — จัดประเภทสัญญาณ 2 ขั้น
 *  ขั้น 1: สัญญาณนี้ "คืออะไร" (ประเภท + ความมั่นใจของการจัดประเภท)
 *  ขั้น 2: "ต้องเฝ้าระวังไหม" (ระดับ + เหตุผลสั้นๆ ว่าทำไม)
 * ไม่รู้ก็บอกว่า "ไม่ทราบประเภท" แทนการเดา
 */
enum class SigCat(val th: String) {
    DRONE("โดรน / รีโมต"),
    CAMERA("กล้อง / IoT"),
    TRACKER("แท็กติดตาม"),
    PERSONAL("อุปกรณ์ส่วนตัว"),
    WATCH("นาฬิกา / สายรัดข้อมือ"),
    PHONE("โทรศัพท์มือถือ"),
    AP("จุดกระจาย Wi‑Fi / เราเตอร์"),
    CELL("เสาสัญญาณมือถือ"),
    UNKNOWN("ไม่ทราบประเภท"),
}

data class SigView(
    val sig: Sig,
    val cat: SigCat,
    val catConf: String,   // ความมั่นใจของการจัดประเภท: สูง/กลาง/ต่ำ
    val level: Level,
    val why: String,       // ทำไมถึงอยู่ระดับนี้
)

object SigClass {
    private val personalBle = Regex("หูฟัง|สุขภาพ|นาฬิกา|Apple|Samsung|Google|Windows|มือถือ|Xiaomi|Huawei|Fitbit|Garmin|Sony|Bose|JBL", RegexOption.IGNORE_CASE)
    private val personalName = Regex("BUDS|AIRPODS|WATCH|BAND|IPHONE|GALAXY|PHONE|JBL|SONY|WH-|WF-|FREEBUDS|REDMI|OPPO|VIVO|PIXEL|POCO|REALME|ANDROIDAP|HUAWEI")
    // V7.8: แยกนาฬิกา/สายรัดข้อมือออกจาก BLE ทั่วไป
    private val watchName = Regex("WATCH|GARMIN|AMAZFIT|FITBIT|WEAR ?OS|MI ?BAND|SMART ?BAND|GALAXY ?FIT|HONOR ?BAND|HUAWEI ?BAND|FENIX|FORERUNNER|VIVOACTIVE|INSTINCT|VENU|VERSA|INSPIRE ?[0-9]|CHARGE ?[0-9]|GEAR ?S|GT ?[0-9]|TICWATCH|COLMI|HAYLOU|ZEPP|POLAR|SUUNTO|WHOOP", RegexOption.IGNORE_CASE)
    // V7.9: แยกโทรศัพท์มือถือออกจากอุปกรณ์ส่วนตัวทั่วไป
    private val phoneName = Regex("IPHONE|GALAXY [ASZMF][0-9]|GALAXY NOTE|GALAXY SM-|SAMSUNG SM-|REDMI|XIAOMI|POCO|OPPO |VIVO |REALME|HONOR [0-9X]|HUAWEI (?!BAND|WATCH)|PIXEL [0-9]|NOKIA|MOTOROLA|MOTO G|TECNO|INFINIX|ITEL|ONEPLUS|SPARK [0-9]|CAMON|VSMART", RegexOption.IGNORE_CASE)
    private val accessoryName = Regex("BUDS|AIRPODS|FREEBUDS|HEADPHONE|HEADSET|WH-|WF-|SPEAKER|JBL|SONY WH|SONY WF|PODS|SOUNDCORE|FLIP [0-9]|CHARGE [0-9]", RegexOption.IGNORE_CASE)

    fun mac(id: String): String = id.substringAfter('-').uppercase()

    /** อุปกรณ์นี้นับเป็นเป้าหมาย/ต้องสงสัยหรือไม่ (ใช้ตัดสินว่าแสดง MAC เต็มในรายงานได้) */
    fun isTarget(v: SigView) = v.level != Level.INFO || v.cat == SigCat.DRONE   // V6.4: แท็กที่ไม่ได้ตามเรามา = บุคคลทั่วไป (ปิดบัง MAC)

    fun of(s: Sig, reg: Set<String> = GeoStore.registry.value, findings: List<Finding> = Findings.list.value): SigView {
        val up = s.name.uppercase()
        val wifi = s.band == Band.WIFI24 || s.band == Band.WIFI5 || s.band == Band.WIFI6
        val isPhone = phoneName.containsMatchIn(up) && !accessoryName.containsMatchIn(up) && !watchName.containsMatchIn(up)
        val (cat, conf) = when {
            s.kind == Kind.DRONE -> SigCat.DRONE to (if (s.cat.contains("Remote ID")) "สูง" else "กลาง")
            s.tracker -> SigCat.TRACKER to "สูง"
            s.band == Band.CELL -> SigCat.CELL to "สูง"
            wifi && Sweep.camName.containsMatchIn(up) -> SigCat.CAMERA to "กลาง"
            s.cat.contains("กล้อง") || s.cat.contains("IoT") -> SigCat.CAMERA to "กลาง"
            s.band == Band.BLE && (watchName.containsMatchIn(up) || s.cat.contains("นาฬิกา")) -> SigCat.WATCH to "ต่ำ"
            isPhone -> SigCat.PHONE to "กลาง"
            wifi && personalName.containsMatchIn(up) -> SigCat.PERSONAL to "กลาง"
            wifi -> SigCat.AP to (if (s.vendor != null) "สูง" else "กลาง")
            s.band == Band.BLE && (personalBle.containsMatchIn(s.cat) || personalName.containsMatchIn(up)) -> SigCat.PERSONAL to "กลาง"
            s.band == Band.BLE && s.randomMac -> SigCat.PERSONAL to "ต่ำ"
            else -> SigCat.UNKNOWN to "ต่ำ"
        }
        // V6.4: "สัญญาณใหม่" ไม่ใช่ระดับภัยของอุปกรณ์ — แสดงเป็นป้าย "ใหม่" แยกต่างหาก
        val f = findings.firstOrNull { s.id in it.sigIds && it.type != FType.NEWSIG }
        val sus = Sweep.suspects.value.firstOrNull { it.id == s.id }
        val (lvl, why) = when {
            s.id in reg -> Level.INFO to "อยู่ในทะเบียนฝ่ายเรา/รู้จักแล้ว"
            f != null -> f.level to f.why
            sus != null -> Level.SUSPECT to sus.why
            cat == SigCat.DRONE -> Level.WATCH to "ชื่อ/ผู้ผลิตตรงรูปแบบโดรน แต่ยังมีหลักฐานแหล่งเดียว"
            cat == SigCat.TRACKER -> Level.INFO to "แท็กที่ผ่านไปมา ยังไม่ได้ตามเรามา"
            cat == SigCat.CAMERA -> Level.INFO to "อุปกรณ์ IoT ทั่วไป ยังไม่เข้าเกณฑ์ต้องสงสัย"
            cat == SigCat.PERSONAL -> Level.INFO to "อุปกรณ์ส่วนตัวทั่วไป"
            cat == SigCat.WATCH -> Level.INFO to "นาฬิกา/สายรัดข้อมือ อุปกรณ์ส่วนตัว"
            cat == SigCat.PHONE -> Level.INFO to "โทรศัพท์มือถือ อุปกรณ์ส่วนตัว"
            cat == SigCat.AP -> Level.INFO to "จุดกระจาย Wi‑Fi ทั่วไป"
            cat == SigCat.CELL -> Level.INFO to "เสาสัญญาณมือถือของผู้ให้บริการ"
            else -> Level.INFO to "ยังระบุประเภทไม่ได้ — ไม่มีพฤติกรรมผิดปกติ"
        }
        return SigView(s, cat, conf, lvl, why)
    }

    /** สัญญาณทั้งหมดที่ยังเห็นอยู่ จัดประเภทแล้ว */
    fun current(): List<SigView> {
        val reg = GeoStore.registry.value
        val fs = Findings.list.value
        // V6.4: นับจากชุดเดียวกับหน้า "สัญญาณ" เพื่อให้ตัวเลขทุกหน้าตรงกัน
        return Hub.signals.value.values.map { of(it, reg, fs) }
    }
}


/** V6.4 — ปิดข้อมูลส่วนบุคคลในรายงาน (PDPA) */
object Privacy {
    private val personal = Regex("ของ|IPHONE|GALAXY|OPPO|VIVO|REDMI|XIAOMI|POCO|REALME|HUAWEI|PIXEL|INFINIX|'S |’S |ANDROIDAP|HOTSPOT", RegexOption.IGNORE_CASE)

    /** ชื่อ Wi‑Fi/อุปกรณ์ที่อาจมีชื่อคน → เหลือคำนำหน้า 3 ตัว + … */
    fun name(n: String, cat: SigCat?): String {
        if (n.isBlank() || n.startsWith("(")) return n
        val p = cat == SigCat.PERSONAL || cat == SigCat.WATCH || cat == SigCat.PHONE || personal.containsMatchIn(n)
        return if (p) n.take(3).trimEnd() + "…" else n
    }
}

/** V6.4 — ผลการทบทวนของเจ้าหน้าที่ก่อนออกรายงาน: "ok" = ยืนยันแล้ว · "no" = ตรวจแล้วไม่ใช่ */
object Review {
    val verdict = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())
    fun set(id: String, v: String?) { verdict.value = if (v == null) verdict.value - id else verdict.value + (id to v) }
    fun cleared(id: String) = verdict.value[id] == "no"
    fun confirmed(id: String) = verdict.value[id] == "ok"
    fun clear() { verdict.value = emptyMap() }
}
