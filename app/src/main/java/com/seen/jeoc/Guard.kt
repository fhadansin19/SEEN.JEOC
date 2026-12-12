package com.seen.jeoc

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.seen.jeoc.scan.has
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * โหมดตั้งรับ: บันทึกฐานสภาพแวดล้อม แล้วเฝ้าระวังสิ่งผิดปกติ
 * เหตุการณ์ถูกบันทึกเสมอ ส่วนเสียง/สั่น/แจ้งเตือน ทำงานเมื่อเปิดโหมดตั้งรับ
 */
object Guard {
    val enabled = MutableStateFlow(false)
    val baseline = MutableStateFlow<Map<String, Float>?>(null)
    val baselineTime = MutableStateFlow(0L)
    private val lastRaised = HashMap<String, Long>()
    private var lastRat: String? = null

    fun captureBaseline() {
        val m = Hub.signals.value.mapValues { it.value.maxLevel }
        baseline.value = m
        baselineTime.value = System.currentTimeMillis()
        lastRaised.clear()
        Hub.addEvent(Sev.INFO, "บันทึกฐานสภาพแวดล้อม", "อ้างอิง ${m.size} สัญญาณ")
    }

    private fun raise(ctx: Context, sev: Sev, key: String, title: String, detail: String, cooldownMs: Long = 120_000) {
        val now = System.currentTimeMillis()
        val last = lastRaised[key]
        if (last != null && now - last < cooldownMs) return
        lastRaised[key] = now
        Hub.addEvent(sev, title, detail, key)
        if (enabled.value && sev != Sev.INFO) alarm(ctx, sev, title, detail)
    }

    /** แจ้งเหตุจากโมดูลอื่น (เขตเฝ้าระวัง/รายการเฝ้าระวัง) */
    fun notify(ctx: Context, sev: Sev, key: String, title: String, detail: String, cooldownMs: Long = 120_000) =
        raise(ctx, sev, key, title, detail, cooldownMs)

