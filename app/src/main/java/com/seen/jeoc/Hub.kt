package com.seen.jeoc

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.max

/** ศูนย์กลางข้อมูลของแอป: ทุกตัวสแกนส่งข้อมูลมาที่นี่ แล้วหน้าจอดึงไปวาดกราฟ */
object Hub {
    const val MAX_HISTORY = 120
    const val WF_ROWS = 90

    val running = MutableStateFlow(false)
    val sessionStart = MutableStateFlow(System.currentTimeMillis())
    val signals = MutableStateFlow<Map<String, Sig>>(emptyMap())
    /** ทุกสัญญาณที่เคยพบในรอบนี้ (ใช้ทำรายงานสรุป) */
    val seenEver = MutableStateFlow<Map<String, Sig>>(emptyMap())
    val drones = MutableStateFlow<Map<String, Drone>>(emptyMap())
    val history = MutableStateFlow<Map<Band, List<Float>>>(emptyMap())
    val status = MutableStateFlow<Map<String, String>>(emptyMap())
    val alerts = MutableStateFlow<List<String>>(emptyList())
    val events = MutableStateFlow<List<Event>>(emptyList())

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
    val audioHum = MutableStateFlow(false)

    // GNSS / แม่เหล็ก / เซลลูลาร์
    val sats = MutableStateFlow<List<Sat>>(emptyList())
    val magUt = MutableStateFlow(Float.NaN)
    val servingRat = MutableStateFlow<String?>(null)
    val servingCell = MutableStateFlow<String?>(null)
    val gnssDrop = MutableStateFlow(false)

    fun put(s: Sig) {
        val merge = { m: Map<String, Sig> ->
            val o = m[s.id]
            m + (s.id to if (o == null) s else s.copy(
                firstSeen = o.firstSeen, hits = o.hits + 1, maxLevel = max(o.maxLevel, s.level),
            ))
        }
        signals.update(merge)
        GeoStore.sample(s)
        seenEver.update { m -> if (m.size > 6000 && !m.containsKey(s.id)) m else merge(m) }
    }

    fun putDrone(d: Drone) = drones.update { it + (d.key to d) }
    fun setStatus(name: String, text: String) = status.update { it + (name to text) }

    private val MAC = Regex("(?i)\\b([0-9a-f]{2}:){5}[0-9a-f]{2}\\b")

    /** ปิดบัง MAC ของอุปกรณ์บุคคลทั่วไปตั้งแต่ตอนบันทึก (คงไว้เฉพาะสัญญาณที่เข้าข่ายภัย) */
    fun maskMacs(text: String): String = if (!Prefs.maskMacAtSave) text else MAC.replace(text) { m ->
        val mac = m.value.uppercase()
        val s = signals.value["wifi-$mac"] ?: signals.value["ble-$mac"] ?: signals.value["wifi-${m.value}"] ?: signals.value["ble-${m.value}"]
        if (s != null && s.kind != Kind.NORMAL) m.value else "xx:xx:xx:xx:xx:xx"
    }

    fun addEvent(sev: Sev, title: String, detail0: String, key: String = title) {
        val detail = maskMacs(detail0)
        events.update { (listOf(Event(System.currentTimeMillis(), sev, title, detail, key)) + it).take(400) }
    }

    fun clear() {
        signals.value = emptyMap(); seenEver.value = emptyMap(); drones.value = emptyMap()
        history.value = emptyMap(); wf24.value = emptyList(); wf5.value = emptyList()
        alerts.value = emptyList(); events.value = emptyList()
        audioWaterfall.value = emptyList(); sats.value = emptyList()
        sessionStart.value = System.currentTimeMillis()
        com.seen.jeoc.scan.Acoustic.reset()
        Interference.reset()
        SdrWatch.reset()
        Sweep.reset()
        Findings.clear()
        GeoStore.clear()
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
        Fusion.update()
        Sweep.update()
        Findings.update()
    }

    fun windowOf(b: Band): Long = when (b) {
        Band.BLE -> 8_000L
        Band.CELL -> 15_000L
        Band.WIFI24, Band.WIFI5, Band.WIFI6 -> 45_000L
        else -> 10_000L
    }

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
        var drop = false
        if (!gnss.isNaN() && satCount >= 3) {
            val h = history.value[Band.GNSS].orEmpty().dropLast(5).filter { !it.isNaN() }.takeLast(60)
            if (h.size >= 20) {
                val base = h.average().toFloat()
                if (gnss < base - 8f) {
                    drop = true
                    out += "C/N0 ของ GNSS ลดลงฉับพลัน %.0f → %.0f dB-Hz (สงสัยถูกรบกวน)".format(base, gnss)
                }
            }
        }
        gnssDrop.value = drop
        if (servingRat.value == "GSM") out += "เครื่องเชื่อมต่อ 2G อยู่ — ระวังสถานีฐานปลอม"
        if (audioHum.value) out += "ไมค์จับเสียงคล้ายใบพัด/มอเตอร์ต่อเนื่อง"
        return out
    }
}
