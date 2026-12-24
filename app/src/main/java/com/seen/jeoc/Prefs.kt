package com.seen.jeoc

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/** การตั้งค่าที่บันทึกไว้ในเครื่อง */
object Prefs {
    private var sp: SharedPreferences? = null

    /** 0 = ตามระบบ, 1 = สว่าง, 2 = มืด (ใช้ร่วมกับ skin) */
    val theme = MutableStateFlow(2)

    /** ชุดสี V8 Tactical: 0 = Dark HUD, 1 = Tactical OD, 2 = Carbon, 3 = NVG Night, 4 = สว่าง */
    val skin = MutableStateFlow(0)

    fun init(ctx: Context) {
        if (sp != null) return
        sp = ctx.applicationContext.getSharedPreferences("seen_jeoc", Context.MODE_PRIVATE)
        theme.value = int("theme", 2)
        skin.value = int("skin", 0)
    }

    private fun str(k: String, d: String) = sp?.getString(k, d) ?: d
    private fun int(k: String, d: Int) = sp?.getInt(k, d) ?: d
    private fun bool(k: String, d: Boolean) = sp?.getBoolean(k, d) ?: d
    private fun put(k: String, v: Any) {
        val e = sp?.edit() ?: return
        when (v) {
            is String -> e.putString(k, v)
            is Int -> e.putInt(k, v)
            is Boolean -> e.putBoolean(k, v)
        }
        e.apply()
    }

    fun setTheme(v: Int) { theme.value = v; put("theme", v) }
    fun setSkin(v: Int) { skin.value = v; put("skin", v) }

    var aiKey: String get() = str("aiKey", ""); set(v) = put("aiKey", v.trim())
    var aiModel: String get() = str("aiModel", "claude-sonnet-5-5"); set(v) = put("aiModel", v.trim())
    /** Google Cloud Translation API key — ใช้แปลภาษาที่ ML Kit ไม่รองรับ (เขมร/ลาว/พม่า) */
    var gtKey: String get() = str("gtKey", ""); set(v) = put("gtKey", v.trim())
    var newSigDbm: Int get() = int("newSigDbm", -70); set(v) = put("newSigDbm", v)
    var trackerMin: Int get() = int("trackerMin", 10); set(v) = put("trackerMin", v)
    var alertSound: Boolean get() = bool("alertSound", true); set(v) = put("alertSound", v)
    var alertVibrate: Boolean get() = bool("alertVibrate", true); set(v) = put("alertVibrate", v)
    var keepScreenOn: Boolean get() = bool("keepScreenOn", true); set(v) = put("keepScreenOn", v)
    var sdrHost: String get() = str("sdrHost", "127.0.0.1"); set(v) = put("sdrHost", v.trim())
    var sdrPort: Int get() = int("sdrPort", 14423); set(v) = put("sdrPort", v)
    var speechSrc: String get() = str("speechSrc", "th-TH"); set(v) = put("speechSrc", v)
    var registry: Set<String>
        get() = sp?.getStringSet("registry", emptySet())?.toSet() ?: emptySet()
        set(v) { sp?.edit()?.putStringSet("registry", v)?.apply() }
    var zones: Set<String>
        get() = sp?.getStringSet("zones", emptySet())?.toSet() ?: emptySet()
        set(v) { sp?.edit()?.putStringSet("zones", v)?.apply() }
    var watch: Set<String>
        get() = sp?.getStringSet("watch", emptySet())?.toSet() ?: emptySet()
        set(v) { sp?.edit()?.putStringSet("watch", v)?.apply() }
    var registryMode: Boolean get() = bool("registryMode", false); set(v) = put("registryMode", v)
    /** 0 = ตามธีม, 1 = มาตรฐาน, 2 = กลางคืน, 3 = ยุทธวิธี (โทนอำพัน) */
    var mapStyle: Int get() = int("mapStyle", 3); set(v) = put("mapStyle", v)
    var mapSweep: Boolean get() = bool("mapSweep", true); set(v) = put("mapSweep", v)
    /** เฝ้าฟังย่าน ADS-B/รีโมตผ่าน SDR (หมุนจูนเนอร์เอง — ค่าเริ่มต้นปิด) */
    var rfWatch: Boolean get() = bool("rfWatch", false); set(v) = put("rfWatch", v)

