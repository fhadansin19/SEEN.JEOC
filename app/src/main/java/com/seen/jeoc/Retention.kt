package com.seen.jeoc

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * V6 — ข้อมูลและความเป็นส่วนตัว (หลัก PDPA: เก็บเท่าที่จำเป็น ลบเมื่อหมดความจำเป็น)
 * ลบไฟล์เก่าอัตโนมัติตามจำนวนวันที่ตั้ง · เก็บรายงานไว้ได้ · ลบบทสนทนาเมื่อจบภารกิจ
 */
object Retention {
    data class Usage(val signals: Long, val audio: Long, val reports: Long, val conv: Long) {
        val total get() = signals + audio + reports + conv
    }

    val usage = MutableStateFlow(Usage(0, 0, 0, 0))
    val lastResult = MutableStateFlow<String?>(null)

    private fun reportsDir(ctx: Context) = IncidentReport.dir(ctx)
    private fun audioDir(ctx: Context) = Recorder.dir(ctx)

    private fun size(f: File?): Long = when {
        f == null || !f.exists() -> 0
        f.isFile -> f.length()
        else -> f.listFiles()?.sumOf { size(it) } ?: 0
    }

    /** ไฟล์ข้อมูลอื่นของแอป (ข้อมูลสัญญาณ/แผนที่/ตัวอย่างเสียงที่จับไว้) ไม่รวมรายงานและไฟล์เสียง */
    private fun dataFiles(ctx: Context): List<File> {
        val skip = setOf(reportsDir(ctx).absolutePath, audioDir(ctx).absolutePath)
        val roots = listOfNotNull(ctx.getExternalFilesDir(null), ctx.filesDir)
        val out = mutableListOf<File>()
        fun walk(f: File) {
            if (f.absolutePath in skip) return
            if (f.isDirectory) f.listFiles()?.forEach { walk(it) } else out += f
        }
        roots.forEach { r -> r.listFiles()?.forEach { walk(it) } }
        // ชุดภาษา ML Kit (แปลออฟไลน์) และแผนที่แคช osmdroid ไม่ใช่ข้อมูลส่วนบุคคล — ไม่ลบ
        return out.filter { f -> listOf("osmdroid", "mlkit", "com.google", "datastore", "profileinstaller").none { f.absolutePath.contains(it, true) } && !f.name.endsWith(".sqlite") }
    }

    fun refresh(ctx: Context) {
        val convBytes = Conv.lines.value.sumOf { (it.text.length + (it.translated?.length ?: 0)) * 3L } +
            Speech.lines.value.sumOf { (it.text.length + (it.translated?.length ?: 0)) * 3L }
        usage.value = Usage(
            signals = dataFiles(ctx).sumOf { it.length() } + Hub.seenEver.value.size * 200L,
            audio = size(audioDir(ctx)),
            reports = size(reportsDir(ctx)),
            conv = convBytes,
        )
    }

    /** จำนวนไฟล์ที่จะถูกลบในรอบถัดไป */
    fun pending(ctx: Context): Int {
        val days = Prefs.retentionDays
        if (days <= 0) return 0
        val cut = System.currentTimeMillis() - days * 86_400_000L
        return candidates(ctx).count { it.lastModified() < cut }
    }

    private fun candidates(ctx: Context): List<File> =
        dataFiles(ctx) + (audioDir(ctx).listFiles()?.toList().orEmpty()) +
            (if (Prefs.keepReports) emptyList() else reportsDir(ctx).listFiles()?.toList().orEmpty())

    /** ลบไฟล์ที่เก่ากว่าจำนวนวันที่ตั้ง — เรียกตอนเปิดแอปและวันละครั้ง */
    fun cleanup(ctx: Context, force: Boolean = false): Int {
        val days = Prefs.retentionDays
        val now = System.currentTimeMillis()
        if (days <= 0) return 0
        if (!force && now - Prefs.lastCleanup < 86_400_000L) return 0
        val cut = now - days * 86_400_000L
        var n = 0
        candidates(ctx).filter { it.isFile && it.lastModified() < cut }.forEach { if (it.delete()) n++ }
        Prefs.lastCleanup = now
        if (n > 0) Hub.addEvent(Sev.INFO, "ลบข้อมูลเก่าอัตโนมัติ", "$n ไฟล์ (เก่ากว่า $days วัน)")
        Recorder.refresh(ctx)
        refresh(ctx)
        return n
    }

    /** เมื่อหยุดภารกิจ: ลบบทสนทนาแปลภาษาถ้าตั้งไว้ */
    fun onMissionEnd() {
        if (Prefs.wipeConvOnEnd) { Conv.clear(); Speech.clear() }
    }

    /** รวมรายงาน + ไฟล์เสียงเป็นไฟล์ zip เพื่อส่งออกก่อนลบ */
    fun exportZip(ctx: Context): File {
        val f = File(ctx.cacheDir, "SEEN_JEOC_export_${java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(System.currentTimeMillis())}.zip")
        ZipOutputStream(f.outputStream().buffered()).use { z ->
            fun add(dir: File, prefix: String) {
                dir.listFiles()?.filter { it.isFile }?.forEach { x ->
                    z.putNextEntry(ZipEntry("$prefix/${x.name}")); x.inputStream().use { it.copyTo(z) }; z.closeEntry()
                }
            }
            add(reportsDir(ctx), "reports"); add(audioDir(ctx), "audio")
            val ev = Hub.events.value.sortedBy { it.t }.joinToString("\n") { "${Analyzer.time(it.t)}\t${it.sev.th}\t${it.title}\t${it.detail}" }
            z.putNextEntry(ZipEntry("events.txt")); z.write(("﻿" + ev).toByteArray()); z.closeEntry()
        }
        return f
    }

    /** ลบข้อมูลทั้งหมดของภารกิจในเครื่อง (ไม่ลบการตั้งค่า/ทะเบียนคลื่นฝ่ายเดียวกัน) */
    fun wipeAll(ctx: Context) {
        (dataFiles(ctx) + audioDir(ctx).listFiles().orEmpty() + reportsDir(ctx).listFiles().orEmpty()).forEach { it.delete() }
        ctx.cacheDir.listFiles()?.filter { it.name.startsWith("SEEN_JEOC_") }?.forEach { it.delete() }
        Conv.clear(); Speech.clear()
        Hub.clear()
        Findings.forgetSeen()
        Recorder.refresh(ctx)
        refresh(ctx)
        Hub.addEvent(Sev.INFO, "ลบข้อมูลทั้งหมดแล้ว", "")
    }

    fun fmt(b: Long): String = when {
        b >= 1_000_000_000 -> "%.1f GB".format(b / 1e9)
        b >= 1_000_000 -> "%.0f MB".format(b / 1e6)
        b >= 1_000 -> "%.0f KB".format(b / 1e3)
        else -> "$b B"
    }
}
