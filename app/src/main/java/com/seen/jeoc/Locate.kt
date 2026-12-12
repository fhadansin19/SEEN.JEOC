package com.seen.jeoc

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** เส้นทิศที่ได้จากโหมดหมุนหาทิศ ณ จุดยืนหนึ่ง */
data class Bearing(val lat: Double, val lon: Double, val deg: Float, val spreadDb: Float, val t: Long) {
    /** คุณภาพ: ต่างระหว่างทิศแรงสุดกับอ่อนสุด ยิ่งมากยิ่งชัด */
    val quality: String get() = when { spreadDb >= 10 -> "ชัด"; spreadDb >= 6 -> "พอใช้"; else -> "ไม่ชัด" }
}

/** ผลระบุตำแหน่งแบบละเอียด */
data class Fix(
    val id: String, val lat: Double, val lon: Double, val radiusM: Double,
    val n: Int, val nBearings: Int, val quality: String, val method: String, val t: Long,
)

/** เขตเฝ้าระวัง (วงกลม) */
data class Zone(val id: String, val name: String, val lat: Double, val lon: Double, val radiusM: Double)

/** เป้าในรายการเฝ้าระวัง */
data class Watch(val id: String, val name: String, val added: Long)

/** คำแนะนำการเดินในโหมดล่าหา */
data class Guide(val text: String, val bearing: Float?)

object Locator {
    val fixes = MutableStateFlow<Map<String, Fix>>(emptyMap())
    val bearings = MutableStateFlow<Map<String, List<Bearing>>>(emptyMap())
    val fixTracks = MutableStateFlow<Map<String, List<Fix>>>(emptyMap())
    val zones = MutableStateFlow<List<Zone>>(emptyList())
    val watch = MutableStateFlow<List<Watch>>(emptyList())

    private val lastSeenWatch = HashMap<String, Long>()
    private val zoneAlerted = HashMap<String, Long>()
    private var lastRun = 0L

    fun init() {
        zones.value = Prefs.zones.mapNotNull { z ->
            val p = z.split("|")
            if (p.size < 5) null else runCatching { Zone(p[0], p[1], p[2].toDouble(), p[3].toDouble(), p[4].toDouble()) }.getOrNull()
        }
        watch.value = Prefs.watch.mapNotNull { w ->
            val p = w.split("|")
            if (p.size < 3) null else Watch(p[0], p[1], p[2].toLongOrNull() ?: 0L)
        }
    }

    private fun saveZones() { Prefs.zones = zones.value.map { "${it.id}|${it.name.replace("|", " ")}|${it.lat}|${it.lon}|${it.radiusM}" }.toSet() }
    private fun saveWatch() { Prefs.watch = watch.value.map { "${it.id}|${it.name.replace("|", " ")}|${it.added}" }.toSet() }

    /* ---------------------------------------------------------- รายการเฝ้าระวัง */
    fun isWatched(id: String) = watch.value.any { it.id == id }

    fun toggleWatch(id: String, name: String) {
        if (isWatched(id)) watch.update { l -> l.filterNot { it.id == id } }
        else { watch.update { it + Watch(id, name.ifBlank { id }, System.currentTimeMillis()) }; lastSeenWatch[id] = System.currentTimeMillis() }
        saveWatch()
    }

    /* ---------------------------------------------------------- เขตเฝ้าระวัง */
    fun addZone(name: String, lat: Double, lon: Double, r: Double) {
        zones.update { it + Zone("z" + System.currentTimeMillis(), name.ifBlank { "เขต ${it.size + 1}" }, lat, lon, r) }
        saveZones()
    }

    fun removeZone(id: String) { zones.update { l -> l.filterNot { it.id == id } }; saveZones() }

    /* ---------------------------------------------------------- เส้นทิศ */
    fun addBearing(id: String, b: Bearing) {
        bearings.update { m -> m + (id to (m[id].orEmpty() + b).takeLast(12)) }
        fixes.update { m -> m - id }
    }

