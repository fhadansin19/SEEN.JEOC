package com.seen.jeoc

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * V7.5 — ตัวระบุชนิดคลื่นคร่าว ๆ จากความถี่ (ให้ "ตรวจจับคลื่น" บอกได้ว่าน่าจะเป็นอะไร)
 * เป็นการเดาจากย่านความถี่เท่านั้น ไม่ได้ถอดรหัสเนื้อหา — รับอย่างเดียว
 */
object SdrId {
    fun identify(hz: Long): String {
        val mhz = hz / 1e6
        return when {
            mhz in 118.0..137.0 -> "วิทยุการบิน (AM)"
            mhz in 87.5..108.0 -> "วิทยุ FM กระจายเสียง"
            mhz in 136.0..144.0 -> "VHF ราชการ/ธุรกิจ"
            mhz in 144.0..148.0 -> "สมัครเล่น 2 เมตร"
            mhz in 148.0..174.0 -> "VHF ราชการ/ว.แดง"
            mhz in 240.0..246.5 -> "ว.ดำ ประชาชน (245)"
            mhz in 300.0..320.0 -> "UHF ทหาร/การบิน"
            mhz in 400.0..430.0 -> "UHF ราชการ/วิทยุสื่อสาร"
            mhz in 430.0..440.0 -> "สมัครเล่น 70 ซม. / ISM 433"
            mhz in 440.0..470.0 -> "UHF ธุรกิจ/ว.ดำ"
            mhz in 862.0..876.0 -> "LoRa/ELRS 868 (EU)"
            mhz in 902.0..928.0 -> "ELRS/Crossfire 915 (ISM)"
            mhz in 1080.0..1100.0 -> "ADS-B อากาศยาน (1090)"
            mhz in 1150.0..1300.0 -> "GNSS/ดาวเทียม"
            mhz in 1550.0..1620.0 -> "GPS L1/ดาวเทียม"
            else -> "ไม่ทราบชนิด"
        }
    }
}

/**
 * V7.5 — เครื่องสแกนช่องวิทยุ (ว.ดำ / ว.แดง / การบิน / สมัครเล่น)
 *
 * วนจูนช่องในกลุ่มที่เลือก หยุดอัตโนมัติเมื่อมีสัญญาณแรงพอ (มีคนพูด) แล้วเล่นเสียงออกลำโพง
 * ใช้เครื่องถอดเสียง NFM/AM + สแควลช์เดิมของ SdrAudio — รับอย่างเดียว ไม่ส่งคลื่น
 *
 * หมายเหตุ: ช่องที่เข้ารหัส/เป็นดิจิทัล (DMR ฯลฯ) จะได้ยินเป็นเสียงซ่า ถอดเป็นคำพูดไม่ได้
 */
object SdrScanner {
    data class Group(
        val name: String, val startHz: Long, val stopHz: Long,
        val stepHz: Long, val mode: SdrAudio.Mode, val note: String,
    ) {
        val channels: Int get() = ((stopHz - startHz) / stepHz).toInt() + 1
    }

    // ย่านสาธารณะที่รู้จักทั่วไป — ปรับช่อง/ขั้นได้ภายหลังจากข้อมูลฝ่ายที่เกี่ยวข้อง
    val GROUPS = listOf(
        Group("ว.ดำ ประชาชน (245)", 245_000_000L, 245_987_500L, 12_500L, SdrAudio.Mode.NFM, "80 ช่อง · FM"),
        Group("ว.แดง VHF (136–174)", 136_000_000L, 174_000_000L, 12_500L, SdrAudio.Mode.NFM, "ย่านราชการ · FM"),
        Group("UHF (400–470)", 400_000_000L, 470_000_000L, 12_500L, SdrAudio.Mode.NFM, "วิทยุสื่อสาร · FM"),
        Group("วิทยุการบิน (118–137)", 118_000_000L, 137_000_000L, 25_000L, SdrAudio.Mode.AM, "หอบังคับการบิน · AM"),
        Group("สมัครเล่น 2m (144–146)", 144_000_000L, 146_000_000L, 12_500L, SdrAudio.Mode.NFM, "มือสมัครเล่น · FM"),
    )

    data class Hit(val hz: Long, val db: Float, val t: Long, val name: String)

    val scanning = MutableStateFlow(false)
    val held = MutableStateFlow(false)          // หยุดค้างที่ช่องมีเสียง
    val listening = MutableStateFlow(false)     // V8.0.2: ค้างฟังช่องเดียว (ไม่สแกน)
    val group = MutableStateFlow<Group?>(null)
    val curHz = MutableStateFlow(0L)
    val curDb = MutableStateFlow(-120f)
    val thresholdDb = MutableStateFlow(-55f)    // เกณฑ์ถือว่า "มีสัญญาณ"
    val hits = MutableStateFlow<List<Hit>>(emptyList())
    val bookmarks = MutableStateFlow<List<Hit>>(emptyList())

