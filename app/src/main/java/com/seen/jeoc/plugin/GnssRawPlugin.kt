package com.seen.jeoc.plugin

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssMeasurementsEvent
import android.location.GnssStatus
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.seen.jeoc.Hub
import com.seen.jeoc.Sev
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.sqrt

/** ค่าดิบ GNSS ต่อกลุ่มดาวเทียม */
data class GnssRawRow(
    val constellation: String,
    val n: Int,
    val cn0Mean: Float,
    val agcDb: Float?,
    val agcBase: Float?,
    val cn0Base: Float?,
)

/**
 * ปลั๊กอินเซนเซอร์: GNSS Raw Measurements
 *
 * อ่านค่า AGC (Automatic Gain Control) และ C/N0 รายดวงจาก GnssMeasurementsEvent
 * - AGC ลดลงชัดเจน + C/N0 ตก = มีพลังงานแปลกปลอมเข้าย่าน GNSS (ลักษณะ jamming)
 * - C/N0 สูงผิดปกติและเท่ากันทุกดวง = ลักษณะสัญญาณปลอม (spoofing) — ใช้เป็นข้อบ่งชี้ ไม่ใช่ข้อยืนยัน
 * มือถือหลายรุ่นไม่รายงาน AGC — ปลั๊กอินจะแจ้งสถานะตรงไปตรงมา
 */
object GnssRawPlugin : SeenPlugin {
    override val manifest = PluginManifest(
        id = "gnss-raw",
        name = "GNSS ค่าดิบ (AGC + C/N0)",
        version = "0.1",
        kind = PluginKind.SENSOR,
        desc = "ยืนยันการรบกวน GNSS จากค่า AGC และ C/N0 รายดวง",
        rxOnly = true,
        platforms = listOf("Android"),
        runsWithScan = true,
    )

    private val _status = MutableStateFlow("ยังไม่เริ่ม")
    override val status: StateFlow<String> = _status
    val rows = MutableStateFlow<List<GnssRawRow>>(emptyList())
    val hint = MutableStateFlow<String?>(null)

    private const val BASE_MS = 30_000L
    private const val AGC_DROP_DB = 4f
    private const val CN0_DROP_DB = 6f
    private const val EVENT_GAP_MS = 60_000L

    private var lm: LocationManager? = null
    private var startT = 0L
    private var lastEvent = 0L
    private val baseAgc = HashMap<String, Float>()
    private val baseCn0 = HashMap<String, Float>()

    private val cb = object : GnssMeasurementsEvent.Callback() {
        override fun onGnssMeasurementsReceived(e: GnssMeasurementsEvent) {
            runCatching { onEvent(e) }
        }

        override fun onStatusChanged(status: Int) {
            if (status == STATUS_NOT_SUPPORTED) _status.value = "เครื่องนี้ไม่รองรับค่าดิบ GNSS"
            if (status == STATUS_LOCATION_DISABLED) _status.value = "ปิดตำแหน่งอยู่ — เปิด Location ก่อน"
        }
    }

    @SuppressLint("MissingPermission")
    override fun start(ctx: Context, scope: CoroutineScope) {
        val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!ok) { _status.value = "ยังไม่ได้รับสิทธิ์ตำแหน่ง"; return }
        val m = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm = m
        startT = System.currentTimeMillis()
        baseAgc.clear(); baseCn0.clear(); hint.value = null
        val reg = m.registerGnssMeasurementsCallback(cb, Handler(Looper.getMainLooper()))
        _status.value = if (reg) "กำลังเก็บฐาน 30 วินาที…" else "ลงทะเบียนค่าดิบ GNSS ไม่สำเร็จ"
    }

    override fun stop() {
        runCatching { lm?.unregisterGnssMeasurementsCallback(cb) }
        lm = null
        _status.value = "หยุด"
    }

    private fun cname(c: Int) = when (c) {
        GnssStatus.CONSTELLATION_GPS -> "GPS"
        GnssStatus.CONSTELLATION_GLONASS -> "GLONASS"
        GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou"
        GnssStatus.CONSTELLATION_GALILEO -> "Galileo"
        GnssStatus.CONSTELLATION_QZSS -> "QZSS"
        else -> "อื่น"
    }

    @Suppress("DEPRECATION")
    private fun onEvent(e: GnssMeasurementsEvent) {
        val now = System.currentTimeMillis()
        val byC = e.measurements.groupBy { cname(it.constellationType) }
        val learning = now - startT < BASE_MS
        val out = mutableListOf<GnssRawRow>()
        var anyAgc = false
        for ((c, ms) in byC) {
            if (ms.isEmpty()) continue
            val cn0 = ms.map { it.cn0DbHz.toFloat() }.average().toFloat()
            val agcs = ms.filter { it.hasAutomaticGainControlLevelDb() }.map { it.automaticGainControlLevelDb.toFloat() }
            val agc = if (agcs.isEmpty()) null else agcs.average().toFloat()
            if (agc != null) anyAgc = true
            if (learning) {
                // ค่าเฉลี่ยเคลื่อนที่ช่วงเก็บฐาน
                baseCn0[c] = baseCn0[c]?.let { it * 0.9f + cn0 * 0.1f } ?: cn0
                if (agc != null) baseAgc[c] = baseAgc[c]?.let { it * 0.9f + agc * 0.1f } ?: agc
            }
            out += GnssRawRow(c, ms.size, cn0, agc, baseAgc[c], baseCn0[c])
        }
        rows.value = out.sortedByDescending { it.n }
        if (learning) {
            _status.value = "กำลังเก็บฐาน… ${((now - startT) / 1000)}/30 วิ" + if (!anyAgc) " · เครื่องนี้ไม่รายงาน AGC" else ""
            return
        }
        val jam = out.filter { r ->
            val agcDrop = r.agcDb != null && r.agcBase != null && r.agcBase - r.agcDb >= AGC_DROP_DB
            val cnDrop = r.cn0Base != null && r.cn0Base - r.cn0Mean >= CN0_DROP_DB
            agcDrop && cnDrop
        }
        val all = e.measurements.map { it.cn0DbHz.toFloat() }
        val mean = if (all.isEmpty()) 0f else all.average().toFloat()
        val sd = if (all.size < 4) 99f else sqrt(all.map { (it - mean) * (it - mean) }.average()).toFloat()
        val spoofLike = all.size >= 6 && mean > 45f && sd < 2f
        val h = when {
            jam.isNotEmpty() -> "ลักษณะการรบกวน GNSS: AGC ลด ≥${AGC_DROP_DB.toInt()} dB และ C/N0 ตก (${jam.joinToString { it.constellation }})"
            spoofLike -> "C/N0 สูงและเท่ากันผิดปกติ (เฉลี่ย ${"%.0f".format(mean)} dB‑Hz, SD ${"%.1f".format(sd)}) — อาจเป็นสัญญาณปลอม ยังไม่ยืนยัน"
            else -> null
        }
        hint.value = h
        _status.value = if (h == null) "ปกติ · ${out.sumOf { it.n }} ดวง" + if (!anyAgc) " · ไม่มี AGC (ใช้ C/N0 อย่างเดียว)" else "" else "ผิดปกติ"
        if (h != null && now - lastEvent > EVENT_GAP_MS) {
            lastEvent = now
            Hub.addEvent(Sev.WARN, "GNSS ค่าดิบผิดปกติ", h, key = "gnss-raw")
        }
    }
}