    fun clearBearings(id: String) { bearings.update { it - id } }

    /** จุดตัดของเส้นทิศ 2 เส้น (คืน null ถ้าขนานกันหรือตัดด้านหลัง) */
    fun intersect(a: Bearing, b: Bearing): Pair<Double, Double>? {
        val lat0 = a.lat
        val kx = 111_320.0 * cos(Math.toRadians(lat0)); val ky = 111_320.0
        val bx = (b.lon - a.lon) * kx; val by = (b.lat - a.lat) * ky
        val ax1 = sin(Math.toRadians(a.deg.toDouble())); val ay1 = cos(Math.toRadians(a.deg.toDouble()))
        val bx1 = sin(Math.toRadians(b.deg.toDouble())); val by1 = cos(Math.toRadians(b.deg.toDouble()))
        val den = ax1 * by1 - ay1 * bx1
        if (abs(den) < 0.17) return null // มุมต่างน้อยกว่า ~10°
        val t = (bx * by1 - by * bx1) / den
        val u = (bx * ay1 - by * ax1) / den
        if (t < 0 || u < 0 || t > 5000 || u > 5000) return null
        return (a.lat + t * ay1 / ky) to (a.lon + t * ax1 / kx)
    }

    /* ---------------------------------------------------------- ระบุตำแหน่งละเอียด */
    /**
     * ค้นหาจุดบนกริดที่อธิบายค่าที่วัดได้ดีที่สุด ตามแบบจำลองการลดทอน
     * rssi = A − 10·n·log10(d) (ไม่ต้องรู้กำลังส่ง A) และเส้นทิศจากโหมดหมุนหาทิศ
     */
    fun locate(s: Sig): Fix? {
        val now = System.currentTimeMillis()
        val ss = GeoStore.samplesOf(s.id).filter { now - it.t < 15 * 60_000 }
        val bs = bearings.value[s.id].orEmpty().filter { now - it.t < 30 * 60_000 && it.spreadDb >= 4 }
        if (ss.size < 4 && bs.size < 2) return null
        val pts = ss.map { it.lat to it.lon } + bs.map { it.lat to it.lon }
        val lat0 = pts.map { it.first }.average(); val lon0 = pts.map { it.second }.average()
        val kx = 111_320.0 * cos(Math.toRadians(lat0)); val ky = 111_320.0
        fun xy(la: Double, lo: Double) = ((lo - lon0) * kx) to ((la - lat0) * ky)
        val sxy = ss.map { xy(it.lat, it.lon) to it.rssi.toDouble() }
        val bxy = bs.map { xy(it.lat, it.lon) to it.deg.toDouble() }
        val spread = pts.maxOf { GeoStore.dist(lat0, lon0, it.first, it.second) }
        val nExp = if (s.band == Band.CELL) 3.5 else 2.7

        val span = (spread * 3 + 150).coerceIn(200.0, 2500.0)
        fun cost(x: Double, y: Double): Double {
            var c = 0.0
            if (sxy.size >= 4) {
                val v = DoubleArray(sxy.size)
                var a = 0.0
                sxy.forEachIndexed { i, (p, r) ->
                    val d = sqrt((x - p.first) * (x - p.first) + (y - p.second) * (y - p.second)).coerceAtLeast(3.0)
                    v[i] = r + 10 * nExp * log10(d); a += v[i]
                }
                a /= sxy.size
                var e = 0.0
                for (t in v) e += (t - a) * (t - a)
                c += e / sxy.size
            }
            bxy.forEach { (p, deg) ->
                val bb = Math.toDegrees(atan2(x - p.first, y - p.second))
                val diff = abs(((bb - deg + 540) % 360) - 180)
                c += (diff / 12.0) * (diff / 12.0) * 4.0 // ±12° ≈ 4 dB²
            }
            return c
        }
        // ค้นหา 2 รอบ: หยาบ → ละเอียด
        var bx = 0.0; var by = 0.0; var best = Double.MAX_VALUE
        val n1 = 40
        for (i in 0..n1) for (j in 0..n1) {
            val x = -span + 2 * span * i / n1; val y = -span + 2 * span * j / n1
            val c = cost(x, y); if (c < best) { best = c; bx = x; by = y }
        }
        val step = 2 * span / n1
        val cells = ArrayList<Triple<Double, Double, Double>>()
        val n2 = 24
        for (i in 0..n2) for (j in 0..n2) {
            val x = bx - step + 2 * step * i / n2; val y = by - step + 2 * step * j / n2
            val c = cost(x, y); cells += Triple(x, y, c)
            if (c < best) best = c
        }
        val fine = cells.minBy { it.third }
        bx = fine.first; by = fine.second
        // รัศมีความเชื่อมั่น: ขอบเขตของจุดที่ค่าใกล้เคียงค่าดีที่สุด (+3 dB²)
        val ok = cells.filter { it.third <= best + 3.0 }
        val rCells = ok.maxOfOrNull { sqrt((it.first - bx) * (it.first - bx) + (it.second - by) * (it.second - by)) } ?: step
        val r = max(rCells, step / 2).coerceIn(10.0, 3000.0)
        val lat = lat0 + by / ky; val lon = lon0 + bx / kx
        val quality = when {
            r < 40 -> "ดี"
            r < 120 -> "พอใช้"
            else -> "หยาบ"
        }
        val method = when {
            bs.size >= 2 && ss.size >= 4 -> "ความแรง + เส้นทิศ ${bs.size} เส้น"
            bs.size >= 2 -> "เส้นทิศ ${bs.size} เส้น"
            else -> "ความแรงสัญญาณ ${ss.size} จุด"
        }
        return Fix(s.id, lat, lon, r, ss.size, bs.size, quality, method, now)
    }

