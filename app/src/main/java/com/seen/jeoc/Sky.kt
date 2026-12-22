package com.seen.jeoc

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.LocationManager
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * V7.8 — ระบบดาวเทียม
 *  1) GNSS ที่เครื่องเห็นจริง (GnssStatus): ทิศ/มุมเงย/ความแรง — ข้อมูลจริงจากตัวรับในมือถือ
 *  2) ดาวเทียม LEO จากไฟล์ TLE (เช่น Starlink) — คำนวณตำแหน่งด้วย SGP4 (ประมาณจากวงโคจร)
 * ใช้แสดงบนมุมมองท้องฟ้า (แผนที่) และซ้อนในกล้อง (AR) — รับอย่างเดียว
 */
object Sky {
    enum class Kind { GNSS, LEO }

    /** az = ทิศจากเหนือ (องศา), el = มุมเงย (องศา), snr = ความแรง (dB-Hz, เฉพาะ GNSS) */
    data class Obj(
        val id: String, val name: String, val kind: Kind,
        val az: Float, val el: Float, val snr: Float = Float.NaN, val used: Boolean = false,
    )

    val gnss = MutableStateFlow<List<Obj>>(emptyList())
    val leo = MutableStateFlow<List<Obj>>(emptyList())
    val tleLoaded = MutableStateFlow(0)          // จำนวนดาวเทียม LEO ในไฟล์ TLE
    val tleNote = MutableStateFlow("")

    private var cb: GnssStatus.Callback? = null
    private var lm: LocationManager? = null
    private var sats: List<Sgp4.Sat> = emptyList()
    @Volatile private var lastLeo = 0L

    // ---- GNSS (จริง) ----
    @SuppressLint("MissingPermission")
    fun start(ctx: Context) {
        if (cb != null) return
        val m = ctx.getSystemService(LocationManager::class.java) ?: return
        lm = m
        val c = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(s: GnssStatus) {
                val out = ArrayList<Obj>(s.satelliteCount)
                for (i in 0 until s.satelliteCount) {
                    val el = s.getElevationDegrees(i)
                    val azi = s.getAzimuthDegrees(i)
                    if (el <= 0f && azi == 0f) continue // ไม่มีข้อมูลตำแหน่ง
                    val con = consName(s.getConstellationType(i))
                    out += Obj(
                        "$con-${s.getSvid(i)}", "$con ${s.getSvid(i)}", Kind.GNSS,
                        azi, el, s.getCn0DbHz(i), s.usedInFix(i),
                    )
                }
                gnss.value = out.sortedByDescending { it.el }
            }
        }
        runCatching { m.registerGnssStatusCallback(c, null); cb = c }
        loadTle(ctx)
    }

    fun stop() {
        val c = cb ?: return
        runCatching { lm?.unregisterGnssStatusCallback(c) }
        cb = null; gnss.value = emptyList()
    }

    private fun consName(t: Int) = when (t) {
        GnssStatus.CONSTELLATION_GPS -> "GPS"
        GnssStatus.CONSTELLATION_GLONASS -> "GLONASS"
        GnssStatus.CONSTELLATION_GALILEO -> "Galileo"
        GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou"
        GnssStatus.CONSTELLATION_QZSS -> "QZSS"
        GnssStatus.CONSTELLATION_IRNSS -> "IRNSS"
        GnssStatus.CONSTELLATION_SBAS -> "SBAS"
        else -> "ดาวเทียม"
    }

    // ---- TLE / LEO (SGP4) ----
    /** ไฟล์ TLE: เลือกจาก Downloads/seen_tle.txt ก่อน แล้วค่อยในโฟลเดอร์แอป (ให้หน่วยอัปเดตเองได้) */
    fun tleFile(ctx: Context): File {
        val dl = File("/storage/emulated/0/Download/seen_tle.txt")
        if (dl.exists()) return dl
        return File(ctx.filesDir, "seen_tle.txt")
    }

    fun loadTle(ctx: Context) {
        val f = tleFile(ctx)
        if (!f.exists()) { sats = emptyList(); tleLoaded.value = 0; tleNote.value = "ยังไม่มีไฟล์ TLE — วางไฟล์ Download/seen_tle.txt (เช่นจาก CelesTrak) เพื่อแสดง Starlink"; return }
        val parsed = Sgp4.parseFile(f.readText())
        sats = parsed
        tleLoaded.value = parsed.size
        tleNote.value = if (parsed.isEmpty()) "ไฟล์ TLE อ่านไม่ได้/ว่าง" else "โหลด ${parsed.size} ดวงจาก TLE (${f.name})"
    }

    /** คำนวณตำแหน่งดาวเทียม LEO ณ ตอนนี้ (เรียกเป็นช่วง ๆ จาก UI) */
    fun refreshLeo() {
        if (sats.isEmpty()) { leo.value = emptyList(); return }
        val now = System.currentTimeMillis()
        if (now - lastLeo < 2_000) return
        lastLeo = now
        val me = GeoStore.me.value ?: return
        val out = ArrayList<Obj>()
        for (sat in sats) {
            val la = Sgp4.lookAngles(sat, now, me.lat, me.lon, 0.0) ?: continue
            if (la.el < 0f) continue // ต่ำกว่าขอบฟ้า มองไม่เห็น
            out += Obj(sat.name, sat.name, Kind.LEO, la.az, la.el)
        }
        leo.value = out.sortedByDescending { it.el }.take(40)
    }
}

