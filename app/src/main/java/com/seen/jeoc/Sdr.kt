package com.seen.jeoc

import com.seen.jeoc.scan.fft
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max

/**
 * อุปกรณ์เสริม SDR ผ่านโปรโตคอล rtl_tcp
 * - RTL-SDR ต่อ USB-OTG + แอป "RTL-SDR driver" (marto.rtl_tcp_andro) → 127.0.0.1:14423
 * - หรือ rtl_tcp ที่รันบน Raspberry Pi / คอมพิวเตอร์ในเครือข่ายเดียวกัน
 */
object Sdr {
    const val N = 1024
    const val RATE = 1_024_000

    data class Sweep(val startHz: Long, val stopHz: Long, val data: FloatArray, val done: Boolean)

    val connected = MutableStateFlow(false)
    val state = MutableStateFlow("ยังไม่เชื่อมต่อ")
    val tuner = MutableStateFlow("")
    val centerHz = MutableStateFlow(433_920_000L)
    val spectrum = MutableStateFlow(FloatArray(0))
    val waterfall = MutableStateFlow<List<FloatArray>>(emptyList())
    val peak = MutableStateFlow<Pair<Long, Float>?>(null)
    /** ความแรงที่ "กลางจอ" (จุดจูน) และพื้นสัญญาณ (median) — ใช้สแกนช่อง/ตรวจจับคลื่นอัตโนมัติ */
    val centerDb = MutableStateFlow(-120f)
    val floorDb = MutableStateFlow(-120f)

    // ขอบเขตจูนของ RTL-SDR (R820T/R828D) ~ 24 MHz – 1.766 GHz
    const val MIN_HZ = 24_000_000L
    const val MAX_HZ = 1_766_000_000L
    val sweep = MutableStateFlow<Sweep?>(null)
    val gainDb = MutableStateFlow(-1) // -1 = อัตโนมัติ

    @Volatile private var sock: Socket? = null
    private var out: DataOutputStream? = null
    private val cmdExec = Executors.newSingleThreadExecutor()
    @Volatile private var sweepReq: Pair<Long, Long>? = null

    private val TUNERS = listOf("ไม่ทราบ", "E4000", "FC0012", "FC0013", "FC2580", "R820T/R860", "R828D")

    fun connect(host: String, port: Int) {
        disconnect()
        state.value = "กำลังเชื่อมต่อ $host:$port …"
        Thread({ run(host, port) }, "sdr").start()
    }

    fun disconnect() {
        runCatching { SdrAudio.stop() }
        runCatching { sock?.close() }
        sock = null
        connected.value = false
    }

    private fun cmd(c: Int, v: Int) {
        cmdExec.execute {
            runCatching {
                out?.let { synchronized(it) { it.writeByte(c); it.writeInt(v); it.flush() } }
            }
        }
    }

    fun setFreq(hz: Long) {
        val f = hz.coerceIn(MIN_HZ, MAX_HZ)
        centerHz.value = f; sweepReq = null; sweep.value = null; cmd(0x01, f.toInt())
    }

    /** เลื่อนความถี่ทีละขั้น (ปุ่ม +/−) — คงอยู่ในขอบเขตจูน */
    fun nudge(deltaHz: Long) = setFreq(centerHz.value + deltaHz)

    fun setGain(db: Int) {
        gainDb.value = db
        if (db < 0) { cmd(0x03, 0); cmd(0x08, 1) } else { cmd(0x08, 0); cmd(0x03, 1); cmd(0x04, db * 10) }
    }

    fun startSweep(startHz: Long, stopHz: Long) {
        sweepReq = startHz to stopHz
        val steps = ((stopHz - startHz) / STEP).toInt() + 1
        sweep.value = Sweep(startHz, stopHz, FloatArray(steps * SEG) { -120f }, false)
    }

    private const val STEP = 800_000L
    private const val SEG = 32

    private fun run(host: String, port: Int) {
        try {
            val s = Socket()
            s.connect(InetSocketAddress(host, port), 6000)
            s.tcpNoDelay = true
            sock = s
            val inp = DataInputStream(s.getInputStream().buffered(1 shl 16))
            out = DataOutputStream(s.getOutputStream())
            val hdr = ByteArray(12)
            inp.readFully(hdr)
            val magic = String(hdr, 0, 4)
            val t = ((hdr[4].toInt() and 0xFF) shl 24) or ((hdr[5].toInt() and 0xFF) shl 16) or
                ((hdr[6].toInt() and 0xFF) shl 8) or (hdr[7].toInt() and 0xFF)
            tuner.value = if (magic == "RTL0") TUNERS.getOrElse(t) { "#$t" } else magic
            cmd(0x02, RATE)
            cmd(0x01, centerHz.value.toInt())
            setGain(gainDb.value)
            connected.value = true
            state.value = "เชื่อมต่อแล้ว • จูนเนอร์ ${tuner.value}"
            loop(inp)
        } catch (e: Exception) {
            state.value = if (connected.value) "หลุดการเชื่อมต่อ: ${e.message}" else "เชื่อมต่อไม่ได้: ${e.message}"
        } finally {
            connected.value = false
            runCatching { sock?.close() }
            sock = null
        }
    }

