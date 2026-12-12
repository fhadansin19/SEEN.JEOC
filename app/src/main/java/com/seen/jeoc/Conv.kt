package com.seen.jeoc

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/** แปลภาษาแบบคุยต่อหน้า: ฝั่งล่าง = เจ้าหน้าที่, ฝั่งบน = คู่สนทนา */
object Conv {
    data class Line(val t: Long, val top: Boolean, val text: String, val translated: String?, var logged: Boolean = false)

    val bottomLang = MutableStateFlow("th-TH")
    val topLang = MutableStateFlow("ms-MY")
    val lines = MutableStateFlow<List<Line>>(emptyList())
    /** null = ไม่ฟัง, true = ฝั่งบนกำลังพูด, false = ฝั่งล่างกำลังพูด */
    val listening = MutableStateFlow<Boolean?>(null)
    val partial = MutableStateFlow("")
    val error = MutableStateFlow<String?>(null)
    private var sr: SpeechRecognizer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun swap() { val b = bottomLang.value; bottomLang.value = topLang.value; topLang.value = b }

    fun listen(ctx: Context, top: Boolean) {
        if (listening.value != null) { stop(); return }
        error.value = null
        Controller.pauseMic()
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        sr = r
        listening.value = top
        val lang = if (top) topLang.value else bottomLang.value
        r.setRecognitionListener(object : RecognitionListener {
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
                stop()
                if (text.isNotBlank()) add(top, text)
            }
            override fun onError(code: Int) {
                error.value = if (code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    "ไม่ได้ยินเสียงพูด ลองกดแล้วพูดอีกครั้ง" else "ระบบรู้จำเสียงผิดพลาด (รหัส $code)"
                stop()
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        runCatching { r.startListening(i) }.onFailure { error.value = it.message; stop() }
    }

    fun stop() {
        listening.value = null
        partial.value = ""
        runCatching { sr?.destroy() }
        sr = null
        Controller.resumeMic()
    }

    /** เพิ่มข้อความ (จากเสียงหรือวลีสำเร็จรูป) แล้วแปลให้อีกฝั่ง */
    fun add(top: Boolean, text: String, ready: String? = null) {
        val line = Line(System.currentTimeMillis(), top, text, ready)
        lines.update { it + line }
        if (ready != null) return
        val src = if (top) topLang.value else bottomLang.value
        val dst = if (top) bottomLang.value else topLang.value
        scope.launch {
            val tr = Translate.run(text, src, dst)
            lines.update { l -> l.map { if (it.t == line.t) it.copy(translated = tr) else it } }
        }
    }

    /** บันทึกบทสนทนาลงบันทึกเหตุการณ์ เพื่อให้ติดไปกับรายงาน */
    fun logToEvents(): Int {
        var n = 0
        lines.value.filter { !it.logged }.forEach {
            val who = if (it.top) "คู่สนทนา (${langName(topLang.value)})" else "เจ้าหน้าที่"
            Hub.addEvent(Sev.INFO, "บทสนทนา: $who", "${it.text} → ${it.translated ?: ""}")
            it.logged = true; n++
        }
        return n
    }

    fun clear() { lines.value = emptyList() }
}

/** อ่านออกเสียงด้วยระบบของเครื่อง */
object Tts {
    private var tts: TextToSpeech? = null
    private var ready = false

    fun init(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { ready = it == TextToSpeech.SUCCESS }
    }

    /** คืนข้อความผิดพลาด หรือ null ถ้าพูดได้ */
    fun speak(text: String, tag: String): String? {
        val t = tts ?: return "ระบบอ่านออกเสียงยังไม่พร้อม"
        if (!ready) return "ระบบอ่านออกเสียงยังไม่พร้อม ลองอีกครั้ง"
        val r = t.setLanguage(Locale.forLanguageTag(tag))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
            return "เครื่องยังไม่มีเสียงภาษา ${langName(tag)} — ติดตั้งใน ตั้งค่า › ข้อความเป็นเสียง หรือให้คู่สนทนาอ่านจากจอ"
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "p" + System.currentTimeMillis())
        return null
    }
}

/** วลีสำเร็จรูปสำหรับเจ้าหน้าที่ — ควรให้ผู้รู้ภาษาตรวจทานก่อนใช้งานจริง */
object Phrases {
    data class P(val cat: String, val th: String, val tr: Map<String, String>)

    val langs = listOf("ms" to "มลายู", "en" to "อังกฤษ", "zh" to "จีน", "vi" to "เวียดนาม")
    val ttsTag = mapOf("ms" to "ms-MY", "en" to "en-US", "zh" to "zh-CN", "vi" to "vi-VN")
    val cats = listOf("โดรน", "ทักทาย", "เอกสาร", "ความปลอดภัย")

    private fun p(cat: String, th: String, ms: String, en: String, zh: String, vi: String) =
        P(cat, th, mapOf("ms" to ms, "en" to en, "zh" to zh, "vi" to vi))

    val all = listOf(
        p("โดรน", "กรุณานำโดรนลงจอดตอนนี้", "Sila daratkan dron anda sekarang.", "Please land your drone now.",
            "请现在让您的无人机降落。", "Vui lòng hạ cánh máy bay không người lái của bạn ngay bây giờ."),
        p("โดรน", "การบินโดรนที่นี่ต้องได้รับอนุญาต", "Menerbangkan dron di sini memerlukan kebenaran.", "Flying a drone here requires permission.",
            "在这里飞无人机需要许可。", "Bay máy bay không người lái ở đây cần có giấy phép."),
        p("โดรน", "คุณได้รับอนุญาตให้บินแล้วหรือยัง", "Adakah anda sudah mendapat kebenaran untuk terbang?", "Do you have permission to fly?",
            "您有飞行许可吗？", "Bạn đã có giấy phép bay chưa?"),
        p("โดรน", "ขอดูโดรนและรีโมตหน่อยครับ", "Boleh saya lihat dron dan alat kawalan jauh anda?", "May I see your drone and remote controller?",
            "可以让我看一下您的无人机和遥控器吗？", "Tôi có thể xem máy bay và bộ điều khiển của bạn không?"),
        p("โดรน", "เราไม่ได้ยึดอุปกรณ์ เพียงแจ้งระเบียบ", "Kami tidak merampas peranti anda, hanya memaklumkan peraturan.",
            "We are not seizing your device, only informing you of the rules.", "我们不会没收您的设备，只是告知相关规定。",
            "Chúng tôi không tịch thu thiết bị của bạn, chỉ thông báo quy định."),
        p("ทักทาย", "สวัสดีครับ ผมเป็นเจ้าหน้าที่", "Selamat sejahtera, saya pegawai bertugas.", "Hello, I am an officer on duty.",
            "您好，我是执勤人员。", "Xin chào, tôi là nhân viên đang làm nhiệm vụ."),
        p("ทักทาย", "คุณพูดภาษาอังกฤษได้ไหม", "Bolehkah anda bercakap bahasa Inggeris?", "Do you speak English?",
            "您会说英语吗？", "Bạn có nói được tiếng Anh không?"),
        p("ทักทาย", "ขอบคุณที่ให้ความร่วมมือ", "Terima kasih atas kerjasama anda.", "Thank you for your cooperation.",
            "感谢您的配合。", "Cảm ơn sự hợp tác của bạn."),
        p("เอกสาร", "ขอดูหนังสือเดินทางหน่อยครับ", "Boleh saya lihat pasport anda?", "May I see your passport?",
            "可以出示一下您的护照吗？", "Tôi có thể xem hộ chiếu của bạn không?"),
        p("เอกสาร", "คุณพักอยู่ที่ไหน", "Di manakah anda menginap?", "Where are you staying?",
            "您住在哪里？", "Bạn đang ở đâu?"),
        p("ความปลอดภัย", "บริเวณนี้มีประชาชน ห้ามบินเหนือศีรษะคน", "Kawasan ini ada orang ramai. Jangan terbang di atas kepala orang.",
            "There are people in this area. Do not fly over people.", "这里有民众，请勿在人群上方飞行。",
            "Khu vực này có người dân. Không được bay trên đầu người."),
        p("ความปลอดภัย", "กรุณารอเจ้าหน้าที่ตำรวจสักครู่", "Sila tunggu sebentar untuk pegawai polis.", "Please wait a moment for the police officer.",
            "请稍等警察过来。", "Vui lòng đợi cảnh sát một chút."),
    )
}
