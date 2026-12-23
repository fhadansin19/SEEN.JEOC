package com.seen.jeoc

/**
 * V6.3 — กลุ่มคลื่นสำหรับรายงานและหน้าตรวจจับ
 * แยกให้ผู้อ่านเห็นชัดว่า "แต่ละคลื่นมีอะไรบ้าง" ไม่เอามารวมกัน
 */
enum class RGroup(val th: String, val short: String, val threat: Boolean) {
    DRONE("โดรน / รีโมต", "โดรน", true),
    JAM("การรบกวน / GNSS", "รบกวน", true),
    TRACKER("อุปกรณ์ติดตาม", "ติดตาม", true),
    CAMERA("กล้อง / ดักฟัง", "กล้อง", true),
    WIFI("Wi‑Fi จุดกระจาย", "Wi‑Fi", false),
    BLE("Bluetooth อุปกรณ์ส่วนตัว", "Bluetooth", false),
    WATCH("นาฬิกา / สายรัดข้อมือ", "นาฬิกา", false),
    PHONE("โทรศัพท์มือถือ", "มือถือ", false),
    CELL("เสาโทรศัพท์มือถือ", "เสา", false),
    AIR("อากาศยาน (ADS‑B)", "อากาศยาน", false),
    UNKNOWN("ไม่ทราบประเภท", "ไม่ทราบ", false),
}

/** สรุปหนึ่งกลุ่ม */
data class GroupSum(
    val g: RGroup,
    val count: Int,
    val level: Level,
    val note: String,
    val findings: List<Finding>,
    val devices: List<SigView>,
    /** V6.4: สัญญาณที่เข้ามาใหม่ระหว่างตั้งรับ (ป้าย "ใหม่" — ไม่ใช่ระดับภัย) */
    val fresh: Int = 0,
)

object Groups {
    private val wifiBands = setOf(Band.WIFI24, Band.WIFI5, Band.WIFI6)

    fun of(f: Finding): RGroup = when (f.type) {
        FType.DRONE -> RGroup.DRONE
        FType.INTERFERENCE, FType.GNSS -> RGroup.JAM
        FType.TRACKER -> RGroup.TRACKER
        FType.EAVESDROP -> RGroup.CAMERA
        FType.AIRCRAFT -> RGroup.AIR
        FType.NEWSIG -> RGroup.UNKNOWN
    }

    fun of(v: SigView): RGroup = when (v.cat) {
        SigCat.DRONE -> RGroup.DRONE
        SigCat.CAMERA -> RGroup.CAMERA
        SigCat.TRACKER -> RGroup.TRACKER
        SigCat.CELL -> RGroup.CELL
        SigCat.AP -> RGroup.WIFI
        SigCat.WATCH -> RGroup.WATCH
        SigCat.PHONE -> RGroup.PHONE
        SigCat.PERSONAL -> if (v.sig.band == Band.BLE) RGroup.BLE else RGroup.WIFI
        SigCat.UNKNOWN -> RGroup.UNKNOWN
    }

    /** กลุ่มที่ผู้ใช้เลือกใส่ในรายงาน (ค่าเริ่มต้น: ทุกกลุ่ม ยกเว้น Wi‑Fi/Bluetooth ทั่วไป เพื่อให้รายงานสั้น) */
    fun selected(): Set<RGroup> {
        val s = Prefs.reportGroups
        if (s.isBlank()) return RGroup.entries.toSet() - RGroup.WIFI - RGroup.BLE
        return s.split(',').mapNotNull { n -> RGroup.entries.firstOrNull { it.name == n } }.toSet()
    }

    fun setSelected(set: Set<RGroup>) { Prefs.reportGroups = set.joinToString(",") { it.name }.ifBlank { "NONE" } }

    private fun bandShort(b: Band) = when (b) { Band.WIFI24 -> "2.4 GHz"; Band.WIFI5 -> "5 GHz"; Band.WIFI6 -> "6 GHz"; else -> b.th }