    private fun loop(inp: DataInputStream) {
        val raw = ByteArray(N * 2)
        val re = DoubleArray(N); val im = DoubleArray(N)
        val win = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / (N - 1)) }
        val acc = DoubleArray(N)
        var accN = 0
        var frame = 0
        var lastPub = 0L
        // สถานะการกวาด
        var sweepIdx = -1
        var settle = 0
        var swAcc = DoubleArray(N); var swN = 0

        while (sock != null) {
            inp.readFully(raw)
            frame++
            val req = sweepReq
            val sweeping = req != null
            if (!sweeping) SdrAudio.feed(raw, N) // V7.1: ป้อน IQ ให้เครื่องยนต์เสียง (ทุกบล็อกเพื่อเสียงต่อเนื่อง)
            if (sweeping && sweepIdx < 0) {
                sweepIdx = 0; settle = 25; swN = 0
                out?.let { cmd(0x01, (req!!.first + STEP / 2).toInt()) }
            }
            if (!sweeping) sweepIdx = -1
            if (sweeping && settle > 0) { settle--; continue }
            if (!sweeping && frame % 6 != 0) continue

            for (i in 0 until N) {
                re[i] = ((raw[2 * i].toInt() and 0xFF) - 127.4) / 128.0 * win[i]
                im[i] = ((raw[2 * i + 1].toInt() and 0xFF) - 127.4) / 128.0 * win[i]
            }
            fft(re, im)
            val target = if (sweeping) swAcc else acc
            for (k in 0 until N) {
                val sk = (k + N / 2) % N // fftshift
                target[k] += re[sk] * re[sk] + im[sk] * im[sk]
            }

            if (sweeping) {
                swN++
                if (swN >= 6) {
                    val sw = sweep.value
                    if (sw != null && req != null) {
                        val d = sw.data.copyOf()
                        val usable = (N * (STEP.toDouble() / RATE)).toInt()
                        val from = (N - usable) / 2
                        for (j in 0 until SEG) {
                            var m = -200.0
                            val a = from + j * usable / SEG; val b = from + (j + 1) * usable / SEG
                            for (k in a until b) m = max(m, 10 * log10(swAcc[k] / swN / (N * N) + 1e-15))
                            val idx = sweepIdx * SEG + j
                            if (idx < d.size) d[idx] = m.toFloat()
                        }
                        val next = sweepIdx + 1
                        val nextHz = req.first + next * STEP
                        val done = nextHz > req.second
                        sweep.value = Sweep(req.first, req.second, d, done)
                        if (done) { sweepIdx = 0 } else sweepIdx = next
                        cmd(0x01, (req.first + sweepIdx * STEP + STEP / 2).toInt())
                        settle = 25
                    }
                    swAcc = DoubleArray(N); swN = 0
                }
                continue
            }

            accN++
            val now = System.currentTimeMillis()
            if (now - lastPub > 90) {
                val dB = FloatArray(N) { k -> (10 * log10(acc[k] / accN / (N * N) + 1e-15)).toFloat() }
                spectrum.value = dB
                waterfall.value = (listOf(dB) + waterfall.value).take(Hub.WF_ROWS)
                var pk = 1
                for (k in 2 until N - 1) if (k != N / 2 && dB[k] > dB[pk]) pk = k
                peak.value = (centerHz.value + (pk - N / 2).toLong() * RATE / N) to dB[pk]
                // ความแรงที่กลางจอ (จุดจูน) = ค่าสูงสุดในแถบแคบรอบ ๆ ศูนย์กลาง (ใช้สแกนช่อง)
                var cmax = -200f
                for (k in (N / 2 - 10)..(N / 2 + 10)) if (k in 0 until N) cmax = max(cmax.toDouble(), dB[k].toDouble()).toFloat()
                centerDb.value = cmax
                // พื้นสัญญาณ ≈ ค่ามัธยฐานของทั้งหน้าจอ (เกณฑ์เทียบว่ามีคลื่นโผล่)
                val sorted = dB.copyOf().also { it.sort() }
                floorDb.value = sorted[sorted.size / 2]
                java.util.Arrays.fill(acc, 0.0); accN = 0; lastPub = now
            }
        }
    }
}