    /** คำแนะนำว่าควรเดินไปทางไหนเพื่อให้ตำแหน่งแม่นขึ้น */
    fun guide(id: String, me: MyLoc?): Guide {
        val ss = GeoStore.samplesOf(id)
        if (me == null) return Guide("รอพิกัด GPS ก่อน", null)
        if (ss.size < 4) return Guide("เดินไปทางใดก็ได้ 20–30 ม. แอปเก็บค่าทุก 3 วินาที (ต้องการอย่างน้อย 4 จุด)", null)
        val lat0 = ss.map { it.lat }.average(); val lon0 = ss.map { it.lon }.average()
        val kx = 111_320.0 * cos(Math.toRadians(lat0)); val ky = 111_320.0
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        ss.forEach { val x = (it.lon - lon0) * kx; val y = (it.lat - lat0) * ky; sxx += x * x; syy += y * y; sxy += x * y }
        val tr = sxx + syy; val det = sxx * syy - sxy * sxy
        val l1 = tr / 2 + sqrt(max(0.0, tr * tr / 4 - det)); val l2 = tr / 2 - sqrt(max(0.0, tr * tr / 4 - det))
        val f = fixes.value[id]
        if (l1 > 0 && l2 / l1 < 0.08) {
            // จุดที่วัดเรียงเป็นเส้นตรง → เดินตั้งฉาก
            val ang = Math.toDegrees(0.5 * atan2(2 * sxy, sxx - syy)) // มุมแกนหลักจากแกน x
            val axisBearing = ((90 - ang) + 360) % 360
            val perp = ((axisBearing + 90) % 360).toFloat()
            return Guide("จุดที่วัดเรียงเป็นแนวเดียว → เดินตั้งฉากไปทาง${GeoStore.compass(perp)} ~40 ม. เพื่อตัดความกำกวม", perp)
        }
        if (f != null) {
            val b = GeoStore.bearing(me.lat, me.lon, f.lat, f.lon)
            val d = GeoStore.dist(me.lat, me.lon, f.lat, f.lon)
            return if (d > f.radiusM) Guide("มุ่งหน้าไปทาง${GeoStore.compass(b)} ~${GeoStore.fmtDist(d)} แล้ววัดต่อ วงจะเล็กลง", b)
            else Guide("อยู่ในวงที่น่าจะเป็นแล้ว → ใช้ \"หมุนหาทิศ\" หรือมองหาผู้บังคับ/อุปกรณ์รอบตัว", b)
        }
        return Guide("เดินอ้อมเป็นวงรอบพื้นที่ แอปจะคำนวณให้", null)
    }

