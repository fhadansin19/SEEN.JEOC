package com.seen.jeoc.scan

import com.seen.jeoc.Hub
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * โมดูลจำแนกชนิดโดรนจากเสียง (v5) — ทำงานบนสเปกตรัมเชิงเส้นจาก AudioScanner
 *
 * จำแนก 4 คลาสด้วยกฎทางฟิสิกส์ของเสียง:
 *  - Shahed / UAV เครื่องยนต์ลูกสูบ : ความถี่หลักต่ำ (~60–220 Hz) + ฮาร์มอนิกชุดยาวหนาแน่น
 *  - FPV / Kamikaze (มอเตอร์ไฟฟ้า)  : เสียงหวีดแหลมย่านสูง (2–9 kHz) เด่น นิ่ง เปลี่ยนเร็วเมื่อเลี้ยว
 *  - UAV ปีกตรึง (ไฟฟ้า)            : โทนกลางคงที่มาก ฮาร์มอนิกปานกลาง
 *  - ไม่ใช่โดรน / เสียงพูด / ลม      : ไม่มีโทนเด่น หรือความถี่หลักไม่นิ่ง (เสียงคน)
 *
 * หมายเหตุ: กฎนี้เป็นค่าเริ่มต้นจากหลักฟิสิกส์ ต้องสอบเทียบกับเสียงจริงของพื้นที่
 * และแยก Shahed จากมอเตอร์ไซค์ด้วยเสียงอย่างเดียวได้ไม่สมบูรณ์ → ใช้ "ต้องยืนยัน" ช่วงแรก
 */
object Acoustic {

    enum class Cls(val th: String, val argb: Long) {
        NONE("ไม่พบโดรน", 0xFF5B6B7A),
        SHAHED("Shahed / เครื่องยนต์ลูกสูบ", 0xFFFF4D4F),
        FPV("FPV / Kamikaze", 0xFFFF8A3D),
        FIXEDWING("UAV ปีกตรึง", 0xFFFFB020),
        SPEECH("เสียงพูด/คน (ไม่แจ้งเตือน)", 0xFF5B6B7A),
        ENGINE("เสียงเครื่องยนต์/พื้นหลัง (ไม่แจ้งเตือน)", 0xFF5B6B7A),
    }

    enum class Trend(val th: String) { STEADY("คงที่"), CLOSING("กำลังเข้าใกล้"), LEAVING("กำลังออกห่าง") }

    data class Result(
        val cls: Cls = Cls.NONE,
        val conf: Int = 0,           // % ความเชื่อมั่น
        val f0: Float = 0f,          // ความถี่หลัก Hz
        val harmonics: Int = 0,      // จำนวนฮาร์มอนิกที่ตรวจพบ
        val trend: Trend = Trend.STEADY,
        val needsConfirm: Boolean = false,
        val speech: Boolean = false,
        val runId: Long = 0,
    )

    data class Sample(
        val t: Long, val label: String, val cls: String,
        val f0: Float, val conf: Int, val waterfall: List<FloatArray>,
    )

    val result = MutableStateFlow(Result())
    val samples = MutableStateFlow<List<Sample>>(emptyList())
    val calibrating = MutableStateFlow(false)
    /** เวลาล่าสุดที่ยังได้ยินเสียงคล้ายโดรนจริง (ใช้ให้รายการหมดอายุเอง) */
    @Volatile var lastDetect = 0L
    /** เหตุผลที่ไม่นับเป็นโดรน (แสดงในหน้าเสียง) */
    val note = MutableStateFlow<String?>(null)

    // ---- V6.1 กันแจ้งเตือนเท็จ ----
    /** ความถี่หลักที่ผู้ใช้กด "แจ้งผิด" — ไม่นับเป็นโดรนอีกในรอบนี้ (±10%) */
    private val suppressed = ArrayList<Float>()
    private var pistonSince = 0L
    private var pistonF0 = 0f

    /** อยู่บนยานพาหนะ: ผู้ใช้เปิดสวิตช์ หรือ GPS บอกว่ากำลังเคลื่อนที่ ≥ 3 ม./วิ (~11 กม./ชม.) */
    fun onVehicle(): Boolean {
        if (com.seen.jeoc.Prefs.onVehicle) return true
        val m = com.seen.jeoc.GeoStore.me.value ?: return false
        return System.currentTimeMillis() - m.t < 15_000 && m.speed >= 3f
    }

