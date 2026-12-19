package com.seen.jeoc.plugin

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * ระบบปลั๊กอิน SEEN.JEOC (Grid Hub)
 *
 * แกนกลางของแอปไม่ต้องรู้จักปลั๊กอินแต่ละตัว ปลั๊กอินทุกตัวทำตามสัญญาเดียวกัน:
 * มีป้ายประจำตัว (manifest) · เริ่ม/หยุดตามการสแกน · รายงานสถานะเป็นข้อความ
 *
 * กฎเหล็ก: ปลั๊กอินต้องเป็น "รับสัญญาณอย่างเดียว" (rxOnly = true)
 * ตัวลงทะเบียนจะปฏิเสธปลั๊กอินที่ไม่ประกาศว่ารับอย่างเดียว
 */
enum class PluginKind(val th: String) {
    SENSOR("เซนเซอร์"),
    VIEW("มุมมอง / 3 มิติ"),
    EXPORT("ส่งออกข้อมูล"),
}

data class PluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val kind: PluginKind,
    val desc: String,
    /** ต้องเป็น true เสมอ — ระบบนี้ไม่ส่งคลื่น */
    val rxOnly: Boolean,
    /** แพลตฟอร์มที่ตั้งใจรองรับ (เตรียมย้ายแกนกลางไป Kotlin Multiplatform) */
    val platforms: List<String> = listOf("Android"),
    /** ทำงานอัตโนมัติเมื่อเริ่มสแกน (ปลั๊กอินส่งออก/มุมมองไม่ต้องเริ่ม) */
    val runsWithScan: Boolean = false,
    val experimental: Boolean = true,
)

interface SeenPlugin {
    val manifest: PluginManifest
    val status: StateFlow<String>
    fun start(ctx: Context, scope: CoroutineScope) {}
    fun stop() {}
}

object PluginRegistry {
    private const val PREFS = "seen_plugins"

    private val _all = mutableListOf<SeenPlugin>()
    val all: List<SeenPlugin> get() = _all.toList()
    /** id ของปลั๊กอินที่เปิดใช้ */
    val enabled = MutableStateFlow<Set<String>>(emptySet())
    private val running = mutableSetOf<String>()
    private var inited = false

    @Synchronized
    fun init(ctx: Context) {
        if (inited) return
        inited = true
        register(GnssRawPlugin)
        register(Sky3DPlugin)
        register(CotExportPlugin)
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val def = _all.filter { !it.manifest.experimental }.map { it.manifest.id }.toSet()
        enabled.value = sp.getStringSet("enabled", null)?.toSet() ?: def
    }

    fun register(p: SeenPlugin) {
        // กฎ: ปลั๊กอินที่ไม่ประกาศว่ารับอย่างเดียว จะไม่ถูกลงทะเบียน
        require(p.manifest.rxOnly) { "ปลั๊กอิน ${p.manifest.id} ต้องเป็นแบบรับสัญญาณอย่างเดียว" }
        if (_all.none { it.manifest.id == p.manifest.id }) _all += p
    }

    fun isOn(id: String) = id in enabled.value

    fun setOn(ctx: Context, id: String, on: Boolean) {
        val n = if (on) enabled.value + id else enabled.value - id
        enabled.value = n
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet("enabled", n).apply()
    }

    /** เรียกจาก Controller.start */
    fun startAll(ctx: Context, scope: CoroutineScope) {
        init(ctx)
        _all.filter { it.manifest.runsWithScan && isOn(it.manifest.id) }.forEach { p ->
            runCatching { p.start(ctx, scope); running += p.manifest.id }
        }
    }

    /** เรียกจาก Controller.stop */
    fun stopAll() {
        _all.filter { it.manifest.id in running }.forEach { runCatching { it.stop() } }
        running.clear()
    }
}