    /** ส่งเป้าขึ้น ATAK/TAK ด้วย CoT (ข้อมูลเครือข่าย · opt-in · เครือข่ายหน่วยเท่านั้น) */
    var cotEnabled: Boolean get() = bool("cotEnabled", false); set(v) = put("cotEnabled", v)
    var cotHost: String get() = str("cotHost", "239.2.3.1"); set(v) = put("cotHost", v.trim())
    var cotPort: Int get() = int("cotPort", 6969); set(v) = put("cotPort", v)

    /** อ่านการแจ้งเตือนออกเสียง (TTS) เมื่อพบระดับเตือน/เฝ้าระวัง */
    var ttsAlerts: Boolean get() = bool("ttsAlerts", false); set(v) = put("ttsAlerts", v)
    /** โหมดประหยัดพลังงาน/ลดความร้อน — ลดจังหวะสแกน */
    var powerSave: Boolean get() = bool("powerSave", false); set(v) = put("powerSave", v)
    /** PIN ล็อกแอป (ว่าง = ปิด) เก็บเป็นแฮช */
    var pinLock: String get() = str("pinLock", ""); set(v) = put("pinLock", v)

    /** เกณฑ์ตรวจการแจม/กวน: ครอบคลุม (%) ขั้นต่ำ และ span (dB) สูงสุดที่ถือว่า "ยกทั้งแถบ" */
    var jamOcc: Int get() = int("jamOcc", 50); set(v) = put("jamOcc", v.coerceIn(20, 90))
    var jamSpan: Int get() = int("jamSpan", 20); set(v) = put("jamSpan", v.coerceIn(8, 40))
    /** อากาศยาน: 0 = ออนไลน์, 1 = เครื่องรับในหน่วย, 2 = ปิด */
    var airSource: Int get() = int("airSource", 0); set(v) = put("airSource", v)
    var airLocalUrl: String get() = str("airLocalUrl", "http://192.168.1.50:8080/data/aircraft.json"); set(v) = put("airLocalUrl", v.trim())
    var airRadiusNm: Int get() = int("airRadiusNm", 40); set(v) = put("airRadiusNm", v)
    var mission: String get() = str("mission", "ภารกิจ-01"); set(v) = put("mission", v.trim())
    var reporter: String get() = str("reporter", ""); set(v) = put("reporter", v.trim())
    var place: String get() = str("place", ""); set(v) = put("place", v.trim())
    var phraseLang: String get() = str("phraseLang", "km"); set(v) = put("phraseLang", v)
    var speechDst: String get() = str("speechDst", "en"); set(v) = put("speechDst", v)

    // ---- V6: ข้อมูลและความเป็นส่วนตัว / รายงาน ----
    /** ลบข้อมูลเก่าอัตโนมัติ (วัน) — 0 = ไม่ลบ */
    var retentionDays: Int get() = int("retentionDays", 30); set(v) = put("retentionDays", v)
    var keepReports: Boolean get() = bool("keepReports", true); set(v) = put("keepReports", v)
    var wipeConvOnEnd: Boolean get() = bool("wipeConvOnEnd", true); set(v) = put("wipeConvOnEnd", v)
    var maskMacAtSave: Boolean get() = bool("maskMacAtSave", true); set(v) = put("maskMacAtSave", v)
    var lastCleanup: Long get() = sp?.getLong("lastCleanup", 0L) ?: 0L; set(v) { sp?.edit()?.putLong("lastCleanup", v)?.apply() }
    var unit: String get() = str("unit", ""); set(v) = put("unit", v.trim())
    /** ชั้นความลับบนหัวรายงาน — ว่าง = ไม่ระบุ */
    var classification: String get() = str("classification", ""); set(v) = put("classification", v)
    var talkLang: String get() = str("talkLang", "km-KH"); set(v) = put("talkLang", v)

