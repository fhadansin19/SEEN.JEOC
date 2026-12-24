package com.seen.jeoc

/** ย่านสัญญาณที่มือถือรับได้ พร้อมสีกราฟ หน่วย และช่วงค่าที่ใช้ทำกราฟ */
enum class Band(
    val th: String,
    val argb: Long,
    val unit: String,
    val minV: Float,
    val maxV: Float,
    val rf: Boolean,
) {
    WIFI24("Wi-Fi 2.4 GHz", 0xFF00E5FF, "dBm", -100f, -30f, true),
    WIFI5("Wi-Fi 5 GHz", 0xFF76FF03, "dBm", -100f, -30f, true),
    WIFI6("Wi-Fi 6 GHz", 0xFFFFC400, "dBm", -100f, -30f, true),
    BLE("Bluetooth / BLE", 0xFF448AFF, "dBm", -100f, -30f, true),
    CELL("เซลลูลาร์ 2G-5G", 0xFFFF9100, "dBm", -130f, -60f, true),
    GNSS("GNSS (C/N0)", 0xFFE040FB, "dB-Hz", 0f, 55f, false),
    AUDIO("เสียง (ไมค์)", 0xFFFF4081, "dBFS", -100f, 0f, false),
    MAG("สนามแม่เหล็ก", 0xFF9E9E9E, "µT", 0f, 150f, false);

    fun norm(v: Float): Float =
        if (v.isNaN()) 0f else ((v - minV) / (maxV - minV)).coerceIn(0f, 1f)
}

enum class Kind { NORMAL, SUSPECT, DRONE }

/** สัญญาณหนึ่งตัวที่ตรวจพบ */
data class Sig(
    val id: String,
    val band: Band,
    val name: String,
    val freqMHz: Double?,
    val level: Float,
    val kind: Kind = Kind.NORMAL,
    val detail: String = "",
    val bwMHz: Int = 0,
    val seen: Long = System.currentTimeMillis(),
    val cat: String = "",
    val vendor: String? = null,
    val randomMac: Boolean = false,
    val security: String? = null,
    val tracker: Boolean = false,
    val firstSeen: Long = seen,
    val hits: Int = 1,
    val maxLevel: Float = level,
)

/** ข้อมูลโดรนจาก Remote ID (ASTM F3411 / ASD-STAN) */
data class Drone(
    val key: String,
    var source: String,
    var uasId: String? = null,
    var uaType: Int? = null,
    var lat: Double? = null,
    var lon: Double? = null,
    var altM: Float? = null,
    var heightM: Float? = null,
    var speed: Float? = null,
    var heading: Int? = null,
    var opLat: Double? = null,
    var opLon: Double? = null,
    var operatorId: String? = null,
    var selfId: String? = null,
    var rssi: Int = 0,
    var seen: Long = 0,
)

data class Sat(
    val constellation: String,
    val svid: Int,
    val cn0: Float,
    val used: Boolean,
    val freqMHz: Double?,
    val az: Float = 0f,   // ทิศจากเหนือ (องศา) — สำหรับผังดาวเทียม
    val el: Float = 0f,   // มุมเงย (องศา)
)

/** ระดับความรุนแรงของเหตุการณ์ */
enum class Sev(val th: String, val argb: Long) {
    INFO("ข้อมูล", 0xFF42A5F5),
    WARN("เฝ้าระวัง", 0xFFFFA000),
    HIGH("อันตราย", 0xFFFF1744),
}

data class Event(
    val t: Long,
    val sev: Sev,
    val title: String,
    val detail: String,
    val key: String,
)

/** แบ่งระดับ แรง/กลาง/อ่อน */
enum class Strength(val th: String, val argb: Long) {
    STRONG("แรง", 0xFFFF5252),
    MEDIUM("กลาง", 0xFFFFA000),
    WEAK("อ่อน", 0xFF26A69A),
    NONE("-", 0xFF9E9E9E);

    companion object {
        fun of(band: Band, v: Float): Strength {
            if (v.isNaN()) return NONE
            val n = band.norm(v)
            return when {
                n >= 0.6f -> STRONG
                n >= 0.3f -> MEDIUM
                else -> WEAK
            }
        }
    }
}
