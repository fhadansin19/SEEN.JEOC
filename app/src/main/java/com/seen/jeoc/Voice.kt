package com.seen.jeoc

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** บันทึกเสียงจากไมค์เป็นไฟล์ WAV (48 kHz, 16-bit, mono) */
object Recorder {
    val recording = MutableStateFlow(false)
    val startedAt = MutableStateFlow(0L)
    val files = MutableStateFlow<List<File>>(emptyList())
    private var raf: RandomAccessFile? = null
    private var bytes = 0L
    private val lock = Any()

    fun dir(ctx: Context): File =
        File(ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: ctx.filesDir, "SEEN").apply { mkdirs() }

    fun refresh(ctx: Context) {
        files.value = dir(ctx).listFiles()?.filter { it.name.endsWith(".wav") }
            ?.sortedByDescending { it.lastModified() }.orEmpty()
    }

    /** คืนข้อความผิดพลาด หรือ null ถ้าเริ่มได้ */
    fun start(ctx: Context): String? {
        val au = Controller.audio
        if (au == null || !au.isRunning) return "ไมค์ไม่ทำงาน — กดเริ่มสแกนและอนุญาตไมโครโฟนก่อน"
        val name = "SEEN_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".wav"
        val f = File(dir(ctx), name)
        synchronized(lock) {
            raf = RandomAccessFile(f, "rw").apply { setLength(0); write(ByteArray(44)) }
            bytes = 0
        }
        au.tap = { buf, n -> write(buf, n) }
        recording.value = true
        startedAt.value = System.currentTimeMillis()
        return null
    }

    private fun write(buf: ShortArray, n: Int) {
        val out = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = buf[i].toInt()
            out[2 * i] = (v and 0xFF).toByte()
            out[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
        }
        synchronized(lock) {
            raf?.write(out)
            bytes += out.size
        }
    }

    fun stop(ctx: Context) {
        Controller.audio?.tap = null
        synchronized(lock) {
            raf?.let { r ->
                r.seek(0)
                r.write(header(bytes))
                r.close()
            }
            raf = null
        }
        recording.value = false
        refresh(ctx)
    }

    private fun header(dataLen: Long): ByteArray {
        val sr = 48_000; val ch = 1; val bits = 16
        val byteRate = sr * ch * bits / 8
        val b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt((36 + dataLen).toInt()); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(ch.toShort())
        b.putInt(sr); b.putInt(byteRate); b.putShort((ch * bits / 8).toShort()); b.putShort(bits.toShort())
        b.put("data".toByteArray()); b.putInt(dataLen.toInt())
        return b.array()
    }
}

/** ภาษาที่รองรับการฟังและแปล */
val LANGS = listOf(
    "th-TH" to "ไทย", "en-US" to "อังกฤษ", "my-MM" to "พม่า", "km-KH" to "เขมร", "lo-LA" to "ลาว",
    "ms-MY" to "มลายู", "vi-VN" to "เวียดนาม", "zh-CN" to "จีน", "ru-RU" to "รัสเซีย",
    "ja-JP" to "ญี่ปุ่น", "ko-KR" to "เกาหลี", "ar-SA" to "อาหรับ", "hi-IN" to "ฮินดี", "fr-FR" to "ฝรั่งเศส",
)

fun langName(tag: String) = LANGS.firstOrNull { it.first.startsWith(tag.substringBefore('-')) }?.second ?: tag

/**
 * แปลภาษาแบบไฮบริด (เรียงตามลำดับ):
 *  1) ML Kit ในเครื่อง  — เร็ว ออฟไลน์ ไม่ส่งข้อมูลออก (มลายู/จีน/อังกฤษ/ไทย ฯลฯ)
 *  2) Google Cloud      — สำหรับภาษาที่ ML Kit ไม่รองรับ (เขมร/ลาว/พม่า) ต้องมี gtKey + เน็ต
 *  3) AI (Claude)       — สำรองสุดท้ายถ้ามีแต่ aiKey
 */
object Translate {
    private val cache = HashMap<String, Translator>()

    /** ML Kit รองรับคู่ภาษานี้ในเครื่องหรือไม่ */
    fun mlkitSupports(srcTag: String, dstTag: String): Boolean {
        val s = TranslateLanguage.fromLanguageTag(srcTag.substringBefore('-'))
        val d = TranslateLanguage.fromLanguageTag(dstTag.substringBefore('-'))
        return s != null && d != null
    }