    // ---- V6.1 ----
    /** ผู้ใช้ยืนยันว่าอยู่บนยานพาหนะ (เสียงเครื่องยนต์ไม่นับเป็นโดรน) */
    var onVehicle: Boolean get() = bool("onVehicle", false); set(v) = put("onVehicle", v)
    /** จำนวนครั้งที่ผู้ใช้กด "แจ้งผิด" (ใช้ปรับเกณฑ์) */
    var falseCount: Int get() = int("falseCount", 0); set(v) = put("falseCount", v)
    /** สมุดจดจำอุปกรณ์ที่เคยตามมา: "id|เวลา|ป้าย" คั่นด้วย \n (สูงสุด 100) */
    var followMem: String get() = str("followMem", ""); set(v) = put("followMem", v)
    /** V6.2 สมุดจำอุปกรณ์ลักษณะโดรนที่เคยพบ: "id|first|last|lat|lon|label" ต่อบรรทัด (สูงสุด 200 · ลบเกิน 30 วัน) */
    var droneSeen: String get() = str("droneSeen", ""); set(v) = put("droneSeen", v)
    /** ใส่ MAC ของอุปกรณ์บุคคลทั่วไปในรายงาน (ค่าเริ่มต้นปิด — เฉพาะเป้าหมาย/ต้องสงสัย) */
    var bystanderMac: Boolean get() = bool("bystanderMac", false); set(v) = put("bystanderMac", v)
    /** V6.3 กลุ่มคลื่นที่ใส่ในรายงาน (ชื่อ RGroup คั่นด้วย , · ว่าง = ค่าเริ่มต้น) */
    var reportGroups: String get() = str("reportGroups", ""); set(v) = put("reportGroups", v)
    /** V6.3 แนบบรรทัดสรุปตามกลุ่มในรายงานด่วน */
    var quickGroups: Boolean get() = bool("quickGroups", true); set(v) = put("quickGroups", v)
    /** V6.3 เช็กลิสต์ความเสี่ยงอุปกรณ์ของหน่วย (ลำดับข้อที่ผ่าน คั่นด้วย ,) */
    var checklist: String get() = str("checklist", ""); set(v) = put("checklist", v)
    /** V6.4 โหมดพื้นที่: 0 ชุมชน · 1 ที่ตั้งหน่วย · 2 ชายแดน */
    var areaMode: Int get() = int("areaMode", 1); set(v) = put("areaMode", v)
    /** V6.4 เวลาสแกนเป้าหมาย (นาที) */
    var targetMin: Int get() = int("targetMin", 15); set(v) = put("targetMin", v)

    /** V7.6 เวอร์ชันล่าสุดที่ผู้ใช้เห็นหน้า "มีอะไรใหม่" แล้ว (ว่าง = ยังไม่เคยเห็น) */
    var lastWhatsNew: String get() = str("lastWhatsNew", ""); set(v) = put("lastWhatsNew", v.trim())

    // V7.9 คลังลายเซ็นสัญญาณ (ผู้ใช้เพิ่ม/แก้เองได้) — เก็บเป็นข้อความบรรทัดละรายการ
    var sigDroneNames: String get() = str("sigDroneNames", ""); set(v) = put("sigDroneNames", v)
    var sigDroneOuis: String get() = str("sigDroneOuis", ""); set(v) = put("sigDroneOuis", v)
    var sigNotDrone: String get() = str("sigNotDrone", ""); set(v) = put("sigNotDrone", v)
    private fun lines(s: String) = s.split('\n', ',').map { it.trim() }.filter { it.isNotBlank() }
    fun sigDroneNameList() = lines(sigDroneNames).map { it.uppercase() }
    fun sigDroneOuiList() = lines(sigDroneOuis).map { it.uppercase() }
    fun sigNotDroneList() = lines(sigNotDrone).map { it.uppercase() }
}
