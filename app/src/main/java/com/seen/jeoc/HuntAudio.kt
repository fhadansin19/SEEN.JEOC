package com.seen.jeoc

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.PI
import kotlin.math.sin

/**
 * V7.5 — เสียง "ตามล่าหาอุปกรณ์" (ดักฟัง/กล้อง)
 *
 * อ่านความแรงสัญญาณของอุปกรณ์ต้องสงสัยที่กำลังติดตาม (Sweep.selected) แล้วส่งเสียงคลิกแบบไกเกอร์:
 * ยิ่งเข้าใกล้ (สัญญาณแรงขึ้น) เสียงยิ่งถี่และสูงขึ้น — ใช้เดินหาตัวอุปกรณ์ด้วยหู
 * ไม่มีการส่งคลื่น ใช้แค่ลำโพง/หูฟังของเครื่อง
 */
object HuntAudio {
    val on = MutableStateFlow(false)

    private const val SR = 22_050
    @Volatile private var track: AudioTrack? = null
    @Volatile private var th: Thread? = null
    private val lock = Any()

    fun toggle() { if (on.value) stop() else start() }

    fun start() {
        synchronized(lock) {
            if (on.value) return
            val t = build() ?: return
            track = t; on.value = true
            th = Thread({ run() }, "hunt-audio").also { it.start() }
        }
    }

    fun stop() {
        synchronized(lock) {
            on.value = false
            th?.interrupt(); th = null
            val t = track; track = null
            runCatching { t?.pause(); t?.flush(); t?.stop(); t?.release() }
        }
    }

    private fun build(): AudioTrack? = runCatching {
        val min = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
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
            .setBufferSizeInBytes((min * 2).coerceAtLeast(SR / 4))
            .build()
        t.play(); t
    }.getOrNull()

    /** ระดับ 0..1 จากความแรงอุปกรณ์ที่ติดตาม (−90…−35 dBm) */
    private fun level(): Float {
        val lv = Sweep.trail.value.lastOrNull { !it.isNaN() } ?: return -1f
        return ((lv + 90f) / 55f).coerceIn(0f, 1f)
    }

    private fun run() {
        val click = ShortArray(SR / 120)          // เสียงคลิกสั้น ~8 มิลลิวินาที
        var phase = 0.0
        while (on.value && !Thread.currentThread().isInterrupted) {
            val t = track ?: break
            val n = level()
            if (n < 0f) { // ไม่มีสัญญาณ — เงียบ รอ
                try { Thread.sleep(250) } catch (_: InterruptedException) { break }
                continue
            }
            val freq = 480.0 + 1320.0 * n                       // 480–1800 Hz
            val amp = (0.25 + 0.6 * n) * 9000.0
            for (j in click.indices) {
                phase += 2.0 * PI * freq / SR
                if (phase > 2.0 * PI) phase -= 2.0 * PI
                // ซองจดหมายขาลง ให้เป็นเสียง "ติ๊ก"
                val env = 1.0 - j.toDouble() / click.size
                click[j] = (sin(phase) * amp * env).toInt().toShort()
            }
            runCatching { t.write(click, 0, click.size) }
            // ช่วงเงียบระหว่างคลิก: ใกล้ = ถี่ (40 มิลลิวินาที), ไกล = ห่าง (600 มิลลิวินาที)
            val gapMs = (600.0 - 560.0 * n).toLong().coerceIn(40L, 600L)
            try { Thread.sleep(gapMs) } catch (_: InterruptedException) { break }
        }
    }
}
