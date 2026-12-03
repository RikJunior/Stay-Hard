package com.stayhard.app.domain

import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

object Ids {
    /** Random id: for everything that has no stable logical key (workouts, habits, goals, notes, sets…). */
    fun new(): String = UUID.randomUUID().toString()

    /** Fixed forever: changing it would change every deterministic id ever issued. */
    private val NAMESPACE: UUID = UUID.fromString("6f1c2a52-7a1e-4b5e-9d0b-5a1d2f7c9e11")

    /**
     * Deterministic id (UUIDv5) for rows whose logical key is stable by meaning — "this habit on this day",
     * "the journal of this date". Two devices that create the same logical row get the SAME id, so merges and
     * tombstones address it correctly. NEVER use for rows that are merely similar (same name, same day).
     * Parts are normalised (integers as plain digits, dates ISO, enums by name) so Int/Long/String forms agree.
     */
    fun forKey(table: String, vararg parts: Any): String =
        uuidV5(NAMESPACE, buildString {
            append(table)
            for (p in parts) { append('\u001F'); append(keyPart(p)) }
        })

    internal fun keyPart(v: Any): String = when (v) {
        is LocalDate -> v.toString()
        is Enum<*> -> v.name
        is Number -> {
            val d = v.toDouble()
            if (d == Math.rint(d) && Math.abs(d) < 1e15) d.toLong().toString() else d.toString()
        }
        else -> v.toString()
    }

    internal fun uuidV5(namespace: UUID, name: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val ns = ByteArray(16)
        for (i in 0 until 8) {
            ns[i] = (namespace.mostSignificantBits ushr (8 * (7 - i))).toByte()
            ns[8 + i] = (namespace.leastSignificantBits ushr (8 * (7 - i))).toByte()
        }
        md.update(ns)
        md.update(name.toByteArray(Charsets.UTF_8))
        val h = md.digest()
        h[6] = ((h[6].toInt() and 0x0f) or 0x50).toByte()
        h[8] = ((h[8].toInt() and 0x3f) or 0x80).toByte()
        val hex = h.take(16).joinToString("") { "%02x".format(it) }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20, 32)}"
    }
}