    /**
     * สรุปทั้ง 9 กลุ่ม
     * @param session true = ทั้งรอบภารกิจ (รายงาน) · false = ที่เห็นอยู่ตอนนี้ (หน้าตรวจจับ)
     */
    fun summary(session: Boolean = true): List<GroupSum> {
        val reg = GeoStore.registry.value
        val now = System.currentTimeMillis()
        // V6.4: ไม่นับรายการที่เจ้าหน้าที่ "ตรวจแล้วไม่ใช่"
        val fs = (if (session) Findings.log.value.values.toList() else Findings.list.value).filter { !Review.cleared(it.id) }
        val sigs = if (session) Hub.seenEver.value.values.toList() else Hub.signals.value.values.toList()
        val views = sigs.map { SigClass.of(it, reg, if (session) emptyList() else Findings.list.value) }
        val freshIds = fs.filter { it.type == FType.NEWSIG }.flatMap { it.sigIds }.toSet()
        val fBy = fs.filter { it.type != FType.NEWSIG }.groupBy { of(it) }
        val vBy = views.groupBy { of(it) }
        return RGroup.entries.map { g -> groupOne(g, fBy, vBy, freshIds, session, fs) }
    }

    private fun groupOne(g: RGroup, fBy: Map<RGroup, List<Finding>>, vBy: Map<RGroup, List<SigView>>, freshIds: Set<String>, session: Boolean, fs: List<Finding>): GroupSum {
        return run {
            val gf = fBy[g].orEmpty().filter { it.type != FType.AIRCRAFT }.sortedBy { it.firstSeen }
            val gv = vBy[g].orEmpty().sortedWith(compareByDescending<SigView> { it.level.rank }.thenByDescending { it.sig.maxLevel })
            val fr = gv.count { it.sig.id in freshIds }
            val flagged = gf.filter { it.level != Level.INFO }
            val lvl = (gf.map { it.level } + gv.map { it.level }).maxByOrNull { it.rank } ?: Level.INFO
            when (g) {
                RGroup.DRONE, RGroup.TRACKER, RGroup.CAMERA -> {
                    // นับ "สิ่งที่พบ" เป็นหลัก (MAC หลายตัวของเครื่องเดียว = 1) · ไม่มีสิ่งที่พบ → นับอุปกรณ์ในกลุ่ม
                    val n = if (gf.isNotEmpty()) gf.size else gv.size
                    val note = when {
                        flagged.isNotEmpty() -> flagged.first().let { "${it.title}: ${it.sub}" }
                        gf.isNotEmpty() -> gf.first().sub
                        gv.isNotEmpty() -> "เห็น ${gv.size} อุปกรณ์ · ไม่เข้าเกณฑ์เฝ้าระวัง"
                        else -> "ไม่พบ"
                    }
                    GroupSum(g, n, lvl, note, gf, gv)
                }
                RGroup.JAM -> GroupSum(g, gf.size, lvl, if (gf.isEmpty()) "ไม่พบ" else gf.joinToString(" · ") { it.title }, gf, emptyList())
                RGroup.AIR -> {
                    val air = fs.firstOrNull { it.type == FType.AIRCRAFT }
                    val n = if (session) air?.packets ?: 0 else Air.planes.value.size
                    val mil = if (session) (if (air?.sub?.contains("ทหาร") == true) "มีอากาศยานทหาร" else "ไม่มีอากาศยานทหาร")
                        else "ทหาร ${Air.planes.value.count { it.mil }}"
                    GroupSum(g, n, air?.level ?: Level.INFO, if (n == 0) "ไม่พบ" else mil, listOfNotNull(air), emptyList())
                }
                RGroup.WIFI -> {
                    val b = gv.groupBy { it.sig.band }
                    val hidden = gv.count { it.sig.name == "(ซ่อนชื่อ)" }
                    val top = gv.maxByOrNull { it.sig.maxLevel }
                    val note = if (gv.isEmpty()) "ไม่พบ" else listOf(Band.WIFI24, Band.WIFI5, Band.WIFI6).filter { b[it] != null }
                        .joinToString(" · ") { "${bandShort(it)} ${b[it]!!.size}" } + (if (hidden > 0) " · ซ่อนชื่อ $hidden" else "") +
                        (top?.let { " · แรงสุด ${it.sig.maxLevel.toInt()} dBm" } ?: "")
                    GroupSum(g, gv.size, lvl, note, gf, gv)
                }
                RGroup.BLE -> {
                    val cats = gv.groupBy { it.sig.cat }.entries.sortedByDescending { it.value.size }.take(4)
                    val note = if (gv.isEmpty()) "ไม่พบ" else cats.joinToString(" · ") { "${it.key} ${it.value.size}" } + " · MAC ปิดบัง"
                    GroupSum(g, gv.size, lvl, note, gf, gv)
                }
                RGroup.WATCH -> {
                    val top = gv.maxByOrNull { it.sig.maxLevel }
                    val note = if (gv.isEmpty()) "ไม่พบ" else "นาฬิกา/สายรัดข้อมือ ${gv.size}" + (top?.let { " · แรงสุด ${it.sig.maxLevel.toInt()} dBm" } ?: "") + " · ตามล่าได้"
                    GroupSum(g, gv.size, lvl, note, gf, gv)
                }
                RGroup.PHONE -> {
                    val top = gv.maxByOrNull { it.sig.maxLevel }
                    val note = if (gv.isEmpty()) "ไม่พบ" else "โทรศัพท์มือถือ ${gv.size}" + (top?.let { " · แรงสุด ${it.sig.maxLevel.toInt()} dBm" } ?: "")
                    GroupSum(g, gv.size, lvl, note, gf, gv)
                }
                RGroup.CELL -> GroupSum(g, gv.size, lvl,
                    if (gv.isEmpty()) "ไม่พบ" else gv.take(3).joinToString(" · ") { "${it.sig.name.ifBlank { it.sig.cat }} ${it.sig.maxLevel.toInt()} dBm" }, gf, gv)
                RGroup.UNKNOWN -> GroupSum(g, gv.size + gf.size, lvl,
                    if (gv.isEmpty() && gf.isEmpty()) "ไม่พบ" else "ยังระบุไม่ได้ · แรงสุด ${gv.maxOfOrNull { it.sig.maxLevel.toInt() } ?: "—"} dBm", gf, gv)
            }.copy(fresh = fr)
        }
    }

