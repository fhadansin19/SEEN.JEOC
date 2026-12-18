package com.seen.jeoc

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/** การตั้งค่าที่บันทึกไว้ในเครื่อง */
object Prefs {
    private var sp: SharedPreferences? = null

    /** 0 = ตามระบบ, 1 = สว่าง, 2 = มืด */
    val theme = MutableStateFlow(2)

    fun init(ctx: Context) {
        if (sp != null) return
        sp = ctx.applicationContext.getSharedPreferences("seen_jeoc", Context.MODE_PRIVATE)
        theme.value = int("theme", 2)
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
    // V6.2 — ข้อมูลผู้รายงานแบบแยกช่อง (เก็บในเครื่องเท่านั้น)
    var rank: String get() = str("rep_rank", ""); set(v) = put("rep_rank", v.trim())
    var firstName: String get() = str("rep_first", ""); set(v) = put("rep_first", v.trim())
    var lastName: String get() = str("rep_last", ""); set(v) = put("rep_last", v.trim())
    var position: String get() = str("rep_pos", ""); set(v) = put("rep_pos", v.trim())
    /** ใส่ตำแหน่งผู้รายงาน (ภาพถ่าย ณ เวลาสร้างรายงาน) ลงหัวรายงาน — ค่าเริ่มต้นเปิด */
    var reportPos: Boolean get() = sp?.getBoolean("rep_pos_on", true) ?: true; set(v) { sp?.edit()?.putBoolean("rep_pos_on", v)?.apply() }
    /** ชื่อเต็มที่ประกอบจากช่องแยก; ถ้ายังไม่กรอกช่องแยก ใช้ช่อง reporter เดิม */
    fun reporterFull(): String = listOf(rank, firstName, lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { reporter }
    fun saveReporter(rank: String, first: String, last: String, position: String) {
        this.rank = rank; this.firstName = first; this.lastName = last; this.position = position
        this.reporter = listOf(rank, first, last).filter { it.isNotBlank() }.joinToString(" ")
    }
    /** V6.2 โหมดสำรวจอาคาร: จุดตรวจและผลจำแนก (ข้อความหลายบรรทัด เก็บในเครื่อง) */
    var surveyCp: String get() = str("survey_cp", ""); set(v) = put("survey_cp", v)
    var surveyCls: String get() = str("survey_cls", ""); set(v) = put("survey_cls", v)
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
    /** ใส่ MAC ของอุปกรณ์บุคคลทั่วไปในรายงาน (ค่าเริ่มต้นปิด — เฉพาะเป้าหมาย/ต้องสงสัย) */
    var bystanderMac: Boolean get() = bool("bystanderMac", false); set(v) = put("bystanderMac", v)
}
