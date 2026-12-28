package com.seen.jeoc.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.MotionEvent
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.seen.jeoc.Air
import com.seen.jeoc.Bearing
import com.seen.jeoc.DfSession
import com.seen.jeoc.Fix
import com.seen.jeoc.Locator
import com.seen.jeoc.Zone
import com.seen.jeoc.Analyzer
import com.seen.jeoc.Plane
import com.seen.jeoc.Band
import com.seen.jeoc.DronePt
import com.seen.jeoc.GeoSample
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Band
import com.seen.jeoc.FType
import com.seen.jeoc.Findings
import com.seen.jeoc.Hub
import com.seen.jeoc.Level
import com.seen.jeoc.Mgrs
import com.seen.jeoc.Kind
import com.seen.jeoc.MyLoc
import com.seen.jeoc.Prefs
import com.seen.jeoc.Sky
import com.seen.jeoc.Sev
import com.seen.jeoc.Sig
import com.seen.jeoc.Strength
import com.seen.jeoc.TrackPt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.io.File
import kotlin.math.hypot
import kotlin.math.roundToInt

/* ================================================================ ข้อมูลที่วาด */

data class Emit(
    val id: String, val name: String, val band: Band, val lat: Double, val lon: Double,
    val radius: Double, val level: Float, val kind: Kind, val registered: Boolean,
    val tracker: Boolean, val quality: String, val n: Int,
)

data class DroneDraw(
    val key: String, val label: String, val lat: Double, val lon: Double, val altM: Float?,
    val opLat: Double?, val opLon: Double?, val path: List<DronePt>,
)

data class Scene(
    val emits: List<Emit> = emptyList(),
    val drones: List<DroneDraw> = emptyList(),
    val track: List<TrackPt> = emptyList(),
    val hunt: List<GeoSample> = emptyList(),
    val me: MyLoc? = null,
    val heading: Float? = null,
    val selected: String? = null,
    val rings: Boolean = true,
    val showTrack: Boolean = true,
    val planes: List<Plane> = emptyList(),
    val planeTrails: Map<String, List<Pair<Double, Double>>> = emptyMap(),
    val zones: List<Zone> = emptyList(),
    val bearings: List<Bearing> = emptyList(),
    val fixTrack: List<Fix> = emptyList(),
    val mgrs: Boolean = false,
    val threats: List<ThreatMark> = emptyList(),
    val peers: List<com.seen.jeoc.Cot.Peer> = emptyList(),
    val rfDevices: List<RfMark> = emptyList(),
)

/** สัญลักษณ์เป้าหมายเชิงยุทธวิธี (สิ่งที่พบที่มีพิกัด) */
data class ThreatMark(val lat: Double, val lon: Double, val rank: Int, val glyph: String, val title: String)

/** อุปกรณ์ที่ตรวจจับจากคลื่น (Wi-Fi/BLE/LTE…) วางบนแผนที่โดยประมาณจากความแรง */
data class RfMark(val lat: Double, val lon: Double, val color: Long, val label: String, val rangeM: Int, val dirKnown: Boolean, val band: String)

private fun Sig.isNoise() = band == Band.BLE && randomMac && !tracker && kind == Kind.NORMAL && vendor == null

private suspend fun buildScene(layers: Set<String>, selected: String?, target: String?): Scene = withContext(Dispatchers.Default) {
    val reg = GeoStore.registry.value
    val sigs = Hub.signals.value.values
        .filter { s ->
            when (s.band) {
                Band.WIFI24, Band.WIFI5, Band.WIFI6 -> "wifi" in layers
                Band.BLE -> "ble" in layers && !s.isNoise() || s.tracker || s.kind != Kind.NORMAL
                Band.CELL -> "cell" in layers
                else -> false
            }
        }
        .filter { s -> "hideReg" !in layers || s.id !in reg || s.id == selected }
        .filter { s -> s.kind == Kind.NORMAL || "drone" in layers }
        .sortedByDescending { it.level }
        .take(250)
    val emits = sigs.mapNotNull { s ->
        val f = Locator.fixes.value[s.id]
        if (f != null) return@mapNotNull Emit(s.id, s.name, s.band, f.lat, f.lon, f.radiusM, s.level, s.kind, s.id in reg, s.tracker, f.quality + " • " + f.method, f.n)
        val e = GeoStore.estimate(s) ?: return@mapNotNull null
        // V6.4: เสาโทรศัพท์ไม่มีพิกัดจริง — ไม่วางหมุดที่ตำแหน่งเราเอง (แสดงเมื่อประมาณจากหลายจุดได้แล้วเท่านั้น)
        if (s.band == Band.CELL && !e.located) return@mapNotNull null
        Emit(s.id, s.name, s.band, e.lat, e.lon, e.radiusM, s.level, s.kind, s.id in reg, s.tracker, e.quality, e.n)
    }
    val drones = if ("drone" in layers) Hub.drones.value.values.mapNotNull { d ->
        val la = d.lat ?: return@mapNotNull null
        DroneDraw(d.key, d.uasId ?: d.key.takeLast(8), la, d.lon ?: 0.0, d.altM, d.opLat, d.opLon, GeoStore.droneTracks.value[d.key].orEmpty())
    } else emptyList()
    Scene(
        emits = emits, drones = drones,
        track = if ("track" in layers) GeoStore.track.value else emptyList(),
        hunt = target?.let { GeoStore.samplesOf(it) }.orEmpty(),
        me = GeoStore.me.value, heading = GeoStore.heading.value, selected = selected ?: target,
        rings = "rings" in layers, showTrack = "track" in layers,
        planes = if ("air" in layers) Air.planes.value else emptyList(),
        planeTrails = if ("air" in layers) Air.trails.value else emptyMap(),
        zones = Locator.zones.value,
        bearings = (target ?: selected)?.let { Locator.bearings.value[it] }.orEmpty(),
        fixTrack = (target ?: selected)?.let { Locator.fixTracks.value[it] }.orEmpty(),
        mgrs = "mgrs" in layers,
        threats = if ("mgrs" in layers) Findings.list.value.filter { it.level != Level.INFO && it.lat != null && it.lon != null }
            .map { ThreatMark(it.lat!!, it.lon!!, it.level.rank, threatGlyph(it.type), it.title) } else emptyList(),
        peers = if ("cop" in layers) com.seen.jeoc.Cot.peers.value else emptyList(),
        rfDevices = if ("rfdev" in layers && me != null) {
            val m = me
            Hub.signals.value.values
                .filter { it.band.rf && it.band != Band.GNSS }
                .sortedByDescending { it.level }.take(60)
                .map { s ->
                    val f = ((s.level - s.band.minV) / (s.band.maxV - s.band.minV)).coerceIn(0f, 1f)
                    val range = 8.0 * Math.pow(10.0, (1 - f) * 1.6)   // แรง→ใกล้ (~8–320 ม.)
                    val brg = Locator.bearings.value[s.id]?.lastOrNull()?.deg?.toDouble()
                    val ang = brg ?: (Math.abs(s.id.hashCode()) % 360).toDouble()
                    val lat = m.lat + GeoStore.metersToDegLat(range) * Math.cos(Math.toRadians(ang))
                    val lon = m.lon + GeoStore.metersToDegLon(range, m.lat) * Math.sin(Math.toRadians(ang))
                    RfMark(lat, lon, s.band.argb, s.name.ifBlank { s.band.th }, range.toInt(), brg != null, s.band.th)
                }
        } else emptyList(),
    )
}

private fun threatGlyph(t: FType) = when (t) {
    FType.DRONE -> "D"; FType.INTERFERENCE -> "J"; FType.GNSS -> "G"
    FType.TRACKER -> "T"; FType.EAVESDROP -> "E"; FType.AIRCRAFT -> "A"; FType.NEWSIG -> "?"
}

/* ================================================================ ชั้นวาดบนแผนที่ */