    suspend fun run(text: String, srcTag: String, dstTag: String): String {
        if (text.isBlank()) return text
        val s = TranslateLanguage.fromLanguageTag(srcTag.substringBefore('-'))
        val d = TranslateLanguage.fromLanguageTag(dstTag.substringBefore('-'))
        // 1) ML Kit ในเครื่อง (ออฟไลน์ ไม่ส่งข้อมูลออก)
        if (s != null && d != null) {
            if (s == d) return text
            try {
                val tr = cache.getOrPut("$s>$d") {
                    Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(s).setTargetLanguage(d).build())
                }
                tr.downloadModelIfNeeded().await()
                return tr.translate(text).await()
            } catch (e: Exception) {
                // ML Kit ล้มเหลว (เช่น ยังไม่โหลดชุดภาษา) → ลองคลาวด์ต่อ
                if (Gt.hasKey()) return runCatching { Gt.translate(text, srcTag, dstTag) }
                    .getOrElse { if (Ai.hasKey()) aiTranslate(text, dstTag) else "(แปลไม่ได้: ${it.message})" }
                if (Ai.hasKey()) return aiTranslate(text, dstTag)
                return "(แปลไม่ได้: ${e.message} — ครั้งแรกต้องต่ออินเทอร์เน็ตเพื่อโหลดชุดภาษา)"
            }
        }
        // 2) ภาษาที่ ML Kit ไม่รองรับ (เขมร/ลาว/พม่า) → Google Cloud ก่อน
        if (Gt.hasKey()) return runCatching { Gt.translate(text, srcTag, dstTag) }
            .getOrElse { if (Ai.hasKey()) aiTranslate(text, dstTag) else "(Google แปลไม่ได้: ${it.message})" }
        // 3) สำรอง: AI
        if (Ai.hasKey()) return aiTranslate(text, dstTag)
        return "(ภาษานี้แปลในเครื่องไม่ได้ — ใส่ Google Cloud key ในแท็บ ตั้งค่า เพื่อแปล เขมร/ลาว/พม่า)"
    }

    private suspend fun aiTranslate(text: String, dstTag: String): String = try {
        Ai.complete(
            "คุณเป็นนักแปล แปลข้อความเป็นภาษา${langName(dstTag)} ตอบเฉพาะคำแปล",
            listOf("user" to text), 600,
        ).trim()
    } catch (e: Exception) { "(AI แปลไม่ได้: ${e.message})" }
}

/** ฟังเสียงพูด แปลงเป็นข้อความ แล้วแปลภาษาแบบต่อเนื่อง */
object Speech {
    data class Line(val t: Long, val lang: String, val text: String, val translated: String?)

    val listening = MutableStateFlow(false)
    val partial = MutableStateFlow("")
    val lines = MutableStateFlow<List<Line>>(emptyList())
    val error = MutableStateFlow<String?>(null)
    private var sr: SpeechRecognizer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun available(ctx: Context) = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun start(ctx: Context) {
        if (listening.value) return
        error.value = null
        Controller.pauseMic()
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        sr = r
        r.setRecognitionListener(listener)
        listening.value = true
        listen()
    }

    private fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.speechSrc)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        runCatching { sr?.startListening(i) }.onFailure { error.value = it.message; stop() }
    }

    fun stop() {
        listening.value = false
        partial.value = ""
        runCatching { sr?.destroy() }
        sr = null
        Controller.resumeMic()
    }

    fun clear() { lines.value = emptyList() }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(b: Bundle?) {
            partial.value = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        }

        override fun onResults(b: Bundle?) {
            val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            partial.value = ""
            if (text.isNotBlank()) {
                val line = Line(System.currentTimeMillis(), Prefs.speechSrc, text, null)
                lines.update { listOf(line) + it }
                val src = Prefs.speechSrc; val dst = Prefs.speechDst
                scope.launch {
                    val tr = Translate.run(text, src, dst)
                    lines.update { l -> l.map { if (it.t == line.t) it.copy(translated = tr) else it } }
                }
            }
            if (listening.value) listen()
        }

        override fun onError(code: Int) {
            if (!listening.value) return
            when (code) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> listen()
                else -> {
                    error.value = "ระบบรู้จำเสียงผิดพลาด (รหัส $code) — ตรวจอินเทอร์เน็ต/ภาษาที่ติดตั้ง"
                    stop()
                }
            }
        }
    }
}
