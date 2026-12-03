package com.stayhard.app.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MergePolicyTest {
    private val fpA = "aaa"
    private val fpB = "bbb"

    private fun d(local: Long?, inc: Long, lfp: String? = fpA, ifp: String = fpB, tomb: Long? = null) =
        MergePolicy.decide(local, inc, if (local == null) null else lfp, ifp, tomb)

    @Test fun newRowIsInserted() = assertEquals(MergeAction.INSERT, d(null, 10))
    @Test fun newRowDeletedLaterIsSkipped() = assertEquals(MergeAction.SKIP_DELETED, d(null, 10, tomb = 20))
    @Test fun newRowDeletedAtSameTimeIsSkipped() = assertEquals(MergeAction.SKIP_DELETED, d(null, 10, tomb = 10))
    @Test fun rowEditedAfterDeletionResurrects() = assertEquals(MergeAction.INSERT, d(null, 30, tomb = 20))
    @Test fun sameContentIsIdenticalEvenWithDifferentTimestamps() = assertEquals(MergeAction.SKIP_IDENTICAL, d(10, 99, lfp = fpA, ifp = fpA))
    @Test fun newerIncomingUpdates() = assertEquals(MergeAction.UPDATE, d(10, 11))
    @Test fun olderIncomingKeepsLocal() = assertEquals(MergeAction.KEEP_LOCAL, d(11, 10))

    // audit 1c: equal time + different content must converge on both devices
    @Test fun tieIsBrokenByFingerprintAndBothDevicesPickTheSameWinner() {
        val onA = MergePolicy.decide(10, 10, "aaa", "bbb", null) // device A merges B's row
        val onB = MergePolicy.decide(10, 10, "bbb", "aaa", null) // device B merges A's row
        assertEquals(MergeAction.TIE_INCOMING_WINS, onA)  // bbb wins on A ...
        assertEquals(MergeAction.TIE_LOCAL_WINS, onB)     // ... and bbb (local) wins on B
    }

    @Test fun fingerprintIgnoresTimestampsAndNormalisesNumbers() {
        val a = mapOf("id" to "x", "value" to 5L, "createdAt" to 1L, "updatedAt" to 2L)
        val b = mapOf("id" to "x", "value" to 5.0, "createdAt" to 99L, "updatedAt" to 77L)
        assertEquals(Fingerprint.of(a), Fingerprint.of(b))
    }

    @Test fun fingerprintSeesContentChanges() {
        assertNotEquals(Fingerprint.of(mapOf("id" to "x", "value" to 5L)), Fingerprint.of(mapOf("id" to "x", "value" to 6L)))
        assertNotEquals(Fingerprint.of(mapOf("note" to "5")), Fingerprint.of(mapOf("note" to 5L))) // "5" != 5
        assertNotEquals(Fingerprint.of(mapOf("note" to null)), Fingerprint.of(mapOf("note" to "")))
    }
}
