package com.seen.jeoc

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * เฝ้าฟังกิจกรรม RF ในย่านสำคัญผ่าน SDR — ADS-B/ทรานสปอนเดอร์ 1090 MHz และรีโมต/คอนโทรล 433/915 MHz
 *
 * ** รับสัญญาณอย่างเดียว · ตรวจ "กิจกรรม" (พลังงานเหนือพื้น) ไม่ถอดรหัสเนื้อหา **
 * ใช้สวีปพลังงานของ Sdr ที่มีอยู่ (ไม่ได้ demod Mode S/โปรโตคอลรีโมต) — บอกว่า "มีการส่งในย่านนี้"
 * ทำงานเฉพาะเมื่อ SDR เชื่อมต่อ + ผู้ใช้เปิดสวิตช์ (Prefs.rfWatch) เพราะต้องยึดจูนเนอร์หมุนย่าน
 */
object RfBandWatch {
    data class Band(val key: String, val label: String, val hz: Long, val type: FType, val why: String, val critical: Boolean = false)
    data class Hit(val key: String, val label: String, val hz: Long, val type: FType, val db: Float, val margin: Float, val why: String, val t: Long, val jam: Boolean = false, val occ: Float = 0f)

    val bands = listOf(
        Band("rf-gnss", "ย่าน GNSS L1 (1575)", 1_575_420_000L, FType.GNSS, "เฝ้าย่านนำทางดาวเทียม", critical = true),
        Band("rf-adsb", "กิจกรรม ADS-B / ทรานสปอนเดอร์ (1090)", 1_090_000_000L, FType.AIRCRAFT, "มีการส่งย่าน 1090 MHz (อากาศยาน/ทรานสปอนเดอร์)"),
        Band("rf-rc433", "กิจกรรมรีโมต/คอนโทรล (433)", 433_920_000L, FType.DRONE, "มีการส่งย่าน 433 MHz (รีโมต/คอนโทรลโดรนหลายรุ่น)"),
        Band("rf-rc915", "กิจกรรมลิงก์ควบคุม/วิดีโอ (915)", 915_000_000L, FType.DRONE, "มีการส่งย่าน 915 MHz (ลิงก์ควบคุม/วิดีโอโดรน)"),
    )

    private const val TTL = 10_000L
    private const val MARGIN_ON = 10f   // dB เหนือพื้น = ถือว่ามีกิจกรรม

    val hits = MutableStateFlow<List<Hit>>(emptyList())
    private val confirm = HashMap<String, Int>()

    /** วิเคราะห์รูปสเปกตรัม: คืน (occupancy 0..1, span dB) */
    private fun shape(spec: FloatArray): Pair<Float, Float>? {
        if (spec.size < 16) return null
        val s = spec.clone().also { it.sort() }
        val floor = s[s.size / 2]
        val span = s.last() - floor
        val occ = spec.count { it > floor + 8f }.toFloat() / spec.size
        return occ to span
    }

    fun start(scope: CoroutineScope) {
        scope.launch {
            while (isActive) {
                if (!Prefs.rfWatch || !Sdr.connected.value) {
                    if (hits.value.isNotEmpty()) hits.value = emptyList()
                    confirm.clear()
                    delay(1500); continue
                }
                for (b in bands) {
                    if (!Prefs.rfWatch || !Sdr.connected.value) break
                    Sdr.setFreq(b.hz)
                    delay(1300)   // รอสเปกตรัมนิ่ง
                    var peakDb = -200f
                    repeat(4) { peakDb = maxOf(peakDb, Sdr.centerDb.value); delay(150) }
                    val floor = Sdr.floorDb.value
                    val margin = peakDb - floor
                    val now = System.currentTimeMillis()
                    // จำแนกการแจม/กวน จากรูปสเปกตรัม (ยกทั้งแถบ)
                    val sh = shape(Sdr.spectrum.value)
                    val occ = sh?.first ?: 0f
                    val span = sh?.second ?: 99f
                    val jam = sh != null && occ * 100f >= Prefs.jamOcc && span <= Prefs.jamSpan && peakDb > -88f
                    if (jam || (margin >= MARGIN_ON && peakDb > -80f)) {
                        val n = (confirm[b.key] ?: 0) + 1
                        confirm[b.key] = n
                        if (n >= 2) {
                            val label = if (jam) {
                                if (b.critical) "⚠ สงสัยแจม GNSS (${"%.0f".format(b.hz / 1e6)})" else "⚠ สงสัยการกวนย่าน ${"%.0f".format(b.hz / 1e6)} MHz"
                            } else b.label
                            val why = if (jam) "พลังงานยกทั้งแถบ (ครอบคลุม ${(occ * 100).toInt()}% · span ${span.toInt()}dB) = ลักษณะการแจม" else b.why
                            upsert(Hit(b.key, label, b.hz, b.type, peakDb, margin, why, now, jam, occ))
                        }
                    } else {
                        confirm[b.key] = 0
                    }
                }
                val now = System.currentTimeMillis()
                hits.value = hits.value.filter { now - it.t < TTL }
            }
        }
    }

    private fun upsert(h: Hit) {
        hits.value = hits.value.filter { it.key != h.key } + h
    }
}
