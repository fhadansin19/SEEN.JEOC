package com.seen.jeoc

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * เฝ้าย่านโดรนอัตโนมัติด้วย RTL-SDR (v5.2)
 * กวาดย่านลิงก์ควบคุม/เทเลเมทรีของโดรนวนไปเรื่อย ๆ (433/868/915 MHz) แล้ว:
 *  - หาช่องที่มีสัญญาณแรงเกินพื้น
 *  - แยก "ลิงก์กระโดดความถี่ (FHSS)" เช่น ELRS/Crossfire ออกจากสัญญาณคงที่
 *  - แจ้งเตือนเมื่อพบกิจกรรมที่เข้าข่ายลิงก์โดรน
 *
 * หมายเหตุ: ย่านวิดีโอ FPV และลิงก์ DJI OcuSync (2.4/5.8 GHz) อยู่นอกช่วง RTL-SDR
 * ต้องใช้ HackRF/AntSDR — โมดูลนี้ครอบเฉพาะ RC/telemetry ที่ RTL-SDR รับได้
 */
object SdrWatch {
    data class Hit(val band: String, val freqHz: Long, val level: Float, val type: String, val droneLikely: Boolean, val t: Long)

    val active = MutableStateFlow(false)
    val status = MutableStateFlow("")
    val hits = MutableStateFlow<List<Hit>>(emptyList())

    private var thread: Thread? = null

    // ย่านลิงก์ควบคุม/เทเลเมทรีที่ RTL-SDR รับได้
    private val bands = listOf(
        Triple("433 MHz (ISM/ELRS/LoRa)", 420_000_000L, 450_000_000L),
        Triple("868 MHz (ELRS EU)", 858_000_000L, 878_000_000L),
        Triple("915 MHz (ELRS/Crossfire)", 902_000_000L, 928_000_000L),
    )

    fun toggle(ctx: Context) { if (active.value) stop() else start(ctx) }

    fun start(ctx: Context) {
        if (!Sdr.connected.value) { status.value = "ต้องเชื่อมต่อ RTL-SDR ก่อน"; return }
        if (active.value) return
        active.value = true
        thread = Thread({ run(ctx.applicationContext) }, "sdr-watch").apply { start() }
    }

    fun stop() {
        active.value = false
        status.value = ""
        runCatching { Sdr.setFreq(Sdr.centerHz.value) }
    }

    fun reset() { stop(); hits.value = emptyList() }

    private fun run(ctx: Context) {
        val hopHist = HashMap<String, ArrayDeque<Int>>()
        try {
            while (active.value && Sdr.connected.value) {
                for ((name, a, b) in bands) {
                    if (!active.value || !Sdr.connected.value) break
                    status.value = "กำลังกวาด $name …"
                    Sdr.startSweep(a, b)
                    var waited = 0
                    var sw = Sdr.sweep.value
                    while (active.value && waited < 16000 && !(sw != null && sw.startHz == a && sw.done)) {
                        Thread.sleep(200); waited += 200; sw = Sdr.sweep.value
                    }
                    val done = Sdr.sweep.value
                    if (active.value && done != null && done.startHz == a) analyze(ctx, name, done, hopHist)
                }
            }
        } catch (_: InterruptedException) {
        } finally {
            status.value = ""
            runCatching { Sdr.setFreq(Sdr.centerHz.value) }
        }
    }

    private fun analyze(ctx: Context, name: String, sw: Sdr.Sweep, hopHist: HashMap<String, ArrayDeque<Int>>) {
        val d = sw.data
        if (d.size < 8) return
        val floor = d.sorted()[d.size / 2]
        val occupied = d.indices.count { d[it] > floor + 12f }
        val pk = d.indices.maxByOrNull { d[it] } ?: return
        val lvl = d[pk]
        val f = sw.startHz + (sw.stopHz - sw.startHz) * pk / d.size

        val hist = hopHist.getOrPut(name) { ArrayDeque() }
        hist.addLast(pk); while (hist.size > 6) hist.removeFirst()
        val spread = if (hist.size >= 4) (hist.max() - hist.min()) else 0
        val hopping = spread > d.size / 4 && occupied >= 2

        val strong = lvl > floor + 16f
        val cur = hits.value.filterNot { it.band == name }
        if (strong) {
            val type = if (hopping) "ลิงก์กระโดดความถี่ (FHSS — ELRS/Crossfire)" else "สัญญาณคงที่"
            // 868/915 + กระโดดความถี่ = เข้าข่ายลิงก์โดรนชัด
            val droneLikely = hopping || name.startsWith("868") || name.startsWith("915")
            val hit = Hit(name, f, lvl, type, droneLikely, System.currentTimeMillis())
            hits.value = cur + hit
            if (droneLikely) {
                Guard.notify(ctx, Sev.WARN, "sdr-$name", "SDR: กิจกรรมย่าน $name",
                    "%.3f MHz • %s • %.0f dB เหนือพื้น".format(f / 1e6, type, lvl - floor))
            }
        } else {
            hits.value = cur
        }
    }
}
