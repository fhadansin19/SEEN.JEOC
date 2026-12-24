package com.seen.jeoc

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** ตำแหน่งของเรา */
data class MyLoc(val lat: Double, val lon: Double, val acc: Float, val t: Long, val speed: Float)

/** จุดบนเส้นทางที่เราเดินผ่าน พร้อมค่าที่วัดได้ ณ จุดนั้น */
data class TrackPt(val lat: Double, val lon: Double, val t: Long, val cn0: Float, val rfMax: Float)

/** ตัวอย่างความแรงสัญญาณของเป้าหนึ่ง ณ ตำแหน่งหนึ่ง */
data class GeoSample(val lat: Double, val lon: Double, val rssi: Float, val t: Long)

/** ตำแหน่งประมาณของแหล่งสัญญาณ */
data class Estimate(
    val id: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Double,
    val n: Int,
    val quality: String,
    val moving: Boolean,
    /** true = ได้ตำแหน่งจากการวัดหลายจุด · false = ยืนจุดเดียว (ตำแหน่ง = ตำแหน่งเรา) */
    val located: Boolean = true,
)

data class DronePt(val lat: Double, val lon: Double, val altM: Float?, val t: Long)

/**
 * ข้อมูลเชิงพื้นที่: ตำแหน่งเรา, เส้นทาง, ตัวอย่างสัญญาณที่ผูกพิกัด,
 * การประมาณตำแหน่งแหล่งสัญญาณ, เส้นทางโดรน, ทะเบียนเครื่องส่ง, โหมดล่าหา
 */
object GeoStore {
    val me = MutableStateFlow<MyLoc?>(null)
    val track = MutableStateFlow<List<TrackPt>>(emptyList())
    val droneTracks = MutableStateFlow<Map<String, List<DronePt>>>(emptyMap())
    val registry = MutableStateFlow<Set<String>>(emptySet())
    val target = MutableStateFlow<String?>(null)
    val heading = MutableStateFlow<Float?>(null) // ทิศที่เครื่องหันไป (องศาจากเหนือ)
    /** เปลี่ยนค่าเมื่อมีตัวอย่างใหม่ เพื่อให้แผนที่วาดใหม่ */
    val version = MutableStateFlow(0L)

    private val samples = HashMap<String, ArrayDeque<GeoSample>>()
    private val lastSample = HashMap<String, Long>()
    private val lock = Any()

    fun init(ctx: Context) {
        Prefs.init(ctx)
        registry.value = Prefs.registry
        Locator.init()
    }

    fun clear() {
        synchronized(lock) { samples.clear(); lastSample.clear() }
        track.value = emptyList(); droneTracks.value = emptyMap(); target.value = null
        Locator.fixes.value = emptyMap(); Locator.fixTracks.value = emptyMap(); Locator.bearings.value = emptyMap()
        version.value++
    }

    /* ------------------------------------------------------------ ตำแหน่งเรา */
    fun onLocation(l: Location) {
        val now = System.currentTimeMillis()
        val m = MyLoc(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else 50f, now, if (l.hasSpeed()) l.speed else 0f)
        val prev = me.value
        // กันตำแหน่งค้าง: ข้ามเฉพาะค่าที่หยาบกว่ามาก (+40 ม. และ >80 ม.) ขณะเพิ่งมีค่าดีสดๆ
        // (เดิมใช้ acc*3 ทำให้ค้างได้ถ้า GPS แกว่ง — prev ไม่อัปเดตเลย)
        if (prev != null && now - prev.t < 4_000 && m.acc > prev.acc + 40f && m.acc > 80f) return
        me.value = m
        val tr = track.value
        val last = tr.lastOrNull()
        if (last == null || dist(last.lat, last.lon, m.lat, m.lon) > 8 || now - last.t > 15_000) {
            val hist = Hub.history.value
            val cn0 = hist[Band.GNSS]?.lastOrNull { !it.isNaN() } ?: Float.NaN
            val rf = listOf(Band.WIFI24, Band.WIFI5, Band.BLE).mapNotNull { b -> hist[b]?.lastOrNull { !it.isNaN() } }.maxOrNull() ?: Float.NaN
            track.value = (tr + TrackPt(m.lat, m.lon, now, cn0, rf)).takeLast(5000)
        }
    }

