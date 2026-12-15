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
    val topLang = MutableStateFlow("km-KH")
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

    /** เครื่องมีเสียงอ่านภาษานี้หรือไม่ (null = ยังไม่พร้อม) */
    fun available(tag: String): Boolean? {
        val t = tts ?: return null
        if (!ready) return null
        val r = runCatching { t.isLanguageAvailable(Locale.forLanguageTag(tag)) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        return r >= TextToSpeech.LANG_AVAILABLE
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

/** วลีสำเร็จรูปสำหรับเจ้าหน้าที่ — ใช้ได้ออฟไลน์ · ควรให้ผู้รู้ภาษาตรวจทานก่อนใช้งานจริง */
object Phrases {
    data class P(val cat: String, val th: String, val tr: Map<String, String>)

    /** ภาษาเพื่อนบ้านก่อน แล้วตามด้วยภาษาพื้นฐาน */
    val langs = listOf("km" to "เขมร", "lo" to "ลาว", "my" to "พม่า", "ms" to "มลายู", "zh" to "จีน", "en" to "อังกฤษ", "vi" to "เวียดนาม")
    val ttsTag = mapOf("km" to "km-KH", "lo" to "lo-LA", "my" to "my-MM", "ms" to "ms-MY", "en" to "en-US", "zh" to "zh-CN", "vi" to "vi-VN")
    val cats = listOf("ทักทาย", "เอกสาร", "โดรน", "ความปลอดภัย")

    private fun p(cat: String, th: String, vararg tr: Pair<String, String>) = P(cat, th, tr.toMap())

    val all = listOf(
        p("ทักทาย", "สวัสดีครับ ผมเป็นเจ้าหน้าที่",
            "km" to "សួស្តី ខ្ញុំជាមន្ត្រីបំពេញភារកិច្ច។", "lo" to "ສະບາຍດີ, ຂ້ອຍເປັນເຈົ້າໜ້າທີ່.",
            "my" to "မင်္ဂလာပါ၊ ကျွန်တော်သည် တာဝန်ထမ်းဆောင်နေသော အရာရှိဖြစ်ပါသည်။",
            "ms" to "Selamat sejahtera, saya pegawai bertugas.", "en" to "Hello, I am an officer on duty.",
            "zh" to "您好，我是执勤人员。", "vi" to "Xin chào, tôi là nhân viên đang làm nhiệm vụ."),
        p("ทักทาย", "คุณพูดภาษาอังกฤษได้ไหม",
            "km" to "តើអ្នកនិយាយភាសាអង់គ្លេសបានទេ?", "lo" to "ທ່ານເວົ້າພາສາອັງກິດໄດ້ບໍ?",
            "my" to "သင် အင်္ဂလိပ်လို ပြောတတ်ပါသလား။",
            "ms" to "Bolehkah anda bercakap bahasa Inggeris?", "en" to "Do you speak English?",
            "zh" to "您会说英语吗？", "vi" to "Bạn có nói được tiếng Anh không?"),
        p("ทักทาย", "กรุณารอสักครู่",
            "km" to "សូមរង់ចាំបន្តិច។", "lo" to "ກະລຸນາລໍຖ້າຈັກໜ້ອຍ.", "my" to "ခဏစောင့်ပေးပါ။",
            "ms" to "Sila tunggu sebentar.", "en" to "Please wait a moment.", "zh" to "请稍等。", "vi" to "Vui lòng đợi một chút."),
        p("ทักทาย", "ขอบคุณที่ให้ความร่วมมือ",
            "km" to "អរគុណសម្រាប់ការសហការ។", "lo" to "ຂອບໃຈສຳລັບການຮ່ວມມື.",
            "my" to "ပူးပေါင်းဆောင်ရွက်ပေးမှုအတွက် ကျေးဇူးတင်ပါသည်။",
            "ms" to "Terima kasih atas kerjasama anda.", "en" to "Thank you for your cooperation.",
            "zh" to "感谢您的配合。", "vi" to "Cảm ơn sự hợp tác của bạn."),
        p("เอกสาร", "ขอดูหนังสือเดินทางหน่อยครับ",
            "km" to "សូមបង្ហាញលិខិតឆ្លងដែនរបស់អ្នក។", "lo" to "ຂໍເບິ່ງໜັງສືຜ່ານແດນຂອງທ່ານແດ່.",
            "my" to "သင့်နိုင်ငံကူးလက်မှတ်ကို ပြပေးပါ။",
            "ms" to "Boleh saya lihat pasport anda?", "en" to "May I see your passport?",
            "zh" to "可以出示一下您的护照吗？", "vi" to "Tôi có thể xem hộ chiếu của bạn không?"),
        p("เอกสาร", "คุณพักอยู่ที่ไหน",
            "km" to "តើអ្នកស្នាក់នៅឯណា?", "lo" to "ທ່ານພັກຢູ່ໃສ?", "my" to "သင် ဘယ်မှာ တည်းခိုနေပါသလဲ။",
            "ms" to "Di manakah anda menginap?", "en" to "Where are you staying?",
            "zh" to "您住在哪里？", "vi" to "Bạn đang ở đâu?"),
        p("โดรน", "กรุณานำโดรนลงจอดตอนนี้",
            "km" to "សូមចុះដ្រូនរបស់អ្នកឥឡូវនេះ។", "lo" to "ກະລຸນາລົງຈອດໂດຣນຂອງທ່ານດຽວນີ້.",
            "my" to "ကျေးဇူးပြု၍ သင့်ဒရုန်းကို ယခုပဲ ဆင်းသက်ပေးပါ။",
            "ms" to "Sila daratkan dron anda sekarang.", "en" to "Please land your drone now.",
            "zh" to "请现在让您的无人机降落。", "vi" to "Vui lòng hạ cánh máy bay không người lái của bạn ngay bây giờ."),
        p("โดรน", "การบินโดรนที่นี่ต้องได้รับอนุญาต",
            "km" to "ការហោះដ្រូននៅទីនេះត្រូវមានការអនុញ្ញាត។", "lo" to "ການບິນໂດຣນຢູ່ບ່ອນນີ້ຕ້ອງໄດ້ຮັບອະນຸຍາດ.",
            "my" to "ဤနေရာတွင် ဒရုန်းပျံသန်းရန် ခွင့်ပြုချက် လိုအပ်ပါသည်။",
            "ms" to "Menerbangkan dron di sini memerlukan kebenaran.", "en" to "Flying a drone here requires permission.",
            "zh" to "在这里飞无人机需要许可。", "vi" to "Bay máy bay không người lái ở đây cần có giấy phép."),
        p("โดรน", "คุณได้รับอนุญาตให้บินแล้วหรือยัง",
            "km" to "តើអ្នកមានការអនុញ្ញាតឱ្យហោះហើយឬនៅ?", "lo" to "ທ່ານໄດ້ຮັບອະນຸຍາດໃຫ້ບິນແລ້ວບໍ?",
            "my" to "သင့်တွင် ပျံသန်းခွင့် ရှိပါသလား။",
            "ms" to "Adakah anda sudah mendapat kebenaran untuk terbang?", "en" to "Do you have permission to fly?",
            "zh" to "您有飞行许可吗？", "vi" to "Bạn đã có giấy phép bay chưa?"),
        p("โดรน", "ขอดูโดรนและรีโมตหน่อยครับ",
            "km" to "សូមមើលដ្រូន និងឧបករណ៍បញ្ជារបស់អ្នក។", "lo" to "ຂໍເບິ່ງໂດຣນ ແລະ ຣີໂໝດຂອງທ່ານແດ່.",
            "my" to "သင့်ဒရုန်းနှင့် အဝေးထိန်းကို ကြည့်ပါရစေ။",
            "ms" to "Boleh saya lihat dron dan alat kawalan jauh anda?", "en" to "May I see your drone and remote controller?",
            "zh" to "可以让我看一下您的无人机和遥控器吗？", "vi" to "Tôi có thể xem máy bay và bộ điều khiển của bạn không?"),
        p("โดรน", "เราไม่ได้ยึดอุปกรณ์ เพียงแจ้งระเบียบ",
            "km" to "យើងមិនរឹបអូសឧបករណ៍របស់អ្នកទេ គ្រាន់តែជូនដំណឹងអំពីបទបញ្ញត្តិ។",
            "lo" to "ພວກເຮົາບໍ່ໄດ້ຢຶດອຸປະກອນ ພຽງແຕ່ແຈ້ງລະບຽບເທົ່ານັ້ນ.",
            "my" to "ကျွန်ုပ်တို့သည် ပစ္စည်းကို သိမ်းယူခြင်းမဟုတ်ပါ၊ စည်းမျဉ်းကိုသာ အသိပေးခြင်းဖြစ်ပါသည်။",
            "ms" to "Kami tidak merampas peranti anda, hanya memaklumkan peraturan.",
            "en" to "We are not seizing your device, only informing you of the rules.",
            "zh" to "我们不会没收您的设备，只是告知相关规定。", "vi" to "Chúng tôi không tịch thu thiết bị của bạn, chỉ thông báo quy định."),
        p("ความปลอดภัย", "บริเวณนี้มีประชาชน ห้ามบินเหนือศีรษะคน",
            "km" to "តំបន់នេះមានប្រជាជន។ ហាមហោះពីលើក្បាលមនុស្ស។", "lo" to "ບໍລິເວນນີ້ມີປະຊາຊົນ. ຫ້າມບິນເທິງຫົວຄົນ.",
            "my" to "ဤနေရာတွင် လူများရှိသည်။ လူများ၏ ခေါင်းပေါ်တွင် မပျံသန်းရ။",
            "ms" to "Kawasan ini ada orang ramai. Jangan terbang di atas kepala orang.", "en" to "There are people in this area. Do not fly over people.",
            "zh" to "这里有民众，请勿在人群上方飞行。", "vi" to "Khu vực này có người dân. Không được bay trên đầu người."),
        p("ความปลอดภัย", "กรุณารอเจ้าหน้าที่ตำรวจสักครู่",
            "km" to "សូមរង់ចាំប៉ូលិសបន្តិច។", "lo" to "ກະລຸນາລໍຖ້າເຈົ້າໜ້າທີ່ຕຳຫຼວດຈັກໜ້ອຍ.", "my" to "ရဲအရာရှိ လာသည်အထိ ခဏစောင့်ပေးပါ။",
            "ms" to "Sila tunggu sebentar untuk pegawai polis.", "en" to "Please wait a moment for the police officer.",
            "zh" to "请稍等警察过来。", "vi" to "Vui lòng đợi cảnh sát một chút."),
    )
}
