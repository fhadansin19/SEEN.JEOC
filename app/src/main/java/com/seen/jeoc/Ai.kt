package com.seen.jeoc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** ผู้ช่วย AI (Claude API) — ผู้ใช้ใส่ API key เองในแท็บตั้งค่า */
object Ai {
    val busy = MutableStateFlow(false)
    /** (role, text) role = user / assistant */
    val chat = MutableStateFlow<List<Pair<String, String>>>(emptyList())

    const val SYSTEM = """คุณคือผู้ช่วยผู้เชี่ยวชาญด้านการปฏิบัติการคลื่นแม่เหล็กไฟฟ้าร่วม (JEMSO) ในบทบาทเชิงป้องกัน
ทำงานร่วมกับแอป SEEN.JEOC ที่ตรวจจับสัญญาณ Wi-Fi, Bluetooth, เซลลูลาร์, GNSS, เสียง และ Remote ID โดรน ด้วยมือถือแบบรับอย่างเดียว
หน้าที่: อ่านข้อมูลที่แนบมา สรุปรูปแบบสัญญาณ ประเมินระดับภัย (ต่ำ/กลาง/สูง) ระบุสิ่งผิดปกติ และให้คำแนะนำเชิงป้องกัน การตั้งรับ การรายงาน และการรักษาวินัยการแพร่คลื่นของฝ่ายเรา
ข้อจำกัด: ไม่แนะนำการรบกวนหรือปลอมสัญญาณ (jamming/spoofing) หรือการเจาะระบบ เพราะผิดกฎหมาย ให้ทางเลือกที่ถูกกฎหมายแทน
บอกความไม่แน่นอนเมื่อข้อมูลไม่พอ และระลึกว่ามือถือมองไม่เห็นลิงก์โดรนแบบเฉพาะ (OcuSync, ELRS ฯลฯ)
ตอบภาษาไทย กระชับ ใช้หัวข้อและบูลเล็ต"""

    /** V7.6 — ระบบสำหรับสร้าง "หนทางการปฏิบัติ (COA)" จากสรุปสถานการณ์แบบปิดบัง */
    const val COA_SYSTEM = """คุณคือนายทหารฝ่ายเสนาธิการด้าน JEMSO ช่วยร่าง "หนทางการปฏิบัติ (Courses of Action)" เชิงตั้งรับ จากสรุปสถานการณ์ที่ได้รับ (เป็นข้อมูลปิดบัง ไม่มีพิกัด/MAC/ชื่อ)
ให้ผลลัพธ์เป็นข้อเสนอ 3–6 บรรทัด สั้น กระชับ นำไปเสนอผู้บังคับบัญชาได้ทันที โดย:
- เน้น เฝ้า / ยืนยันเป้า / รายงาน / อพยพ / กำบัง และการประสานงาน
- ระบุผลกระทบข้างเคียงที่ต้องชั่งน้ำหนัก
- ย้ำเงื่อนไขก่อนตอบโต้: ยืนยันตัวเป้า, อำนาจอนุมัติ/ROE
ข้อห้ามเด็ดขาด: ห้ามให้ค่าความถี่/กำลังส่ง/รูปแบบคลื่น หรือวิธีกวน/ตัด/ปลอมสัญญาณใด ๆ การตอบโต้เชิงรุกเป็นของชุด C-UAS ที่ได้รับอนุญาต — ให้กล่าวถึงเพียงระดับหลักนิยมว่า "ส่งต่อให้ชุดที่ได้รับอนุมัติ"
ตอบภาษาไทย เป็นบูลเล็ตบรรทัดละข้อ ไม่ต้องมีหัวเรื่อง"""

    fun hasKey() = Prefs.aiKey.isNotBlank()

    suspend fun complete(system: String, msgs: List<Pair<String, String>>, maxTokens: Int = 1500): String =
        withContext(Dispatchers.IO) {
            if (!hasKey()) throw IOException("ยังไม่ได้ใส่ API key")
            val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 20_000
            c.readTimeout = 120_000
            c.doOutput = true
            c.setRequestProperty("content-type", "application/json")
            c.setRequestProperty("x-api-key", Prefs.aiKey)
            c.setRequestProperty("anthropic-version", "2023-06-01")
            val arr = JSONArray()
            msgs.forEach { arr.put(JSONObject().put("role", it.first).put("content", it.second)) }
            val body = JSONObject()
                .put("model", Prefs.aiModel)
                .put("max_tokens", maxTokens)
                .put("system", system)
                .put("messages", arr)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault(text.take(200))
                throw IOException("HTTP $code: $msg")
            }
            val content = JSONObject(text).getJSONArray("content")
            buildString {
                for (i in 0 until content.length()) {
                    val o = content.getJSONObject(i)
                    if (o.optString("type") == "text") append(o.getString("text"))
                }
            }
        }

    /** ส่งข้อความในแชต พร้อมแนบข้อมูลสถานการณ์ล่าสุด */
    suspend fun send(userText: String, attachData: Boolean) {
        if (busy.value) return
        busy.value = true
        val shown = userText
        val sent = if (attachData) "$userText\n\n<ข้อมูลจากแอป>\n${Analyzer.snapshotForAi()}\n</ข้อมูลจากแอป>" else userText
        val history = chat.value.takeLast(10)
        chat.update { it + ("user" to shown) }
        try {
            val reply = complete(SYSTEM, history + ("user" to sent))
            chat.update { it + ("assistant" to reply) }
        } catch (e: Exception) {
            chat.update { it + ("assistant" to "⚠ เรียก AI ไม่สำเร็จ: ${e.message}") }
        } finally {
            busy.value = false
        }
    }
}
