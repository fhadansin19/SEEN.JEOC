package com.seen.jeoc.scan

import android.os.ParcelUuid
import com.seen.jeoc.Band
import com.seen.jeoc.Drone
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Hub
import com.seen.jeoc.Kind
import com.seen.jeoc.Sig

/**
 * ถอดรหัส Drone Remote ID (ASTM F3411 / ASD-STAN EN 4709-002)
 * - BLE: Service Data UUID 0xFFFA, ไบต์แรก = 0x0D
 * - Wi-Fi Beacon: Vendor IE OUI FA:0B:BC ชนิด 0x0D
 */
object RemoteId {
    val BLE_UUID: ParcelUuid = ParcelUuid.fromString("0000fffa-0000-1000-8000-00805f9b34fb")

    fun parseBle(data: ByteArray, mac: String, rssi: Int) {
        if (data.size < 3 || u(data, 0) != 0x0D) return
        handle(data, 2, "ble-$mac", "BLE Remote ID", rssi, Band.BLE, 2440.0, mac)
    }

    /** b = ข้อมูลใน Vendor Specific IE (ไม่รวม id/length) */
    fun parseWifiIe(b: ByteArray, mac: String, rssi: Int, freq: Double) {
        if (b.size < 6) return
        if (u(b, 0) != 0xFA || u(b, 1) != 0x0B || u(b, 2) != 0xBC || u(b, 3) != 0x0D) return
        val band = if (freq < 3000) Band.WIFI24 else Band.WIFI5
        handle(b, 5, "wifi-$mac", "Wi-Fi Beacon Remote ID", rssi, band, freq, mac)
    }

    private fun handle(b: ByteArray, off: Int, key: String, src: String, rssi: Int, band: Band, freq: Double, mac: String) {
        val d = (Hub.drones.value[key] ?: Drone(key, src)).copy()
        try { parse(b, off, d, 0) } catch (_: Throwable) { }
        d.rssi = rssi
        d.seen = System.currentTimeMillis()
        Hub.putDrone(d)
        GeoStore.onDrone(d)
        Hub.put(
            Sig(
                id = "rid-$key", band = band, name = "โดรน " + (d.uasId ?: mac),
                freqMHz = freq, level = rssi.toFloat(), kind = Kind.DRONE,
                detail = src + (d.lat?.let { " • %.5f, %.5f".format(it, d.lon ?: 0.0) } ?: ""),
            )
        )
    }

    private fun parse(b: ByteArray, off: Int, d: Drone, depth: Int) {
        if (off >= b.size) return
        val type = (u(b, off) and 0xF0) shr 4
        if (type == 0xF) { // Message Pack
            if (depth > 0 || off + 3 > b.size) return
            val size = u(b, off + 1).takeIf { it > 0 } ?: 25
            val n = u(b, off + 2)
            for (i in 0 until n) {
                val o = off + 3 + i * size
                if (o + size <= b.size) parse(b, o, d, depth + 1)
            }
            return
        }
        if (off + 25 > b.size) return
        when (type) {
            0 -> { // Basic ID
                d.uaType = u(b, off + 1) and 0x0F
                ascii(b, off + 2, 20).takeIf { it.isNotBlank() }?.let { d.uasId = it }
            }
            1 -> { // Location / Vector
                val flags = u(b, off + 1)
                val ew = (flags shr 1) and 1
                val mult = flags and 1
                val dir = u(b, off + 2)
                if (dir <= 179) d.heading = dir + if (ew == 1) 180 else 0
                val sp = u(b, off + 3)
                if (sp != 255) d.speed = if (mult == 0) sp * 0.25f else sp * 0.75f + 63.75f
                val lat = i32(b, off + 5) * 1e-7
                val lon = i32(b, off + 9) * 1e-7
                if (lat != 0.0 || lon != 0.0) { d.lat = lat; d.lon = lon }
                alt(u16(b, off + 15))?.let { d.altM = it }
                alt(u16(b, off + 17))?.let { d.heightM = it }
            }
            3 -> ascii(b, off + 2, 23).takeIf { it.isNotBlank() }?.let { d.selfId = it }
            4 -> { // System: ตำแหน่งผู้บังคับ
                val lat = i32(b, off + 2) * 1e-7
                val lon = i32(b, off + 6) * 1e-7
                if (lat != 0.0 || lon != 0.0) { d.opLat = lat; d.opLon = lon }
            }
            5 -> ascii(b, off + 2, 20).takeIf { it.isNotBlank() }?.let { d.operatorId = it }
        }
    }

    private fun alt(v: Int): Float? = if (v == 0) null else v * 0.5f - 1000f
    private fun u(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun u16(b: ByteArray, i: Int) = u(b, i) or (u(b, i + 1) shl 8)
    private fun i32(b: ByteArray, i: Int) =
        u(b, i) or (u(b, i + 1) shl 8) or (u(b, i + 2) shl 16) or (u(b, i + 3) shl 24)

    private fun ascii(b: ByteArray, off: Int, len: Int): String {
        val sb = StringBuilder()
        for (i in off until minOf(off + len, b.size)) {
            val c = u(b, i)
            if (c == 0) break
            if (c in 32..126) sb.append(c.toChar())
        }
        return sb.toString().trim()
    }
}
