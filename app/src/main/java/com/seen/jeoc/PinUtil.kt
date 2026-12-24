package com.seen.jeoc

import java.security.MessageDigest

/** แฮช PIN แบบง่าย (เก็บเฉพาะแฮช ไม่เก็บ PIN ตรงๆ) */
object PinUtil {
    fun hash(pin: String): String {
        val b = MessageDigest.getInstance("SHA-256").digest(("seen.jeoc|$pin").toByteArray())
        return b.joinToString("") { "%02x".format(it) }
    }
    fun check(pin: String) = Prefs.pinLock.isNotEmpty() && hash(pin) == Prefs.pinLock
}