class SceneOverlay : Overlay() {
    var scene = Scene()
    var sweepDeg = 0f
    var sweepOn = true
    var dark = true
    var colors: Map<Band, Int> = emptyMap()
    var onTap: (String?) -> Unit = {}
    var onPan: () -> Unit = {}

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 30f; isFakeBoldText = true }
    private val dash = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    private val hits = ArrayList<Triple<String, Float, Float>>()

    private fun pt(mv: MapView, lat: Double, lon: Double): Point = mv.projection.toPixels(GeoPoint(lat, lon), null)

    private fun meters(mv: MapView, lat: Double, lon: Double, m: Double): Float {
        val a = pt(mv, lat, lon)
        val b = mv.projection.toPixels(GeoPoint(lat, lon).destinationPoint(m, 90.0), null)
        return hypot((b.x - a.x).toFloat(), (b.y - a.y).toFloat())
    }

    private fun label(c: Canvas, t: String, x: Float, y: Float, color: Int, size: Float = 28f) {
        txt.textSize = size
        txt.style = Paint.Style.STROKE; txt.strokeWidth = 6f
        txt.color = if (dark) 0xDD000000.toInt() else 0xDDFFFFFF.toInt()
        c.drawText(t, x, y, txt)
        txt.style = Paint.Style.FILL; txt.color = color
        c.drawText(t, x, y, txt)
    }

    private fun heatRssi(v: Float): Int = heat(((v + 100f) / 60f).coerceIn(0f, 1f))

    private fun cn0Color(v: Float): Int = when {
        v.isNaN() -> 0xFF9E9E9E.toInt()
        v >= 38 -> 0xFF00C853.toInt()
        v >= 30 -> 0xFFFFD600.toInt()
        v >= 22 -> 0xFFFF9100.toInt()
        else -> 0xFFFF1744.toInt()
    }

    override fun draw(c: Canvas, mv: MapView, shadow: Boolean) {
        if (shadow) return
        val s = scene
        hits.clear()
        val accent = 0xFF4AA8FF.toInt()

        // 1) เส้นทางของเรา ระบายสีตามความแรง GNSS (หาโซนรบกวน)
        if (s.showTrack && s.track.size > 1) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.pathEffect = null
            var prev: Point? = null
            for (t in s.track) {
                val q = pt(mv, t.lat, t.lon)
                p.color = cn0Color(t.cn0)
                prev?.let { c.drawLine(it.x.toFloat(), it.y.toFloat(), q.x.toFloat(), q.y.toFloat(), p) }
                prev = q
            }
        }

        // 1.5) กริดยุทธวิธี MGRS (1 กม.) + กากบาท + พิกัด MGRS — ยึด "ตำแหน่งเราจริง" (สด)
        if (s.mgrs) {
            val bb = mv.boundingBox
            val mLoc = s.me
            // ยึดกริด/กากบาทที่ตำแหน่งเครื่อง ถ้ายังไม่มี fix ใช้กลางจอชั่วคราว
            val aLat = mLoc?.lat ?: mv.mapCenter.latitude
            val aLon = mLoc?.lon ?: mv.mapCenter.longitude
            val stepLat = GeoStore.metersToDegLat(1000.0)
            val stepLon = GeoStore.metersToDegLon(1000.0, aLat)
            p.pathEffect = null; p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.color = 0x4400E676
            val topY = pt(mv, bb.latNorth, aLon).y.toFloat(); val botY = pt(mv, bb.latSouth, aLon).y.toFloat()
            val leftX = pt(mv, aLat, bb.lonWest).x.toFloat(); val rightX = pt(mv, aLat, bb.lonEast).x.toFloat()
            for (k in -40..40) {
                val lon = aLon + k * stepLon
                if (lon < bb.lonWest || lon > bb.lonEast) continue
                val x = pt(mv, aLat, lon).x.toFloat()
                c.drawLine(x, topY, x, botY, p)
            }
            for (k in -40..40) {
                val lat = aLat + k * stepLat
                if (lat < bb.latSouth || lat > bb.latNorth) continue
                val y = pt(mv, lat, aLon).y.toFloat()
                c.drawLine(leftX, y, rightX, y, p)
            }
            val cc = pt(mv, aLat, aLon)
            p.color = 0xFF00E676.toInt(); p.strokeWidth = 2f
            c.drawLine(cc.x - 22f, cc.y.toFloat(), cc.x + 22f, cc.y.toFloat(), p)
            c.drawLine(cc.x.toFloat(), cc.y - 22f, cc.x.toFloat(), cc.y + 22f, p)
            val tag = Mgrs.of(aLat, aLon, 5)?.let { if (mLoc == null) "$it (จอ)" else it }
            tag?.let { label(c, it, cc.x + 26f, cc.y - 12f, 0xFF00E676.toInt(), 26f) }
        }

        val me = s.me
        val mp = me?.let { pt(mv, it.lat, it.lon) }

        // 2) วงระยะ 1/2/5 กม. + เส้นกวาดเรดาร์
        if (me != null && mp != null) {
            if (s.rings) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.pathEffect = dash
                p.color = (accent and 0x00FFFFFF) or 0x99000000.toInt()
                for (km in listOf(1.0, 2.0, 5.0)) {
                    val r = meters(mv, me.lat, me.lon, km * 1000)
                    c.drawCircle(mp.x.toFloat(), mp.y.toFloat(), r, p)
                    label(c, "${km.toInt()} กม.", mp.x + r * 0.707f + 6, mp.y - r * 0.707f, accent, 24f)
                }
                p.pathEffect = null
            }
            if (sweepOn) {
                val r = meters(mv, me.lat, me.lon, 5000.0).coerceAtLeast(300f)
                val box = RectF(mp.x - r, mp.y - r, mp.x + r, mp.y + r)
                p.style = Paint.Style.FILL
                for (i in 0 until 8) {
                    p.color = (accent and 0x00FFFFFF) or ((70 - i * 8).coerceAtLeast(6) shl 24)
                    c.drawArc(box, sweepDeg - 90f - i * 5f, 5f, true, p)
                }
                p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = accent
                val rad = Math.toRadians((sweepDeg - 90f).toDouble() + 5.0)
                c.drawLine(mp.x.toFloat(), mp.y.toFloat(), (mp.x + r * Math.cos(rad)).toFloat(), (mp.y + r * Math.sin(rad)).toFloat(), p)
            }
        }

        // 2.5) เขตเฝ้าระวัง
        for (z in s.zones) {
            val q = pt(mv, z.lat, z.lon)
            val r = meters(mv, z.lat, z.lon, z.radiusM)
            p.style = Paint.Style.FILL; p.color = 0x22AA00FF
            c.drawCircle(q.x.toFloat(), q.y.toFloat(), r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFAA00FF.toInt(); p.pathEffect = dash
            c.drawCircle(q.x.toFloat(), q.y.toFloat(), r, p); p.pathEffect = null
            label(c, "เขต ${z.name}", q.x.toFloat() - r * 0.7f, q.y.toFloat() - r * 0.72f, 0xFFD500F9.toInt(), 26f)
        }

        // 2.6) เส้นทิศจากโหมดหมุนหาทิศ + จุดตัด
        for (b in s.bearings) {
            val o = pt(mv, b.lat, b.lon)
            val far = 1500.0
            val la = b.lat + GeoStore.metersToDegLat(far * Math.cos(Math.toRadians(b.deg.toDouble())))
            val lo = b.lon + GeoStore.metersToDegLon(far * Math.sin(Math.toRadians(b.deg.toDouble())), b.lat)
            val e = pt(mv, la, lo)
            p.style = Paint.Style.STROKE; p.strokeWidth = if (b.spreadDb >= 6) 5f else 3f
            p.color = if (b.spreadDb >= 6) 0xEEFFC400.toInt() else 0x88FFC400.toInt()
            c.drawLine(o.x.toFloat(), o.y.toFloat(), e.x.toFloat(), e.y.toFloat(), p)
            p.style = Paint.Style.FILL; c.drawCircle(o.x.toFloat(), o.y.toFloat(), 8f, p)
        }
        for (i in s.bearings.indices) for (j in i + 1 until s.bearings.size) {
            val x = Locator.intersect(s.bearings[i], s.bearings[j]) ?: continue
            val q = pt(mv, x.first, x.second)
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFFFC400.toInt()
            c.drawLine(q.x - 12f, q.y - 12f, q.x + 12f, q.y + 12f, p); c.drawLine(q.x - 12f, q.y + 12f, q.x + 12f, q.y - 12f, p)
        }

        // 2.7) สัญลักษณ์เป้าหมายเชิงยุทธวิธี (ข้าวหลามตามระดับ + อักษรชนิด)
        for (tm in s.threats) {
            val q = pt(mv, tm.lat, tm.lon)
            val col = when (tm.rank) { 3 -> 0xFFFF1744; 2 -> 0xFFFFA000; else -> 0xFFB8933F }.toInt()
            val r = 22f
            val path = android.graphics.Path().apply {
                moveTo(q.x.toFloat(), q.y - r); lineTo(q.x + r, q.y.toFloat()); lineTo(q.x.toFloat(), q.y + r); lineTo(q.x - r, q.y.toFloat()); close()
            }
            p.pathEffect = null; p.style = Paint.Style.FILL; p.color = (col and 0x00FFFFFF) or 0x66000000
            c.drawPath(path, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = col
            c.drawPath(path, p)
            txt.color = col; txt.textAlign = Paint.Align.CENTER
            c.drawText(tm.glyph, q.x.toFloat(), q.y + 10f, txt)
            txt.textAlign = Paint.Align.LEFT
        }

        // 2.8) หน่วย/เป้าที่รับจากเครือข่าย (CoT/COP) — สี่เหลี่ยมฟ้า (ฝ่ายเรา) / แดง (hostile)
        for (pr in s.peers) {
            val q = pt(mv, pr.lat, pr.lon)
            val hostile = pr.type.startsWith("a-h")
            val pc = if (hostile) 0xFFFF5252.toInt() else 0xFF40C4FF.toInt()
            p.pathEffect = null; p.style = Paint.Style.FILL; p.color = (pc and 0x00FFFFFF) or 0x55000000
            c.drawRect(q.x - 16f, q.y - 16f, q.x + 16f, q.y + 16f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = pc
            c.drawRect(q.x - 16f, q.y - 16f, q.x + 16f, q.y + 16f, p)
            label(c, pr.callsign, q.x + 20f, q.y - 6f, pc, 22f)
        }

        // 2.9) อุปกรณ์จากคลื่น (Wi-Fi/BLE/LTE…) — ประมาณจากความแรง · วงกลมโปร่ง=ยังไม่รู้ทิศ ทึบ=รู้ทิศ(DF)
        for (d in s.rfDevices) {
            val q = pt(mv, d.lat, d.lon)
            val dc = d.color.toInt()
            p.pathEffect = null
            if (d.dirKnown) {
                p.style = Paint.Style.FILL; p.color = dc; c.drawCircle(q.x.toFloat(), q.y.toFloat(), 7f, p)
            } else {
                p.style = Paint.Style.FILL; p.color = (dc and 0x00FFFFFF) or 0x33000000; c.drawCircle(q.x.toFloat(), q.y.toFloat(), 7f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f; p.color = dc; c.drawCircle(q.x.toFloat(), q.y.toFloat(), 7f, p)
            }
            label(c, d.label, q.x + 11f, q.y + 4f, dc, 20f)
        }

        // 2.7) เส้นทางการเคลื่อนที่ของเป้า (จากตำแหน่งที่ระบุได้ตามเวลา)
        if (s.fixTrack.size > 1) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xCCFF6D00.toInt(); p.pathEffect = dash
            val path = Path()
            s.fixTrack.forEachIndexed { i, f -> val q = pt(mv, f.lat, f.lon); if (i == 0) path.moveTo(q.x.toFloat(), q.y.toFloat()) else path.lineTo(q.x.toFloat(), q.y.toFloat()) }
            c.drawPath(path, p); p.pathEffect = null
            s.fixTrack.forEach { f -> val q = pt(mv, f.lat, f.lon); p.style = Paint.Style.FILL; c.drawCircle(q.x.toFloat(), q.y.toFloat(), 5f, p) }
        }

        // 3) โหมดล่าหา: จุดที่วัด ระบายสีตามความแรง
        for (g in s.hunt) {
            val q = pt(mv, g.lat, g.lon)
            p.style = Paint.Style.FILL; p.color = heatRssi(g.rssi)
            c.drawCircle(q.x.toFloat(), q.y.toFloat(), 11f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = 0xAA000000.toInt()
            c.drawCircle(q.x.toFloat(), q.y.toFloat(), 11f, p)
        }

        // 4) แหล่งสัญญาณที่ประมาณตำแหน่งได้
        val zoom = mv.zoomLevelDouble
        // V6.4: ป้ายชื่อไม่ซ้อนกัน — วางจากสัญญาณสำคัญ/แรงก่อน ป้ายที่ชนจะไม่แสดง
        val placed = ArrayList<android.graphics.RectF>()
        fun freeLabel(t: String, x: Float, y: Float, size: Float, force: Boolean): Boolean {
            txt.textSize = size
            val r = android.graphics.RectF(x - 4, y - size, x + txt.measureText(t) + 4, y + size * 0.3f)
            if (!force && placed.any { android.graphics.RectF.intersects(it, r) }) return false
            placed += r; return true
        }
        s.emits.firstOrNull { it.id == s.selected }?.let { e0 -> val q0 = pt(mv, e0.lat, e0.lon); freeLabel(e0.name.take(18), q0.x + 26f, q0.y + 9f, 30f, true) }
        val ordered = s.emits.sortedBy { it.level }
        for (e in ordered) {
            val q = pt(mv, e.lat, e.lon)
            val x = q.x.toFloat(); val y = q.y.toFloat()
            val sel = e.id == s.selected
            val base = when {
                e.kind == Kind.DRONE -> 0xFFFF8A8F.toInt()   // ตำแหน่งประมาณ (แดงอ่อน กลวง) · Remote ID = แดงทึบ
                e.kind == Kind.SUSPECT || e.tracker -> 0xFFE6EAF2.toInt()
                e.registered -> 0xFF9E9E9E.toInt()
                else -> colors[e.band] ?: 0xFFFFFFFF.toInt()
            }
            val rpx = meters(mv, e.lat, e.lon, e.radius)
            if (sel || (rpx < 220 && e.kind != Kind.NORMAL)) {
                p.style = Paint.Style.FILL; p.color = (base and 0x00FFFFFF) or 0x22000000
                c.drawCircle(x, y, rpx, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = if (sel) 3f else 1.5f; p.color = base
                p.pathEffect = dash; c.drawCircle(x, y, rpx, p); p.pathEffect = null
            }
            val sz = if (sel) 20f else if (e.kind != Kind.NORMAL) 16f else 11f
            val d = Path().apply { moveTo(x, y - sz); lineTo(x + sz, y); lineTo(x, y + sz); lineTo(x - sz, y); close() }
            if ((e.registered && e.kind == Kind.NORMAL) || e.kind == Kind.DRONE) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = base; c.drawPath(d, p)
            } else {
                p.style = Paint.Style.FILL; p.color = base; c.drawPath(d, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = 0xCC000000.toInt(); c.drawPath(d, p)
            }
            if (sel || e.kind != Kind.NORMAL || (zoom >= 17 && e.level > -70)) {
                val t = e.name.take(18)
                if (sel || freeLabel(t, x + sz + 6, y + 9, 24f, false)) label(c, t, x + sz + 6, y + 9, if (sel) accent else base, if (sel) 30f else 24f)
            }
            hits += Triple(e.id, x, y)
        }

        // 5) โดรนจาก Remote ID: เส้นทาง, ตำแหน่ง, ผู้บังคับ
        for (dr in s.drones) {
            val red = 0xFFFF1744.toInt()
            if (dr.path.size > 1) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = (red and 0x00FFFFFF) or 0xAA000000.toInt()
                val path = Path()
                dr.path.forEachIndexed { i, t -> val q = pt(mv, t.lat, t.lon); if (i == 0) path.moveTo(q.x.toFloat(), q.y.toFloat()) else path.lineTo(q.x.toFloat(), q.y.toFloat()) }
                c.drawPath(path, p)
            }
            val q = pt(mv, dr.lat, dr.lon)
            val x = q.x.toFloat(); val y = q.y.toFloat()
            if (dr.opLat != null && dr.opLon != null) {
                val o = pt(mv, dr.opLat, dr.opLon)
                p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = red; p.pathEffect = dash
                c.drawLine(x, y, o.x.toFloat(), o.y.toFloat(), p); p.pathEffect = null
                p.style = Paint.Style.FILL; p.color = 0xFFFFFFFF.toInt()
                c.drawRect(o.x - 13f, o.y - 13f, o.x + 13f, o.y + 13f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = red
                c.drawRect(o.x - 13f, o.y - 13f, o.x + 13f, o.y + 13f, p)
                label(c, "ผู้บังคับ", o.x + 18f, o.y + 9f, red, 26f)
            }
            p.style = Paint.Style.FILL; p.color = red
            c.drawCircle(x, y, 18f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFFFFFFF.toInt()
            c.drawLine(x - 10, y - 10, x + 10, y + 10, p); c.drawLine(x - 10, y + 10, x + 10, y - 10, p)
            c.drawCircle(x, y, 18f, p)
            label(c, "โดรน ${dr.label}" + (dr.altM?.let { " • ${it.roundToInt()} ม." } ?: ""), x + 24f, y - 10f, red, 28f)
            hits += Triple("drone:${dr.key}", x, y)
        }

        // 5.5) อากาศยานจาก ADS-B
        for (pl in s.planes) {
            val col = when {
                pl.emergency -> 0xFFFF1744.toInt()
                pl.ground -> 0xFF9E9E9E.toInt()
                (pl.altFt ?: 0) < 3000 -> 0xFFFF9100.toInt()
                (pl.altFt ?: 0) < 10000 -> 0xFFFFEA00.toInt()
                else -> 0xFF40C4FF.toInt()
            }
            s.planeTrails[pl.hex]?.let { tr ->
                if (tr.size > 1) {
                    p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = (col and 0x00FFFFFF) or 0x77000000
                    val path = Path()
                    tr.forEachIndexed { i, (la, lo) -> val q = pt(mv, la, lo); if (i == 0) path.moveTo(q.x.toFloat(), q.y.toFloat()) else path.lineTo(q.x.toFloat(), q.y.toFloat()) }
                    c.drawPath(path, p)
                }
            }
            val q = pt(mv, pl.lat, pl.lon)
            val x = q.x.toFloat(); val y = q.y.toFloat()
            val sel = "plane:${pl.hex}" == s.selected
            c.save()
            c.rotate((pl.track ?: 0.0).toFloat(), x, y)
            val k = if (sel) 1.5f else 1.1f
            val body = Path().apply {
                moveTo(x, y - 22 * k)
                lineTo(x + 3 * k, y - 8 * k); lineTo(x + 20 * k, y + 2 * k); lineTo(x + 20 * k, y + 6 * k); lineTo(x + 3 * k, y + 2 * k)
                lineTo(x + 3 * k, y + 14 * k); lineTo(x + 8 * k, y + 19 * k); lineTo(x + 8 * k, y + 22 * k); lineTo(x, y + 19 * k)
                lineTo(x - 8 * k, y + 22 * k); lineTo(x - 8 * k, y + 19 * k); lineTo(x - 3 * k, y + 14 * k); lineTo(x - 3 * k, y + 2 * k)
                lineTo(x - 20 * k, y + 6 * k); lineTo(x - 20 * k, y + 2 * k); lineTo(x - 3 * k, y - 8 * k); close()
            }
            p.style = Paint.Style.FILL; p.color = col; c.drawPath(body, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f; p.color = 0xDD000000.toInt(); c.drawPath(body, p)
            c.restore()
            val alt = if (pl.ground) "พื้น" else pl.altM?.let { "${(it / 10).roundToInt() * 10} ม." } ?: ""
            label(c, "${pl.label} • $alt", x + 26f, y - 6f, col, if (sel) 30f else 24f)
            if (sel || pl.emergency) pl.squawk?.let { label(c, "SQK $it", x + 26f, y + 22f, col, 22f) }
            hits += Triple("plane:${pl.hex}", x, y)
        }

        // 6) เส้นทิศจากเราไปเป้าที่เลือก
        if (me != null && mp != null) {
            val tgtPos = s.emits.firstOrNull { it.id == s.selected }?.let { it.lat to it.lon }
                ?: s.planes.firstOrNull { "plane:${it.hex}" == s.selected }?.let { it.lat to it.lon }
            if (tgtPos != null) {
                val tgt = object { val lat = tgtPos.first; val lon = tgtPos.second }
                val q = pt(mv, tgt.lat, tgt.lon)
                p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = accent; p.pathEffect = dash
                c.drawLine(mp.x.toFloat(), mp.y.toFloat(), q.x.toFloat(), q.y.toFloat(), p); p.pathEffect = null
                val dm = GeoStore.dist(me.lat, me.lon, tgt.lat, tgt.lon)
                label(c, GeoStore.fmtDist(dm), (mp.x + q.x) / 2f + 8f, (mp.y + q.y) / 2f, accent, 28f)
            }

            // 7) ตำแหน่งเรา + ความแม่นยำ + ทิศที่หัน
            val ar = meters(mv, me.lat, me.lon, me.acc.toDouble())
            p.style = Paint.Style.FILL; p.color = 0x332979FF
            c.drawCircle(mp.x.toFloat(), mp.y.toFloat(), ar, p)
            s.heading?.let { h ->
                p.color = 0x662979FF
                val r = 70f
                c.drawArc(RectF(mp.x - r, mp.y - r, mp.x + r, mp.y + r), h - 90f - 25f, 50f, true, p)
            }
            p.color = 0xFFFFFFFF.toInt(); c.drawCircle(mp.x.toFloat(), mp.y.toFloat(), 15f, p)
            p.color = 0xFF2979FF.toInt(); c.drawCircle(mp.x.toFloat(), mp.y.toFloat(), 10f, p)
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val best = hits.minByOrNull { hypot(it.second - e.x, it.third - e.y) }
        return if (best != null && hypot(best.second - e.x, best.third - e.y) < 60f) {
            onTap(best.first); true
        } else { onTap(null); false }
    }

    override fun onTouchEvent(event: MotionEvent, mapView: MapView): Boolean {
        if (event.action == MotionEvent.ACTION_MOVE) onPan()
        return false
    }
}

/** ฟิลเตอร์สีของแผนที่ */
private fun tileFilter(style: Int, dark: Boolean): ColorMatrixColorFilter? {
    val s = if (style == 0) (if (dark) 2 else 1) else style
    return when (s) {
        2 -> { // กลางคืน: กลับสี + ลดความอิ่มสี
            val inv = ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
            val sat = ColorMatrix().apply { setSaturation(0.25f) }
            inv.postConcat(sat)
            ColorMatrixColorFilter(inv)
        }
        3 -> { // ยุทธวิธี: พื้นเข้ม เส้นถนนโทนอำพัน
            fun row(k: Float) = floatArrayOf(-0.299f * k, -0.587f * k, -0.114f * k, 0f, 255f * k)
            ColorMatrixColorFilter(ColorMatrix(row(0.95f) + row(0.68f) + row(0.18f) + floatArrayOf(0f, 0f, 0f, 1f, 0f)))
        }
        else -> null
    }
}

private val STYLE_NAMES = listOf("ตามธีม", "มาตรฐาน", "กลางคืน", "ยุทธวิธี")

/* ================================================================ หน้าจอแผนที่ */

@Composable
fun MapTab() {
    val ctx = LocalContext.current
    val pal = LocalPal.current
    val me by GeoStore.me.collectAsState()
    val target by GeoStore.target.collectAsState()
    val heading by GeoStore.heading.collectAsState()
    val reg by GeoStore.registry.collectAsState()
    val sigs by Hub.signals.collectAsState()
    val events by Hub.events.collectAsState()
    val drones by Hub.drones.collectAsState()
    val planes by Air.planes.collectAsState()
    val airStatus by Air.status.collectAsState()

    var layers by remember { mutableStateOf(setOf("wifi", "cell", "drone", "air", "track", "rings")) }
    // เปิดเลเยอร์ "หน่วยอื่น (CoT)" ให้เองเมื่อมีหน่วยอื่นส่งเข้ามา
    val copPeers by com.seen.jeoc.Cot.peers.collectAsState()
    LaunchedEffect(copPeers.isNotEmpty()) { if (copPeers.isNotEmpty() && "cop" !in layers) layers = layers + "cop" }
    var selected by remember { mutableStateOf<String?>(null) }
    var follow by remember { mutableStateOf(true) }
    var style by remember { mutableIntStateOf(Prefs.mapStyle) }
    var sweepOn by remember { mutableStateOf(Prefs.mapSweep) }
    var satView by remember { mutableStateOf(false) }
    val gnssSats by Sky.gnss.collectAsState()
    val leoSats by Sky.leo.collectAsState()
    val tleNote by Sky.tleNote.collectAsState()
    var panel by remember { mutableIntStateOf(0) } // 0 สถานะ, 1 เป้า, 2 อากาศยาน, 3 แจ้งเตือน, 4 สัญลักษณ์
    var open by remember { mutableStateOf(false) }
    var scene by remember { mutableStateOf(Scene()) }
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect("rfdev" in layers) {
        if ("rfdev" in layers) msg = "อุปกรณ์จากคลื่น = ตำแหน่งประมาณจากความแรง · วงโปร่ง = ยังไม่รู้ทิศ (ใช้หาทิศ DF เพื่อระบุจริง)"
    }

    val overlay = remember { SceneOverlay() }
    val mapRef = remember { arrayOfNulls<MapView>(1) }

    overlay.dark = pal.dark || style == 2 || style == 3
    overlay.colors = Band.entries.associateWith { pal.band(it).toArgb() }
    overlay.sweepOn = sweepOn
    overlay.onTap = { id -> if (id != null && id.startsWith("drone:")) { selected = null; msg = "โดรน: ดูรายละเอียดเต็มที่แท็บ โดรน" } else { selected = id } }
    overlay.onPan = { follow = false }

    DisposableEffect(Unit) {
        Sky.start(ctx)
        GeoStore.startCompass(ctx)
        onDispose { GeoStore.stopCompass(ctx); Sky.stop() }
    }
    LaunchedEffect(satView) {
        while (satView) { Sky.refreshLeo(); delay(2000) }
    }
    LaunchedEffect(layers, selected, target, reg) {
        while (true) {
            scene = buildScene(layers, selected, target)
            overlay.scene = scene
            mapRef[0]?.invalidate()
            delay(1500)
        }
    }
    LaunchedEffect(sweepOn) {
        while (sweepOn) {
            overlay.sweepDeg = (overlay.sweepDeg + 4f) % 360f
            mapRef[0]?.invalidate()
            delay(50)
        }
    }
    LaunchedEffect(me, follow) {
        val m = me ?: return@LaunchedEffect
        if (follow) mapRef[0]?.controller?.animateTo(GeoPoint(m.lat, m.lon))
    }
    LaunchedEffect(style, pal.dark) {
        mapRef[0]?.overlayManager?.tilesOverlay?.setColorFilter(tileFilter(style, pal.dark))
    }

    fun goTo(lat: Double, lon: Double) { follow = false; mapRef[0]?.controller?.animateTo(GeoPoint(lat, lon)) }

    Column(Modifier.fillMaxSize().clipToBounds()) {
        // ---------- แถว 1: ชั้นข้อมูล (อยู่นอกแผนที่ ไม่ทับกัน)
        Row(
            Modifier.fillMaxWidth().background(pal.bg).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("wifi" to "Wi-Fi", "ble" to "BLE", "cell" to "เซลล์", "drone" to "โดรน", "air" to "✈ อากาศยาน", "track" to "เส้นทาง/GNSS", "rings" to "วงระยะ", "mgrs" to "MGRS/ยุทธวิธี", "cop" to "หน่วยอื่น (CoT)", "rfdev" to "อุปกรณ์จากคลื่น", "hideReg" to "ซ่อนที่ลงทะเบียน")
                .forEach { (k, n) -> MapChip(n, k in layers) { layers = if (k in layers) layers - k else layers + k } }
        }

        // ---------- แถว 2: แผนที่
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            AndroidView(
                modifier = Modifier.fillMaxSize().clipToBounds(),
                factory = { c ->
                    val cfg = Configuration.getInstance()
                    cfg.load(c, c.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
                    cfg.userAgentValue = c.packageName
                    val base = File(c.cacheDir, "osmdroid")
                    cfg.osmdroidBasePath = base
                    cfg.osmdroidTileCache = File(base, "tiles")
                    // เก็บไทล์ที่ดาวน์โหลดไว้นาน (1 ปี) เพื่อใช้งานออฟไลน์
                    cfg.expirationOverrideDuration = 365L * 24 * 60 * 60 * 1000
                    cfg.tileFileSystemCacheMaxBytes = 900L * 1024 * 1024
                    MapView(c).apply {
                        clipToOutline = true
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(true)
                        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                        isTilesScaledToDpi = true
                        minZoomLevel = 3.0
                        maxZoomLevel = 19.5
                        controller.setZoom(14.0)
                        val start = GeoStore.me.value
                        controller.setCenter(if (start != null) GeoPoint(start.lat, start.lon) else GeoPoint(13.7563, 100.5018))
                        overlayManager.tilesOverlay.setColorFilter(tileFilter(style, pal.dark))
                        overlays.add(overlay)
                        mapRef[0] = this
                    }
                },
            )
            DisposableEffect(Unit) {
                mapRef[0]?.onResume()
                onDispose { mapRef[0]?.onPause(); mapRef[0]?.onDetach(); mapRef[0] = null }
            }

            // ป้าย MGRS "สด" ของตำแหน่งเราจริง — อัปเดตทุกครั้งที่ GPS ขยับ (ไม่อิงการเลื่อนแผนที่)
            if ("mgrs" in layers) {
                val liveMgrs = me?.let { Mgrs.of(it.lat, it.lon, 5) }
                Column(
                    Modifier.align(Alignment.TopStart).padding(8.dp)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0xE60B1F14))
                        .border(1.dp, Color(0xFF00E676), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("● ", color = if (me != null) Color(0xFF00E676) else pal.warn, fontSize = 11.sp)
                        Text(liveMgrs ?: "MGRS: รอ GPS", color = Color(0xFF00E676), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    me?.let { Text("%.5f, %.5f · ±%.0f ม.".format(it.lat, it.lon, it.acc), color = pal.dim, fontSize = 10.sp) }
                }
            }

            // ปุ่มซูมเข้า/ออก + จัดให้พอดี (มุมขวาล่าง)
            Column(Modifier.align(Alignment.BottomEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundBtn(Ico.map, "จัดแผนที่ให้พอดีกับจุดที่พบ", false) {
                    val mv = mapRef[0]
                    val pts = ArrayList<org.osmdroid.util.GeoPoint>()
                    me?.let { pts.add(org.osmdroid.util.GeoPoint(it.lat, it.lon)) }
                    scene.rfDevices.forEach { pts.add(org.osmdroid.util.GeoPoint(it.lat, it.lon)) }
                    scene.peers.forEach { pts.add(org.osmdroid.util.GeoPoint(it.lat, it.lon)) }
                    scene.drones.forEach { pts.add(org.osmdroid.util.GeoPoint(it.lat, it.lon)) }
                    if (mv != null && pts.size >= 2) { follow = false; runCatching { mv.zoomToBoundingBox(org.osmdroid.util.BoundingBox.fromGeoPoints(pts), true, 120) } }
                    else if (mv != null && pts.size == 1) { follow = false; mv.controller.animateTo(pts[0]) }
                    else msg = "ยังไม่มีจุดให้จัด — เปิดเลเยอร์ ‘อุปกรณ์จากคลื่น’ และรอ GPS"
                }
                RoundBtn(Ico.plus, "ซูมเข้า", false) { follow = false; mapRef[0]?.controller?.zoomIn() }
                RoundBtn(Ico.minus, "ซูมออก", false) { follow = false; mapRef[0]?.controller?.zoomOut() }
            }

            // ปุ่มควบคุมแผนที่ (มุมขวาบน 4 ปุ่ม)
            Column(Modifier.align(Alignment.TopEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundBtn(Ico.target, "ตามตำแหน่งเรา", follow) { follow = true; me?.let { goTo(it.lat, it.lon); follow = true } }
                RoundBtn(Ico.map, "เปลี่ยนแบบแผนที่", false) { style = (style + 1) % 4; Prefs.mapStyle = style; msg = "แผนที่: ${STYLE_NAMES[style]}" }
                RoundBtn(Ico.radar, "แสดงลำแสงกวาด", sweepOn) { sweepOn = !sweepOn; Prefs.mapSweep = sweepOn }
                RoundBtn(Ico.satellite, "ดาวเทียม / GNSS", satView) { satView = !satView; if (satView) Sky.refreshLeo() }
                RoundBtn(Ico.save, "ดาวน์โหลดแผนที่พื้นที่นี้ (ออฟไลน์)", false) {
                    val mv = mapRef[0]
                    if (mv == null) { msg = "แผนที่ยังไม่พร้อม" } else {
                        val z0 = mv.zoomLevelDouble.toInt().coerceIn(10, 16)
                        val zmax = (z0 + 2).coerceAtMost(17)
                        val cm = CacheManager(mv)
                        val possible = runCatching { cm.possibleTilesInArea(mv.boundingBox, z0, zmax) }.getOrDefault(0)
                        if (possible > 6000) {
                            msg = "พื้นที่/ซูมกว้างไป (~$possible ไทล์) — ซูมเข้าก่อนแล้วลองใหม่"
                        } else {
                            msg = "เริ่มดาวน์โหลด ~$possible ไทล์ (ซูม $z0–$zmax)…"
                            cm.downloadAreaAsync(ctx, mv.boundingBox, z0, zmax, object : CacheManager.CacheManagerCallback {
                                override fun onTaskComplete() { msg = "ดาวน์โหลดแผนที่ออฟไลน์เสร็จ ✓ ใช้ได้แม้ไม่มีเน็ต" }
                                override fun onTaskFailed(errors: Int) { msg = "ดาวน์โหลดไม่ครบ ($errors ไทล์ผิดพลาด)" }
                                override fun updateProgress(progress: Int, currentZoomLevel: Int, zoomMin: Int, zoomMax: Int) {
                                    if (progress % 20 == 0) msg = "กำลังดาวน์โหลด $progress% (ซูม $currentZoomLevel)"
                                }
                                override fun downloadStarted() {}
                                override fun setPossibleTilesInArea(total: Int) {}
                            })
                        }
                    }
                }
                RoundBtn(Ico.export, "ส่งออก KML", false) {
                    val f = File(ctx.cacheDir, "SEEN_JEOC_map.kml")
                    f.writeText(GeoStore.kml())
                    shareFile(ctx, f, "application/vnd.google-earth.kml+xml")
                }
            }
            Column(Modifier.align(Alignment.TopStart).padding(8.dp).fillMaxWidth(0.8f)) {
                if (me == null || GeoStore.fresh() == null) MapCard(pal.warn.copy(alpha = 0.92f)) {
                    Body("รอพิกัด GPS… ออกไปที่โล่ง และเปิดตำแหน่งแบบความแม่นยำสูง", color = Color.Black, size = 12, bold = true)
                }
                msg?.let {
                    LaunchedEffect(it) { delay(2500); msg = null }
                    MapCard { Body(it, size = 12) }
                }
            }
            if (satView) SatSkyView(gnssSats, leoSats, tleNote, Modifier.align(Alignment.Center)) { satView = false }
        }

        // ---------- แถว 3: แผงข้อมูลด้านล่าง
        Column(Modifier.fillMaxWidth().background(pal.bg).padding(horizontal = 8.dp, vertical = 6.dp)) {
            val tid = target
            val sid = selected
            when {
                tid != null -> HuntPanel(tid, sigs[tid], scene, me, heading)
                sid != null && sid.startsWith("plane:") ->
                    planes.firstOrNull { "plane:${it.hex}" == sid }?.let { PlaneCard(it, me) { selected = null } } ?: run { selected = null }
                sid != null -> TargetCard(sid, sigs[sid] ?: Hub.seenEver.value[sid], scene, me, sid in reg) { selected = null }
                else -> {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val unread = events.count { it.sev != Sev.INFO && System.currentTimeMillis() - it.t < 600_000 }
                        listOf("สถานะ", "เป้า ${scene.emits.size}", "อากาศยาน ${planes.size}", "เหตุการณ์" + if (unread > 0) " $unread" else "", "สัญลักษณ์", "เขต/เฝ้าระวัง")
                            .forEachIndexed { i, n -> MapChip(n, open && panel == i) { if (open && panel == i) open = false else { panel = i; open = true } } }
                    }
                    if (open) when (panel) {
                        1 -> TargetList(scene, sigs, reg) { id -> selected = id; open = false; scene.emits.firstOrNull { it.id == id }?.let { goTo(it.lat, it.lon) } }
                        2 -> PlaneList(planes, me, airStatus) { pl -> selected = "plane:${pl.hex}"; open = false; goTo(pl.lat, pl.lon) }
                        3 -> AlertList(events)
                        4 -> Legend()
                        5 -> ZonePanel(center = { mapRef[0]?.mapCenter?.let { it.latitude to it.longitude } }, onGo = { la, lo -> goTo(la, lo) })
                        else -> StatusStrip(me, scene, drones.size, reg.size, mapRef[0]?.zoomLevelDouble ?: 0.0, airStatus)
                    } else StatusLine(me, scene, planes.size)
                }
            }
        }
    }
}

/* ================================================================ ชิ้นส่วน UI บนแผนที่ */

@Composable
private fun MapChip(text: String, on: Boolean, onClick: () -> Unit) {
    val pal = LocalPal.current
    Text(
        text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        color = if (on) pal.onAccent else pal.text,
        modifier = Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (on) pal.accent else pal.card)
            .border(1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun RoundBtn(icon: ImageVector, desc: String, on: Boolean, onClick: () -> Unit) {
    val pal = LocalPal.current
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
            .background(if (on) pal.accent else pal.card.copy(alpha = 0.94f))
            .border(1.dp, if (on) pal.accent else pal.border, RoundedCornerShape(12.dp))
            .clickable(onClickLabel = desc, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ic(icon, if (on) pal.onAccent else pal.text, 20.dp) }
}

@Composable
private fun MapCard(bg: Color? = null, content: @Composable () -> Unit) {
    val pal = LocalPal.current
    Column(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(bg ?: pal.panel.copy(alpha = 0.96f))
            .border(1.dp, Color(0x66FFC400), RoundedCornerShape(12.dp)).padding(10.dp),
    ) { content() }
}

@Composable
private fun StatusLine(me: MyLoc?, scene: Scene, planeCount: Int) {
    val pal = LocalPal.current
    val unreg = scene.emits.count { !it.registered && it.kind == Kind.NORMAL }
    Text(
        (if (me != null) "%.5f, %.5f ±%.0f ม.".format(me.lat, me.lon, me.acc) else "รอพิกัด") +
            " • เป้า ${scene.emits.size} (ไม่อยู่ในทะเบียน $unreg) • ✈ $planeCount",
        fontSize = 11.sp, color = pal.dim, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun StatusStrip(me: MyLoc?, scene: Scene, droneCount: Int, regCount: Int, zoom: Double, airStatus: String) {
    val pal = LocalPal.current
    val unreg = scene.emits.count { !it.registered && it.kind == Kind.NORMAL }
    MapCard {
        Text(
            if (me != null) "พิกัด %.5f, %.5f  ±%.0f ม.".format(me.lat, me.lon, me.acc) else "พิกัด —",
            fontSize = 12.sp, color = pal.text, fontFamily = FontFamily.Monospace,
        )
        Text("ซูม %.0f • เป้า ${scene.emits.size} • ไม่อยู่ในทะเบียน $unreg • ลงทะเบียน $regCount • โดรน $droneCount".format(zoom), fontSize = 11.sp, color = pal.dim)
        Text("อากาศยาน: $airStatus", fontSize = 11.sp, color = pal.dim)
        Text("แตะเป้าหรือเครื่องบินบนแผนที่เพื่อดูรายละเอียด • เดินรอบพื้นที่เพื่อให้ประมาณตำแหน่งแม่นขึ้น", fontSize = 10.sp, color = pal.dim)
    }
}

@Composable
private fun PlaneCard(pl: Plane, me: MyLoc?, onClose: () -> Unit) {
    val pal = LocalPal.current
    MapCard(if (pl.emergency) pal.danger.copy(alpha = 0.25f) else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("✈ ${pl.label}", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.text)
                Text(listOfNotNull(Air.category(pl.cat), pl.type, pl.reg, if (pl.mil) "ทหาร" else null).joinToString(" • "), fontSize = 11.sp, color = pal.dim)
            }
            Text("✕", fontSize = 18.sp, color = pal.dim, modifier = Modifier.clickable(onClick = onClose).padding(6.dp))
        }
        Air.squawkMeaning(pl.squawk)?.let { Text("⚠ รหัส $it", fontWeight = FontWeight.Bold, color = pal.danger, fontSize = 13.sp) }
        val alt = if (pl.ground) "อยู่บนพื้น" else pl.altFt?.let { "%,d ft (%,.0f ม.)".format(it, it * 0.3048) } ?: "-"
        val spd = pl.gsKt?.let { "%.0f kt (%.0f กม./ชม.)".format(it, it * 1.852) } ?: "-"
        Text("ความสูง $alt • ความเร็ว $spd", fontSize = 12.sp, color = pal.text)
        Text(
            "ทิศ ${pl.track?.roundToInt() ?: "-"}°" + (pl.vRate?.let { " • อัตราไต่/ร่อน ${it} ft/นาที" } ?: "") +
                " • SQK ${pl.squawk ?: "-"} • ICAO ${pl.hex.uppercase()}",
            fontSize = 11.sp, color = pal.dim,
        )
        Text("จากเรา: ${distBearing(me, pl.lat, pl.lon)}", fontSize = 12.sp, color = pal.accent)
        Text("สัญญาณ: ADS-B 1090 MHz (Mode S Extended Squitter) • อัปเดต ${pl.seenS.roundToInt()} วินาทีก่อน", fontSize = 10.sp, color = pal.dim)
    }
}

@Composable
private fun PlaneList(planes: List<Plane>, me: MyLoc?, status: String, onPick: (Plane) -> Unit) {
    val pal = LocalPal.current
    val list = planes.sortedWith(compareByDescending<Plane> { it.emergency }.thenBy { p -> me?.let { GeoStore.dist(it.lat, it.lon, p.lat, p.lon) } ?: 0.0 })
    var src by remember { mutableIntStateOf(Prefs.airSource) }
    MapCard {
        Text(status, fontSize = 11.sp, color = pal.dim)
        Row(Modifier.padding(vertical = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ออนไลน์", "เครื่องรับในหน่วย", "ปิด").forEachIndexed { i, n -> MapChip(n, src == i) { src = i; Prefs.airSource = i } }
        }
        if (src == 1) Text("URL: ${Prefs.airLocalUrl} (แก้ได้ในแท็บ ตั้งค่า)", fontSize = 10.sp, color = pal.dim)
        LazyColumn(Modifier.heightIn(max = 240.dp)) {
            items(list, key = { it.hex }) { pl ->
                Row(Modifier.fillMaxWidth().clickable { onPick(pl) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("✈", fontSize = 16.sp, color = if (pl.emergency) pal.danger else pal.accent)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(pl.label + (Air.squawkMeaning(pl.squawk)?.let { " ⚠ $it" } ?: ""), fontSize = 12.sp, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${Air.category(pl.cat)} • ${pl.type ?: ""} • " + (if (pl.ground) "บนพื้น" else "${pl.altFt ?: "-"} ft"), fontSize = 10.sp, color = pal.dim, maxLines = 1)
                    }
                    Text(me?.let { GeoStore.fmtDist(GeoStore.dist(it.lat, it.lon, pl.lat, pl.lon)) } ?: "", fontSize = 12.sp, color = pal.text, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

private fun distBearing(me: MyLoc?, lat: Double, lon: Double): String {
    me ?: return "รอพิกัดของเรา"
    val d = GeoStore.dist(me.lat, me.lon, lat, lon)
    val b = GeoStore.bearing(me.lat, me.lon, lat, lon)
    return "${GeoStore.fmtDist(d)} • ทิศ ${b.roundToInt()}° (${GeoStore.compass(b)})"
}

@Composable
private fun TargetCard(id: String, s: Sig?, scene: Scene, me: MyLoc?, registered: Boolean, onClose: () -> Unit) {
    val pal = LocalPal.current
    val e = scene.emits.firstOrNull { it.id == id }
    MapCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s?.name ?: id, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${s?.band?.th ?: ""} • ${s?.cat ?: ""}" + if (registered) " • ลงทะเบียนแล้ว" else " • ไม่อยู่ในทะเบียน", fontSize = 11.sp, color = if (registered) pal.dim else pal.warn)
            }
            Text("✕", fontSize = 18.sp, color = pal.dim, modifier = Modifier.clickable(onClick = onClose).padding(6.dp))
        }
        if (s != null) {
            val st = Strength.of(s.band, s.level)
            Text("${s.level.roundToInt()} ${s.band.unit} (${st.th}) • แรงสุด ${s.maxLevel.roundToInt()} • ${s.freqMHz?.let { "%.1f MHz".format(it) } ?: ""}", fontSize = 12.sp, color = pal.text)
            Text(s.detail, fontSize = 10.sp, color = pal.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (e != null) {
            Text("ตำแหน่งประมาณ: ${distBearing(me, e.lat, e.lon)} • คลาดเคลื่อน ~${GeoStore.fmtDist(e.radius)}", fontSize = 12.sp, color = pal.accent)
            Text("ความเชื่อมั่น: ${e.quality} • ${e.n} ตัวอย่าง", fontSize = 11.sp, color = pal.dim)
        } else Text("ยังไม่มีตัวอย่างที่ผูกพิกัด — ต้องมี GPS ระหว่างสแกน", fontSize = 11.sp, color = pal.dim)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MapChip("🎯 ล่าหา", false) { GeoStore.target.value = id }
            MapChip(if (registered) "ยกเลิกทะเบียน" else "＋ ลงทะเบียน", registered) { GeoStore.toggleRegistry(id) }
        }
    }
}

@Composable
private fun HuntPanel(id: String, s: Sig?, scene: Scene, me: MyLoc?, heading: Float?) {
    val ctx = LocalContext.current
    val dfActive by DfSession.active.collectAsState()
    val bearingsAll by Locator.bearings.collectAsState()
    val watchList by Locator.watch.collectAsState()
    if (dfActive == id) { DfPanel(id, s, heading); return }
    var beep by remember { mutableStateOf(true) }
    val samples = scene.hunt
    val e = scene.emits.firstOrNull { it.id == id } ?: s?.let { sig -> GeoStore.estimate(sig)?.let { Emit(id, sig.name, sig.band, it.lat, it.lon, it.radiusM, sig.level, sig.kind, false, sig.tracker, it.quality, it.n) } }
    val level = s?.level ?: Float.NaN
    val fresh = s != null && System.currentTimeMillis() - s.seen < Hub.windowOf(s.band)
    val trend = if (samples.size >= 6) {
        val a = samples.takeLast(3).map { it.rssi }.average(); val b = samples.dropLast(3).takeLast(3).map { it.rssi }.average()
        a - b
    } else 0.0

    LaunchedEffect(beep, id) {
        if (!beep) return@LaunchedEffect
        val tg = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull() ?: return@LaunchedEffect
        try {
            while (true) {
                val sig = Hub.signals.value[id]
                if (sig != null && System.currentTimeMillis() - sig.seen < Hub.windowOf(sig.band)) {
                    tg.startTone(ToneGenerator.TONE_PROP_BEEP, 50)
                    val n = sig.band.norm(sig.level)
                    delay((1400 - 1250 * n).toLong().coerceIn(120L, 1400L))
                } else delay(800)
            }
        } finally { tg.release() }
    }

    MapCard(Color(0xF0101A10)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("🎯 โหมดล่าหา", fontSize = 11.sp, color = Color(0xFFD4AF61), fontWeight = FontWeight.Bold)
                Text(s?.name ?: id, fontSize = 15.sp, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (!fresh) "สัญญาณหาย — ถอยกลับทางเดิม" else if (trend > 2) "▲ แรงขึ้น — มาถูกทาง" else if (trend < -2) "▼ อ่อนลง — เปลี่ยนทิศ" else "● คงที่ — ลองเดินทิศอื่น",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = if (!fresh) Color(0xFFFF5252) else if (trend > 2) Color(0xFF69F0AE) else if (trend < -2) Color(0xFFFF9100) else Color(0xFFB0BEC5),
                )
            }
            Text(
                if (level.isNaN()) "—" else "${level.roundToInt()}",
                fontSize = 40.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace,
                color = Color(heat(s?.band?.norm(level) ?: 0f)),
            )
            Text(" ${s?.band?.unit ?: ""}", fontSize = 12.sp, color = Color(0xFFB0BEC5))
        }
        if (e != null && me != null) {
            val b = GeoStore.bearing(me.lat, me.lon, e.lat, e.lon)
            val rel = if (heading != null) b - heading else b
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                ComposeCanvas(Modifier.size(56.dp)) {
                    drawCircle(Color(0x33FFFFFF))
                    rotate(rel) {
                        val w = size.width; val h = size.height
                        drawLine(Color(0xFFD4AF61), Offset(w / 2, h * 0.85f), Offset(w / 2, h * 0.15f), strokeWidth = 7f)
                        drawLine(Color(0xFFD4AF61), Offset(w / 2, h * 0.12f), Offset(w * 0.3f, h * 0.35f), strokeWidth = 7f)
                        drawLine(Color(0xFFD4AF61), Offset(w / 2, h * 0.12f), Offset(w * 0.7f, h * 0.35f), strokeWidth = 7f)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("ตำแหน่งประมาณ: ${distBearing(me, e.lat, e.lon)}", fontSize = 12.sp, color = Color.White)
                    Text(
                        (if (heading != null) "ลูกศรชี้ตามทิศที่ถือเครื่อง • " else "ลูกศรอ้างอิงทิศเหนือ • ") + "คลาดเคลื่อน ~${GeoStore.fmtDist(e.radius)} • ${e.quality}",
                        fontSize = 10.sp, color = Color(0xFFB0BEC5),
                    )
                }
            }
        } else Text("เดินไปหลายทิศรอบพื้นที่ แอปจะเก็บค่าทุก 3 วินาทีแล้วประมาณตำแหน่งให้", fontSize = 11.sp, color = Color(0xFFB0BEC5))
        val g = Locator.guide(id, me)
        Text("📍 " + g.text, fontSize = 12.sp, color = Color(0xFFFFE082), modifier = Modifier.padding(top = 4.dp))
        val nb = bearingsAll[id].orEmpty().size
        Text("ตัวอย่างที่ผูกพิกัด ${samples.size} จุด • เส้นทิศ $nb เส้น (จุดสี: น้ำเงิน = อ่อน → แดง = แรง)", fontSize = 10.sp, color = Color(0xFFB0BEC5))
        if (s != null && (s.band == Band.WIFI24 || s.band == Band.WIFI5 || s.band == Band.WIFI6) && Locator.wifiThrottled(ctx)) {
            Text(
                "⚠ Android จำกัดสแกน Wi‑Fi 4 ครั้ง/2 นาที ทำให้ค่าอัปเดตช้า → แตะเพื่อเปิด ตัวเลือกนักพัฒนา แล้วปิด \"การควบคุมการสแกน Wi‑Fi\"",
                fontSize = 11.sp, color = Color(0xFFFF9100),
                modifier = Modifier.padding(top = 4.dp).clickable {
                    runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
            )
        }
        Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MapChip("🧭 หมุนหาทิศ", false) { DfSession.start(id) }
            val watched = watchList.any { it.id == id }
            MapChip(if (watched) "⭐ เฝ้าระวังอยู่" else "☆ เฝ้าระวัง", watched) { Locator.toggleWatch(id, s?.name ?: id) }
            MapChip(if (beep) "🔊 เสียงนำทาง" else "🔈 ปิดเสียง", beep) { beep = !beep }
            if (nb > 0) MapChip("ล้างเส้นทิศ", false) { Locator.clearBearings(id) }
            MapChip("■ หยุดล่า", false) { GeoStore.target.value = null }
            MapChip(if (GeoStore.isRegistered(id)) "ลงทะเบียนแล้ว" else "＋ ลงทะเบียน", GeoStore.isRegistered(id)) { GeoStore.toggleRegistry(id) }
        }
    }
}

@Composable
private fun TargetList(scene: Scene, sigs: Map<String, Sig>, reg: Set<String>, onPick: (String) -> Unit) {
    val pal = LocalPal.current

    // จัดกลุ่มเป้าตามชนิด เพื่อหาง่ายกว่าลิสต์ยาว ๆ
    data class Grp(val key: String, val icon: ImageVector, val label: String, val threat: Boolean)
    fun groupOf(e: Emit): Grp = when {
        e.kind == Kind.DRONE -> Grp("drone", Ico.drone, "โดรน / รีโมต", true)
        e.kind == Kind.SUSPECT -> Grp("suspect", Ico.cam, "กล้อง / ดักฟัง", true)
        e.tracker -> Grp("track", Ico.pin, "อุปกรณ์ติดตาม (แท็ก)", true)
        e.band == Band.WIFI24 -> Grp("w24", Ico.wifi, "Wi‑Fi 2.4 GHz", false)
        e.band == Band.WIFI5 -> Grp("w5", Ico.wifi, "Wi‑Fi 5 GHz", false)
        e.band == Band.WIFI6 -> Grp("w6", Ico.wifi, "Wi‑Fi 6 GHz", false)
        e.band == Band.BLE -> Grp("ble", Ico.bt, "Bluetooth อุปกรณ์ส่วนตัว", false)
        e.band == Band.CELL -> Grp("cell", Ico.radar, "เสาโทรศัพท์ (ประมาณจากหลายจุด)", false)
        else -> Grp("other", Ico.list, "ไม่ทราบประเภท", false)
    }
    val order = listOf("drone", "suspect", "track", "w24", "w5", "w6", "ble", "cell", "other")
    val grouped = scene.emits.groupBy { groupOf(it).key }
    val groups = order.mapNotNull { k -> grouped[k]?.let { k to it } }

    var hideCommon by rememberSaveable { mutableStateOf(false) }
    // ค่าเริ่มต้น: กลุ่มภัยกางไว้ กลุ่มทั่วไปพับไว้
    var collapsed by remember { mutableStateOf(setOf("w24", "w5", "w6", "ble", "cell", "other")) }

    MapCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("เป้าทั้งหมด ${scene.emits.size}", fontWeight = FontWeight.Bold, color = pal.text, modifier = Modifier.weight(1f))
            MapChip("ลงทะเบียนที่เห็น", false) { GeoStore.registerAllVisible() }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            var mode by remember { mutableStateOf(Prefs.registryMode) }
            MapChip(if (hideCommon) "แสดงทั่วไป" else "ซ่อนทั่วไป", hideCommon) { hideCommon = !hideCommon }
            Spacer(Modifier.width(6.dp))
            MapChip(if (mode) "เตือนนอกทะเบียน: เปิด" else "เตือนนอกทะเบียน: ปิด", mode) { mode = !mode; Prefs.registryMode = mode }
            Spacer(Modifier.width(6.dp))
            if (reg.isNotEmpty()) MapChip("ล้าง (${reg.size})", false) { GeoStore.clearRegistry() }
        }
        LazyColumn(Modifier.heightIn(max = 300.dp)) {
            groups.forEach { (key, items) ->
                val g = groupOf(items.first())
                if (hideCommon && !g.threat) return@forEach
                val isCollapsed = key in collapsed
                item(key = "h-$key") {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            collapsed = if (isCollapsed) collapsed - key else collapsed + key
                        }.padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ic(g.icon, if (g.threat) pal.danger else pal.dim, 18.dp)
                        Text(
                            "  ${g.label}", fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            color = if (g.threat) pal.of(0xFFFF6B6D) else pal.text, modifier = Modifier.weight(1f),
                        )
                        Text("${items.size}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.dim)
                        Text(if (isCollapsed) "  ▸" else "  ▾", fontSize = 13.sp, color = pal.dim)
                    }
                }
                if (!isCollapsed) {
                    val sorted = items.sortedWith(compareBy<Emit> { it.registered }.thenByDescending { it.level })
                    items(sorted, key = { it.id }) { e ->
                        val s = sigs[e.id]
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(e.id) }.padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(if (e.registered) pal.dim else pal.band(e.band)))
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                Text((if (e.kind == Kind.DRONE) "🚁 " else "") + e.name, fontSize = 12.sp, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${e.band.th} • ±${GeoStore.fmtDist(e.radius)}" + if (e.registered) " • ทะเบียน" else "", fontSize = 10.sp, color = pal.dim, maxLines = 1)
                            }
                            Text("${(s?.level ?: e.level).roundToInt()}", fontSize = 13.sp, fontFamily = FontFamily.Monospace, color = pal.text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertList(events: List<com.seen.jeoc.Event>) {
    val pal = LocalPal.current
    val list = events.filter { it.sev != Sev.INFO }.take(60)
    MapCard {
        Text("เหตุการณ์ ${list.size}", fontWeight = FontWeight.Bold, color = pal.text)
        if (list.isEmpty()) Text("ยังไม่มี", fontSize = 12.sp, color = pal.dim)
        LazyColumn(Modifier.heightIn(max = 260.dp)) {
            items(list) { ev ->
                Row(Modifier.padding(vertical = 4.dp)) {
                    Box(Modifier.padding(top = 4.dp).size(9.dp).clip(CircleShape).background(pal.of(ev.sev.argb)))
                    Column(Modifier.padding(start = 8.dp)) {
                        Text("${Analyzer.time(ev.t)}  ${ev.title}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pal.text)
                        Text(ev.detail, fontSize = 10.sp, color = pal.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend() {
    val pal = LocalPal.current
    MapCard {
        Text("คำอธิบายสัญลักษณ์", fontWeight = FontWeight.Bold, color = pal.text)
        listOf(
            "● น้ำเงิน" to "ตำแหน่งเรา (วงจาง = ความแม่นยำ GPS, กรวย = ทิศที่หันเครื่อง)",
            "◆ สีตามย่าน" to "แหล่งสัญญาณที่ประมาณตำแหน่งได้ (ไม่อยู่ในทะเบียน)",
            "◇ เทา" to "ลงทะเบียนแล้ว (รู้จัก/ฝ่ายเรา)",
            "◆ ส้ม / แดง" to "น่าสงสัย, อุปกรณ์ติดตาม / เข้าข่ายโดรน",
            "⊗ แดง" to "โดรนจาก Remote ID • □ ผู้บังคับ • เส้นแดง = เส้นทางบิน",
            "เส้นทางสี" to "เขียว = GNSS ดี → เหลือง → ส้ม → แดง = สงสัยถูกรบกวน",
            "✈ สีตามความสูง" to "อากาศยาน ADS-B: ส้ม < 3,000 ft • เหลือง < 10,000 ft • ฟ้า สูงกว่า • แดง = รหัสฉุกเฉิน",
            "วงประ" to "รัศมีคลาดเคลื่อน • วงระยะ 1/2/5 กม. จากตัวเรา",
            "จุดสี (ล่าหา)" to "ความแรงที่วัดได้แต่ละจุด น้ำเงิน = อ่อน → แดง = แรง",
        ).forEach { (k, v) ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(k, fontSize = 11.sp, color = pal.accent, fontWeight = FontWeight.Bold, modifier = Modifier.width(96.dp))
                Text(v, fontSize = 11.sp, color = pal.text)
            }
        }
        Text("ตำแหน่งแหล่งสัญญาณเป็นค่าประมาณจากความแรง (weighted centroid) ไม่ใช่การหาทิศจริง ยิ่งเดินรอบพื้นที่ยิ่งแม่น", fontSize = 10.sp, color = pal.dim, modifier = Modifier.padding(top = 4.dp))
    }
}


/* ================================================================ หมุนหาทิศ */

@Composable
private fun DfPanel(id: String, s: Sig?, heading: Float?) {
    val sectors by DfSession.sectors.collectAsState()
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { while (true) { DfSession.feed(); delay(150) } }
    val covered = sectors.count { !it.isNaN() }
    val vals = sectors.filter { !it.isNaN() }
    val lo = vals.minOrNull() ?: -100f; val hi = vals.maxOrNull() ?: -40f
    MapCard(Color(0xF0101A10)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ComposeCanvas(Modifier.size(130.dp)) {
                val r = size.minDimension / 2
                val cx = size.width / 2; val cy = size.height / 2
                drawCircle(Color(0x22FFFFFF), r)
                sectors.forEachIndexed { i, v ->
                    val start = i * 30f - 15f - 90f
                    val col = if (v.isNaN()) Color(0x22FFFFFF) else Color(heat(((v - lo) / (hi - lo + 0.1f)).coerceIn(0f, 1f)))
                    drawArc(col, start, 28f, true, Offset(cx - r, cy - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r))
                }
                drawCircle(Color(0xFF101A10), r * 0.35f)
                heading?.let { h ->
                    rotate(h) { drawLine(Color.White, Offset(cx, cy), Offset(cx, cy - r), strokeWidth = 5f) }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("🧭 หมุนหาทิศ", fontSize = 13.sp, color = Color(0xFFD4AF61), fontWeight = FontWeight.Bold)
                Text(s?.name ?: id, fontSize = 13.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "ถือเครื่องแนบอก หน้าจอหันเข้าหาตัว แล้วหมุนตัวช้า ๆ 1 รอบ (~30 วินาที) ร่างกายจะบังสัญญาณด้านหลัง ทิศที่แรงสุดคือทิศของเป้า",
                    fontSize = 11.sp, color = Color(0xFFB0BEC5),
                )
                Text("ครอบคลุม $covered/12 ทิศ" + (s?.let { " • ตอนนี้ ${it.level.toInt()} dBm" } ?: ""), fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                if (heading == null) Text("⚠ เครื่องนี้ไม่มีเข็มทิศ ใช้โหมดนี้ไม่ได้", fontSize = 11.sp, color = Color(0xFFFF5252))
                msg?.let { Text(it, fontSize = 11.sp, color = Color(0xFFFF9100)) }
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MapChip(if (covered >= 8) "✔ เสร็จ บันทึกเส้นทิศ" else "หมุนต่ออีก ${8 - covered} ทิศ", covered >= 8) {
                val b = DfSession.finish()
                msg = if (b == null) "ยังหมุนไม่ครบหรือไม่มีพิกัด GPS" else null
            }
            MapChip("ยกเลิก", false) { DfSession.cancel() }
        }
        Text("เคล็ดลับ: ทำซ้ำจากอีกจุดที่ห่างออกไป 30 ม. ขึ้นไป เส้นทิศ 2 เส้นจะตัดกันที่ตำแหน่งเป้า", fontSize = 10.sp, color = Color(0xFFB0BEC5), modifier = Modifier.padding(top = 4.dp))
    }
}

/* ================================================================ เขตเฝ้าระวัง */

@Composable
private fun ZonePanel(center: () -> Pair<Double, Double>?, onGo: (Double, Double) -> Unit) {
    val pal = LocalPal.current
    val zones by Locator.zones.collectAsState()
    val watch by Locator.watch.collectAsState()
    var r by remember { mutableIntStateOf(300) }
    Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
        Text("เขตเฝ้าระวัง: เตือนเมื่อโดรนเข้ามาในเขต (จากตำแหน่งที่ระบุได้ หรือสัญญาณแรงขณะเราอยู่ในเขต)", fontSize = 11.sp, color = pal.dim)
        Row(Modifier.padding(vertical = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(100, 300, 500, 1000).forEach { v -> MapChip(if (v >= 1000) "1 กม." else "$v ม.", r == v) { r = v } }
            MapChip("＋ สร้างเขตที่กลางแผนที่", false) {
                center()?.let { (la, lo) -> Locator.addZone("", la, lo, r.toDouble()) }
            }
        }
        zones.forEach { z ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("🟣 ${z.name} • รัศมี ${GeoStore.fmtDist(z.radiusM)}", fontSize = 12.sp, color = pal.text, modifier = Modifier.weight(1f).clickable { onGo(z.lat, z.lon) })
                MapChip("ลบ", false) { Locator.removeZone(z.id) }
            }
        }
        if (zones.isEmpty()) Text("ยังไม่มีเขต — เลื่อนแผนที่ให้จุดกลางอยู่ที่พื้นที่สำคัญ แล้วกดสร้าง", fontSize = 11.sp, color = pal.dim)
        Spacer(Modifier.width(1.dp))
        Text("รายการเฝ้าระวัง (${watch.size}): เตือนทันทีเมื่อเป้ากลับมาปรากฏ", fontSize = 12.sp, color = pal.text, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        watch.forEach { w ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                val live = Hub.signals.value[w.id]?.let { System.currentTimeMillis() - it.seen < Hub.windowOf(it.band) } == true
                Text((if (live) "🔴 " else "⚪ ") + w.name, fontSize = 12.sp, color = pal.text, modifier = Modifier.weight(1f).clickable { GeoStore.target.value = w.id })
                MapChip("เอาออก", false) { Locator.toggleWatch(w.id, w.name) }
            }
        }
        if (watch.isEmpty()) Text("กด ☆ เฝ้าระวัง ในโหมดล่าหา หรือในการ์ดเป้าหมาย", fontSize = 11.sp, color = pal.dim)
    }
}

/* ============================================================ V7.8 มุมมองท้องฟ้า (ดาวเทียม/GNSS) */

@androidx.compose.runtime.Composable
private fun SatSkyView(
    gnss: List<com.seen.jeoc.Sky.Obj>,
    leo: List<com.seen.jeoc.Sky.Obj>,
    note: String,
    modifier: Modifier = Modifier,
    onClose: () -> Unit,
) {
    val pal = LocalPal.current
    val gold = Color(0xFFE9C46A)
    Column(
        modifier
            .padding(10.dp)
            .fillMaxWidth(0.92f)
            .clip(RoundedCornerShape(18.dp))
            .background(pal.bg.copy(alpha = 0.96f))
            .border(1.dp, pal.border, RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ic(Ico.satellite, gold, 20.dp); Spacer(Modifier.width(8.dp))
            Body("มุมมองท้องฟ้า — ดาวเทียม", bold = true, size = 15)
            Spacer(Modifier.weight(1f))
            Box(Modifier.clip(RoundedCornerShape(8.dp)).clickable { onClose() }.padding(6.dp)) { Ic(Ico.back, pal.dim, 18.dp) }
        }
        Body("บน = ทิศเหนือ · ขอบ = ขอบฟ้า · กลาง = เหนือหัว (90°)", color = pal.dim, size = 11)
        Box(Modifier.padding(top = 10.dp).align(Alignment.CenterHorizontally).size(272.dp)) {
            ComposeCanvas(Modifier.fillMaxSize()) {
                val cx = size.width / 2f; val cy = size.height / 2f
                val r = size.minDimension / 2f - 10f
                val ringC = pal.border.copy(alpha = 0.7f)
                drawCircle(ringC, r, Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
                drawCircle(ringC.copy(alpha = 0.5f), r * 2f / 3f, Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
                drawCircle(ringC.copy(alpha = 0.5f), r / 3f, Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
                drawLine(ringC.copy(alpha = 0.4f), Offset(cx, cy - r), Offset(cx, cy + r), 1.2f)
                drawLine(ringC.copy(alpha = 0.4f), Offset(cx - r, cy), Offset(cx + r, cy), 1.2f)
                fun plot(o: com.seen.jeoc.Sky.Obj, c: Color) {
                    val rad = Math.toRadians(o.az.toDouble())
                    val rr = ((90f - o.el.coerceIn(0f, 90f)) / 90f) * r
                    val x = cx + (rr * kotlin.math.sin(rad)).toFloat()
                    val y = cy - (rr * kotlin.math.cos(rad)).toFloat()
                    drawCircle(c, 7f, Offset(x, y))
                    drawCircle(Color.White.copy(alpha = 0.5f), 7f, Offset(x, y), style = androidx.compose.ui.graphics.drawscope.Stroke(1f))
                }
                leo.forEach { plot(it, gold) }
                gnss.forEach { plot(it, Color(0xFF4FA3FF)) }
            }
            Text("N", color = pal.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopCenter))
            Text("S", color = pal.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomCenter))
            Text("E", color = pal.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterEnd))
            Text("W", color = pal.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart))
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendDot(Color(0xFF4FA3FF), "GNSS (จริง) ${gnss.size}")
            LegendDot(gold, "ดาวเทียม LEO ${leo.size}")
        }
        if (gnss.isEmpty()) Text("รอสัญญาณ GNSS… ออกที่โล่ง เปิด GPS", color = pal.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        if (leo.isEmpty() && note.isNotBlank()) Text(note, color = pal.muted, fontSize = 10.5.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@androidx.compose.runtime.Composable
private fun LegendDot(c: Color, t: String) {
    val pal = LocalPal.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(c)); Spacer(Modifier.width(5.dp))
        Text(t, color = pal.text, fontSize = 11.5.sp)
    }
}
