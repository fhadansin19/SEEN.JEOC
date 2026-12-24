package com.seen.jeoc

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * อ่านการแจ้งเตือนออกเสียง (TTS) เมื่อพบสิ่งที่พบระดับเตือน/เฝ้าระวังรายใหม่
 * เปิดใช้เองที่ ตั้งค่า (Prefs.ttsAlerts) · พูดครั้งเดียวต่อรายการ
 */
object AlertVoice {
    private val spoken = HashSet<String>()

    fun start(scope: CoroutineScope) {
        scope.launch {
            while (isActive) {
                if (Prefs.ttsAlerts) {
                    val fresh = Findings.list.value.filter { it.level.rank >= Level.WATCH.rank && it.id !in spoken }
                    for (f in fresh.take(2)) {
                        spoken += f.id
                        val dir = f.bearing?.let { " ทิศ ${GeoStore.compass(it)}" } ?: ""
                        val rng = f.range?.let { " ระยะ $it" } ?: ""
                        Tts.speak("พบ ${f.title} ระดับ ${f.level.th}$dir$rng", "th-TH")
                        delay(2500)
                    }
                    // ลืมรายการที่หมดไปแล้ว เพื่อให้พูดซ้ำได้หากกลับมาใหม่
                    val liveIds = Findings.list.value.map { it.id }.toSet()
                    spoken.retainAll(liveIds)
                } else if (spoken.isNotEmpty()) spoken.clear()
                delay(1500)
            }
        }
    }
}
