package com.seen.jeoc.scan

import com.seen.jeoc.Kind
import com.seen.jeoc.Prefs

/** ฐานข้อมูลอย่างง่ายสำหรับจัดประเภทสัญญาณว่าเข้าข่ายโดรนหรือไม่ (แก้ไข/เพิ่มได้) */
object DroneDb {
    // ชื่อ SSID / ชื่อ BLE ที่มักเป็นโดรนหรือรีโมตที่ใช้ Wi-Fi
    private val dronePatterns = listOf(
        "TELLO", "RMTT", "DJI", "MAVIC", "PHANTOM", "INSPIRE", "AVATA",
        "PARROT", "BEBOP", "ANAFI", "DISCO", "SKYCONTROLLER", "SKYDIO", "AUTEL", "EVO_",
        "YUNEEC", "TYPHOON", "HUBSAN", "SYMA", "EACHINE", "SJRC", "POTENSIC", "SNAPTAIN",
        "HOLY STONE", "HOLYSTONE", "JJRC", "MJX", "WIFI_UAV", "WIFI-UAV", "WIFIUAV", "UAV",
        "DRONE", "FPV", "E58", "E88", "4DRC", "RUKO", "FIMI", "XIAOMI_FIMI", "ZINO", "HOVERAIR",
    )
    // อุปกรณ์ถ่ายภาพของ DJI ที่ไม่ใช่โดรน (กิมบอล กล้อง ไมค์) — ตรวจก่อนคำว่า "DJI"
    // บทเรียนจากเหตุการณ์สกลนคร: "DJI RS5" เป็นกิมบอลกล้อง ไม่ใช่รีโมต/โดรน
    private val accessoryPatterns = listOf(
        "DJI RS" to "กิมบอล DJI RS", "DJI-RS" to "กิมบอล DJI RS", "RONIN" to "กิมบอล DJI Ronin",
        "OSMO" to "กล้อง/กิมบอล DJI Osmo", "POCKET" to "กล้อง DJI Pocket", "DJI ACTION" to "กล้อง DJI Action",
        "DJI MIC" to "ไมค์ DJI Mic", "DJI-MIC" to "ไมค์ DJI Mic", "DJI SDR" to "ระบบส่งภาพ DJI SDR",
    )
    private val suspectPatterns = listOf("RC_", "RC-", "GIMBAL", "CAMERA-", "GOPRO", "HDZERO", "WALKSNAIL")

    // อุปกรณ์มือถือ/ส่วนตัว — กันไม่ให้ชื่อรุ่นมือถือ (เช่น TECNO SPARK) ถูกจัดเป็นโดรนผิด
    private val phonePatterns = listOf(
        "TECNO", "INFINIX", "ITEL", "SAMSUNG", "GALAXY", "REDMI", "POCO", "OPPO", "VIVO",
        "REALME", "HUAWEI", "HONOR", "IPHONE", "IPAD", "PIXEL", "NOKIA", "MOTOROLA",
        "ONEPLUS", "MACBOOK", "AIRPODS", "AIRPOD", "GALAXY BUDS", "MI BAND", "MIBAND",
        "WIKO", "LAVA", "CAMON", "SPARK 30", "SPARK 20", "SPARK 10", "SPARK GO", "SPARK PLUS",
    )

    /** ชื่อนี้เข้าข่ายมือถือ/อุปกรณ์ส่วนตัว (ไม่ใช่โดรน) หรือไม่ */
    fun isPhone(name: String?): Boolean {
        val up = name?.uppercase().orEmpty()
        return phonePatterns.any { up.contains(it) }
    }

    // OUI (3 ไบต์แรกของ MAC) ของผู้ผลิตโดรน
    private val droneOui = mapOf(
        "60:60:1F" to "DJI", "34:D2:62" to "DJI", "48:1C:B9" to "DJI", "E4:7A:2C" to "DJI",
        "58:B8:58" to "DJI", "04:A8:5A" to "DJI", "9C:5A:8A" to "DJI",
        "90:03:B7" to "Parrot", "A0:14:3D" to "Parrot", "00:12:1C" to "Parrot",
        "00:26:7E" to "Parrot", "90:3A:E6" to "Parrot",
        "38:1D:14" to "Skydio", "EC:5B:CD" to "Autel",
    )

    fun ouiVendor(mac: String): String? = droneOui[mac.uppercase().take(8)]

    fun classify(name: String?, mac: String): Pair<Kind, String?> {
        val up = name?.uppercase().orEmpty()
        val macU = mac.uppercase()
        // V7.9 คลังลายเซ็น (ผู้ใช้) — รายการ "ไม่ใช่โดรน" มาก่อนสุด เพื่อยกเว้นได้
        Prefs.sigNotDroneList().firstOrNull { it.isNotBlank() && up.contains(it) }?.let { return Kind.NORMAL to "ยกเว้น (คลังลายเซ็น): $it" }
        accessoryPatterns.firstOrNull { up.contains(it.first) }?.let {
            return Kind.NORMAL to "อุปกรณ์เสริม: ${it.second} (ไม่ใช่โดรน)"
        }
        // Remote ID ผ่าน Wi-Fi: DJI และโดรนมาตรฐานออกอากาศเป็นเครือข่ายชื่อ "RID-<ซีเรียล 20 หลัก>"
        if (up.startsWith("RID-") || up.startsWith("RID_")) return Kind.DRONE to "Remote ID (Wi-Fi): ชื่อ $name"
        ouiVendor(mac)?.let { return Kind.DRONE to "OUI: $it" }
        // V7.9 OUI ที่ผู้ใช้เพิ่มเอง
        Prefs.sigDroneOuiList().firstOrNull { it.isNotBlank() && macU.startsWith(it) }?.let { return Kind.DRONE to "OUI (คลังลายเซ็น): $it" }
        // มือถือ/อุปกรณ์ส่วนตัว — จัดเป็นปกติ กันการจำแนกเป็นโดรนผิด (เช่น "TECNO SPARK 30C")
        phonePatterns.firstOrNull { up.contains(it) }?.let { return Kind.NORMAL to "อุปกรณ์มือถือ/ส่วนตัว (ไม่ใช่โดรน): $it" }
        dronePatterns.firstOrNull { up.contains(it) }?.let { return Kind.DRONE to "ชื่อตรง: $it" }
        // V7.9 ชื่อโดรนที่ผู้ใช้เพิ่มเอง
        Prefs.sigDroneNameList().firstOrNull { it.isNotBlank() && up.contains(it) }?.let { return Kind.DRONE to "ชื่อ (คลังลายเซ็น): $it" }
        suspectPatterns.firstOrNull { up.contains(it) }?.let { return Kind.SUSPECT to "ชื่อคล้าย: $it" }
        return Kind.NORMAL to null
    }

    fun isAccessory(name: String?): Boolean {
        val up = name?.uppercase().orEmpty()
        return accessoryPatterns.any { up.contains(it.first) }
    }
}