    /* ---------------------------------------------------------- งานรอบ ๆ (เรียกทุกวินาทีจาก Hub) */
    fun tick(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - lastRun < 5_000) return
        lastRun = now
        val sigs = Hub.signals.value
        val ids = (listOfNotNull(GeoStore.target.value) + watch.value.map { it.id } +
            Fusion.targets.value.flatMap { t -> t.sigs.map { it.id } }).distinct().take(12)

        // ระบุตำแหน่งละเอียดเฉพาะเป้าที่สนใจ (ประหยัดแบตเตอรี่)
        val out = HashMap(fixes.value.filterValues { now - it.t < 30 * 60_000 })
        ids.forEach { id ->
            val s = sigs[id] ?: Hub.seenEver.value[id] ?: return@forEach
            locate(s)?.let { f ->
                out[id] = f
                fixTracks.update { m ->
                    val old = m[id].orEmpty(); val last = old.lastOrNull()
                    if (last == null || GeoStore.dist(last.lat, last.lon, f.lat, f.lon) > 15) m + (id to (old + f).takeLast(200)) else m
                }
            }
        }
        fixes.value = out

        // เป้าเฝ้าระวังกลับมาปรากฏ
        watch.value.forEach { w ->
            val s = sigs[w.id]
            val fresh = s != null && now - s.seen < Hub.windowOf(s.band)
            val prev = lastSeenWatch[w.id]
            if (fresh) {
                if (prev == null || now - prev > 120_000) {
                    Guard.notify(ctx, Sev.HIGH, "watch-${w.id}", "เป้าเฝ้าระวังกลับมา: ${w.name}", "${s!!.band.th} ${s.level.toInt()} dBm • เพิ่มเข้ารายการ ${Analyzer.time(w.added)}", 0)
                }
                lastSeenWatch[w.id] = now
            }
        }

        // โดรนเข้าเขตเฝ้าระวัง
        val zs = zones.value
        if (zs.isNotEmpty()) {
            val pos = ArrayList<Triple<String, String, Pair<Double, Double>>>()
            Fusion.targets.value.forEach { t ->
                val d = t.drone
                val dla = d?.lat; val dlo = d?.lon
                if (dla != null && dlo != null) pos.add(Triple(t.id, t.title, dla to dlo))
                else t.sigs.firstNotNullOfOrNull { out[it.id] }?.let { f -> if (f.radiusM < 300) pos.add(Triple(t.id, t.title, f.lat to f.lon)) }
            }
            val me = GeoStore.fresh()
            zs.forEach { z ->
                val meInside = me != null && GeoStore.dist(me.lat, me.lon, z.lat, z.lon) <= z.radiusM
                pos.forEach { (tid, title, p) ->
                    if (GeoStore.dist(z.lat, z.lon, p.first, p.second) <= z.radiusM) fireZone(ctx, z, tid, title, "ตำแหน่งประมาณอยู่ในเขต")
                }
                // ไม่มีตำแหน่ง แต่เราอยู่ในเขตและได้รับสัญญาณโดรนแรง
                if (meInside) Fusion.targets.value.filter { (it.best?.level ?: -200f) >= -70f }.forEach { t ->
                    fireZone(ctx, z, t.id, t.title, "สัญญาณแรง ${t.best!!.level.toInt()} dBm ขณะเราอยู่ในเขต")
                }
            }
        }
    }

    private fun fireZone(ctx: Context, z: Zone, tid: String, title: String, why: String) {
        val k = z.id + tid
        val now = System.currentTimeMillis()
        if (now - (zoneAlerted[k] ?: 0L) < 120_000) return
        zoneAlerted[k] = now
        Guard.notify(ctx, Sev.HIGH, "zone-$k", "โดรนเข้าเขต ${z.name}", "$title • $why", 0)
    }

    /** Android จำกัดการสแกน Wi‑Fi 4 ครั้ง/2 นาที — ต้องปิดในตัวเลือกนักพัฒนาเพื่อการล่าหา */
    fun wifiThrottled(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java) ?: return false
        return runCatching { wm.isScanThrottleEnabled }.getOrDefault(false)
    }
}

