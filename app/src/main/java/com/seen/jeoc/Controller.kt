package com.seen.jeoc

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.seen.jeoc.scan.AudioScanner
import com.seen.jeoc.scan.BleScanner
import com.seen.jeoc.scan.CellScanner
import com.seen.jeoc.scan.GnssScanner
import com.seen.jeoc.scan.MagScanner
import com.seen.jeoc.scan.Scanner
import com.seen.jeoc.scan.WifiScanner
import com.seen.jeoc.scan.has
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** เปิด/ปิดตัวสแกนทั้งหมด */
object Controller {
    private var scope: CoroutineScope? = null
    private val scanners = mutableListOf<Scanner>()
    var audio: AudioScanner? = null
        private set
    @SuppressLint("StaticFieldLeak")
    private var app: Context? = null

    fun start(ctx: Context) {
        if (scope != null) return
        val a = ctx.applicationContext
        app = a
        Prefs.init(a)
        GeoStore.init(a)
        OpLog.init(a)
        OpLog.session(true)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        val au = AudioScanner(a)
        audio = au
        listOf(WifiScanner(a), BleScanner(a), CellScanner(a), GnssScanner(a), au, MagScanner(a)).forEach {
            try { it.start(s); scanners += it } catch (e: Throwable) { Hub.setStatus(it.name, "ผิดพลาด: ${e.message}") }
        }
        Air.start(s, a)
        RfBandWatch.start(s)
        Cot.start(s, a)
        Cot.startReceiver(s, a)
        Tts.init(a)
        AlertVoice.start(s)
        s.launch {
            while (isActive) {
                Hub.tick()
                runCatching { Guard.check(a) }
                runCatching { Locator.tick(a) }
                runCatching { Interference.tick(a) }
                delay(if (Prefs.powerSave) 3000 else 1000)   // โหมดประหยัด: ลดจังหวะสแกน
            }
        }
        Hub.running.value = true
    }

    fun stop() {
        scanners.forEach { runCatching { it.stop() } }
        scanners.clear()
        audio = null
        Air.stop()
        scope?.cancel()
        scope = null
        Hub.running.value = false
        Hub.status.value = Hub.status.value.mapValues { "หยุด" }
        // V6.1: หยุดสแกน = หยุดสถานะสด ไม่ค้าง "เตือน" (ประวัติยังอยู่ใน Findings.log สำหรับรายงาน)
        runCatching {
            com.seen.jeoc.scan.Acoustic.stopReset()
            Hub.audioHum.value = false
            Interference.reset()
            Sweep.stop()
            Findings.stopped()
        }
    }

    /** ปล่อยไมโครโฟนชั่วคราว (ให้ระบบรู้จำเสียงใช้) */
    fun pauseMic() { audio?.stop() }
    fun resumeMic() { val s = scope ?: return; val a = audio ?: return; if (!a.isRunning) runCatching { a.start(s) } }

    fun startService(ctx: Context) {
        ContextCompat.startForegroundService(ctx, Intent(ctx, ScanService::class.java))
    }

    fun stopService(ctx: Context) {
        Retention.onMissionEnd()
        ctx.startService(Intent(ctx, ScanService::class.java).setAction(ScanService.ACTION_STOP))
    }
}

/** บริการเบื้องหน้า: สแกนต่อเนื่องแม้ปิดหน้าจอ (ใช้ในโหมดตั้งรับ) */
class ScanService : Service() {
    companion object { const val ACTION_STOP = "com.seen.jeoc.STOP" }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Controller.stop()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        Prefs.init(this)
        Notif.ensure(this)
        val stopPi = android.app.PendingIntent.getService(
            this, 1, Intent(this, ScanService::class.java).setAction(ACTION_STOP),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(this, Notif.CH_SCAN)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("SEEN.JEOC กำลังสแกน")
            .setContentText("เฝ้าระวังคลื่นรอบตัว • แตะเพื่อเปิด")
            .setOngoing(true)
            .setContentIntent(Notif.openApp(this))
            .addAction(0, "หยุด", stopPi)
            .build()
        var type = 0
        if (Build.VERSION.SDK_INT >= 29 && has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= 30 && has(Manifest.permission.RECORD_AUDIO)) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        try {
            ServiceCompat.startForeground(this, 1, notif, type)
        } catch (e: Throwable) {
            Hub.setStatus("บริการ", "สแกนเบื้องหลังไม่ได้: ${e.message}")
        }
        Controller.start(this)
        return START_STICKY
    }

    override fun onDestroy() {
        Controller.stop()
        super.onDestroy()
    }
}
