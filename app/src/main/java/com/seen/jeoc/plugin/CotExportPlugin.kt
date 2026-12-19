package com.seen.jeoc.plugin

import android.content.Context
import com.seen.jeoc.Air
import com.seen.jeoc.FType
import com.seen.jeoc.Findings
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Hub
import com.seen.jeoc.SrcKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * ปลั๊กอินส่งออก: Cursor-on-Target (CoT) → แพ็กข้อมูล ATAK / WinTAK / iTAK
 *
 * สร้างไฟล์ .zip (Data Package) ที่มี MANIFEST/manifest.xml + ไฟล์ .cot หนึ่งไฟล์ต่อเป้า
 * นำเข้าใน ATAK ได้ด้วย Import → เลือกไฟล์ zip
 * ส่งออกเฉพาะเป้าที่มีพิกัด: โดรน Remote ID (+ผู้ควบคุม), อากาศยาน ADS‑B, สิ่งที่ตรวจพบที่ประมาณพิกัดได้, จุดตั้งของเรา
 */
object CotExportPlugin : SeenPlugin {
    override val manifest = PluginManifest(
        id = "cot-export",
        name = "ส่งออก CoT → ATAK / WinTAK",
        version = "0.1",
        kind = PluginKind.EXPORT,
        desc = "แพ็กข้อมูล TAK (.zip) จากเป้าที่มีพิกัด",
        rxOnly = true,
        platforms = listOf("Android", "Windows (WinTAK)", "iOS (iTAK)"),
    )

    private val _status = MutableStateFlow("พร้อม")
    override val status: StateFlow<String> = _status

    private data class Pt(
        val uid: String, val type: String, val callsign: String,
        val lat: Double, val lon: Double, val hae: Double, val ce: Double, val remarks: String,
    )

    private fun iso(t: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(t))

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    private fun clean(s: String) = s.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)

    private fun collect(): List<Pt> {
        val out = mutableListOf<Pt>()
        GeoStore.me.value?.let { me ->
            out += Pt("SEENJEOC-SELF", "a-f-G-U-C", "SEEN.JEOC", me.lat, me.lon, 9999999.0, me.acc.toDouble().coerceAtLeast(5.0), "จุดตั้งเซนเซอร์ SEEN.JEOC")
        }
        Hub.drones.value.values.forEach { d ->
            val lat = d.lat; val lon = d.lon
            if (lat != null && lon != null && !(lat == 0.0 && lon == 0.0)) {
                val id = d.uasId ?: d.key
                out += Pt("SEENJEOC-UAS-${clean(id)}", "a-u-A-M-F-Q", "UAS ${id.take(16)}", lat, lon,
                    d.altM?.toDouble() ?: 9999999.0, 30.0,
                    "Remote ID (${d.source}) · สูง ${d.heightM ?: "-"} ม. · ความเร็ว ${d.speed ?: "-"} ม./วิ")
            }
            val oLat = d.opLat; val oLon = d.opLon
            if (oLat != null && oLon != null && !(oLat == 0.0 && oLon == 0.0)) {
                out += Pt("SEENJEOC-OP-${clean(d.uasId ?: d.key)}", "a-u-G", "ผู้ควบคุม ${(d.uasId ?: d.key).take(12)}",
                    oLat, oLon, 9999999.0, 30.0, "ตำแหน่งผู้ควบคุมจาก Remote ID")
            }
        }
        Air.planes.value.forEach { p ->
            val type = if (p.mil) "a-u-A-M" else "a-n-A-C"
            out += Pt("SEENJEOC-ICAO-${p.hex.uppercase()}", type, p.label, p.lat, p.lon,
                p.altM ?: 9999999.0, 100.0,
                "ADS-B ${p.hex.uppercase()} · ${p.type ?: ""} ${p.reg ?: ""} · squawk ${p.squawk ?: "-"}")
        }
        Findings.list.value.forEach { f ->
            val lat = f.lat; val lon = f.lon
            if (lat == null || lon == null) return@forEach
            if (f.type == FType.DRONE && f.sources.any { it.kind == SrcKind.RID }) return@forEach // มีแล้วจาก Remote ID
            if (f.type == FType.AIRCRAFT) return@forEach
            val type = when (f.type) {
                FType.DRONE -> "a-u-A-M-F-Q"
                FType.INTERFERENCE, FType.GNSS -> "a-h-G-E-W"
                else -> "a-u-G"
            }
            out += Pt("SEENJEOC-F-${clean(f.id)}", type, f.title.take(30), lat, lon, 9999999.0, 50.0,
                "${f.type.th} · ระดับ ${f.level.th}${if (f.unconfirmed) " (ยังไม่ยืนยัน)" else ""} · ${f.posKind ?: "ประมาณ"} · ${f.why}")
        }
        return out
    }

    private fun cot(p: Pt, now: Long): String {
        val stale = now + 10 * 60_000L
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<event version="2.0" uid="${esc(p.uid)}" type="${p.type}" how="m-g" time="${iso(now)}" start="${iso(now)}" stale="${iso(stale)}">
  <point lat="${p.lat}" lon="${p.lon}" hae="${p.hae}" ce="${p.ce}" le="9999999.0"/>
  <detail>
    <contact callsign="${esc(p.callsign)}"/>
    <remarks>${esc(p.remarks)}</remarks>
    <precisionlocation altsrc="???" geopointsrc="???"/>
  </detail>
</event>
"""
    }

    /** สร้างแพ็กข้อมูล TAK คืนค่าไฟล์ หรือ null ถ้าไม่มีเป้าที่มีพิกัด */
    fun export(ctx: Context): File? {
        val pts = collect()
        if (pts.isEmpty()) { _status.value = "ยังไม่มีเป้าที่มีพิกัด"; return null }
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(now))
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "tak").apply { mkdirs() }
        val f = File(dir, "SEEN_JEOC_TAK_$stamp.zip")
        val pkgUid = UUID.randomUUID().toString()
        ZipOutputStream(f.outputStream().buffered()).use { z ->
            val names = pts.map { "${it.uid}/${it.uid}.cot" }
            pts.forEachIndexed { i, p ->
                z.putNextEntry(ZipEntry(names[i])); z.write(cot(p, now).toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
            val manifestXml = buildString {
                append("<MissionPackageManifest version=\"2\">\n")
                append("  <Configuration>\n")
                append("    <Parameter name=\"uid\" value=\"$pkgUid\"/>\n")
                append("    <Parameter name=\"name\" value=\"SEEN.JEOC $stamp\"/>\n")
                append("  </Configuration>\n  <Contents>\n")
                names.forEachIndexed { i, n ->
                    append("    <Content ignore=\"false\" zipEntry=\"$n\">\n")
                    append("      <Parameter name=\"uid\" value=\"${esc(pts[i].uid)}\"/>\n")
                    append("    </Content>\n")
                }
                append("  </Contents>\n</MissionPackageManifest>\n")
            }
            z.putNextEntry(ZipEntry("MANIFEST/manifest.xml")); z.write(manifestXml.toByteArray(Charsets.UTF_8)); z.closeEntry()
        }
        _status.value = "ส่งออก ${pts.size} เป้า · ${f.name}"
        return f
    }
}