/** เก็บค่าความแรงขณะหมุนตัว แล้วหาทิศที่แรงที่สุด */
object DfSession {
    val active = MutableStateFlow<String?>(null)
    /** ค่าเฉลี่ยความแรงแต่ละช่อง 30° (12 ช่อง) */
    val sectors = MutableStateFlow(List(12) { Float.NaN })
    val result = MutableStateFlow<Bearing?>(null)
    private val sum = FloatArray(12); private val cnt = IntArray(12)
    private var lastSeen = 0L

    fun start(id: String) {
        sum.fill(0f); cnt.fill(0); lastSeen = 0L
        sectors.value = List(12) { Float.NaN }; result.value = null
        active.value = id
    }

    fun cancel() { active.value = null }

    /** เรียกถี่ ๆ ระหว่างหมุน */
    fun feed() {
        val id = active.value ?: return
        val h = GeoStore.heading.value ?: return
        val s = Hub.signals.value[id] ?: return
        if (s.seen == lastSeen) return // ใช้เฉพาะค่าใหม่
        lastSeen = s.seen
        val i = (((h + 15f) % 360f) / 30f).toInt().coerceIn(0, 11)
        sum[i] += s.level; cnt[i]++
        sectors.value = List(12) { if (cnt[it] > 0) sum[it] / cnt[it] else Float.NaN }
    }

    val covered: Int get() = cnt.count { it > 0 }

    /** จบการหมุน: ทิศที่แรงที่สุด (ถ่วงด้วยช่องข้างเคียง) */
    fun finish(): Bearing? {
        val id = active.value ?: return null
        val m = GeoStore.fresh() ?: GeoStore.me.value ?: run { active.value = null; return null }
        val v = sectors.value
        if (covered < 8) return null
        val filled = v.indices.filter { !v[it].isNaN() }
        val bestI = filled.maxBy { i ->
            val l = v[(i + 11) % 12].takeUnless { it.isNaN() } ?: v[i]
            val r = v[(i + 1) % 12].takeUnless { it.isNaN() } ?: v[i]
            v[i] * 2 + l + r
        }
        val l = v[(bestI + 11) % 12]; val r = v[(bestI + 1) % 12]
        // ปรับละเอียดด้วยช่องข้างเคียง
        val adj = if (!l.isNaN() && !r.isNaN()) ((r - l) / (abs(r - l) + 3f)) * 12f else 0f
        val deg = ((bestI * 30f + adj) + 360f) % 360f
        val spread = filled.maxOf { v[it] } - filled.minOf { v[it] }
        val b = Bearing(m.lat, m.lon, deg, spread, System.currentTimeMillis())
        Locator.addBearing(id, b)
        Hub.addEvent(Sev.INFO, "หมุนหาทิศ: ${GeoStore.compass(deg)} (${deg.toInt()}°)", "เป้า ${Hub.signals.value[id]?.name ?: id} • ต่างกัน ${spread.toInt()} dB • ${b.quality}")
        result.value = b
        active.value = null
        return b
    }
}
