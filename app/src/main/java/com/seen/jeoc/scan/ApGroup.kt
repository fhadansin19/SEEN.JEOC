package com.seen.jeoc.scan

import com.seen.jeoc.Sig

/**
 * V6.2 — รวม BSSID ที่น่าจะเป็น AP ตัวเดียวกัน (หลาย SSID / 2.4+5 GHz) เป็นกลุ่มเดียว
 * กฎ: 5 ไบต์แรกของ MAC เหมือนกัน (ล้างบิต locally-administered) และไบต์สุดท้ายต่างกัน ≤ 16
 * กลุ่มที่ชนิดการเข้ารหัสต่างกันจะติดป้าย "ผสม" เพื่อให้คนตรวจดูเอง
 */
object ApGroup {
    data class Group(val key: String, val members: List<Sig>) {
        val best: Sig get() = members.maxBy { it.level }
        val ssids: List<String> get() = members.map { it.name }.filter { it.isNotBlank() }.distinct()
        val securities: Set<String> get() = members.mapNotNull { it.security }.toSet()
        val securityLabel: String get() = when (securities.size) {
            0 -> "ไม่ทราบ"
            1 -> securities.first()
            else -> "ผสม (" + securities.sorted().joinToString("/") + ")"
        }
        /** ความเสี่ยงสูงสุดในกลุ่ม */
        val risk: Int get() = securities.maxOfOrNull { Classify.securityRisk(it) } ?: 2
    }

    private fun bytes(mac: String): IntArray? {
        val p = mac.trim().split(':', '-')
        if (p.size != 6) return null
        return IntArray(6) { p[it].toIntOrNull(16) ?: return null }
    }

    private fun macOfId(id: String): String = com.seen.jeoc.SigClass.mac(id)

    fun apKey(mac: String): String? {
        val b = bytes(mac) ?: return null
        val first = b[0] and 0xFD // ล้างบิต locally-administered
        return "%02X:%02X:%02X:%02X:%02X".format(first, b[1], b[2], b[3], b[4])
    }

    fun lastByte(mac: String): Int = bytes(mac)?.get(5) ?: 0

    /** รวม Wi‑Fi sig ทั้งหมดเป็นกลุ่ม (BLE ไม่เกี่ยว) */
    fun group(sigs: List<Sig>): List<Group> {
        val wifi = sigs.filter { it.band != com.seen.jeoc.Band.BLE }
        val byKey = wifi.groupBy { apKey(macOfId(it.id)) ?: it.id }
        val out = mutableListOf<Group>()
        byKey.forEach { (k, list) ->
            // ไบต์สุดท้ายต้องห่างกัน ≤ 16 จึงจะรวม — เรียงแล้วแตกกลุ่มเมื่อห่างเกิน
            val sorted = list.sortedBy { lastByte(macOfId(it.id)) }
            var cur = mutableListOf<Sig>()
            var prev = -1000
            sorted.forEach { s ->
                val lb = lastByte(macOfId(s.id))
                if (cur.isNotEmpty() && lb - prev > 16) { out += Group(k + "/" + out.size, cur); cur = mutableListOf() }
                cur += s; prev = lb
            }
            if (cur.isNotEmpty()) out += Group(k + "/" + out.size, cur)
        }
        return out.sortedByDescending { it.best.level }
    }
}