/**
 * SGP4 near-earth (Spacetrack Report #3) — สำหรับดาวเทียม LEO เช่น Starlink
 * ไม่รองรับ deep-space (MEO/GEO เช่น GPS — อันนั้นใช้ GNSS จริงแทน)
 */
object Sgp4 {
    private const val DEG2RAD = PI / 180.0
    private const val XKMPER = 6378.135
    private const val XMNPDA = 1440.0
    private const val CK2 = 5.413080e-4
    private const val CK4 = 0.62098875e-6
    private const val QOMS2T = 1.88027916e-9
    private const val S0 = 1.01222928
    private const val XJ3 = -0.253881e-5
    private const val XKE = 0.743669161e-1
    private const val TWOPI = 2.0 * PI

    class Sat(
        val name: String, val epoch: Double, val xno: Double, val xincl: Double,
        val xnodeo: Double, val eo: Double, val omegao: Double, val xmo: Double, val bstar: Double,
    )

    data class Look(val az: Float, val el: Float, val rangeKm: Float)

    fun parseFile(text: String): List<Sat> {
        val out = ArrayList<Sat>()
        val lines = text.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            if (l.startsWith("1 ") && i + 1 < lines.size && lines[i + 1].startsWith("2 ")) {
                val name = if (i > 0 && !lines[i - 1].startsWith("1 ") && !lines[i - 1].startsWith("2 ")) lines[i - 1] else "SAT"
                runCatching { out += parse(name, l, lines[i + 1]) }
                i += 2
            } else i++
        }
        return out
    }

    private fun parse(name: String, l1: String, l2: String): Sat {
        fun d(s: String) = s.trim().toDouble()
        val epy = l1.substring(18, 20).trim().toInt()
        val epd = d(l1.substring(20, 32))
        val year = if (epy < 57) 2000 + epy else 1900 + epy
        val epoch = dayToJulianMinusEpoch(year, epd)
        // bstar: รูปแบบ TLE exponent
        val bRaw = l1.substring(53, 61).trim()
        val bMant = ("0." + bRaw.substring(0, 5).replace("+", "").replace("-", "").trim()).toDouble() *
            (if (bRaw.startsWith("-")) -1.0 else 1.0)
        val bExp = bRaw.substring(5).toInt()
        val bstar = bMant * 10.0.pow(bExp)
        val xincl = d(l2.substring(8, 16)) * DEG2RAD
        val xnodeo = d(l2.substring(17, 25)) * DEG2RAD
        val eo = ("0." + l2.substring(26, 33).trim()).toDouble()
        val omegao = d(l2.substring(34, 42)) * DEG2RAD
        val xmo = d(l2.substring(43, 51)) * DEG2RAD
        val revday = d(l2.substring(52, 63))
        val xno = revday * TWOPI / XMNPDA // rad/min
        return Sat(name, epoch, xno, xincl, xnodeo, eo, omegao, xmo, bstar)
    }

    /** julian day number (เป็นนาที) อ้างอิง epoch 2000 เพื่อลดความคลาด — เก็บเป็น ms-based แทน */
    private fun dayToJulianMinusEpoch(year: Int, dayOfYear: Double): Double {
        // แปลงเป็น epoch millis (UTC)
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        cal.clear(); cal.set(year, 0, 1, 0, 0, 0)
        val base = cal.timeInMillis
        return base + (dayOfYear - 1.0) * 86_400_000.0 // epoch เป็น ms
    }

    /** SGP4: คืนตำแหน่ง TEME (กม.) ที่เวลา now(ms) ; null ถ้าคำนวณไม่ได้ */
    fun posTeme(s: Sat, nowMs: Long): DoubleArray? {
        val tsince = (nowMs - s.epoch) / 60_000.0 // นาที
        return runCatching { sgp4(s, tsince) }.getOrNull()
    }

    private fun sgp4(s: Sat, tsince: Double): DoubleArray {
        val a1 = (XKE / s.xno).pow(2.0 / 3.0)
        val cosio = cos(s.xincl); val sinio = sin(s.xincl)
        val theta2 = cosio * cosio
        val x3thm1 = 3.0 * theta2 - 1.0
        val eosq = s.eo * s.eo
        val betao2 = 1.0 - eosq
        val betao = sqrt(betao2)
        val del1 = 1.5 * CK2 * x3thm1 / (a1 * a1 * betao * betao2)
        val ao = a1 * (1.0 - del1 * (0.5 * (2.0 / 3.0) + del1 * (1.0 + 134.0 / 81.0 * del1)))
        val delo = 1.5 * CK2 * x3thm1 / (ao * ao * betao * betao2)
        val xnodp = s.xno / (1.0 + delo)
        val aodp = ao / (1.0 - delo)
        var s4v = S0; var qoms24v = QOMS2T
        val perigee = (aodp * (1.0 - s.eo) - 1.0) * XKMPER
        if (perigee < 156.0) {
            val s4km = if (perigee > 98.0) perigee - 78.0 else 20.0
            qoms24v = ((120.0 - s4km) / XKMPER).pow(4.0)
            s4v = s4km / XKMPER + 1.0
        }
        val pinvsq = 1.0 / (aodp * aodp * betao2 * betao2)
        val tsi = 1.0 / (aodp - s4v)
        val eta = aodp * s.eo * tsi
        val etasq = eta * eta
        val eeta = s.eo * eta
        val psisq = abs(1.0 - etasq)
        val coef = qoms24v * tsi.pow(4.0)
        val coef1 = coef / psisq.pow(3.5)
        val c2 = coef1 * xnodp * (aodp * (1.0 + 1.5 * etasq + eeta * (4.0 + etasq)) +
            0.75 * CK2 * tsi / psisq * x3thm1 * (8.0 + 3.0 * etasq * (8.0 + etasq)))
        val c1 = s.bstar * c2
        val x1mth2 = 1.0 - theta2
        val c4 = 2.0 * xnodp * coef1 * aodp * betao2 * (eta * (2.0 + 0.5 * etasq) +
            s.eo * (0.5 + 2.0 * etasq) - 2.0 * CK2 * tsi / (aodp * psisq) *
            (-3.0 * x3thm1 * (1.0 - 2.0 * eeta + etasq * (1.5 - 0.5 * eeta)) +
                0.75 * x1mth2 * (2.0 * etasq - eeta * (1.0 + etasq)) * cos(2.0 * s.omegao)))
        val theta4 = theta2 * theta2
        val temp1 = 3.0 * CK2 * pinvsq * xnodp
        val temp2 = temp1 * CK2 * pinvsq
        val temp3 = 1.25 * CK4 * pinvsq * pinvsq * xnodp
        val xmdot = xnodp + 0.5 * temp1 * betao * x3thm1 +
            0.0625 * temp2 * betao * (13.0 - 78.0 * theta2 + 137.0 * theta4)
        val x1m5th = 1.0 - 5.0 * theta2
        val omgdot = -0.5 * temp1 * x1m5th + 0.0625 * temp2 * (7.0 - 114.0 * theta2 + 395.0 * theta4) +
            temp3 * (3.0 - 36.0 * theta2 + 49.0 * theta4)
        val xhdot1 = -temp1 * cosio
        val xnodot = xhdot1 + (0.5 * temp2 * (4.0 - 19.0 * theta2) + 2.0 * temp3 * (3.0 - 7.0 * theta2)) * cosio
        val xmcof = -(2.0 / 3.0) * coef * s.bstar / eeta.coerceAtLeast(1e-12)
        val delmo = (1.0 + eta * cos(s.xmo)).pow(3.0)
        val sinmo = sin(s.xmo)
        val c3 = coef * tsi * (-2.0 * XJ3 / CK2) * xnodp * sinio / s.eo.coerceAtLeast(1e-12)
        val x7thm1 = 7.0 * theta2 - 1.0

        // secular
        val xmdf = s.xmo + xmdot * tsince
        val omgadf = s.omegao + omgdot * tsince
        val xnoddf = s.xnodeo + xnodot * tsince
        val omega = omgadf
        val tsq = tsince * tsince
        val xnode = xnoddf + xhdot1 * tsince // ประมาณ (ละเทอมสูงกว่า)
        val tempa = 1.0 - c1 * tsince
        val tempe = s.bstar * c4 * tsince
        val templ = 0.0
        val a = aodp * tempa * tempa
        val e = (s.eo - tempe).coerceIn(1e-6, 0.999)
        val xl = xmdf + omega + xnode + xnodp * templ
        val beta = sqrt(1.0 - e * e)
        val xn = XKE / a.pow(1.5)

        // Kepler
        val axn = e * cos(omega)
        val temp = 1.0 / (a * beta * beta)
        val xll = temp * (-0.5 * CK2 * x1mth2 / (a * beta) * 0.0)
        val aynl = temp * 0.0
        val ayn = e * sin(omega) + aynl
        val capu = ((xl - xnode) % TWOPI)
        var epw = capu
        var sinepw = 0.0; var cosepw = 0.0
        for (iter in 0 until 10) {
            sinepw = sin(epw); cosepw = cos(epw)
            val ecosE = axn * cosepw + ayn * sinepw
            val esinE = axn * sinepw - ayn * cosepw
            val f = capu - epw + esinE
            val df = 1.0 - ecosE
            val d = f / df
            epw += d
            if (abs(d) < 1e-8) break
        }
        val ecose = axn * cosepw + ayn * sinepw
        val esine = axn * sinepw - ayn * cosepw
        val elsq = axn * axn + ayn * ayn
        val pl = a * (1.0 - elsq)
        val r = a * (1.0 - ecose)
        val rdot = XKE * sqrt(a) / r * esine
        val rfdot = XKE * sqrt(pl) / r
        val betal = sqrt(1.0 - elsq)
        val cosu = a / r * (cosepw - axn + ayn * esine / (1.0 + betal))
        val sinu = a / r * (sinepw - ayn - axn * esine / (1.0 + betal))
        val u = atan2(sinu, cosu)
        val sin2u = 2.0 * sinu * cosu
        val cos2u = 2.0 * cosu * cosu - 1.0
        val temp11 = CK2 / pl
        val temp22 = temp11 / pl
        val rk = r * (1.0 - 1.5 * temp22 * betal * x3thm1) + 0.5 * temp11 * x1mth2 * cos2u
        val uk = u - 0.25 * temp22 * x7thm1 * sin2u
        val xnodek = xnode + 1.5 * temp22 * cosio * sin2u
        val xinck = s.xincl + 1.5 * temp22 * cosio * sinio * cos2u
        val sinuk = sin(uk); val cosuk = cos(uk)
        val sinik = sin(xinck); val cosik = cos(xinck)
        val sinnok = sin(xnodek); val cosnok = cos(xnodek)
        val xmx = -sinnok * cosik; val xmy = cosnok * cosik
        val ux = xmx * sinuk + cosnok * cosuk
        val uy = xmy * sinuk + sinnok * cosuk
        val uz = sinik * sinuk
        val rKm = rk * XKMPER
        return doubleArrayOf(rKm * ux, rKm * uy, rKm * uz)
    }

    /** แปลงตำแหน่ง TEME → มุมมองจากผู้สังเกต (az/el/range) */
    fun lookAngles(s: Sat, nowMs: Long, latDeg: Double, lonDeg: Double, altKm: Double): Look? {
        val pos = posTeme(s, nowMs) ?: return null
        val gmst = gmst(nowMs)
        // ECEF ของดาวเทียม (หมุน TEME ด้วย -GMST)
        val cg = cos(gmst); val sg = sin(gmst)
        val sx = pos[0] * cg + pos[1] * sg
        val sy = -pos[0] * sg + pos[1] * cg
        val sz = pos[2]
        // ผู้สังเกต ECEF
        val lat = latDeg * DEG2RAD; val lon = lonDeg * DEG2RAD
        val re = XKMPER
        val ox = (re + altKm) * cos(lat) * cos(lon)
        val oy = (re + altKm) * cos(lat) * sin(lon)
        val oz = (re + altKm) * sin(lat)
        val rx = sx - ox; val ry = sy - oy; val rz = sz - oz
        // ENU
        val e = -sin(lon) * rx + cos(lon) * ry
        val n = -sin(lat) * cos(lon) * rx - sin(lat) * sin(lon) * ry + cos(lat) * rz
        val u = cos(lat) * cos(lon) * rx + cos(lat) * sin(lon) * ry + sin(lat) * rz
        val rng = sqrt(rx * rx + ry * ry + rz * rz)
        val az = ((Math.toDegrees(atan2(e, n)) + 360.0) % 360.0)
        val el = Math.toDegrees(atan2(u, hypot(e, n)))
        return Look(az.toFloat(), el.toFloat(), rng.toFloat())
    }

    /** Greenwich Mean Sidereal Time (rad) จาก epoch millis UTC */
    private fun gmst(nowMs: Long): Double {
        val jd = nowMs / 86_400_000.0 + 2440587.5
        val t = (jd - 2451545.0) / 36525.0
        var g = 280.46061837 + 360.98564736629 * (jd - 2451545.0) + 0.000387933 * t * t - t * t * t / 38710000.0
        g %= 360.0; if (g < 0) g += 360.0
        return g * DEG2RAD
    }
}
