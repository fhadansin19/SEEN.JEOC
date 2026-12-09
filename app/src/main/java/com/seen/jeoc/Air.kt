package com.seen.jeoc

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** อากาศยานจากสัญญาณ ADS-B (1090 MHz, Mode S Extended Squitter) */
data class Plane(
    val hex: String,
    val call: String?,
    val lat: Double,
    val lon: Double,
    val altFt: Int?,
    val ground: Boolean,
    val gsKt: Double?,
    val track: Double?,
    val vRate: Int?,
    val squawk: String?,
    val cat: String?,
    val type: String?,
    val reg: String?,
    val mil: Boolean,
    val seenS: Double,
) {
    val label get() = call?.trim()?.takeIf { it.isNotEmpty() } ?: reg ?: hex.uppercase()
    val altM get() = altFt?.let { it * 0.3048 }
    val emergency get() = squawk in setOf("7500", "7600", "7700")
}

/**
 * ดึงข้อมูลอากาศยานรอบตัวเรา
 * - ออนไลน์: เครือข่ายเครื่องรับ ADS-B ชุมชน (airplanes.live, สำรอง adsb.fi) ไม่ต้องใช้คีย์
 * - เครื่องรับในหน่วย: readsb / dump1090 / tar1090 (aircraft.json) ใช้งานได้แม้ไม่มีอินเทอร์เน็ต
 */
object Air {
    val planes = MutableStateFlow<List<Plane>>(emptyList())
    val trails = MutableStateFlow<Map<String, List<Pair<Double, Double>>>>(emptyMap())
    val status = MutableStateFlow("ปิดอยู่")
    val lastUpdate = MutableStateFlow(0L)
    private var job: Job? = null

    /** 0 = ออนไลน์, 1 = เครื่องรับในหน่วย, 2 = ปิด */
    fun source() = Prefs.airSource

    fun start(scope: CoroutineScope, ctx: Context) {
        if (job != null) return
        job = scope.launch {
            while (isActive) {
                val src = source()
                if (src == 2) {
                    status.value = "ปิดอยู่"; planes.value = emptyList(); delay(3000L); continue
                }
                val me = GeoStore.me.value
                try {
                    val list = withContext(Dispatchers.IO) {
                        if (src == 1) fetch(Prefs.airLocalUrl, me)
                        else {
                            if (me == null) null else {
                                val nm = Prefs.airRadiusNm
                                runCatching { fetch("https://api.airplanes.live/v2/point/%.4f/%.4f/$nm".format(me.lat, me.lon), me) }
                                    .getOrElse { fetch("https://opendata.adsb.fi/api/v2/lat/%.4f/lon/%.4f/dist/$nm".format(me.lat, me.lon), me) }
                            }
                        }
                    }
                    if (list == null) status.value = "รอพิกัดของเราเพื่อค้นหาอากาศยานรอบตัว"
                    else {
                        planes.value = list
                        lastUpdate.value = System.currentTimeMillis()
                        status.value = "พบอากาศยาน ${list.size} ลำ • " + if (src == 1) "เครื่องรับในหน่วย" else "เครือข่าย ADS-B ออนไลน์"
                        val old = trails.value
                        trails.value = list.associate { p -> p.hex to ((old[p.hex].orEmpty() + (p.lat to p.lon)).distinct().takeLast(40)) }
                    }
                } catch (e: Exception) {
                    status.value = "ดึงข้อมูลไม่ได้: ${e.message?.take(80)}"
                }
                delay(if (src == 1) 3_000L else 10_000L)
            }
        }
    }

    fun stop() { job?.cancel(); job = null }

    private fun fetch(url: String, me: MyLoc?): List<Plane> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "SEEN.JEOC/3 (Android)")
        c.setRequestProperty("Accept", "application/json")
        val code = c.responseCode
        if (code !in 200..299) throw java.io.IOException("HTTP $code")
        val txt = c.inputStream.bufferedReader().use { it.readText() }
        val root = JSONObject(txt)
        val arr: JSONArray = root.optJSONArray("ac") ?: root.optJSONArray("aircraft") ?: JSONArray()
        val out = ArrayList<Plane>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (!o.has("lat") || !o.has("lon")) continue
            val altRaw = o.opt("alt_baro")
            val ground = altRaw == "ground"
            val alt = when (altRaw) { is Number -> altRaw.toInt(); else -> o.optInt("alt_geom", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE } }
            val seen = o.optDouble("seen_pos", o.optDouble("seen", 0.0))
            if (seen > 60) continue
            out += Plane(
                hex = o.optString("hex"),
                call = o.optString("flight").takeIf { it.isNotBlank() },
                lat = o.getDouble("lat"), lon = o.getDouble("lon"),
                altFt = if (ground) 0 else alt, ground = ground,
                gsKt = o.optDouble("gs").takeIf { !it.isNaN() },
                track = o.optDouble("track").takeIf { !it.isNaN() },
                vRate = o.optInt("baro_rate", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE },
                squawk = o.optString("squawk").takeIf { it.isNotBlank() },
                cat = o.optString("category").takeIf { it.isNotBlank() },
                type = o.optString("t").takeIf { it.isNotBlank() },
                reg = o.optString("r").takeIf { it.isNotBlank() },
                mil = (o.optInt("dbFlags", 0) and 1) == 1,
                seenS = seen,
            )
        }
        // เครื่องรับในหน่วยไม่กรองระยะ — กรองเฉพาะในรัศมีที่ตั้งไว้ถ้ารู้ตำแหน่งเรา
        return if (me == null) out else out.filter { GeoStore.dist(me.lat, me.lon, it.lat, it.lon) < Prefs.airRadiusNm * 1852.0 * 1.2 }
    }

    fun category(c: String?): String = when (c) {
        "A1" -> "เครื่องบินเล็ก"
        "A2" -> "เครื่องบินขนาดกลางเล็ก"
        "A3" -> "เครื่องบินขนาดกลาง"
        "A4" -> "เครื่องบินขนาดกลางใหญ่"
        "A5" -> "เครื่องบินขนาดใหญ่"
        "A6" -> "เครื่องบินสมรรถนะสูง"
        "A7" -> "เฮลิคอปเตอร์"
        "B1" -> "เครื่องร่อน"
        "B2" -> "บอลลูน/เรือเหาะ"
        "B4" -> "อัลตราไลต์"
        "B6" -> "อากาศยานไร้คนขับ"
        "C1", "C2" -> "ยานพาหนะภาคพื้น"
        else -> "อากาศยาน"
    }

    fun squawkMeaning(s: String?): String? = when (s) {
        "7500" -> "7500 ถูกจี้ยึด"
        "7600" -> "7600 วิทยุสื่อสารขัดข้อง"
        "7700" -> "7700 ภาวะฉุกเฉิน"
        else -> null
    }
}
