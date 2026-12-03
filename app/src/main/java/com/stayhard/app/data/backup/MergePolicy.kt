package com.stayhard.app.data.backup

import java.security.MessageDigest

enum class MergeAction { INSERT, UPDATE, SKIP_IDENTICAL, KEEP_LOCAL, TIE_INCOMING_WINS, TIE_LOCAL_WINS, SKIP_DELETED }

/** Content fingerprint that ignores createdAt/updatedAt; numbers are normalised (5 == 5.0). */
object Fingerprint {
    private val EXCLUDED = setOf("createdAt", "updatedAt")

    fun of(row: Map<String, Any?>): String {
        val sb = StringBuilder()
        for (k in row.keys.sorted()) {
            if (k in EXCLUDED) continue
            sb.append(k).append('=').append(canon(row[k])).append('\n')
        }
        return MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    internal fun canon(v: Any?): String = when (v) {
        null -> "~"
        is Number -> {
            val d = v.toDouble()
            "n:" + if (d == Math.rint(d) && Math.abs(d) < 1e15) d.toLong().toString() else d.toString()
        }
        else -> "s:$v"
    }
}

/**
 * Pure conflict rule of merge-import (no database, unit-testable on the JVM).
 *  - local row absent: insert, unless a tombstone at least as new as the incoming row says it was deleted;
 *  - same content (timestamps ignored): nothing to do;
 *  - newer updatedAt wins; an older incoming row never overwrites;
 *  - equal updatedAt, different content: DETERMINISTIC tie-break by content fingerprint (the larger wins), so both
 *    devices pick the same winner and converge. The loser is still reported.
 */
object MergePolicy {
    fun decide(
        localUpdatedAt: Long?,
        incomingUpdatedAt: Long,
        localFingerprint: String?,
        incomingFingerprint: String,
        tombstoneAt: Long?,
    ): MergeAction = when {
        localUpdatedAt == null ->
            if (tombstoneAt != null && tombstoneAt >= incomingUpdatedAt) MergeAction.SKIP_DELETED else MergeAction.INSERT
        localFingerprint == incomingFingerprint -> MergeAction.SKIP_IDENTICAL
        incomingUpdatedAt > localUpdatedAt -> MergeAction.UPDATE
        incomingUpdatedAt < localUpdatedAt -> MergeAction.KEEP_LOCAL
        incomingFingerprint > (localFingerprint ?: "") -> MergeAction.TIE_INCOMING_WINS
        else -> MergeAction.TIE_LOCAL_WINS
    }
}
