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

    /** คืนคำแปล หรือโยน IOException เมื่อผิดพลาด */
    suspend fun translate(text: String, srcTag: String, dstTag: String): String =
        withContext(Dispatchers.IO) {
            if (!hasKey()) throw IOException("ยังไม่ได้ใส่ Google Cloud key")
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
                throw IOException("HTTP $codeHttp: $msg")
            }
            JSONObject(resp)
                .getJSONObject("data")
                .getJSONArray("translations")
                .getJSONObject(0)
                .getString("translatedText")
        }
}
