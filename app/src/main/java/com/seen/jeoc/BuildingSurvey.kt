package com.seen.jeoc

import com.seen.jeoc.scan.ApGroup
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * V6.2 — โหมดสำรวจอาคาร (รับสัญญาณอย่างเดียว)
 * จุดตรวจ = ตำแหน่งที่ยืนวัด 30 วินาที → ค่าเฉลี่ย dBm ของแต่ละกลุ่ม AP ณ จุดนั้น
 * ผลจำแนกผูกกับกลุ่ม AP (apKey) และเก็บในเครื่องเท่านั้น
 */
object BuildingSurvey {
    const val SAMPLE_SECONDS = 30

    val CATS = listOf("AP ของหน่วย/อาคาร", "AP ภายนอกอาคาร", "อุปกรณ์เครือข่ายไม่ทราบเจ้าของ", "กล้อง/IoT", "ต้องตรวจเพิ่ม", "เฝ้าระวัง")

    data class Checkpoint(val name: String, val t: Long, val dbm: Map<String, Float>)
    data class Cls(val key: String, val cat: String, val owner: String, val note: String)

    val checkpoints = MutableStateFlow<List<Checkpoint>>(emptyList())
    val classes = MutableStateFlow<Map<String, Cls>>(emptyMap())
    /** ผลสแกนกลุ่ม AP ล่าสุด (อัปเดตโดยหน้าจอตอนวัด) */
    val liveGroups = MutableStateFlow<List<ApGroup.Group>>(emptyList())

    // ชื่อกลุ่มที่อ่านง่าย
    fun label(g: ApGroup.Group): String = g.ssids.firstOrNull() ?: "(ซ่อน SSID)"

    private fun clean(s: String) = s.replace('|', ' ').replace(';', ' ').replace('=', ' ').replace('\n', ' ')

    fun load() {
        checkpoints.value = Prefs.surveyCp.lines().mapNotNull { l ->
            val p = l.split('|'); if (p.size < 3) return@mapNotNull null
            val m = p[2].split(';').mapNotNull { kv ->
                val a = kv.split('=')
                val v = if (a.size == 2) a[1].toFloatOrNull() else null
                if (v == null) null else a[0] to v
            }.toMap()
            Checkpoint(p[0], p[1].toLongOrNull() ?: 0L, m)
        }
        classes.value = Prefs.surveyCls.lines().mapNotNull { l ->
            val p = l.split('|'); if (p.size < 4) null else Cls(p[0], p[1], p[2], p[3])
        }.associateBy { it.key }
    }

    private fun saveCp() {
        Prefs.surveyCp = checkpoints.value.joinToString("\n") { c ->
            clean(c.name) + "|" + c.t + "|" + c.dbm.entries.joinToString(";") { "${it.key}=${"%.1f".format(java.util.Locale.US, it.value)}" }
        }
    }

    private fun saveCls() {
        Prefs.surveyCls = classes.value.values.joinToString("\n") { "${clean(it.key)}|${clean(it.cat)}|${clean(it.owner)}|${clean(it.note)}" }
    }

    fun addCheckpoint(name: String, samples: Map<String, List<Float>>) {
        val avg = samples.filterValues { it.isNotEmpty() }.mapValues { (_, v) -> v.average().toFloat() }
        checkpoints.value = checkpoints.value + Checkpoint(name.ifBlank { "จุดที่ ${checkpoints.value.size + 1}" }, System.currentTimeMillis(), avg)
        saveCp()
    }

    fun removeCheckpoint(i: Int) {
        checkpoints.value = checkpoints.value.filterIndexed { idx, _ -> idx != i }; saveCp()
    }

    fun classify(keys: Collection<String>, cat: String, owner: String, note: String) {
        val m = classes.value.toMutableMap()
        keys.forEach { m[it] = Cls(it, cat, owner, note) }
        classes.value = m; saveCls()
    }

    fun clearAll() { checkpoints.value = emptyList(); classes.value = emptyMap(); saveCp(); saveCls() }

    /** จุดตรวจที่แรงที่สุดของกลุ่ม (ใช้บอกว่า AP น่าจะอยู่ใกล้ห้องใด — เป็นค่าประมาณ ไม่ใช่ตำแหน่งจริง) */
    fun strongestAt(key: String): Pair<String, Float>? =
        checkpoints.value.mapNotNull { c -> c.dbm[key]?.let { c.name to it } }.maxByOrNull { it.second }

    /** ตาราง CSV: กลุ่ม AP × จุดตรวจ (ไม่มี MAC เต็มถ้า maskMac) */
    fun csv(groups: List<ApGroup.Group>, maskMac: Boolean): String {
        val cps = checkpoints.value
        val sb = StringBuilder()
        sb.append("กลุ่ม AP,SSID,ชนิดเข้ารหัส,จำนวน BSSID,ผลจำแนก,ผู้ถือครอง,หมายเหตุ")
        cps.forEach { sb.append(',').append('"').append(it.name.replace("\"", "'")).append('"') }
        sb.append(",จุดที่แรงสุด\n")
        groups.forEach { g ->
            val cl = classes.value[g.key]
            val keyShown = if (maskMac) g.key.take(8) + ":**:**" else g.key
            sb.append("$keyShown,\"${g.ssids.joinToString(" / ").replace("\"", "'")}\",${g.securityLabel},${g.members.size},")
            sb.append("\"${cl?.cat.orEmpty()}\",\"${cl?.owner.orEmpty()}\",\"${cl?.note.orEmpty()}\"")
            cps.forEach { sb.append(',').append(it.dbm[g.key]?.let { v -> "%.0f".format(v) } ?: "") }
            sb.append(',').append(strongestAt(g.key)?.first.orEmpty()).append('\n')
        }
        return sb.toString()
    }
}
