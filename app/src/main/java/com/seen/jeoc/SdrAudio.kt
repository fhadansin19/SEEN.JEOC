package com.seen.jeoc

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * V7.1 — เสียงจากคลื่น SDR (รับอย่างเดียว — แปลงสัญญาณที่ "รับเข้ามา" เป็นเสียง ไม่มีการส่งคลื่น)
 *
 * โหมด:
 *  - GEIGER : โทนเสียงสูง/ดังตามแรงสัญญาณที่จุดจูน — ใช้หมุนเสาหาทิศด้วยหู (เหมือนเครื่องตรวจโลหะ)
 *  - NFM/FM : ถอดรหัสความถี่ (FM discriminator) → ฟังเสียงพูด/วิทยุจริง (ดิจิทัลจะได้ยินเป็นเสียงซ่า)
 *  - AM     : ถอดแบบแอมพลิจูด (ซองคลื่น)
 *
 * IQ มาจาก rtl_tcp (ดู Sdr.loop) อัตราสุ่ม Sdr.RATE แล้วลดอัตรา (decimate) ลงเหลืออัตราเสียง SR
 * ปรับความดังอัตโนมัติ (AGC) ให้ดังพอฟังไม่ว่าสัญญาณแรงหรือเบา
 */
object SdrAudio {
    enum class Mode { OFF, GEIGER, NFM, FM, AM }

    val mode = MutableStateFlow(Mode.OFF)
    val vol = MutableStateFlow(0.7f) // 0..1
    val squelch = MutableStateFlow(true) // ปิดเสียงอัตโนมัติเมื่อไม่มีคลื่น
    val playing = MutableStateFlow(false)

    private const val SR = 32_000
    private val DECIM = (Sdr.RATE / SR).coerceAtLeast(1) // 1,024,000 / 32,000 = 32

    @Volatile private var track: AudioTrack? = null
    @Volatile private var toneThread: Thread? = null
    private val lock = Any()

    // สถานะดีมอดระหว่างบล็อก
    private var prevI = 0f
    private var prevQ = 0f
    private var dc = 0f          // ค่า DC ของซอง AM
    private var env = 1e-3f      // ตัวตาม peak สำหรับ AGC
    private var accSum = 0f
    private var accN = 0
    private val outBuf = ShortArray(256)
    private var outN = 0
    private var noiseFloor = 1e9f           // ตัวตามพื้นสัญญาณ (สำหรับสควелช)
    private val tmpOut = FloatArray(128)    // บัฟเฟอร์เสียงต่อบล็อก

    private fun isDemod(m: Mode) = m == Mode.NFM || m == Mode.FM || m == Mode.AM

    /** เลือกโหมดเสียงให้เหมาะกับย่าน (แก้ปัญหาเลือก AM บน FM) — ทำงานเฉพาะตอนเปิดดีมอดอยู่ */
    fun suggestFor(hz: Long) {
        val m = mode.value
        if (!isDemod(m)) return
        val want = when (hz) {
            in 87_500_000L..108_500_000L -> Mode.FM   // วิทยุ FM
            in 118_000_000L..137_000_000L -> Mode.AM  // วิทยุการบิน (AM)
            else -> Mode.NFM
        }
        if (want != m) setMode(want)
    }

    fun setMode(m: Mode) {
        synchronized(lock) {
            if (m == mode.value) return
            stopInternal()
            mode.value = m
            if (m == Mode.OFF) return
            if (!startTrack()) { mode.value = Mode.OFF; return }
            prevI = 0f; prevQ = 0f; dc = 0f; env = 1e-3f; accSum = 0f; accN = 0; outN = 0; noiseFloor = 1e9f
            if (m == Mode.GEIGER) startTone()
        }
    }

    fun stop() = setMode(Mode.OFF)

    fun active(): Boolean = track != null && mode.value != Mode.OFF

