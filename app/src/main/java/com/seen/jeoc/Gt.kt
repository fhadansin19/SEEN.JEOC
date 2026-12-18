package com.seen.jeoc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * แปลภาษาออนไลน์ด้วย Google Cloud Translation API (v2)
 * ใช้เป็นตัวหลักสำหรับภาษาที่ ML Kit แปลในเครื่องไม่ได้ เช่น เขมร ลาว พม่า
 * ผู้ใช้ใส่ API key เองในแท็บตั้งค่า — คีย์เก็บในเครื่องนี้เท่านั้น
 * หมายเหตุ OPSEC: ข้อความจะถูกส่งไปเซิร์ฟเวอร์ Google เพื่อแปล
 */
object Gt {
    fun hasKey() = Prefs.gtKey.isNotBlank()

    /** แปลงแท็บ (th-TH, zh-CN) เป็นรหัสที่ Google รับ */
    fun code(tag: String): String = when {
        tag.startsWith("zh-TW", true) -> "zh-TW"
        tag.startsWith("zh", true) -> "zh-CN"
        else -> tag.substringBefore('-').lowercase()
    }

    /** V6.3: ข้อผิดพลาดล่าสุด (ภาษาไทยสั้นๆ) ให้หน้าแปลภาษาแสดง · null = ปกติ */
    val lastError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** แปลงข้อผิดพลาดของ Google เป็นข้อความไทยที่บอกวิธีแก้ */
    fun friendly(code: Int, msg: String): String {
        val m = msg.lowercase()
        return when {
            code == 401 && m.contains("api keys are not supported") ->
                "คีย์ผิดชนิด — ต้องใช้ API key ที่ขึ้นต้น AIza… (ตอนสร้างห้ามติ๊ก service account)"
            code == 401 -> "คีย์ใช้ไม่ได้ (401) — สร้าง API key ใหม่ใน Google Cloud"
            m.contains("api key not valid") || m.contains("api_key_invalid") -> "คีย์ไม่ถูกต้อง — ตรวจว่าคัดลอกครบ ขึ้นต้น AIza…"
            m.contains("billing") -> "โปรเจกต์ Google Cloud ยังไม่ได้เปิด Billing"
            m.contains("has not been used") || m.contains("is disabled") || m.contains("service_disabled") ->
                "ยังไม่ได้เปิด Cloud Translation API ในโปรเจกต์"
            code == 403 -> "คีย์ถูกจำกัดสิทธิ์ — ตั้ง API restrictions ให้ใช้ Cloud Translation API"
            code == 429 -> "ใช้เกินโควตาของ Google — ลองใหม่ภายหลัง"
            else -> "Google แปลไม่ได้ (HTTP $code)"
        }
    }

    /** คืนคำแปล หรือโยน IOException เมื่อผิดพลาด */
    suspend fun translate(text: String, srcTag: String, dstTag: String): String =
        withContext(Dispatchers.IO) {
            if (!hasKey()) throw IOException("ยังไม่ได้ใส่ Google Cloud key")
            if (!Prefs.gtKey.trim().startsWith("AIza")) {
                lastError.value = "คีย์ที่ใส่ไม่ใช่ API key แบบ AIza… — อาจผิดชนิด"
            }
            val src = code(srcTag); val dst = code(dstTag)
            if (src == dst) return@withContext text
            val key = URLEncoder.encode(Prefs.gtKey, "UTF-8")
            val c = URL("https://translation.googleapis.com/language/translate/v2?key=$key")
                .openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.doOutput = true
            c.setRequestProperty("content-type", "application/json; charset=utf-8")
            val body = JSONObject()
                .put("q", text)
                .put("source", src)
                .put("target", dst)
                .put("format", "text")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val codeHttp = c.responseCode
            val resp = (if (codeHttp in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (codeHttp !in 200..299) {
                val msg = runCatching {
                    JSONObject(resp).getJSONObject("error").getString("message")
                }.getOrDefault(resp.take(200))
                val f = friendly(codeHttp, msg)
                lastError.value = f
                throw IOException(f)
            }
            lastError.value = null
            JSONObject(resp)
                .getJSONObject("data")
                .getJSONArray("translations")
                .getJSONObject(0)
                .getString("translatedText")
        }
}