    fun suppress(f0: Float) { if (f0 > 0f) synchronized(suppressed) { suppressed += f0 } }

    /** หยุดสแกน: ล้างผลสด (เก็บคลังตัวอย่างไว้) */
    fun stopReset() {
        result.value = Result(); detectFrames = 0; f0Hist.clear(); levelHist.clear()
        pistonSince = 0L; lastDetect = 0L; note.value = null
    }

    // ---- ค่าสอบเทียบพื้นหลัง ----
    @Volatile private var background: FloatArray? = null
    @Volatile private var calUntil = 0L
    private val calAccum = ArrayList<FloatArray>()

    // ---- ประวัติสำหรับความนิ่ง/แนวโน้ม ----
    private val f0Hist = ArrayDeque<Float>()
    private val levelHist = ArrayDeque<Float>()
    private var detectFrames = 0
    private var runStart = 0L
    private var runId = 0L

    /** ผู้ใช้แตะ "สอบเทียบ" เพื่อเก็บเสียงพื้นหลัง ~2.5 วินาที แล้วใช้เป็นฐาน */
    fun calibrate() {
        calAccum.clear()
        calUntil = System.currentTimeMillis() + 2500
        calibrating.value = true
    }

    fun reset() {
        result.value = Result(); samples.value = emptyList()
        background = null; f0Hist.clear(); levelHist.clear(); detectFrames = 0
        synchronized(suppressed) { suppressed.clear() }; pistonSince = 0L; lastDetect = 0L; note.value = null
    }

    /** บันทึกตัวอย่างเสียงปัจจุบันลงคลัง (เก็บเฉพาะ spectrogram ไม่เก็บเสียงคนพูด) */
    fun capture(label: String) {
        val r = result.value
        samples.value = (samples.value + Sample(
            System.currentTimeMillis(), label.ifBlank { r.cls.th },
            r.cls.name, r.f0, r.conf, Hub.audioWaterfall.value.take(40),
        )).takeLast(200)
    }

    fun exportCsv(): String = buildString {
        append("﻿เวลา,ป้าย,คลาส,f0_hz,conf\n")
        samples.value.forEach { s ->
            append("${com.seen.jeoc.Analyzer.time(s.t)},\"${s.label}\",${s.cls},${s.f0.toInt()},${s.conf}\n")
        }
    }