    private fun startTrack(): Boolean = runCatching {
        val min = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val buf = (min * 2).coerceAtLeast(SR / 4)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SR)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(buf)
            .build()
        t.play()
        track = t
        playing.value = true
        true
    }.getOrElse { playing.value = false; false }

    private fun stopInternal() {
        val th = toneThread; toneThread = null
        th?.interrupt()
        val t = track; track = null
        playing.value = false
        runCatching { t?.pause(); t?.flush(); t?.stop(); t?.release() }
    }

    /** เรียกจาก Sdr.loop ทุกบล็อก IQ (เฉพาะตอนไม่กวาด) — raw คือ uint8 I/Q สลับกัน n คู่ */
    fun feed(raw: ByteArray, n: Int) {
        val t = track ?: return
        val m = mode.value
        if (!isDemod(m)) return
        val v = vol.value
        var outC = 0
        var pw = 0f // กำลังเฉลี่ยของบล็อก (สำหรับสควелช)
        for (i in 0 until n) {
            val iq2 = 2 * i
            val iv = (raw[iq2].toInt() and 0xFF) - 127.4f
            val qv = (raw[iq2 + 1].toInt() and 0xFF) - 127.4f
            pw += iv * iv + qv * qv
            val s: Float = if (m == Mode.AM) {
                val e = sqrt(iv * iv + qv * qv)
                dc += 0.0004f * (e - dc)
                e - dc
            } else {
                // ตัวแยกความถี่ FM: ~ sin(Δเฟส) = (I_{n-1}Q_n − Q_{n-1}I_n)/|z_{n-1}|²
                val d = prevI * qv - prevQ * iv
                val mag = prevI * prevI + prevQ * prevQ + 1e-2f
                prevI = iv; prevQ = qv
                d / mag
            }
            accSum += s; accN++
            if (accN >= DECIM) {
                val av = accSum / accN
                accSum = 0f; accN = 0
                val a = abs(av)
                env = if (a > env) a else env * 0.9997f + 1e-5f
                if (outC < tmpOut.size) tmpOut[outC++] = av / (env + 1e-4f) * 8500f * v
            }
        }
        // สควелช: พื้นสัญญาณปรับตามค่าต่ำสุด แล้วเปิดเสียงเมื่อกำลังเกินพื้น ~2.2 เท่า
        val meanPw = pw / n
        noiseFloor = if (meanPw < noiseFloor) meanPw else noiseFloor * 1.0004f
        val gated = squelch.value && meanPw < noiseFloor * 2.2f
        for (j in 0 until outC) {
            var o = if (gated) 0f else tmpOut[j]
            if (o > 30000f) o = 30000f else if (o < -30000f) o = -30000f
            outBuf[outN++] = o.toInt().toShort()
            if (outN >= outBuf.size) {
                runCatching { t.write(outBuf, 0, outN) }
                outN = 0
            }
        }
    }

    /** โทนเสียงไกเกอร์ — ความถี่/ความดังตามแรงสัญญาณที่จุดจูน (ใช้หาทิศด้วยหู) */
    private fun startTone() {
        toneThread = Thread({
            val buf = ShortArray(SR / 25) // ~40 มิลลิวินาที
            var phase = 0.0
            while (mode.value == Mode.GEIGER && !Thread.currentThread().isInterrupted) {
                val db = Sdr.peak.value?.second ?: -95f
                val norm = ((db + 95f) / 75f).coerceIn(0f, 1f) // −95..−20 dB → 0..1
                val freq = 320.0 + 1180.0 * norm
                val amp = (0.03 + 0.85 * norm) * vol.value * 8000.0
                val t = track ?: break
                for (j in buf.indices) {
                    phase += 2.0 * PI * freq / SR
                    if (phase > 2.0 * PI) phase -= 2.0 * PI
                    buf[j] = (sin(phase) * amp).toInt().toShort()
                }
                runCatching { t.write(buf, 0, buf.size) }
            }
        }, "sdr-tone").apply { start() }
    }
}
