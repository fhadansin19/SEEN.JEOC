package com.seen.jeoc

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * บันทึกปฏิบัติการกันหาย (crash-safe) — เขียนลงไฟล์ทันทีทุกเหตุการณ์
 * รูปแบบไฟล์: ไฟล์ละวัน oplog/op-YYYYMMDD.jsonl
 * แต่ละบรรทัด (คั่น |): t | kind | level | title | detail | lat | lon | h=<hash>
 * hash = SHA-256(prevHash + บรรทัด) ตัด 8 ตัว → ล็อกต่อเนื่อง ตรวจการถูกแก้ไขได้
 *
 * ใช้สำหรับ "เล่นย้อน" (replay) ไทม์ไลน์ + เป็นหลักฐานว่าพบอะไรเมื่อไหร่
 * receive-only: บันทึกเฉพาะสิ่งที่ตรวจพบ ไม่ส่งข้อมูลออก
 */
object OpLog {
    data class Entry(
        val t: Long, val kind: String, val level: String, val title: String,
        val detail: String, val lat: Double?, val lon: Double?,
    )

    private var dir: File? = null
    private var file: File? = null
    private var prevHash = "00000000"
    private var lastSnap = 0L
    private var seenIds = mutableMapOf<String, Int>()   // id -> level rank ล่าสุด (จับการยกระดับ)
    private val fmtDay = SimpleDateFormat("yyyyMMdd", Locale.US)

    /** รายการที่โหลดไว้ให้หน้า replay (ใหม่สุดท้ายรายการ) */
    val entries = MutableStateFlow<List<Entry>>(emptyList())
    val enabled = MutableStateFlow(true)

    fun init(ctx: Context) {
        if (dir != null) return
        val d = File(ctx.applicationContext.filesDir, "oplog").apply { mkdirs() }
        dir = d
        rollFile()
        reload()
    }

    private fun rollFile() {
        val d = dir ?: return
        val f = File(d, "op-${fmtDay.format(System.currentTimeMillis())}.jsonl")
        if (f != file) {
            file = f
            // ต่อ hash chain จากบรรทัดสุดท้ายของไฟล์วันนี้ (ถ้ามี)
            prevHash = runCatching {
                f.takeIf { it.exists() }?.readLines()?.lastOrNull()
                    ?.substringAfterLast("h=", "")?.ifBlank { "00000000" } ?: "00000000"
            }.getOrDefault("00000000")
        }
    }

    private fun esc(s: String) = s.replace('|', '/').replace('\n', ' ').take(200)

    @Synchronized
    private fun append(kind: String, level: String, title: String, detail: String, lat: Double?, lon: Double?) {
        if (!enabled.value) return
        rollFile()
        val f = file ?: return
        val t = System.currentTimeMillis()
        val body = "$t|$kind|$level|${esc(title)}|${esc(detail)}|${lat?.let { "%.6f".format(it) } ?: ""}|${lon?.let { "%.6f".format(it) } ?: ""}"
        val h = sha8(prevHash + body)
        val line = "$body|h=$h\n"
        runCatching {
            java.io.FileOutputStream(f, true).use { os ->
                os.write(line.toByteArray()); os.flush(); os.fd.sync()   // flush + fsync = กันหายเมื่อแอปดับกะทันหัน
            }
            prevHash = h
            entries.value = (entries.value + Entry(t, kind, level, title, detail, lat, lon)).takeLast(2000)
        }
    }

    private fun sha8(s: String): String {
        val b = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        return b.take(4).joinToString("") { "%02x".format(it) }
    }

    /** เริ่ม/จบรอบปฏิบัติการ */
    fun session(start: Boolean) = append(if (start) "session" else "stop", "INFO", if (start) "เริ่มสแกน" else "หยุดสแกน", "", GeoStore.me.value?.lat, GeoStore.me.value?.lon)

    /** เรียกจาก Findings.update() — บันทึกรายการใหม่/ยกระดับ + สแน็ปช็อตเป็นระยะ */
    fun onUpdate(findings: List<Finding>, area: Level, now: Long) {
        if (!enabled.value || dir == null) return
        for (f in findings) {
            if (f.level == Level.INFO) continue
            val prev = seenIds[f.id]
            if (prev == null) {
                append("detect", f.level.name, f.title, "${f.sub}${f.range?.let { " · $it" } ?: ""}${f.bearing?.let { " · ทิศ ${it.toInt()}°" } ?: ""}", f.lat, f.lon)
            } else if (f.level.rank > prev) {
                append("escalate", f.level.name, f.title, "ยกระดับเป็น ${f.level.th}", f.lat, f.lon)
            }
            seenIds[f.id] = f.level.rank
        }
        // สแน็ปช็อตทุก 15 วิ (สรุปจำนวนที่กำลังพบ)
        if (now - lastSnap > 15_000L) {
            lastSnap = now
            val act = findings.filter { it.level != Level.INFO }
            if (act.isNotEmpty() || area != Level.INFO) {
                val byType = act.groupingBy { it.type }.eachCount()
                val txt = byType.entries.joinToString(" · ") { "${ftName(it.key)} ${it.value}" }
                append("snapshot", area.name, "ภาพรวม", txt.ifBlank { "ไม่มีรายการเฝ้าระวัง" }, GeoStore.me.value?.lat, GeoStore.me.value?.lon)
            }
        }
    }

    private fun ftName(t: FType) = when (t) {
        FType.DRONE -> "โดรน"; FType.INTERFERENCE -> "กวน"; FType.GNSS -> "GNSS"
        FType.TRACKER -> "ติดตาม"; FType.EAVESDROP -> "ดักฟัง"; FType.AIRCRAFT -> "อากาศยาน"; FType.NEWSIG -> "ใหม่"
    }

    /** โหลดไฟล์วันนี้เข้า entries (สำหรับหน้า replay) */
    fun reload() {
        val f = file ?: return
        val list = runCatching {
            f.takeIf { it.exists() }?.readLines()?.mapNotNull { parse(it) } ?: emptyList()
        }.getOrDefault(emptyList())
        entries.value = list.takeLast(2000)
    }

    /** รายการไฟล์บันทึกทั้งหมด (ใหม่สุดก่อน) */
    fun files(): List<File> = dir?.listFiles { f -> f.name.startsWith("op-") }?.sortedByDescending { it.name } ?: emptyList()

    fun loadFile(f: File) {
        entries.value = runCatching { f.readLines().mapNotNull { parse(it) } }.getOrDefault(emptyList()).takeLast(2000)
    }

    private fun parse(line: String): Entry? {
        val p = line.substringBeforeLast("|h=").split('|')
        if (p.size < 7) return null
        return runCatching {
            Entry(p[0].toLong(), p[1], p[2], p[3], p[4], p[5].toDoubleOrNull(), p[6].toDoubleOrNull())
        }.getOrNull()
    }

    /** ตรวจความต่อเนื่องของ hash chain (ไฟล์ถูกแก้ไขหรือไม่) */
    fun verify(f: File): Boolean = runCatching {
        var h = "00000000"
        for (line in f.readLines()) {
            val body = line.substringBeforeLast("|h=")
            val stored = line.substringAfterLast("h=", "")
            h = sha8(h + body)
            if (h != stored) return false
        }
        true
    }.getOrDefault(false)
}
