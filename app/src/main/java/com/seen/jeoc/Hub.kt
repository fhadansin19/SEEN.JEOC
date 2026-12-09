package com.seen.jeoc

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.max

/** ศูนย์กลางข้อมูลของแอป: ทุกตัวสแกนส่งข้อมูลมาที่นี่ แล้วหน้าจอดึงไปวาดกราฟ */
object Hub {
    const val MAX_HISTORY = 120 // จุดย้อนหลัง (1 จุด/วินาที)
    const val WF_ROWS = 90

    val running = MutableStateFlow(false)
    val signals = MutableStateFlow<Map<String, Sig>>(emptyMap())
    val drones = MutableStateFlow<Map<String, Drone>>(emptyMap())
    val history = MutableStateFlow<Map<Band, List<Float>>>(emptyMap())
    val status = MutableStateFlow<Map<String, String>>(emptyMap())
    val alerts = MutableStateFlow<List<String>>(emptyList())

    // Wi-Fi waterfall (ใหม่สุดอยู่บน)
    val wf24 = MutableStateFlow<List<FloatArray>>(emptyList())
    val wf5 = MutableStateFlow<List<FloatArray>>(emptyList())
    const val W24_FROM = 2400; const val W24_TO = 2490; const val W24_STEP = 1
    const val W5_FROM = 5150; const val W5_TO = 5900; const val W5_STEP = 5

    // เสียง
    val audioSpectrum = MutableStateFlow(FloatArray(0))
    val audioWaterfall = MutableStateFlow<List<FloatArray>>(emptyList())
    val audioPeakHz = MutableStateFlow(0f)
    val audioLevel = MutableStateFlow(Float.NaN)

    // GNSS / แม่เหล็ก
    val sats = MutableStateFlow<List<Sat>>(emptyList())
    val magUt = MutableStateFlow(Float.NaN)

    fun put(s: Sig) = signals.update { it + (s.id to s) }
    fun putDrone(d: Drone) = drones.update { it + (d.key to d) }
    fun setStatus(name: String, text: String) = status.update { it + (name to text) }

    fun clear() {
        signals.value = emptyMap(); drones.value = emptyMap(); history.value = emptyMap()
        wf24.value = emptyList(); wf5.value = emptyList(); alerts.value = emptyList()
        audioWaterfall.value = emptyList(); sats.value = emptyList()
    }

    /** เรียกทุก 1 วินาที: สรุประดับแต่ละย่านลงกราฟเส้น + waterfall + แจ้งเตือน */
    fun tick() {
        val now = System.currentTimeMillis()
        signals.update { m -> m.filterValues { now - it.seen < 120_000 } }
        drones.update { m -> m.filterValues { now - it.seen < 300_000 } }
        val cur = signals.value.values

        val vals = HashMap<Band, Float>()
        for (b in listOf(Band.WIFI24, Band.WIFI5, Band.WIFI6, Band.BLE, Band.CELL)) {
            val win = windowOf(b)
            vals[b] = cur.filter { it.band == b && now - it.seen < win }
                .maxOfOrNull { it.level } ?: Float.NaN
        }
        val top = sats.value.filter { it.cn0 > 0 }.sortedByDescending { it.cn0 }.take(4)
        vals[Band.GNSS] = if (top.isEmpty()) Float.NaN else top.map { it.cn0 }.average().toFloat()
        vals[Band.AUDIO] = audioLevel.value
        vals[Band.MAG] = magUt.value

        val oldHist = history.value
        history.value = Band.entries.associateWith { b ->
            ((oldHist[b] ?: emptyList()) + (vals[b] ?: Float.NaN)).takeLast(MAX_HISTORY)
        }

        val alive = cur.filter { now - it.seen < windowOf(it.band) }
        wf24.update { (listOf(wifiRow(alive, Band.WIFI24, W24_FROM, W24_TO, W24_STEP)) + it).take(WF_ROWS) }
        wf5.update { (listOf(wifiRow(alive, Band.WIFI5, W5_FROM, W5_TO, W5_STEP)) + it).take(WF_ROWS) }

        alerts.value = buildAlerts(vals[Band.GNSS] ?: Float.NaN, top.size)
    }

    fun windowOf(b: Band): Long = when (b) {
        Band.BLE -> 8_000L
        Band.CELL -> 15_000L
        Band.WIFI24, Band.WIFI5, Band.WIFI6 -> 45_000L
        else -> 10_000L
    }

    /** สร้างแถว waterfall ของ Wi-Fi: แต่ละ AP เป็นเนินตามความกว้างช่อง */
    private fun wifiRow(list: List<Sig>, band: Band, from: Int, to: Int, step: Int): FloatArray {
        val n = (to - from) / step
        val row = FloatArray(n) { -110f }
        for (s in list) {
            if (s.band != band) continue
            val c = s.freqMHz ?: continue
            val half = max(s.bwMHz, 20) / 2.0
            for (i in 0 until n) {
                val d = abs(from + i * step - c)
                if (d <= half) {
                    val r = d / half
                    val v = (s.level - 25 * r * r).toFloat()
                    if (v > row[i]) row[i] = v
                }
            }
        }
        return row
    }

    private fun buildAlerts(gnss: Float, satCount: Int): List<String> {
        val out = mutableListOf<String>()
        val d = drones.value.size
        if (d > 0) out += "ตรวจพบโดรน (Remote ID) $d ลำ"
        val wd = signals.value.values.count { it.kind == Kind.DRONE && !it.id.startsWith("rid-") }
        if (wd > 0) out += "พบสัญญาณที่เข้าข่ายโดรน/รีโมต $wd รายการ"
        val sus = signals.value.values.count { it.kind == Kind.SUSPECT }
        if (sus > 0) out += "สัญญาณน่าสงสัย $sus รายการ"
        if (!gnss.isNaN() && satCount >= 3) {
            val h = history.value[Band.GNSS].orEmpty().dropLast(5).filter { !it.isNaN() }.takeLast(60)
            if (h.size >= 20) {
                val base = h.average().toFloat()
                if (gnss < base - 8f) out += "C/N0 ของ GNSS ลดลงฉับพลัน %.0f → %.0f dB-Hz (สงสัยถูกรบกวน)".format(base, gnss)
            }
            if (gnss < 20f) out += "สัญญาณ GNSS อ่อนมาก (%.0f dB-Hz) — อยู่ในอาคารหรือถูกรบกวน".format(gnss)
        }
        return out
    }
}
