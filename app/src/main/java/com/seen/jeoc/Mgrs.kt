package com.seen.jeoc

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * V6.4 — แปลงพิกัด WGS84 (lat/lon) เป็น MGRS ความละเอียด 10 ม. (เช่น "47P PS 6123 3567")
 * ใช้คู่กับ lat/lon ในรายงาน ให้ตรงกับรูปแบบที่หน่วยทหารใช้
 */
object Mgrs {
    private const val A = 6378137.0
    private const val F = 1 / 298.257223563
    private const val K0 = 0.9996
    private const val BANDS = "CDEFGHJKLMNPQRSTUVWX"
    private const val COLS = "ABCDEFGHJKLMNPQRSTUVWXYZ"   // ไม่มี I, O
    private const val ROWS = "ABCDEFGHJKLMNPQRSTUV"

    fun of(lat: Double, lon: Double, digits: Int = 4): String? {
        if (lat < -80 || lat > 84 || lon.isNaN() || lat.isNaN()) return null
        var zone = floor((lon + 180) / 6).toInt() + 1
        if (lat >= 56 && lat < 64 && lon >= 3 && lon < 12) zone = 32
        if (lat >= 72) zone = when { lon < 9 -> 31; lon < 21 -> 33; lon < 33 -> 35; lon < 42 -> 37; else -> zone }
        val band = BANDS[((lat + 80) / 8).toInt().coerceIn(0, BANDS.length - 1)]

        val e2 = F * (2 - F)
        val ep2 = e2 / (1 - e2)
        val phi = lat * PI / 180
        val lam = lon * PI / 180
        val lam0 = ((zone - 1) * 6 - 180 + 3) * PI / 180
        val n = A / sqrt(1 - e2 * sin(phi) * sin(phi))
        val t = tan(phi) * tan(phi)
        val c = ep2 * cos(phi) * cos(phi)
        val a = cos(phi) * (lam - lam0)
        val m = A * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256) * phi -
            (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2 * e2 * e2 / 1024) * sin(2 * phi) +
            (15 * e2 * e2 / 256 + 45 * e2 * e2 * e2 / 1024) * sin(4 * phi) -
            (35 * e2 * e2 * e2 / 3072) * sin(6 * phi))
        val easting = K0 * n * (a + (1 - t + c) * a * a * a / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep2) * a * a * a * a * a / 120) + 500000.0
        var northing = K0 * (m + n * tan(phi) * (a * a / 2 + (5 - t + 9 * c + 4 * c * c) * a * a * a * a / 24 +
            (61 - 58 * t + t * t + 600 * c - 330 * ep2) * a * a * a * a * a * a / 720))
        if (lat < 0) northing += 10_000_000.0

        val set = (zone - 1) % 6
        val colIdx = (floor(easting / 100000).toInt() - 1 + (set % 3) * 8) % 24
        val rowOff = if (set % 2 == 0) 0 else 5
        val rowIdx = (floor(northing / 100000).toInt() + rowOff) % 20
        val sq = "${COLS[colIdx]}${ROWS[rowIdx]}"
        val div = Math.pow(10.0, (5 - digits).toDouble())
        val e = (floor((easting % 100000) / div)).toInt()
        val nn = (floor((northing % 100000) / div)).toInt()
        val fmt = "%0${digits}d"
        return "$zone$band $sq ${fmt.format(e)} ${fmt.format(nn)}"
    }
}