    fun fresh(): MyLoc? {
        val m = me.value ?: return null
        return if (System.currentTimeMillis() - m.t < 20_000 && m.acc < 60) m else null
    }

    /* ------------------------------------------------------------ ตัวอย่างสัญญาณ */
    fun sample(s: Sig) {
        if (!s.band.rf) return
        val m = fresh() ?: return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val last = lastSample[s.id]
            if (last != null && now - last < 3_000) return
            if (!samples.containsKey(s.id) && samples.size > 2000) return
            lastSample[s.id] = now
            val q = samples.getOrPut(s.id) { ArrayDeque() }
            q.addLast(GeoSample(m.lat, m.lon, s.level, now))
            while (q.size > 150) q.removeFirst()
        }
        version.value = now
    }

    fun samplesOf(id: String): List<GeoSample> = synchronized(lock) { samples[id]?.toList().orEmpty() }
    fun sampledIds(): Set<String> = synchronized(lock) { samples.keys.toSet() }

    /* ------------------------------------------------------------ ประมาณตำแหน่ง */
    /**
     * ถ่วงน้ำหนักตำแหน่งที่วัดตามความแรง (weighted centroid)
     * เดินผ่านหลายจุดรอบแหล่งสัญญาณ → ค่าประมาณแม่นขึ้น
     * ยืนอยู่จุดเดียว → บอกได้แค่ระยะโดยประมาณจากแบบจำลองการลดทอน
     */
    fun estimate(s: Sig): Estimate? {
        val ss = samplesOf(s.id)
        if (ss.isEmpty()) return null
        val recent = ss.filter { System.currentTimeMillis() - it.t < 15 * 60_000 }.ifEmpty { ss }
        val maxR = recent.maxOf { it.rssi }
        var sw = 0.0; var sLat = 0.0; var sLon = 0.0
        for (p in recent) {
            val w = 10.0.pow(((p.rssi - maxR) / 10.0).coerceAtLeast(-6.0))
            sw += w; sLat += w * p.lat; sLon += w * p.lon
        }
        val lat = sLat / sw
        val lon = sLon / sw
        val cLat = recent.map { it.lat }.average()
        val cLon = recent.map { it.lon }.average()
        val spread = recent.maxOf { dist(cLat, cLon, it.lat, it.lon) }
        val (ref, n) = when (s.band) {
            Band.CELL -> -15.0 to 3.5
            else -> -40.0 to 2.7
        }
        val dModel = 10.0.pow((ref - maxR) / (10 * n)).coerceIn(3.0, 8000.0)
        val strongest = recent.maxBy { it.rssi }
        return if (spread < 15 || recent.size < 3) {
            Estimate(s.id, strongest.lat, strongest.lon, dModel, recent.size, "ระยะโดยประมาณ (ยังไม่ได้เคลื่อนที่)", false, located = false)
        } else {
            var rss = 0.0
            for (p in recent) {
                val w = 10.0.pow(((p.rssi - maxR) / 10.0).coerceAtLeast(-6.0))
                val d = dist(lat, lon, p.lat, p.lon)
                rss += w * d * d
            }
            val r = max(sqrt(rss / sw), min(dModel, spread) * 0.5).coerceIn(8.0, 5000.0)
            val q = when {
                recent.size >= 12 && spread > 60 -> "ดี"
                recent.size >= 6 && spread > 30 -> "พอใช้"
                else -> "หยาบ"
            }
            Estimate(s.id, lat, lon, r, recent.size, q, false)
        }
    }

    /* ------------------------------------------------------------ โดรน */
    fun onDrone(d: Drone) {
        val la = d.lat ?: return
        val lo = d.lon ?: return
        droneTracks.update { m ->
            val old = m[d.key].orEmpty()
            val last = old.lastOrNull()
            if (last != null && last.lat == la && last.lon == lo) m
            else m + (d.key to (old + DronePt(la, lo, d.altM, System.currentTimeMillis())).takeLast(600))
        }
    }

    /* ------------------------------------------------------------ ทะเบียนเครื่องส่ง */
    fun isRegistered(id: String) = id in registry.value

    fun toggleRegistry(id: String) {
        registry.update { if (id in it) it - id else it + id }
        Prefs.registry = registry.value
    }

    fun registerAllVisible(): Int {
        val ids = Hub.signals.value.values.filter { it.kind == Kind.NORMAL }.map { it.id }
        registry.update { it + ids }
        Prefs.registry = registry.value
        return ids.size
    }

    fun clearRegistry() { registry.value = emptySet(); Prefs.registry = emptySet() }

    /* ------------------------------------------------------------ เข็มทิศ */
    private var compassListener: SensorEventListener? = null

    /** ความแม่นยำของเข็มทิศจากระบบ: 0 ไม่น่าเชื่อถือ · 1 ต่ำ · 2 กลาง · 3 สูง */
    val compassAcc = MutableStateFlow(3)
    /** ถือมือถือตั้ง (เล็งไปข้างหน้า) หรือวางราบ */
    val compassUpright = MutableStateFlow(false)
    private var sx = 0.0
    private var sy = 0.0
    private var decl = 0f
    private var declAt = 0L

    /**
     * V6.1 เข็มทิศที่ถูกต้องขึ้น:
     *  - ถือราบ: ใช้ทิศหัวเครื่อง · ถือตั้งเล็งไปข้างหน้า: remap ให้ได้ทิศที่กล้องหลังหันไป (เดิมเพี้ยน/แกว่ง)
     *  - ชดเชยค่าเบี่ยงเบนแม่เหล็ก → ทิศเหนือจริง
     *  - กรองแบบมุม (ไม่กระโดดที่ 0/360°)
     *  - รายงานความแม่นยำ → แอปเตือนให้หมุนมือถือเป็นเลข 8
     */
    fun startCompass(ctx: Context) {
        if (compassListener != null) return
        val sm = ctx.getSystemService(SensorManager::class.java) ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return
        sx = 0.0; sy = 0.0; declAt = 0L; heading.value = null   // รีเซ็ตตัวกรอง กันค้างค่าจากรอบก่อน
        val rot = FloatArray(9); val remap = FloatArray(9); val ori = FloatArray(3)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (e.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
                SensorManager.getRotationMatrixFromVector(rot, e.values)
                SensorManager.getOrientation(rot, ori)
                val pitchDeg = Math.toDegrees(ori[1].toDouble())
                val upright = abs(pitchDeg) > 50.0
                if (upright) {
                    SensorManager.remapCoordinateSystem(rot, SensorManager.AXIS_X, SensorManager.AXIS_Z, remap)
                    SensorManager.getOrientation(remap, ori)
                }
                if (compassUpright.value != upright) compassUpright.value = upright
                val now = System.currentTimeMillis()
                val m = me.value
                if (m != null && now - declAt > 600_000) {
                    decl = runCatching { android.hardware.GeomagneticField(m.lat.toFloat(), m.lon.toFloat(), 0f, now).declination }.getOrDefault(0f)
                    declAt = now
                }
                val a = ori[0].toDouble() + Math.toRadians(decl.toDouble())
                val k = 0.25
                sx = sx * (1 - k) + kotlin.math.cos(a) * k
                sy = sy * (1 - k) + kotlin.math.sin(a) * k
                val deg = ((Math.toDegrees(kotlin.math.atan2(sy, sx)) + 360) % 360).toFloat()
                val prev = heading.value
                if (prev == null || abs(angleDiff(prev, deg)) > 1.5f) heading.value = deg
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD || sensor?.type == Sensor.TYPE_ROTATION_VECTOR) compassAcc.value = accuracy
            }
        }
        sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
        // ฟังเซนเซอร์แม่เหล็กไว้เพื่อรับค่าความแม่นยำ (ต้องสอบเทียบหรือไม่)
        sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)?.let { sm.registerListener(l, it, SensorManager.SENSOR_DELAY_NORMAL) }
        compassListener = l
    }

    fun stopCompass(ctx: Context) {
        val l = compassListener ?: return
        ctx.getSystemService(SensorManager::class.java)?.unregisterListener(l)
        compassListener = null
        heading.value = null
    }

    /* ------------------------------------------------------------ คณิตศาสตร์ */
    fun dist(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = FloatArray(1)
        Location.distanceBetween(lat1, lon1, lat2, lon2, r)
        return r[0].toDouble()
    }

    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val r = FloatArray(2)
        Location.distanceBetween(lat1, lon1, lat2, lon2, r)
        return (r[1] + 360f) % 360f
    }

    fun angleDiff(a: Float, b: Float): Float = ((b - a + 540f) % 360f) - 180f

    fun compass(deg: Float): String {
        val names = listOf("เหนือ", "ตะวันออกเฉียงเหนือ", "ตะวันออก", "ตะวันออกเฉียงใต้", "ใต้", "ตะวันตกเฉียงใต้", "ตะวันตก", "ตะวันตกเฉียงเหนือ")
        return names[(((deg + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)]
    }

    fun fmtDist(m: Double): String = if (m >= 1000) "%.1f กม.".format(m / 1000) else "%.0f ม.".format(m)

    /* ------------------------------------------------------------ ส่งออก KML */
    fun kml(): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>
<kml xmlns="http://www.opengis.net/kml/2.2"><Document><name>SEEN.JEOC ${iso.format(Date())}</name>
<Style id="me"><LineStyle><color>ff00e676</color><width>3</width></LineStyle></Style>
<Style id="drone"><IconStyle><color>ff4417ff</color></IconStyle><LineStyle><color>ff4417ff</color><width>3</width></LineStyle></Style>
<Style id="emitter"><IconStyle><color>ffffc400</color></IconStyle></Style>
<Style id="known"><IconStyle><color>ff9e9e9e</color></IconStyle></Style>
""")
        val tr = track.value
        if (tr.size > 1) {
            sb.append("<Placemark><name>เส้นทางของเรา</name><styleUrl>#me</styleUrl><LineString><tessellate>1</tessellate><coordinates>")
            tr.forEach { sb.append("${it.lon},${it.lat},0 ") }
            sb.append("</coordinates></LineString></Placemark>\n")
        }
        Hub.seenEver.value.values.forEach { s ->
            val e = estimate(s) ?: return@forEach
            val style = when { s.kind == Kind.DRONE -> "drone"; isRegistered(s.id) -> "known"; else -> "emitter" }
            sb.append("<Placemark><name>${esc(s.name)}</name><styleUrl>#$style</styleUrl><description>${esc("${s.band.th} • ${s.cat} • แรงสุด ${s.maxLevel.toInt()} dBm • รัศมีคลาดเคลื่อน ~${e.radiusM.toInt()} ม. • ${e.quality} • ${e.n} ตัวอย่าง • ${s.detail}")}</description>")
            sb.append("<Point><coordinates>${e.lon},${e.lat},0</coordinates></Point></Placemark>\n")
        }
        Hub.drones.value.values.forEach { d ->
            val pts = droneTracks.value[d.key].orEmpty()
            if (pts.size > 1) {
                sb.append("<Placemark><name>เส้นทางโดรน ${esc(d.uasId ?: d.key)}</name><styleUrl>#drone</styleUrl><LineString><altitudeMode>absolute</altitudeMode><coordinates>")
                pts.forEach { sb.append("${it.lon},${it.lat},${it.altM ?: 0f} ") }
                sb.append("</coordinates></LineString></Placemark>\n")
            }
            d.lat?.let { sb.append("<Placemark><name>โดรน ${esc(d.uasId ?: d.key)}</name><styleUrl>#drone</styleUrl><Point><coordinates>${d.lon},${it},${d.altM ?: 0f}</coordinates></Point></Placemark>\n") }
            d.opLat?.let { sb.append("<Placemark><name>ผู้บังคับ ${esc(d.uasId ?: d.key)}</name><styleUrl>#drone</styleUrl><Point><coordinates>${d.opLon},${it},0</coordinates></Point></Placemark>\n") }
        }
        Hub.events.value.filter { it.sev != Sev.INFO }.take(200).forEach { ev ->
            val p = tr.minByOrNull { abs(it.t - ev.t) } ?: return@forEach
            if (abs(p.t - ev.t) > 60_000) return@forEach
            sb.append("<Placemark><name>${esc("[${ev.sev.th}] ${ev.title}")}</name><description>${esc(ev.detail)}</description><TimeStamp><when>${iso.format(Date(ev.t))}</when></TimeStamp><Point><coordinates>${p.lon},${p.lat},0</coordinates></Point></Placemark>\n")
        }
        sb.append("</Document></kml>")
        return sb.toString()
    }

    /** ระยะเป็นองศาโดยประมาณ (ใช้กับวงระยะ) */
    fun metersToDegLat(m: Double) = m / 111_320.0
    fun metersToDegLon(m: Double, lat: Double) = m / (111_320.0 * cos(Math.toRadians(lat)))
}
