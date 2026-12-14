package com.seen.jeoc.scan

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import com.seen.jeoc.Hub
import kotlinx.coroutines.CoroutineScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * วิเคราะห์สเปกตรัมเสียงจากไมโครโฟนด้วย FFT (สูงสุด ~24 kHz)
 * ใช้ดูเสียงใบพัด/มอเตอร์โดรน ซึ่งมักมีฮาร์มอนิกชัดในช่วง 100 Hz - 5 kHz
 */
class AudioScanner(private val ctx: Context) : Scanner {
    override val name = "เสียง"

    companion object {
        const val SR = 48_000
        const val N = 4096
        const val BINS = 128
        const val F_MIN = 20f
        const val F_MAX = 24_000f
        fun binFreq(i: Int): Float = F_MIN * (F_MAX / F_MIN).pow(i / BINS.toFloat())
    }

    @Volatile private var running = false
    /** ตัวรับข้อมูลเสียงดิบ (ใช้บันทึกเป็นไฟล์ WAV) */
    @Volatile var tap: ((ShortArray, Int) -> Unit)? = null
    private var humFrames = 0
    val isRunning get() = running
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    override fun start(scope: CoroutineScope) {
        if (!ctx.has(Manifest.permission.RECORD_AUDIO)) { Hub.setStatus(name, "ไม่ได้รับสิทธิ์ไมโครโฟน"); return }
        val am = ctx.getSystemService(AudioManager::class.java)
        val unprocessed = am?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val src = if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.MIC
        val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(src, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuf, N * 4))
        } catch (e: Throwable) { Hub.setStatus(name, "เปิดไมค์ไม่ได้: ${e.message}"); return }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { Hub.setStatus(name, "เปิดไมค์ไม่ได้"); rec.release(); return }
        running = true
        Hub.setStatus(name, "กำลังฟัง 48 kHz" + if (unprocessed) " (ไม่กรองเสียง)" else "")
        thread = Thread({ loop(rec) }, "audio-fft").apply { start() }
    }

    private fun loop(rec: AudioRecord) {
        val buf = ShortArray(N)
        val re = DoubleArray(N)
        val im = DoubleArray(N)
        val win = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / (N - 1)) }
        val db = FloatArray(N / 2)
        try {
            rec.startRecording()
            while (running) {
                var off = 0
                while (off < N && running) {
                    val r = rec.read(buf, off, N - off)
                    if (r <= 0) break
                    off += r
                }
                if (off < N) continue
                tap?.let { runCatching { it(buf, N) } }
                var sum = 0.0
                for (i in 0 until N) {
                    val x = buf[i] / 32768.0
                    sum += x * x
                    re[i] = x * win[i]
                    im[i] = 0.0
                }
                fft(re, im)
                var peakDb = -200f
                var peakK = 0
                for (k in 0 until N / 2) {
                    val mag = sqrt(re[k] * re[k] + im[k] * im[k]) / (N / 4.0)
                    db[k] = (20 * log10(mag + 1e-9)).toFloat()
                    if (k * SR / N > 50 && db[k] > peakDb) { peakDb = db[k]; peakK = k }
                }
                val bins = FloatArray(BINS) { i ->
                    val f0 = binFreq(i); val f1 = binFreq(i + 1)
                    val k0 = (f0 * N / SR).toInt().coerceIn(0, N / 2 - 1)
                    val k1 = (f1 * N / SR).toInt().coerceIn(k0, N / 2 - 1)
                    var m = -200f
                    for (k in k0..k1) if (db[k] > m) m = db[k]
                    m
                }
                // ตรวจเสียงคล้ายใบพัด: โทนเด่น 80-1000 Hz สูงกว่าพื้นมาก และมีฮาร์มอนิกที่ 2 เท่า
                val k80 = 80 * N / SR; val k1k = 1000 * N / SR; val k4k = 4000 * N / SR
                var pk = k80
                for (k in k80..k1k) if (db[k] > db[pk]) pk = k
                val floor = db.copyOfRange(k80, k4k).sorted()[(k4k - k80) / 2]
                val h2 = (2 * pk).coerceAtMost(N / 2 - 2)
                val harm = maxOf(db[h2 - 1], db[h2], db[h2 + 1])
                val hum = db[pk] - floor > 22f && db[pk] > -65f && harm - floor > 12f
                humFrames = if (hum) humFrames + 1 else maxOf(0, humFrames - 2)
                Hub.audioHum.value = humFrames > 30
                Hub.audioSpectrum.value = bins
                Hub.audioPeakHz.value = peakK * SR.toFloat() / N
                Hub.audioLevel.value = (10 * log10(sum / N + 1e-12)).toFloat()
                val row = bins.copyOf()
                Hub.audioWaterfall.value = (listOf(row) + Hub.audioWaterfall.value).take(Hub.WF_ROWS)
                // v5: จำแนกชนิดโดรนจากสเปกตรัมเชิงเส้น
                Acoustic.analyze(db, SR, N)
            }
        } catch (e: Throwable) {
            Hub.setStatus(name, "ผิดพลาด: ${e.message}")
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    override fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }
}

/** FFT แบบ radix-2 ในที่ (in-place) */
fun fft(re: DoubleArray, im: DoubleArray) {
    val n = re.size
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while ((j and bit) != 0) { j = j xor bit; bit = bit shr 1 }
        j = j xor bit
        if (i < j) {
            var t = re[i]; re[i] = re[j]; re[j] = t
            t = im[i]; im[i] = im[j]; im[j] = t
        }
    }
    var len = 2
    while (len <= n) {
        val ang = -2 * PI / len
        val wr = cos(ang); val wi = sin(ang)
        val half = len / 2
        var i = 0
        while (i < n) {
            var cr = 1.0; var ci = 0.0
            for (k in 0 until half) {
                val a = i + k; val b = a + half
                val vr = re[b] * cr - im[b] * ci
                val vi = re[b] * ci + im[b] * cr
                re[b] = re[a] - vr; im[b] = im[a] - vi
                re[a] += vr; im[a] += vi
                val ncr = cr * wr - ci * wi
                ci = cr * wi + ci * wr
                cr = ncr
            }
            i += len
        }
        len = len shl 1
    }
}