    /** บรรทัดสรุปตามกลุ่มสำหรับรายงานด่วน เช่น "โดรน 1 (เฝ้าระวัง) · กล้อง 2 · รบกวน ไม่พบ" */
    fun quickLine(sel: Set<RGroup> = selected()): String {
        val s = summary(true).filter { it.g in sel }
        if (s.isEmpty()) return ""
        return s.filter { it.count > 0 || it.g.threat }.joinToString(" · ") { gs ->
            when {
                gs.count == 0 -> "${gs.g.short} ไม่พบ"
                gs.level != Level.INFO -> "${gs.g.short} ${gs.count} (${gs.level.th})"
                else -> "${gs.g.short} ${gs.count}"
            }
        }
    }

    /** ยี่ห้อกล้อง/IoT ที่พบบ่อย (ฐานออฟไลน์ · ปรับจากข้อมูลที่ฝ่ายไซเบอร์รวบรวม เช่นจาก Shodan) */
    const val CAMERA_HINT = "ถ้ากล้องต้องสงสัยอยู่ใกล้ที่ตั้ง ส่งต่อฝ่ายไซเบอร์ตรวจว่าเปิดสู่อินเทอร์เน็ตหรือไม่ (เสี่ยงถูกใช้ส่องหน่วย)"
}
