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
    data class Band(val key: String, val label: String, val hz: Long, val type: FType, val why: String)
    data class Hit(val key: String, val label: String, val hz: Long, val type: FType, val db: Float, val margin: Float, val why: String, val t: Long)

    val bands = listOf(
        Band("rf-adsb", "กิจกรรม ADS-B / ทรานสปอนเดอร์ (1090)", 1_090_000_000L, FType.AIRCRAFT, "มีการส่งย่าน 1090 MHz (อากาศยาน/ทรานสปอนเดอร์)"),
        Band("rf-rc433", "กิจกรรมรีโมต/คอนโทรล (433)", 433_920_000L, FType.DRONE, "มีการส่งย่าน 433 MHz (รีโมต/คอนโทรลโดรนหลายรุ่น)"),
        Band("rf-rc915", "กิจกรรมลิงก์ควบคุม/วิดีโอ (915)", 915_000_000L, FType.DRONE, "มีการส่งย่าน 915 MHz (ลิงก์ควบคุม/วิดีโอโดรน)"),
    )

    private const val TTL = 10_000L
    private const val MARGIN_ON = 10f   // dB เหนือพื้น = ถือว่ามีกิจกรรม

    val hits = MutableStateFlow<List<Hit>>(emptyList())
    private val confirm = HashMap<String, Int>()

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
                    if (margin >= MARGIN_ON && peakDb > -80f) {
                        val n = (confirm[b.key] ?: 0) + 1
                        confirm[b.key] = n
                        if (n >= 2) upsert(Hit(b.key, b.label, b.hz, b.type, peakDb, margin, b.why, now))
                    } else {
                        confirm[b.key] = 0
                    }
                }
                // ตัดรายการหมดอายุ
                val now = System.currentTimeMillis()
                hits.value = hits.value.filter { now - it.t < TTL }
            }
        }
    }

    private fun upsert(h: Hit) {
        hits.value = hits.value.filter { it.key != h.key } + h
    }
}
