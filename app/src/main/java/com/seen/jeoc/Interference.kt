package com.seen.jeoc

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * แยกสัญญาณแอนตี้โดรน (v5.1): ตรวจการรบกวน (Jamming) และการปลอมสัญญาณ (Spoofing)
 *
 * มือถือมองการรบกวนได้ทางอ้อม:
 *  - Jammer ย่าน 2.4/5 GHz: อุปกรณ์ Wi‑Fi และ BLE หายพร้อมกันฉับพลัน (ชิปรับไม่ได้)
 *  - Jammer GNSS: C/N0 ตกทุกดวงพร้อมกัน (Fusion ตั้ง GnssState.JAMMING)
 *  - Spoofer GNSS: C/N0 สูงและเท่ากันผิดธรรมชาติ / ตำแหน่ง-เวลากระโดด (GnssState.SPOOFING)
 *
 * ต่างจากโดรนปกติ (สัญญาณเป็นแพ็กเก็ต กระโดดความถี่ เคลื่อนที่)
 * แสดงเป็น "แหล่งรบกวน" ให้คนยืนยัน + ทะเบียนคลื่นฝ่ายเดียวกันกันแจ้งเตือนผิด
 */
object Interference {

    enum class Kind(val th: String, val argb: Long) {
        NONE("ไม่พบการรบกวน", 0xFF2BD07A),
        RF("สงสัยการรบกวนคลื่นวิทยุ", 0xFFFF8A3D),      // Wi‑Fi/BLE หายพร้อมกัน
        JAMMING("สงสัยการรบกวน (Jamming)", 0xFFFF4D4F),  // RF + GNSS ตก
        GNSS_JAM("สงสัยรบกวน GNSS", 0xFFFF4D4F),
        SPOOFING("สงสัยปลอมสัญญาณ (Spoofing)", 0xFFFFB020),
    }

    data class State(
        val kind: Kind = Kind.NONE,
        val bands: String = "",
        val detail: String = "",
        val conf: Int = 0,
        val friendly: Boolean = false,
        val since: Long = 0,
    )

    val state = MutableStateFlow(State())

    private val wifiHist = ArrayDeque<Int>()
    private val bleHist = ArrayDeque<Int>()
    private var lastKind = Kind.NONE
    private var friendlyFlag = false

    fun markFriendly(on: Boolean) {
        friendlyFlag = on
        state.value = state.value.copy(friendly = on)
        if (on) Hub.addEvent(Sev.INFO, "ทำเครื่องหมายแหล่งรบกวนเป็นฝ่ายเรา", "ระงับการแจ้งเตือนแหล่งนี้")
    }

    fun reset() {
        wifiHist.clear(); bleHist.clear(); lastKind = Kind.NONE
        friendlyFlag = false; state.value = State()
    }

    fun median(xs: List<Int>): Int {
        if (xs.isEmpty()) return 0
        val s = xs.sorted(); return s[s.size / 2]
    }

    /** เรียกทุกวินาทีจาก Controller */
    fun tick(ctx: Context) {
        val now = System.currentTimeMillis()
        val sigs = Hub.signals.value.values
        val wifi = sigs.count {
            (it.band == Band.WIFI24 || it.band == Band.WIFI5 || it.band == Band.WIFI6) &&
                now - it.seen < Hub.windowOf(it.band)
        }
        val ble = sigs.count { it.band == Band.BLE && now - it.seen < Hub.windowOf(Band.BLE) }
        wifiHist.addLast(wifi); if (wifiHist.size > 20) wifiHist.removeFirst()
        bleHist.addLast(ble); if (bleHist.size > 20) bleHist.removeFirst()

        // ฐานอ้างอิง = มัธยฐานของ 15 วินาทีก่อนหน้า (ไม่รวม 3 ค่าล่าสุด)
        val baseW = if (wifiHist.size >= 8) median(wifiHist.toList().dropLast(3)) else wifi
        val baseB = if (bleHist.size >= 8) median(bleHist.toList().dropLast(3)) else ble

        // RF ล่ม: เคยเห็นอุปกรณ์พอควร แล้วหายพร้อมกันทั้ง Wi‑Fi และ BLE
        val rfCollapse = baseW >= 4 && wifi <= maxOf(1, (baseW * 0.35).toInt()) &&
            baseB >= 2 && ble <= maxOf(0, (baseB * 0.4).toInt())

        val gnss = Fusion.gnss.value

        val kind: Kind
        var bands = ""; var detail = ""; var conf = 0
        when {
            gnss == GnssState.JAMMING && rfCollapse -> {
                kind = Kind.JAMMING; bands = "2.4/5 GHz + GNSS"
                detail = "อุปกรณ์วิทยุหายพร้อมกันและ C/N0 ตกทุกดวง — ลักษณะเครื่องรบกวนหลายย่าน"; conf = 85
            }
            gnss == GnssState.JAMMING -> {
                kind = Kind.GNSS_JAM; bands = "GNSS (L1)"
                detail = "สัญญาณดาวเทียมอ่อนลงพร้อมกัน — อาจมีเครื่องรบกวน GNSS"; conf = 65
            }
            rfCollapse -> {
                kind = Kind.RF; bands = "2.4/5 GHz (Wi‑Fi/BLE)"
                detail = "อุปกรณ์ Wi‑Fi (${baseW}→${wifi}) และ BLE (${baseB}→${ble}) หายพร้อมกัน"; conf = 55
            }
            gnss == GnssState.SPOOFING -> {
                kind = Kind.SPOOFING; bands = "GNSS"
                detail = "C/N0 สูงและเท่ากันผิดธรรมชาติ หรือ ตำแหน่ง/เวลากระโดด"; conf = 60
            }
            else -> { kind = Kind.NONE }
        }

        state.value = State(kind, bands, detail, conf, friendlyFlag && kind != Kind.NONE, if (kind != Kind.NONE) now else 0)

        if (kind != lastKind) {
            if (kind != Kind.NONE && !friendlyFlag) {
                Guard.notify(ctx, Sev.HIGH, "intf", kind.th, "$bands • $detail • มั่นใจ $conf%")
                Hub.addEvent(Sev.WARN, "⚠ ข้อมูลอาจไม่ครบขณะถูกรบกวน", "ตรวจพบลักษณะการรบกวน")
            } else if (kind == Kind.NONE && lastKind != Kind.NONE) {
                Hub.addEvent(Sev.INFO, "การรบกวนคลี่คลาย", "สัญญาณกลับสู่ปกติ")
                friendlyFlag = false
            }
            lastKind = kind
        }
    }
}