    /** เรียกทุกเฟรมจาก AudioScanner พร้อมสเปกตรัมเชิงเส้น (dB, N/2 ช่อง) */
    fun analyze(db: FloatArray, sr: Int, n: Int) {
        val now = System.currentTimeMillis()
        fun kOf(hz: Float) = (hz * n / sr).toInt().coerceIn(1, n / 2 - 1)

        // ---- สอบเทียบพื้นหลัง ----
        if (calUntil > 0) {
            calAccum.add(db.copyOf())
            if (now >= calUntil) {
                background = FloatArray(db.size) { i -> calAccum.map { it[i] }.average().toFloat() }
                calAccum.clear(); calUntil = 0; calibrating.value = false
            }
        }
        // ลบพื้นหลัง (ถ้ามี)
        val bg = background
        val sp = if (bg != null && bg.size == db.size) FloatArray(db.size) { db[it] - bg[it] + (-90f) } else db

        // แปลงเป็นขนาดเชิงเส้นสำหรับ HPS
        val lin = FloatArray(n / 2) { 10f.pow(sp[it] / 20f) }

        // noise floor (มัธยฐานช่วง 60–5000 Hz)
        val f0lo = kOf(60f); val f0hi = kOf(1500f)
        val floorRegion = sp.copyOfRange(kOf(60f), kOf(5000f)).sorted()
        val floorDb = if (floorRegion.isEmpty()) -90f else floorRegion[floorRegion.size / 2]

        // ---- หาความถี่หลักด้วย Harmonic Product Spectrum ----
        var bestK = f0lo; var bestHps = -1.0
        for (k in f0lo..f0hi) {
            var p = ln((lin[k] + 1e-6f).toDouble())
            var h = 2
            while (h <= 5 && k * h < n / 2) { p += ln((lin[k * h] + 1e-6f).toDouble()); h++ }
            if (p > bestHps) { bestHps = p; bestK = k }
        }
        val f0 = bestK * sr.toFloat() / n
        val tonalProm = sp[bestK] - floorDb      // ความเด่นของโทนหลัก (dB)

        // ---- นับฮาร์มอนิกและความแรงรวม ----
        var harmCount = 0; var harmSum = 0f
        for (h in 2..8) {
            val hk = bestK * h
            if (hk >= n / 2) break
            val m = maxOf(sp[hk - 1], sp[hk], sp[hk + 1]) - floorDb
            if (m > 8f) { harmCount++; harmSum += m }
        }

        // ---- พลังงานย่านต่าง ๆ (เทียบ floor) ----
        fun bandDb(lo: Float, hi: Float): Float {
            val a = kOf(lo); val b = kOf(hi); if (b <= a) return -90f
            var s = 0f; for (k in a..b) s += sp[k]; return s / (b - a + 1) - floorDb
        }
        val lowBand = bandDb(80f, 800f)
        val highBand = bandDb(2000f, 9000f)

        // ---- ความนิ่งของ f0 (เสียงพูดจะแกว่งมาก) ----
        f0Hist.addLast(f0); while (f0Hist.size > 24) f0Hist.removeFirst()
        val mean = f0Hist.average().toFloat()
        val rel = if (mean > 1f) sqrt(f0Hist.map { (it - mean) * (it - mean) }.average()).toFloat() / mean else 1f
        val stable = rel < 0.12f && f0Hist.size >= 8

        // ---- แนวโน้มเข้าใกล้/ออกห่าง จากความดัง ----
        levelHist.addLast(Hub.audioLevel.value); while (levelHist.size > 60) levelHist.removeFirst()
        val trend = levelTrend()

        // ---- ตัดสินคลาส ----
        val hasTone = tonalProm > 12f && sp[bestK] > -70f
        var cls = Cls.NONE; var conf = 0; var speech = false

        // เสียงพูด/คน: ความถี่หลักในช่วงเสียงมนุษย์แต่ไม่นิ่ง และฮาร์มอนิกไม่เป็นระเบียบ
        if (hasTone && f0 in 85f..320f && !stable && harmCount < 4) {
            cls = Cls.SPEECH; speech = true; conf = 60
        } else if (!hasTone || harmCount == 0) {
            cls = Cls.NONE; conf = 0
        } else if (stable && f0 in 55f..230f && harmCount >= 5 && lowBand > 16f) {
            // Shahed / ลูกสูบ: โทนต่ำ ฮาร์มอนิกยาว (V7.9 เข้มขึ้น: ฮาร์มอนิก ≥5, ย่านต่ำแรงขึ้น)
            cls = Cls.SHAHED
            conf = score(tonalProm, 18f, harmCount * 7f, 42f, if (trend == Trend.CLOSING) 10f else 0f)
        } else if (stable && highBand > 12f && highBand > lowBand + 3f) {
            // FPV: เสียงแหลมย่านสูงเด่น (V7.9 เข้มขึ้น: ต้องเด่นกว่าย่านต่ำชัดเจน)
            cls = Cls.FPV
            conf = score(highBand, 20f, tonalProm, 20f, if (trend == Trend.CLOSING) 10f else 0f)
        } else if (rel < 0.08f && f0Hist.size >= 10 && f0 in 90f..360f && harmCount >= 3) {
            // ปีกตรึง: โทนกลางคงที่มาก (V7.9 เข้มขึ้น: นิ่งกว่าเดิม, ฮาร์มอนิก ≥3)
            cls = Cls.FIXEDWING
            conf = score(tonalProm, 18f, (1f - rel) * 40f, 30f, harmCount * 4f)
        } else {
            cls = Cls.NONE; conf = 0
        }

        // ---- V6.1 กันแจ้งเตือนเท็จ: เครื่องยนต์ของเราเอง / เสียงพื้นหลังคงที่ / ผู้ใช้แจ้งผิด ----
        var engine = false
        if (cls == Cls.SHAHED || cls == Cls.FIXEDWING) {
            if (pistonSince == 0L || abs(f0 - pistonF0) > pistonF0 * 0.12f) { pistonSince = now; pistonF0 = f0 }
        } else if (cls == Cls.NONE || cls == Cls.SPEECH) {
            if (pistonSince != 0L && now - pistonSince > 3000) pistonSince = 0L
        }
        val supp = synchronized(suppressed) { suppressed.any { s -> abs(f0 - s) < s * 0.10f } }
        if (cls == Cls.SHAHED || cls == Cls.FPV || cls == Cls.FIXEDWING) {
            val why = when {
                supp -> "ผู้ใช้แจ้งว่าเสียงนี้ไม่ใช่โดรน"
                cls == Cls.SHAHED && onVehicle() -> "อยู่บนยานพาหนะ — น่าจะเป็นเสียงเครื่องยนต์ของเราเอง"
                cls != Cls.FPV && pistonSince != 0L && now - pistonSince > 60_000 && trend == Trend.STEADY ->
                    "เสียงเดิมดังคงที่เกิน 1 นาที — น่าจะเป็นเครื่องยนต์/เครื่องปั่นไฟ/พัดลมใกล้ตัว"
                else -> null
            }
            if (why != null) { engine = true; note.value = why; cls = Cls.ENGINE; conf = 0 }
            else note.value = null
            // เสียงอย่างเดียวยืนยันไม่ได้ → ความมั่นใจไม่เกิน 70%
            conf = conf.coerceAtMost(70)
        }

        // ---- นับเฟรมต่อเนื่อง / ต้องยืนยันช่วงแรก ----
        val isDrone = cls == Cls.SHAHED || cls == Cls.FPV || cls == Cls.FIXEDWING
        if (isDrone) {
            if (detectFrames == 0) { runStart = now; runId++ }
            detectFrames++
        } else {
            detectFrames = maxOf(0, detectFrames - 3)
        }
        val sustained = detectFrames >= 15            // V7.9 ~1.25 วินาที (เข้มขึ้น ลดจับแวบเดียว)
        val needsConfirm = isDrone  // เสียงอย่างเดียวต้องยืนยันด้วยสายตา/วิทยุเสมอ

        val prev = result.value
        if (isDrone && sustained) {
            lastDetect = now
            result.value = Result(cls, conf.coerceIn(0, 99), f0, harmCount, trend, needsConfirm, false, runId)
            if (prev.cls != cls || prev.runId != runId) {
                Hub.addEvent(
                    if (needsConfirm) com.seen.jeoc.Sev.WARN else com.seen.jeoc.Sev.HIGH,
                    "เสียง: ${cls.th}" + if (needsConfirm) " (ต้องยืนยัน)" else "",
                    "f0 ${f0.toInt()} Hz • ${harmCount} ฮาร์มอนิก • มั่นใจ ${conf}% • ${trend.th}",
                )
            }
        } else if (engine) {
            result.value = Result(Cls.ENGINE, 0, f0, harmCount, trend, false, false, prev.runId)
        } else if (speech) {
            result.value = Result(Cls.SPEECH, conf, f0, harmCount, trend, false, true, prev.runId)
        } else if (!isDrone && detectFrames == 0) {
            result.value = Result(Cls.NONE, 0, f0, harmCount, trend, false, false, prev.runId)
        }

        // อัปเดต hum เดิมเพื่อความเข้ากันได้ (ไม่รวมเสียงพูด)
        Hub.audioHum.value = isDrone && sustained
    }

    private fun levelTrend(): Trend {
        if (levelHist.size < 20) return Trend.STEADY
        val h = levelHist.toList()
        val first = h.take(h.size / 2).average()
        val last = h.takeLast(h.size / 2).average()
        val d = last - first
        return when { d > 3.0 -> Trend.CLOSING; d < -3.0 -> Trend.LEAVING; else -> Trend.STEADY }
    }

    /** รวมคะแนนเป็น % แบบง่าย: แต่ละคู่ (ค่า, เกณฑ์) ให้คะแนนตามสัดส่วน */
    private fun score(vararg vt: Float): Int {
        var s = 0f; var i = 0
        while (i + 1 < vt.size) { s += (vt[i] / vt[i + 1]).coerceIn(0f, 1.2f) * 30f; i += 2 }
        return (25f + s * 0.75f).toInt().coerceIn(0, 70)
    }
}
