package com.seen.jeoc

import android.content.Context
import com.seen.jeoc.scan.AudioScanner
import com.seen.jeoc.scan.BleScanner
import com.seen.jeoc.scan.CellScanner
import com.seen.jeoc.scan.GnssScanner
import com.seen.jeoc.scan.MagScanner
import com.seen.jeoc.scan.Scanner
import com.seen.jeoc.scan.WifiScanner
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

    fun start(ctx: Context) {
        if (scope != null) return
        val app = ctx.applicationContext
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        listOf(
            WifiScanner(app), BleScanner(app), CellScanner(app),
            GnssScanner(app), AudioScanner(app), MagScanner(app),
        ).forEach {
            try { it.start(s); scanners += it } catch (e: Throwable) { Hub.setStatus(it.name, "ผิดพลาด: ${e.message}") }
        }
        s.launch { while (isActive) { Hub.tick(); delay(1000) } }
        Hub.running.value = true
    }

    fun stop() {
        scanners.forEach { runCatching { it.stop() } }
        scanners.clear()
        scope?.cancel()
        scope = null
        Hub.running.value = false
        Hub.status.value = Hub.status.value.mapValues { "หยุด" }
    }
}
