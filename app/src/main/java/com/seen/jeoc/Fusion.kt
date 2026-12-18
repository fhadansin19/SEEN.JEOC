package com.seen.jeoc

import com.seen.jeoc.scan.Acoustic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs
import kotlin.math.sqrt

/** ข้อมูลรุ่นโดรนในตัวแอป (เพิ่มรุ่นได้ที่ ModelDb.list) */
data class ModelInfo(
    val name: String,
    val weight: String,
    val link: String,
    val bands: String,
    val remoteId: String,
    val range: String,
    val source: String,
)

object ModelDb {
    private val list = listOf(
        listOf("NEO2", "NEO 2", "NEO-2") to ModelInfo(
            "DJI Neo 2", "151 กรัม", "Wi‑Fi (มาตรฐาน) • O4 เป็นอุปกรณ์เสริม",
            "2.4 / 5.1 / 5.8 GHz", "ไม่มี (ตามสเปกผู้จำหน่าย)", "Wi‑Fi ~500 ม.",
            "dji.com/neo-2/specs",
        ),
        listOf("TELLO", "RMTT") to ModelInfo(
            "DJI/Ryze Tello", "~80 กรัม", "Wi‑Fi 2.4 GHz จากมือถือ",
            "2.4 GHz", "ไม่มี", "~100 ม.", "ryzerobotics.com",
        ),
    )

    fun match(name: String): ModelInfo? {
        val up = name.uppercase()
        return list.firstOrNull { (keys, _) -> keys.any { up.contains(it) } }?.second
    }
}

/** ระดับภัยรวมของพื้นที่ */
enum class Threat(val th: String, val argb: Long) {
    LOW("ปกติ", 0xFF2BD07A),
    MEDIUM("เฝ้าระวัง", 0xFFFFB020),
    HIGH("สูง", 0xFFFF4D4F),
}

/** เป้าหมายหนึ่งตัว = หลายสัญญาณที่เชื่อมโยงกันว่ามาจากอุปกรณ์เดียวกัน */
data class Target(
    val id: String,
    val title: String,
    val sigs: List<Sig>,
    val drone: Drone?,
    val hum: Boolean,
    val firstSeen: Long,
    val lastSeen: Long,
    val model: ModelInfo?,
) {
    /**
     * จำนวน "ชนิดเซนเซอร์" ที่ยืนยัน (V6.2): วิทยุ Wi‑Fi/BLE = 1 · Remote ID = 1 · เสียงโดรนที่ยังสด = 1
     * MAC/BSSID หลายตัวของเครื่องเดียวกัน หรือหลายย่านของเครื่องเดียวกัน ไม่นับเป็นหลายแหล่ง
     */
    val sources: Int get() = (if (sigs.isNotEmpty()) 1 else 0) + (if (drone != null) 1 else 0) + (if (hum) 1 else 0)
    /** จำนวนย่านความถี่ที่เห็น (ข้อมูลประกอบ ไม่ใช่แหล่งยืนยัน) */
    val bands: Int get() = sigs.map { it.band }.distinct().size
    val confidence: String get() = when { drone != null || sources >= 3 -> "สูง"; sources == 2 || bands >= 2 -> "กลาง"; else -> "ต่ำ" }
    val threat: Threat get() = if (drone != null || sources >= 2) Threat.HIGH else Threat.MEDIUM
    val best: Sig? get() = sigs.maxByOrNull { it.level }
    val remoteIdText: String get() = when {
        drone != null -> "มี (" + (drone.uasId ?: "ไม่ระบุ") + ")"
        model != null -> model.remoteId
        else -> "ไม่พบ"
    }
}

/** สถานะ GNSS แบบ 3 ระดับ */
enum class GnssState(val th: String, val argb: Long, val detail: String) {
    UNKNOWN("ไม่มีข้อมูล", 0xFF8FA3B5, "ยังไม่เห็นดาวเทียม — ออกไปที่โล่งหรือรอสักครู่"),
    NORMAL("ปกติ", 0xFF2BD07A, "ค่า C/N0 อยู่ในเกณฑ์ ไม่พบสัญญาณรบกวน"),
    JAMMING("สงสัยถูกรบกวน", 0xFFFF4D4F, "C/N0 ลดลงพร้อมกันฉับพลัน — อาจมีเครื่องรบกวน (Jamming)"),
    SPOOFING("สงสัยถูกปลอม", 0xFFFFB020, "C/N0 สูงและเท่ากันผิดธรรมชาติ — อาจมีสัญญาณปลอม (Spoofing)"),
}

