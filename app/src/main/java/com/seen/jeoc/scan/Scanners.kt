package com.seen.jeoc.scan

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult as BleResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.CellIdentityNr
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.seen.jeoc.Band
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Hub
import com.seen.jeoc.Kind
import com.seen.jeoc.Sat
import com.seen.jeoc.Sig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

interface Scanner {
    val name: String
    fun start(scope: CoroutineScope)
    fun stop()
}

fun Context.has(p: String) =
    ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

fun Context.locationOn(): Boolean {
    val lm = getSystemService(LocationManager::class.java) ?: return false
    return if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled
    else lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
}

/* ---------------------------------------------------------------- Wi-Fi */
class WifiScanner(private val ctx: Context) : Scanner {
    override val name = "Wi-Fi"
    private val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
    private var job: Job? = null
    private var registered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = handle()
    }

    override fun start(scope: CoroutineScope) {
        if (wm == null) { Hub.setStatus(name, "ไม่มี Wi-Fi"); return }
        if (!ctx.has(Manifest.permission.ACCESS_FINE_LOCATION)) { Hub.setStatus(name, "ไม่ได้รับสิทธิ์ตำแหน่ง"); return }
        ContextCompat.registerReceiver(
            ctx, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
            ContextCompat.RECEIVER_EXPORTED,
        )
        registered = true
        job = scope.launch {
            while (isActive) {
                @Suppress("DEPRECATION") val ok = wm.startScan()
                Hub.setStatus(
                    name,
                    when {
                        !wm.isWifiEnabled && !ctx.locationOn() -> "เปิด Wi-Fi และตำแหน่ง (Location) ก่อน"
                        !ctx.locationOn() -> "เปิดตำแหน่ง (Location) ก่อน"
                        ok -> "กำลังสแกน (ทุก 30 วินาที)"
                        else -> "ระบบจำกัดความถี่การสแกน — ใช้ผลล่าสุด"
                    },
                )
                handle()
                delay(30_000)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun handle() {
        val list = try { wm?.scanResults.orEmpty() } catch (_: SecurityException) { emptyList() }
        val nowUs = SystemClock.elapsedRealtime() * 1000
        for (r in list) {
            if (nowUs - r.timestamp > 120_000_000L) continue
            val f = r.frequency
            val band = when {
                f < 3000 -> Band.WIFI24
                f < 5925 -> Band.WIFI5
                else -> Band.WIFI6
            }
            val bw = when (r.channelWidth) {
                ScanResult.CHANNEL_WIDTH_40MHZ -> 40
                ScanResult.CHANNEL_WIDTH_80MHZ -> 80
                ScanResult.CHANNEL_WIDTH_160MHZ, ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
                else -> 20
            }
            val center = if (bw > 20 && r.centerFreq0 > 0) r.centerFreq0.toDouble() else f.toDouble()
            @Suppress("DEPRECATION") val raw = r.SSID?.trim('"').orEmpty()
            val hidden = raw.isBlank()
            val ssid = if (hidden) "(ซ่อนชื่อ)" else raw
            val mac = r.BSSID ?: continue
            val (kind, why) = DroneDb.classify(ssid, mac)
            val sec = Classify.wifiSecurity(r.capabilities)
            val rnd = Classify.isRandomMac(mac)
            Hub.put(
                Sig(
                    id = "wifi-$mac", band = band, name = ssid, freqMHz = center,
                    level = r.level.toFloat(), kind = kind, bwMHz = bw,
                    detail = "CH ${channel(f)} • $f MHz • ${bw}MHz • $sec • $mac" + (why?.let { " • $it" } ?: ""),
                    cat = Classify.wifiCategory(ssid, hidden), vendor = DroneDb.ouiVendor(mac),
                    randomMac = rnd, security = sec,
                )
            )
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    for (ie in r.informationElements) {
                        if (ie.id != 221) continue
                        val bb = ie.bytes.duplicate()
                        val arr = ByteArray(bb.remaining()); bb.get(arr)
                        RemoteId.parseWifiIe(arr, mac, r.level, f.toDouble())
                    }
                } catch (_: Throwable) { }
            }
        }
    }

    private fun channel(f: Int) = when {
        f == 2484 -> 14
        f < 3000 -> (f - 2407) / 5
        f < 5925 -> (f - 5000) / 5
        else -> (f - 5950) / 5
    }

    override fun stop() {
        job?.cancel()
        if (registered) runCatching { ctx.unregisterReceiver(receiver) }
        registered = false
    }
}

