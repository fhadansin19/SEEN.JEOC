package com.seen.jeoc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** ตัวควบคุมโหมดแปลลอยทับแอปอื่น (เรียกจาก UI) */
object OverlayTx {
    val running = MutableStateFlow(false)

    /** คืน true ถ้ามีสิทธิ์แสดงทับแอปอื่นแล้ว */
    fun canDraw(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun toggle(ctx: Context) {
        if (running.value) {
            ctx.stopService(Intent(ctx, OverlayService::class.java))
            return
        }
        if (!canDraw(ctx)) {
            // เด้งไปหน้าขออนุญาตแสดงทับแอปอื่น
            val i = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + ctx.packageName),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(i) }
            return
        }
        val svc = Intent(ctx, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(svc)
        else ctx.startService(svc)
    }
}

/** กล่องแปลลอยอยู่ ใช้ได้ขณะเปิดแอปอื่น — รับเสียง 2 ฝั่ง แปล และอ่านออกเสียง */
class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var root: View? = null
    private lateinit var params: WindowManager.LayoutParams
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var lastSpokenT = 0L

    private lateinit var tvPair: TextView
    private lateinit var tvOther: TextView   // คู่สนทนาพูด → แปลเป็นไทยให้เจ้าหน้าที่อ่าน
    private lateinit var tvUs: TextView       // เจ้าหน้าที่พูด → แปลเป็นภาษาคู่สนทนา
    private lateinit var tvStatus: TextView
    private lateinit var btnThem: Button
    private lateinit var btnUs: Button

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Tts.init(this)
        startFg()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        buildView()
        OverlayTx.running.value = true
        observe()
    }

    /** เริ่ม foreground service แบบปลอดภัย — ถ้าชนิดไมค์ถูกบล็อก (ยังไม่อนุญาตไมค์) ใช้แบบไม่ระบุชนิด */
    private fun startFg() {
        val notif = buildNotif()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val ok = runCatching {
                startForeground(NOTIF_ID, notif, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            }.isSuccess
            if (!ok) runCatching { startForeground(NOTIF_ID, notif) }
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildView() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#F21A1F1C"))
                setStroke(dp(1), Color.parseColor("#3BE57A"))
            }
        }

        // แถวหัว: ชื่อ + คู่ภาษา + สลับ + ปิด (ลากย้ายได้)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "แปล"; setTextColor(Color.parseColor("#3BE57A")); textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        tvPair = TextView(this).apply {
            setTextColor(Color.parseColor("#B8C0BC")); textSize = 11f
            setPadding(dp(8), 0, dp(8), 0)
        }
        val swap = TextView(this).apply {
            text = " ⇄ "; setTextColor(Color.parseColor("#3BE57A")); textSize = 15f
            setPadding(dp(6), 0, dp(6), 0)
            setOnClickListener { Conv.swap(); refreshPair() }
        }
        val close = TextView(this).apply {
            text = " ✕ "; setTextColor(Color.parseColor("#FF6B6B")); textSize = 15f
            setPadding(dp(6), 0, dp(2), 0)
            setOnClickListener { stopSelf() }
        }
        header.addView(title)
        header.addView(tvPair, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(swap); header.addView(close)

        tvOther = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f
            setPadding(0, dp(6), 0, dp(2))
            text = "— คู่สนทนา —"
            setOnClickListener { speakLatest(top = true) }
        }
        tvUs = TextView(this).apply {
            setTextColor(Color.parseColor("#9BE7B0")); textSize = 14f
            setPadding(0, dp(2), 0, dp(6))
            text = "— เรา —"
            setOnClickListener { speakLatest(top = false) }
        }
        tvStatus = TextView(this).apply {
            setTextColor(Color.parseColor("#8A938E")); textSize = 11f
        }

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnThem = Button(this).apply {
            text = "🎤 เขา"; isAllCaps = false; textSize = 13f
            setOnClickListener { Conv.listen(this@OverlayService, top = true) }
        }
        btnUs = Button(this).apply {
            text = "🎤 เรา"; isAllCaps = false; textSize = 13f
            setOnClickListener { Conv.listen(this@OverlayService, top = false) }
        }
        btnRow.addView(btnThem, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(btnUs, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        col.addView(header)
        col.addView(tvOther)
        col.addView(tvUs)
        col.addView(tvStatus)
        col.addView(btnRow)
        root = col
        refreshPair()

        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        params = WindowManager.LayoutParams(
            dp(260), WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12); y = dp(80)
        }

        // ลากย้ายกล่องด้วยแถวหัว
        header.setOnTouchListener(object : View.OnTouchListener {
            var ix = 0; var iy = 0; var tx = 0f; var ty = 0f
            override fun onTouch(v: View?, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { ix = params.x; iy = params.y; tx = e.rawX; ty = e.rawY }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = ix + (e.rawX - tx).toInt()
                        params.y = iy + (e.rawY - ty).toInt()
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    else -> {}
                }
                return false
            }
        })

        runCatching { wm.addView(root, params) }
    }

    private fun refreshPair() {
        tvPair.text = "${langName(Conv.bottomLang.value)} ⇆ ${langName(Conv.topLang.value)}"
    }

    private fun observe() {
        job = scope.launch {
            combine(Conv.lines, Conv.partial, Conv.listening) { lines, partial, listening ->
                Triple(lines, partial, listening)
            }.collect { (lines, partial, listening) ->
                // สถานะปุ่ม/ข้อความ
                tvStatus.text = when (listening) {
                    true -> "● กำลังฟังคู่สนทนา…"
                    false -> "● กำลังฟังเรา…"
                    null -> ""
                }
                btnThem.alpha = if (listening == true) 1f else 0.85f
                btnUs.alpha = if (listening == false) 1f else 0.85f

                val lastOther = lines.lastOrNull { it.top }
                val lastUs = lines.lastOrNull { !it.top }
                tvOther.text = when {
                    listening == true && partial.isNotBlank() -> "“$partial”"
                    lastOther != null -> "${lastOther.text}\n→ ${lastOther.translated ?: "กำลังแปล…"}"
                    else -> "— แตะ 🎤 เขา ให้คู่สนทนาพูด —"
                }
                tvUs.text = when {
                    listening == false && partial.isNotBlank() -> "“$partial”"
                    lastUs != null -> "${lastUs.text}\n→ ${lastUs.translated ?: "กำลังแปล…"}"
                    else -> "— แตะ 🎤 เรา เพื่อพูด —"
                }

                // อ่านออกเสียงคำแปลใหม่ล่าสุดอัตโนมัติ (ภาษาปลายทาง)
                val newest = lines.lastOrNull { it.translated != null && it.t > lastSpokenT }
                if (newest != null) {
                    lastSpokenT = newest.t
                    val dst = if (newest.top) Conv.bottomLang.value else Conv.topLang.value
                    newest.translated?.let { Tts.speak(it, dst) }
                }
            }
        }
    }

    private fun speakLatest(top: Boolean) {
        val line = Conv.lines.value.lastOrNull { it.top == top } ?: return
        val dst = if (top) Conv.bottomLang.value else Conv.topLang.value
        line.translated?.let { Tts.speak(it, dst) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        Conv.stop()
        job?.cancel()
        runCatching { if (root != null) wm.removeView(root) }
        root = null
        OverlayTx.running.value = false
        super.onDestroy()
    }

    private fun buildNotif(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CH, "โหมดแปลลอย", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CH) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("SEEN.JEOC — โหมดแปลลอย")
            .setContentText("กล่องแปลกำลังทำงาน แตะปิดในกล่อง")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CH = "seen_overlay"
        private const val NOTIF_ID = 42
    }
}