object Fusion {
    val targets = MutableStateFlow<List<Target>>(emptyList())
    val threat = MutableStateFlow(Threat.LOW)
    val gnss = MutableStateFlow(GnssState.UNKNOWN)
    val gnssStd = MutableStateFlow(Float.NaN)
    /** ประวัติความแรงของสัญญาณที่เข้าข่ายโดรน (ย้อนหลัง 4 นาที) */
    val levelHist = MutableStateFlow<Map<String, List<Float>>>(emptyMap())

    private fun macOf(id: String): Long? {
        val m = id.substringAfter('-', "").replace(":", "")
        if (m.length != 12) return null
        return m.toLongOrNull(16)
    }

    /** เรียกจาก Hub.tick() ทุกวินาที */
    fun update() {
        val now = System.currentTimeMillis()
        val sigs = Hub.signals.value.values.filter {
            it.kind == Kind.DRONE && !it.id.startsWith("rid-") && now - it.seen < 120_000
        }
        // V6.2: ใช้เฉพาะผลจำแนกเสียงโดรนที่ยังสด (ไม่ใช้ตัวจับเสียงหึ่งรุ่นเก่าที่ค้าง true จากพัดลม/แอร์)
        val ac = Acoustic.result.value
        val hum = now - Acoustic.lastDetect < 8_000 && ac.conf >= 45 &&
            ac.cls in setOf(Acoustic.Cls.SHAHED, Acoustic.Cls.FPV, Acoustic.Cls.FIXEDWING)
        val old = levelHist.value
        levelHist.value = sigs.associate { sg ->
            sg.id to ((old[sg.id] ?: emptyList()) + (if (now - sg.seen < Hub.windowOf(sg.band)) sg.level else Float.NaN)).takeLast(240)
        }

        // union-find: MAC ต่างกันไม่เกิน 4 (ชุดเดียวกัน 5 ไบต์แรก) หรือชื่อเดียวกัน
        val parent = IntArray(sigs.size) { it }
        fun find(i: Int): Int { var x = i; while (parent[x] != x) x = parent[x]; return x }
        for (i in sigs.indices) for (j in i + 1 until sigs.size) {
            val a = sigs[i]; val b = sigs[j]
            val ma = macOf(a.id); val mb = macOf(b.id)
            val macNear = ma != null && mb != null && (ma ushr 8) == (mb ushr 8) && abs(ma - mb) <= 4
            val sameName = a.name.isNotBlank() && a.name.equals(b.name, ignoreCase = true)
            if (macNear || sameName) parent[find(i)] = find(j)
        }
        val groups = sigs.indices.groupBy { find(it) }.values.map { idx -> idx.map { sigs[it] } }

        val out = mutableListOf<Target>()
        groups.forEach { g ->
            val name = g.maxByOrNull { it.level }!!.name
            val model = g.firstNotNullOfOrNull { ModelDb.match(it.name) }
            out += Target(
                id = g.minOf { it.id }, title = model?.name ?: name, sigs = g, drone = null,
                hum = hum, firstSeen = g.minOf { it.firstSeen }, lastSeen = g.maxOf { it.seen }, model = model,
            )
        }
        Hub.drones.value.values.forEach { d ->
            out += Target(
                id = "rid-" + d.key, title = d.uasId ?: "โดรน (Remote ID)", sigs = emptyList(), drone = d,
                hum = hum, firstSeen = d.seen, lastSeen = d.seen, model = null,
            )
        }
        targets.value = out.sortedWith(compareByDescending<Target> { it.threat.ordinal }.thenByDescending { it.lastSeen })

        // GNSS
        val s = Hub.sats.value.filter { it.cn0 > 0 }
        gnss.value = when {
            s.size < 4 -> GnssState.UNKNOWN
            Hub.gnssDrop.value -> GnssState.JAMMING
            else -> {
                val top = s.sortedByDescending { it.cn0 }.take(10).map { it.cn0 }
                val mean = top.average()
                val sd = sqrt(top.sumOf { (it - mean) * (it - mean) } / top.size).toFloat()
                gnssStd.value = sd
                if (top.size >= 8 && mean > 47 && sd < 1.5f) GnssState.SPOOFING else GnssState.NORMAL
            }
        }

        threat.value = when {
            out.any { it.threat == Threat.HIGH } || gnss.value == GnssState.JAMMING -> Threat.HIGH
            out.isNotEmpty() || hum || gnss.value == GnssState.SPOOFING -> Threat.MEDIUM
            else -> Threat.LOW
        }
    }

    fun headline(): String {
        val t = targets.value
        return when {
            t.isEmpty() && gnss.value == GnssState.JAMMING -> "GNSS ถูกรบกวน"
            t.isEmpty() && Hub.audioHum.value -> "ไมค์ได้ยินเสียงคล้ายใบพัด"
            t.isEmpty() -> "ไม่พบโดรนในพื้นที่"
            t.size == 1 -> "พบโดรน ${t[0].title}"
            else -> "พบโดรน ${t.size} ลำ"
        }
    }
}
