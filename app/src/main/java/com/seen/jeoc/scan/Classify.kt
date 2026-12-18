package com.seen.jeoc.scan

import android.bluetooth.le.ScanRecord
import android.os.ParcelUuid

/** จัดประเภทอุปกรณ์จากชื่อ / MAC / ข้อมูลโฆษณา BLE */
object Classify {

    /** MAC แบบสุ่ม (locally administered) — มือถือรุ่นใหม่ใช้เพื่อความเป็นส่วนตัว */
    fun isRandomMac(mac: String): Boolean {
        val c = mac.getOrNull(1)?.uppercaseChar() ?: return false
        return c in "26AE"
    }

    fun wifiSecurity(caps: String?): String {
        val c = caps.orEmpty().uppercase()
        val eap = c.contains("EAP")
        val sae = c.contains("SAE")
        val psk = c.contains("PSK")
        return when {
            c.contains("OWE") -> "OWE"
            eap && sae -> "WPA3-Enterprise"
            eap -> "WPA2-Enterprise"
            sae && psk -> "WPA2/WPA3"
            sae || c.contains("WPA3") -> "WPA3"
            c.contains("RSN") || c.contains("WPA2") -> "WPA2"
            c.contains("WPA") -> "WPA"
            c.contains("WEP") -> "WEP"
            else -> "เปิด"
        }
    }

    /** ธง WPS จากสตริง capabilities (เปิด WPS = ความเสี่ยงเพิ่ม) */
    fun wifiWps(caps: String?): Boolean = caps.orEmpty().uppercase().contains("WPS")

    /** ระดับความเสี่ยงของชนิดการเข้ารหัส: 0 ดี · 1 พอใช้ · 2 อ่อน */
    fun securityRisk(sec: String?): Int = when (sec) {
        "WPA3", "WPA3-Enterprise", "WPA2-Enterprise", "WPA2/WPA3", "OWE" -> if (sec == "OWE") 1 else 0
        "WPA2" -> 1
        else -> 2 // WPA, WEP, เปิด, ไม่ทราบ
    }

    private val phoneHotspot = Regex(
        "IPHONE|GALAXY|OPPO|VIVO|REDMI|XIAOMI|POCO|REALME|HUAWEI|HONOR|PIXEL|NOKIA|INFINIX|TECNO|ONEPLUS|ANDROIDAP|ANDROID_|S2\\d ULTRA|RENO|MOTO",
    )
    private val camera = Regex("HIK|DAHUA|IPC|CAM|EZVIZ|IMOU|V380|TAPO|YI_|DVR|NVR|WYZE")

    fun wifiCategory(ssid: String, hidden: Boolean): String {
        val u = ssid.uppercase()
        return when {
            hidden -> "ซ่อนชื่อ"
            u.startsWith("DIRECT-") -> "Wi-Fi Direct (ปริ้นเตอร์/ทีวี)"
            phoneHotspot.containsMatchIn(u) -> "ฮอตสปอตมือถือ"
            camera.containsMatchIn(u) -> "กล้อง/IoT"
            else -> "จุดกระจาย Wi-Fi"
        }
    }

    private val companies = mapOf(
        0x004C to "Apple", 0x0006 to "Microsoft", 0x0075 to "Samsung", 0x00E0 to "Google",
        0x0087 to "Garmin", 0x0157 to "Huami/Amazfit", 0x038F to "Xiaomi", 0x027D to "Huawei",
        0x0059 to "Nordic", 0x02E5 to "Espressif", 0x0499 to "Ruuvi", 0x0171 to "Amazon",
        0x0131 to "Cypress", 0x000D to "Texas Instruments", 0x0822 to "Adafruit", 0x0310 to "SGL",
        0x0001 to "Nokia", 0x00D2 to "Abbott", 0x0065 to "HP", 0x05A7 to "Sonos", 0x0002 to "Intel",
    )

    data class BleInfo(val vendor: String?, val cat: String, val tracker: Boolean)

    fun ble(rec: ScanRecord?): BleInfo {
        if (rec == null) return BleInfo(null, "BLE", false)
        val uuids = buildList<String> {
            rec.serviceUuids?.forEach { add(short(it)) }
            rec.serviceData?.keys?.forEach { add(short(it)) }
        }
        when {
            uuids.any { it == "FEED" || it == "FEEC" } -> return BleInfo("Tile", "อุปกรณ์ติดตาม (Tile)", true)
            uuids.any { it == "FD5A" } -> return BleInfo("Samsung", "อุปกรณ์ติดตาม (SmartTag)", true)
            uuids.any { it == "FE33" } -> return BleInfo("Chipolo", "อุปกรณ์ติดตาม (Chipolo)", true)
        }
        val md = rec.manufacturerSpecificData
        var vendor: String? = null
        var cat = "BLE"
        var tracker = false
        if (md != null && md.size() > 0) {
            val id = md.keyAt(0)
            val data = md.valueAt(0)
            vendor = companies[id] ?: "ผู้ผลิต 0x%04X".format(id)
            if (id == 0x004C && data != null && data.isNotEmpty()) {
                when (data[0].toInt() and 0xFF) {
                    0x12 -> { cat = "Apple Find My (AirTag/อุปกรณ์ที่ถูกตามหา)"; tracker = true }
                    0x07 -> cat = "หูฟัง Apple"
                    0x10 -> cat = "อุปกรณ์ Apple (iPhone/iPad/Mac)"
                    0x02 -> cat = "iBeacon"
                    0x09 -> cat = "Apple AirPlay"
                    else -> cat = "อุปกรณ์ Apple"
                }
            } else if (id == 0x0006) cat = "อุปกรณ์ Windows"
            else if (id == 0x0075) cat = "อุปกรณ์ Samsung"
            else cat = "อุปกรณ์ $vendor"
        }
        when {
            uuids.any { it == "FE2C" } -> cat = "อุปกรณ์ Google Fast Pair"
            uuids.any { it == "180D" } -> cat = "อุปกรณ์สุขภาพ (ชีพจร)"
            uuids.any { it == "FEAA" } -> cat = "Eddystone Beacon"
            uuids.any { it == "FFFA" } -> cat = "Remote ID โดรน"
        }
        return BleInfo(vendor, cat, tracker)
    }

    private fun short(u: ParcelUuid): String = u.toString().substring(4, 8).uppercase()
}