/* ---------------------------------------------------------- Bluetooth LE */
class BleScanner(private val ctx: Context) : Scanner {
    override val name = "Bluetooth LE"
    private var job: Job? = null
    private var active = false

    private val cb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: BleResult) = onResult(result)
        override fun onBatchScanResults(results: MutableList<BleResult>) = results.forEach { onResult(it) }
        override fun onScanFailed(errorCode: Int) = Hub.setStatus(name, "สแกนล้มเหลว (รหัส $errorCode)")
    }

    private fun onResult(r: BleResult) {
        val mac = r.device?.address ?: return
        val rec = r.scanRecord
        val rid = rec?.getServiceData(RemoteId.BLE_UUID)
        if (rid != null) { RemoteId.parseBle(rid, mac, r.rssi); return }
        val nm = rec?.deviceName
        val (kind, why) = DroneDb.classify(nm, mac)
        val info = Classify.ble(rec)
        val rnd = Classify.isRandomMac(mac)
        Hub.put(
            Sig(
                id = "ble-$mac", band = Band.BLE, name = nm ?: info.cat, freqMHz = 2440.0,
                level = r.rssi.toFloat(), kind = kind,
                detail = info.cat + " • $mac" + (if (rnd) " (สุ่ม)" else "") +
                    (r.txPower.takeIf { it != 127 }?.let { " • Tx $it dBm" } ?: "") + (why?.let { " • $it" } ?: ""),
                cat = info.cat, vendor = info.vendor, randomMac = rnd, tracker = info.tracker,
            )
        )
    }

    @SuppressLint("MissingPermission")
    override fun start(scope: CoroutineScope) {
        val perm = if (Build.VERSION.SDK_INT >= 31) Manifest.permission.BLUETOOTH_SCAN else Manifest.permission.ACCESS_FINE_LOCATION
        if (!ctx.has(perm)) { Hub.setStatus(name, "ไม่ได้รับสิทธิ์ Bluetooth"); return }
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null) { Hub.setStatus(name, "ไม่มี Bluetooth"); return }
        job = scope.launch {
            while (isActive) {
                if (!adapter.isEnabled) {
                    Hub.setStatus(name, "Bluetooth ปิดอยู่ — เปิดเพื่อสแกน")
                    active = false
                } else {
                    val sc = adapter.bluetoothLeScanner
                    if (sc != null) {
                        runCatching { if (active) sc.stopScan(cb) }
                        val sb = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                        if (adapter.isLeExtendedAdvertisingSupported) {
                            sb.setLegacy(false)
                            sb.setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
                        }
                        try {
                            sc.startScan(null, sb.build(), cb)
                            active = true
                            Hub.setStatus(name, "กำลังสแกน" + if (adapter.isLeCodedPhySupported) " (รองรับ Long Range)" else "")
                        } catch (e: Throwable) {
                            Hub.setStatus(name, "ผิดพลาด: ${e.message}")
                        }
                    }
                }
                delay(if (active) 300_000L else 5_000L) // เริ่มใหม่ทุก 5 นาที กันระบบหยุดสแกน
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun stop() {
        job?.cancel()
        runCatching {
            if (active) ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(cb)
        }
        active = false
    }
}

/* ------------------------------------------------------------ เซลลูลาร์ */
class CellScanner(private val ctx: Context) : Scanner {
    override val name = "เซลลูลาร์"
    private var job: Job? = null

    override fun start(scope: CoroutineScope) {
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        if (tm == null) { Hub.setStatus(name, "ไม่มีโมเด็ม"); return }
        if (!ctx.has(Manifest.permission.ACCESS_FINE_LOCATION)) { Hub.setStatus(name, "ไม่ได้รับสิทธิ์ตำแหน่ง"); return }
        job = scope.launch {
            while (isActive) { poll(tm); delay(4_000) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun poll(tm: TelephonyManager) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                tm.requestCellInfoUpdate(
                    ContextCompat.getMainExecutor(ctx),
                    object : TelephonyManager.CellInfoCallback() {
                        override fun onCellInfo(cells: MutableList<CellInfo>) = handle(cells)
                    },
                )
            } else handle(tm.allCellInfo.orEmpty())
        } catch (e: Throwable) { Hub.setStatus(name, "ผิดพลาด: ${e.message}") }
    }

    private fun handle(cells: List<CellInfo>) {
        Hub.setStatus(name, "พบ ${cells.size} เซลล์")
        val reg = cells.firstOrNull { it.isRegistered }
        if (reg != null) {
            Hub.servingRat.value = when {
                reg is CellInfoLte -> "LTE"
                Build.VERSION.SDK_INT >= 29 && reg is CellInfoNr -> "NR"
                reg is CellInfoWcdma -> "WCDMA"
                reg is CellInfoGsm -> "GSM"
                else -> "อื่นๆ"
            }
            Hub.servingCell.value = toSig(reg)?.name
        }
        for (c in cells) toSig(c)?.let { Hub.put(it) }
    }

    private fun toSig(c: CellInfo): Sig? {
        val reg = if (c.isRegistered) " (ใช้งานอยู่)" else ""
        if (c is CellInfoLte) {
            val id = c.cellIdentity
            val rsrp = c.cellSignalStrength.rsrp
            if (rsrp == Int.MAX_VALUE) return null
            val e = id.earfcn
            val (b, f) = lteBand(e)
            return Sig(
                "cell-lte-${id.pci}-$e", Band.CELL, "4G LTE B$b PCI ${id.pci}$reg", f, rsrp.toFloat(),
                detail = "EARFCN $e • ${f?.let { "%.1f MHz".format(it) } ?: "?"} • RSRQ ${c.cellSignalStrength.rsrq} dB",
            )
        }
        if (Build.VERSION.SDK_INT >= 29 && c is CellInfoNr) {
            val id = c.cellIdentity as CellIdentityNr
            val ss = c.cellSignalStrength as CellSignalStrengthNr
            val rsrp = ss.ssRsrp
            if (rsrp == Int.MAX_VALUE) return null
            val n = id.nrarfcn
            val f = nrFreq(n)
            return Sig(
                "cell-nr-${id.pci}-$n", Band.CELL, "5G NR PCI ${id.pci}$reg", f, rsrp.toFloat(),
                detail = "NR-ARFCN $n • ${"%.1f MHz".format(f)} • SS-RSRQ ${ss.ssRsrq} dB",
            )
        }
        if (c is CellInfoWcdma) {
            val id = c.cellIdentity
            val dbm = c.cellSignalStrength.dbm
            if (dbm == Int.MAX_VALUE) return null
            val f = id.uarfcn / 5.0
            return Sig("cell-3g-${id.psc}-${id.uarfcn}", Band.CELL, "3G WCDMA PSC ${id.psc}$reg", f, dbm.toFloat(),
                detail = "UARFCN ${id.uarfcn} • ${"%.1f MHz".format(f)}")
        }
        if (c is CellInfoGsm) {
            val id = c.cellIdentity
            val dbm = c.cellSignalStrength.dbm
            if (dbm == Int.MAX_VALUE) return null
            val a = id.arfcn
            val f = when (a) {
                in 0..124 -> 935.0 + 0.2 * a
                in 512..885 -> 1805.2 + 0.2 * (a - 512)
                else -> null
            }
            return Sig("cell-2g-${id.cid}-$a", Band.CELL, "2G GSM CID ${id.cid}$reg", f, dbm.toFloat(),
                detail = "ARFCN $a • ${f?.let { "%.1f MHz".format(it) } ?: "?"}")
        }
        return null
    }

    /** EARFCN -> (band, ความถี่ขาลง MHz) สำหรับย่านที่ใช้ในไทยเป็นหลัก */
    private fun lteBand(e: Int): Pair<String, Double?> {
        val t = listOf(
            B("1", 2110.0, 0, 0, 599), B("3", 1805.0, 1200, 1200, 1949), B("5", 869.0, 2400, 2400, 2649),
            B("8", 925.0, 3450, 3450, 3799), B("28", 758.0, 9210, 9210, 9659),
            B("38", 2570.0, 37750, 37750, 38249), B("40", 2300.0, 38650, 38650, 39649),
            B("41", 2496.0, 39650, 39650, 41589),
        )
        val b = t.firstOrNull { e in it.from..it.to } ?: return "?" to null
        return b.n to b.fLow + 0.1 * (e - b.off)
    }

    private class B(val n: String, val fLow: Double, val off: Int, val from: Int, val to: Int)

    private fun nrFreq(n: Int): Double = when {
        n < 600000 -> n * 0.005
        n < 2016667 -> 3000.0 + 0.015 * (n - 600000)
        else -> 24250.08 + 0.06 * (n - 2016667)
    }

    override fun stop() { job?.cancel() }
}

/* ------------------------------------------------------------------ GNSS */
class GnssScanner(private val ctx: Context) : Scanner {
    override val name = "GNSS"
    private val lm = ctx.getSystemService(LocationManager::class.java)
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = GeoStore.onLocation(location)
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("old API")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }
    private val cb = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(s: GnssStatus) {
            Hub.sats.value = (0 until s.satelliteCount).map { i ->
                Sat(
                    constellation = cons(s.getConstellationType(i)),
                    svid = s.getSvid(i),
                    cn0 = s.getCn0DbHz(i),
                    used = s.usedInFix(i),
                    freqMHz = if (s.hasCarrierFrequencyHz(i)) s.getCarrierFrequencyHz(i) / 1e6 else null,
                    az = s.getAzimuthDegrees(i),
                    el = s.getElevationDegrees(i),
                )
            }
            Hub.setStatus(name, "ดาวเทียม ${s.satelliteCount} ดวง (ใช้ ${(0 until s.satelliteCount).count { s.usedInFix(it) }})")
        }
    }

    @SuppressLint("MissingPermission")
    override fun start(scope: CoroutineScope) {
        if (lm == null) { Hub.setStatus(name, "ไม่มี GNSS"); return }
        if (!ctx.has(Manifest.permission.ACCESS_FINE_LOCATION)) { Hub.setStatus(name, "ไม่ได้รับสิทธิ์ตำแหน่ง"); return }
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) Hub.setStatus(name, "เปิดตำแหน่ง (GPS) ก่อน")
        else Hub.setStatus(name, "กำลังค้นหาดาวเทียม…")
        lm.registerGnssStatusCallback(cb, Handler(Looper.getMainLooper()))
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            runCatching { lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 0f, listener, Looper.getMainLooper()) }
        }
        // ตำแหน่งเริ่มต้นทันที: เอา last-known ที่ใหม่สุดจากทุกผู้ให้บริการ (กันหน้าจอค้าง "รอพิกัด")
        runCatching {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                .maxByOrNull { it.time }?.let { GeoStore.onLocation(it) }
        }
        // อัปเดตแบบ passive (ฟรี ไม่กินแบตเพิ่ม)
        runCatching { lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 2000L, 0f, listener, Looper.getMainLooper()) }
        // Android 12+ : ตัวรวมตำแหน่ง (fused) เร็วและแม่นกว่า ถ้ามี
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.allProviders.contains(LocationManager.FUSED_PROVIDER)) {
            runCatching { lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper()) }
        }
    }

    private fun cons(t: Int) = when (t) {
        GnssStatus.CONSTELLATION_GPS -> "GPS"
        GnssStatus.CONSTELLATION_GLONASS -> "GLONASS"
        GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou"
        GnssStatus.CONSTELLATION_GALILEO -> "Galileo"
        GnssStatus.CONSTELLATION_QZSS -> "QZSS"
        GnssStatus.CONSTELLATION_SBAS -> "SBAS"
        GnssStatus.CONSTELLATION_IRNSS -> "NavIC"
        else -> "อื่นๆ"
    }

    override fun stop() {
        runCatching { lm?.unregisterGnssStatusCallback(cb) }
        runCatching { lm?.removeUpdates(listener) }
    }
}

/* ------------------------------------------------------------- แม่เหล็ก */
class MagScanner(ctx: Context) : Scanner, SensorEventListener {
    override val name = "แม่เหล็ก"
    private val sm = ctx.getSystemService(SensorManager::class.java)

    override fun start(scope: CoroutineScope) {
        val m = sm ?: run { Hub.setStatus(name, "ไม่มีเซนเซอร์"); return }
        val s = m.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (s == null) { Hub.setStatus(name, "ไม่มีเซนเซอร์"); return }
        m.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
        Hub.setStatus(name, "กำลังวัด")
    }

    override fun onSensorChanged(e: SensorEvent) {
        val (x, y, z) = Triple(e.values[0], e.values[1], e.values[2])
        Hub.magUt.value = sqrt(x * x + y * y + z * z)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    override fun stop() { sm?.unregisterListener(this) }
}