    @Volatile private var th: Thread? = null
    @Volatile private var skipReq = false

    fun start(g: Group) {
        if (!Sdr.connected.value) { Sdr.state.value = "ต้องเชื่อมต่อ RTL-SDR ก่อนจึงจะสแกนได้"; return }
        stop()
        group.value = g
        held.value = false
        SdrAudio.squelch.value = true
        SdrAudio.setMode(g.mode)
        scanning.value = true
        Hub.addEvent(Sev.INFO, "เริ่มเฝ้าฟังวิทยุ", g.name)
        th = Thread({ loop(g) }, "sdr-scan").also { it.start() }
    }

    fun stop() {
        scanning.value = false
        held.value = false
        listening.value = false
        th?.interrupt(); th = null
    }

    // ---- V8.0.2: เลขช่อง (ว.ดำ CB245 มีผังช่องจริง) + ปุ่มช่อง + หมายเหตุเสา ----
    fun hasChannels(g: Group?): Boolean = g != null && g.name.contains("245")

    fun channelOf(g: Group, hz: Long): Int? {
        if (hz < g.startHz || hz > g.stopHz) return null
        return ((hz - g.startHz) / g.stepHz).toInt() + 1
    }

    fun freqForChannel(g: Group, ch: Int): Long = g.startHz + (ch.coerceIn(1, g.channels) - 1) * g.stepHz

    /** ไปฟังช่องเดียว (หยุดสแกน) — ใช้กับการคีย์เลขช่องหรือปุ่มช่องก่อน/ถัดไป */
    fun goChannel(g: Group, ch: Int) {
        if (!Sdr.connected.value) { Sdr.state.value = "ต้องเชื่อมต่อ RTL-SDR ก่อน"; return }
        stop()
        group.value = g
        SdrAudio.setMode(g.mode); SdrAudio.squelch.value = true
        val hz = freqForChannel(g, ch)
        Sdr.setFreq(hz)
        curHz.value = hz; curDb.value = Sdr.centerDb.value
        listening.value = true
    }

    fun stepChannel(delta: Int) {
        val g = group.value ?: GROUPS.first()
        val cur = channelOf(g, curHz.value) ?: 1
        goChannel(g, cur + delta)
    }

    /** ความยาวเสาตัว V ต่อขา (¼λ, เผื่อ velocity 0.95) หน่วยเซนติเมตร */
    fun vLegCm(hz: Long): Int = if (hz > 0) (7.125e9 / hz).toInt() else 0

    fun holdToggle() { if (scanning.value) held.value = !held.value }
    fun skip() { skipReq = true; held.value = false }

    fun bookmark() {
        val hz = curHz.value
        if (hz <= 0) return
        if (bookmarks.value.any { it.hz == hz }) return
        bookmarks.value = bookmarks.value + Hit(hz, curDb.value, System.currentTimeMillis(), SdrId.identify(hz))
        Hub.addEvent(Sev.INFO, "บันทึกช่องวิทยุ", "%.4f MHz".format(hz / 1e6))
    }

    fun tuneTo(hz: Long) {
        // ออกจากสแกนแล้วค้างฟังช่องเดียว
        stop()
        Sdr.setFreq(hz)
        SdrAudio.suggestFor(hz)
    }

    private fun loop(g: Group) {
        var hz = g.startHz
        try {
            while (scanning.value && !Thread.currentThread().isInterrupted) {
                if (held.value) { curDb.value = Sdr.centerDb.value; Thread.sleep(150); continue }
                Sdr.setFreq(hz)
                curHz.value = hz
                Thread.sleep(220) // รอให้ข้อมูลสเปกตรัมอัปเดตที่ช่องใหม่
                val db = Sdr.centerDb.value
                curDb.value = db
                if (db > thresholdDb.value) {
                    val hit = Hit(hz, db, System.currentTimeMillis(), SdrId.identify(hz))
                    hits.value = (listOf(hit) + hits.value.filter { it.hz != hz }).take(12)
                    held.value = true
                    skipReq = false
                    // ค้างฟังจนผู้ใช้กด "ข้าม" หรือ "เล่นต่อ"
                    while (scanning.value && held.value && !skipReq && !Thread.currentThread().isInterrupted) {
                        curDb.value = Sdr.centerDb.value
                        Thread.sleep(150)
                    }
                    skipReq = false
                }
                hz += g.stepHz
                if (hz > g.stopHz) hz = g.startHz
            }
        } catch (_: InterruptedException) {
        } finally {
            held.value = false
        }
    }
}
