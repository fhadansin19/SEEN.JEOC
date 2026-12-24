package com.seen.jeoc

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * ส่งเป้าหมายขึ้น ATAK/TAK ด้วย Cursor-on-Target (CoT) ผ่าน UDP
 *
 * ** ข้อมูลเครือข่าย ไม่ใช่การส่งคลื่นวิทยุ · เปิดใช้เองเท่านั้น (opt-in) · ใช้ในเครือข่ายหน่วย **
 * ค่าเริ่มต้น multicast 239.2.3.1:6969 (SA ของ ATAK) — ตั้ง IP เซิร์ฟเวอร์ TAK ได้
 * ส่งเฉพาะสิ่งที่พบที่มีพิกัด · ไม่ส่ง MAC/ชื่อดิบ (OPSEC)
 */
object Cot {
    val status = MutableStateFlow("")
    val sentCount = MutableStateFlow(0)
    private var lock: WifiManager.MulticastLock? = null
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    fun start(scope: CoroutineScope, ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            while (isActive) {
                if (!Prefs.cotEnabled) { releaseLock(); delay(2000); continue }
                acquireLock(app)
                val me = GeoStore.fresh()
                val items = Findings.list.value.filter { it.level != Level.INFO && it.lat != null && it.lon != null }
                if (items.isNotEmpty()) {
                    val host = Prefs.cotHost.ifBlank { "239.2.3.1" }
                    val port = Prefs.cotPort
                    var ok = 0
                    for (f in items) {
                        if (sendXml(host, port, cotFor(f))) ok++
                    }
                    if (ok > 0) { sentCount.value += ok; status.value = "ส่ง $ok เป้า → $host:$port" }
                }
                delay(5000)
            }
            releaseLock()
        }
    }

    private fun acquireLock(ctx: Context) {
        if (lock != null) return
        runCatching {
            val wm = ctx.getSystemService(Context.WIFI_SERVICE) as WifiManager
            lock = wm.createMulticastLock("seen-cot").apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun releaseLock() { runCatching { lock?.release() }; lock = null }

    private fun cotType(t: FType) = when (t) {
        FType.DRONE -> "a-h-A-M-H-Q"        // hostile UAV
        FType.AIRCRAFT -> "a-u-A"            // unknown air
        FType.TRACKER, FType.EAVESDROP -> "a-h-G-E-S"  // hostile sensor/emitter
        else -> "a-u-G"                      // unknown ground
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** สร้าง CoT XML จากสิ่งที่พบ (พิกัด + ชนิด + หมายเหตุ ไม่มี MAC) */
    fun cotFor(f: Finding): String {
        val now = System.currentTimeMillis()
        val stale = now + 120_000
        val ce = when (f.confidence) { "สูง" -> 50.0; "กลาง" -> 150.0; else -> 400.0 }
        val remark = esc("${f.title} · ${f.level.th} · ${f.sub}" + (if (f.unconfirmed) " · ยังไม่ยืนยัน" else ""))
        return """<?xml version="1.0" standalone="yes"?>
<event version="2.0" uid="SEEN-${esc(f.id)}" type="${cotType(f.type)}" how="m-g" time="${iso.format(Date(now))}" start="${iso.format(Date(now))}" stale="${iso.format(Date(stale))}">
<point lat="${f.lat}" lon="${f.lon}" hae="0.0" ce="$ce" le="9999999.0"/>
<detail><contact callsign="SEEN ${esc(f.title.take(20))}"/><remarks>$remark</remarks><__group name="Red" role="Team Member"/></detail>
</event>"""
    }

    private suspend fun sendXml(host: String, port: Int, xml: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            DatagramSocket().use { s ->
                val b = xml.toByteArray(Charsets.UTF_8)
                s.send(DatagramPacket(b, b.size, InetAddress.getByName(host), port))
            }
            true
        }.getOrElse { status.value = "ส่งไม่สำเร็จ: ${it.message}"; false }
    }

    /** ส่งทดสอบ 1 แพ็กเก็ต (จากตำแหน่งเรา) */
    fun test(scope: CoroutineScope) {
        scope.launch {
            val me = GeoStore.fresh()
            if (me == null) { status.value = "ยังไม่มีพิกัด GPS"; return@launch }
            val xml = cotFor(Finding("test", FType.NEWSIG, Level.WATCH, "ทดสอบ CoT", "แพ็กเก็ตทดสอบจาก SEEN.JEOC", emptyList(), System.currentTimeMillis(), System.currentTimeMillis(), 1, lat = me.lat, lon = me.lon))
            val ok = sendXml(Prefs.cotHost.ifBlank { "239.2.3.1" }, Prefs.cotPort, xml)
            status.value = if (ok) "ส่งทดสอบแล้ว → ${Prefs.cotHost}:${Prefs.cotPort}" else status.value
        }
    }
}