    /** เรียกทุก 1 วินาทีหลัง Hub.tick() */
    fun check(ctx: Context) {
        val now = System.currentTimeMillis()
        val sigs = Hub.signals.value.values

        Hub.drones.value.values.forEach { d ->
            raise(ctx, Sev.HIGH, "drone-${d.key}", "ตรวจพบโดรน (Remote ID)",
                (d.uasId ?: d.key) + (d.lat?.let { " • %.5f, %.5f".format(it, d.lon ?: 0.0) } ?: ""), 60_000)
        }
        sigs.filter { it.kind == Kind.DRONE && !it.id.startsWith("rid-") }.forEach {
            raise(ctx, Sev.HIGH, "dsig-${it.id}", "สัญญาณเข้าข่ายโดรน/รีโมต", "${it.name} • ${it.level.toInt()} dBm • ${it.band.th}")
        }
        sigs.filter { it.kind == Kind.SUSPECT }.forEach {
            raise(ctx, Sev.WARN, "sus-${it.id}", "สัญญาณน่าสงสัย", "${it.name} • ${it.level.toInt()} dBm")
        }
        if (Hub.gnssDrop.value) raise(ctx, Sev.HIGH, "gnss-drop", "GNSS ถูกรบกวน?", "C/N0 ลดลงฉับพลันพร้อมกันหลายดวง", 60_000)

        val rat = Hub.servingRat.value
        if (rat != null && rat != lastRat) {
            if (rat == "GSM" && (lastRat == "LTE" || lastRat == "NR" || lastRat == "WCDMA")) {
                raise(ctx, Sev.HIGH, "downgrade", "ถูกลดระดับเครือข่ายเป็น 2G", "จาก $lastRat → GSM อาจเป็นสถานีฐานปลอม (IMSI catcher)", 30_000)
            } else if (lastRat != null) {
                raise(ctx, Sev.INFO, "rat-$rat", "เปลี่ยนเครือข่าย", "$lastRat → $rat", 30_000)
            }
            lastRat = rat
        }

        val trackMs = Prefs.trackerMin * 60_000L
        sigs.filter { it.tracker && now - it.firstSeen > trackMs && it.hits > 20 }.forEach {
            val min = (now - it.firstSeen) / 60_000
            raise(ctx, Sev.WARN, "trk-${it.id}", "อุปกรณ์ติดตามอยู่ใกล้คุณ $min นาที", "${it.cat} • ${it.level.toInt()} dBm", 600_000)
        }

        // SSID เดียวกันแต่ความปลอดภัยต่างกัน = อาจเป็น AP ปลอม (Evil Twin)
        sigs.filter { it.band.rf && it.security != null && it.cat != "ซ่อนชื่อ" }
            .groupBy { it.name }
            .forEach { (ssid, list) ->
                val secs = list.mapNotNull { it.security }.toSet()
                if (secs.size > 1 && "เปิด" in secs) {
                    raise(ctx, Sev.WARN, "twin-$ssid", "สงสัย Wi-Fi ปลอม (Evil Twin)", "\"$ssid\" มีทั้งแบบเปิดและเข้ารหัส: ${secs.joinToString()}", 600_000)
                }
            }

        // อากาศยาน: รหัสฉุกเฉิน และบินต่ำใกล้ตำแหน่งเรา
        val me = GeoStore.me.value
        Air.planes.value.forEach { p ->
            Air.squawkMeaning(p.squawk)?.let { raise(ctx, Sev.HIGH, "sqk-${p.hex}-${p.squawk}", "อากาศยานแจ้งรหัส $it", "${p.label} • ${p.type ?: ""} • ${p.altFt ?: "-"} ft", 600_000) }
            if (me != null && !p.ground && (p.altFt ?: 99999) < 1500) {
                val d = GeoStore.dist(me.lat, me.lon, p.lat, p.lon)
                if (d < 3000) raise(ctx, Sev.WARN, "low-${p.hex}", "อากาศยานบินต่ำใกล้ตำแหน่ง", "${p.label} • ${Air.category(p.cat)} • ${p.altFt} ft • ห่าง ${GeoStore.fmtDist(d)}", 600_000)
            }
        }

        if (Hub.audioHum.value) raise(ctx, Sev.WARN, "hum", "เสียงคล้ายใบพัด/มอเตอร์", "โทนเด่น %.0f Hz ต่อเนื่อง".format(Hub.audioPeakHz.value), 60_000)

        // โหมดทะเบียนเครื่องส่ง: สัญญาณแรงที่ไม่อยู่ในทะเบียน = เตือน
        if (Prefs.registryMode) {
            val reg = GeoStore.registry.value
            sigs.forEach { s ->
                val usable = s.band != Band.BLE || (!s.randomMac || s.tracker)
                if (usable && s.kind == Kind.NORMAL && s.id !in reg && s.level >= Prefs.newSigDbm) {
                    raise(ctx, Sev.WARN, "unreg-${s.id}", "ไม่อยู่ในทะเบียน",
                        "${s.name} • ${s.freqMHz?.let { "%.1f MHz".format(it) } ?: s.band.th} • ${s.level.toInt()} dBm", 900_000)
                }
            }
        }

        val base = baseline.value
        if (enabled.value && base != null) {
            val th = Prefs.newSigDbm
            sigs.forEach { s ->
                val usable = s.band != Band.BLE || (!s.randomMac || s.tracker)
                if (!usable || GeoStore.isRegistered(s.id)) return@forEach
                val b = base[s.id]
                if (b == null && s.level >= th) {
                    raise(ctx, Sev.WARN, "new-${s.id}", "สัญญาณใหม่เข้ามา", "${s.name} • ${s.level.toInt()} dBm • ${s.band.th}", 600_000)
                } else if (b != null && s.level > b + 20) {
                    raise(ctx, Sev.WARN, "rise-${s.id}", "สัญญาณแรงขึ้นผิดปกติ (เข้าใกล้)", "${s.name} • ${b.toInt()} → ${s.level.toInt()} dBm", 300_000)
                }
            }
        }
    }

    private var tone: ToneGenerator? = null

    private fun alarm(ctx: Context, sev: Sev, title: String, detail: String) {
        if (Prefs.alertVibrate) runCatching {
            val v = ctx.getSystemService(Vibrator::class.java)
            val pattern = if (sev == Sev.HIGH) longArrayOf(0, 400, 150, 400, 150, 400) else longArrayOf(0, 300)
            v?.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
        if (Prefs.alertSound) runCatching {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_ALARM, 90).also { tone = it }
            t.startTone(if (sev == Sev.HIGH) ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK else ToneGenerator.TONE_PROP_BEEP2, 900)
        }
        Notif.alert(ctx, "${sev.th}: $title", detail)
    }
}

object Notif {
    const val CH_SCAN = "scan"
    const val CH_ALERT = "alert"
    private var n = 100

    fun ensure(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_SCAN, "การสแกน", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "แจ้งเตือนภัย", NotificationManager.IMPORTANCE_HIGH))
    }

    fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun alert(ctx: Context, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 && !ctx.has(Manifest.permission.POST_NOTIFICATIONS)) return
        ensure(ctx)
        val nb = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(ctx)).setAutoCancel(true)
        runCatching { NotificationManagerCompat.from(ctx).notify(n++, nb.build()) }
    }
}
