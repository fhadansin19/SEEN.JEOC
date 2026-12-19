package com.seen.jeoc.plugin

import com.seen.jeoc.Air
import com.seen.jeoc.FType
import com.seen.jeoc.Findings
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Hub
import com.seen.jeoc.Level
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.cos

/** ชนิดจุดในฉาก 3 มิติ */
enum class P3Kind { DRONE, OPERATOR, AIRCRAFT, AIRCRAFT_MIL, FINDING_ALERT, FINDING }

/** จุดในฉาก 3 มิติ: พิกัดท้องถิ่น ENU (เมตร) เทียบกับตำแหน่งเรา — x=ตะวันออก y=เหนือ z=สูง */
data class P3(val id: String, val label: String, val kind: P3Kind, val e: Double, val n: Double, val u: Double, val altKnown: Boolean)

/**
 * ปลั๊กอินมุมมอง: ท้องฟ้า 3 มิติ
 * แสดงโดรน (Remote ID มีความสูง), อากาศยาน ADS‑B (มีความสูง) และสิ่งที่ตรวจพบที่มีพิกัด
 * รอบตำแหน่งเรา หมุน/เอียงด้วยนิ้ว — วาดด้วย Compose Canvas ไม่ต้องใช้ไลบรารีเพิ่ม
 * (โครงพร้อมย้ายไป SceneView/Filament หรือ CesiumJS ฝั่งคอมพิวเตอร์ในอนาคต)
 */
object Sky3DPlugin : SeenPlugin {
    override val manifest = PluginManifest(
        id = "sky-3d",
        name = "ท้องฟ้า 3 มิติ",
        version = "0.1",
        kind = PluginKind.VIEW,
        desc = "โดรน · อากาศยาน · เป้าที่มีพิกัด รอบตัวเรา แบบหมุนได้",
        rxOnly = true,
        platforms = listOf("Android", "Desktop (แผน: CesiumJS)"),
    )

    private val _status = MutableStateFlow("พร้อม")
    override val status: StateFlow<String> = _status

    private const val R = 6_371_000.0

    /** แปลงพิกัดเป็น ENU แบบระนาบ (แม่นพอในรัศมีไม่กี่สิบกิโลเมตร) */
    private fun enu(lat0: Double, lon0: Double, lat: Double, lon: Double): Pair<Double, Double> {
        val n = (lat - lat0) * PI / 180.0 * R
        val e = (lon - lon0) * PI / 180.0 * R * cos(lat0 * PI / 180.0)
        return e to n
    }

    /** สร้างจุดทั้งหมดของฉาก (null = ยังไม่มีตำแหน่งเรา) */
    fun points(): List<P3>? {
        val me = GeoStore.me.value ?: return null
        val out = mutableListOf<P3>()
        Hub.drones.value.values.forEach { d ->
            val lat = d.lat; val lon = d.lon
            if (lat != null && lon != null && !(lat == 0.0 && lon == 0.0)) {
                val (e, n) = enu(me.lat, me.lon, lat, lon)
                val h = d.heightM ?: d.altM
                out += P3("uas-${d.key}", d.uasId?.take(14) ?: "โดรน", P3Kind.DRONE, e, n, (h ?: 0f).toDouble(), h != null)
            }
            val oLat = d.opLat; val oLon = d.opLon
            if (oLat != null && oLon != null && !(oLat == 0.0 && oLon == 0.0)) {
                val (e, n) = enu(me.lat, me.lon, oLat, oLon)
                out += P3("op-${d.key}", "ผู้ควบคุม", P3Kind.OPERATOR, e, n, 0.0, true)
            }
        }
        Air.planes.value.forEach { p ->
            val (e, n) = enu(me.lat, me.lon, p.lat, p.lon)
            val alt = if (p.ground) 0.0 else (p.altM ?: 0.0)
            out += P3("icao-${p.hex}", p.label, if (p.mil) P3Kind.AIRCRAFT_MIL else P3Kind.AIRCRAFT, e, n, alt, p.altM != null || p.ground)
        }
        Findings.list.value.forEach { f ->
            val lat = f.lat; val lon = f.lon
            if (lat == null || lon == null || f.type == FType.AIRCRAFT) return@forEach
            val (e, n) = enu(me.lat, me.lon, lat, lon)
            if (e * e + n * n < 4.0) return@forEach // อยู่ที่ตำแหน่งเรา (ไม่มีพิกัดเป้าจริง)
            val k = if (f.level == Level.ALERT || f.level == Level.WATCH) P3Kind.FINDING_ALERT else P3Kind.FINDING
            out += P3("f-${f.id}", f.title.take(18), k, e, n, 0.0, false)
        }
        _status.value = "${out.size} จุด"
        return out
    }
}
