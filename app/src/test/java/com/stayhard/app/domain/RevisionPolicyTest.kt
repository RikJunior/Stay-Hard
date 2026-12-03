package com.stayhard.app.domain

import com.stayhard.app.domain.model.RevisionDecision
import com.stayhard.app.domain.model.RevisionPolicy
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RevisionPolicyTest {
    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)
    private val existing = listOf(d(12, 1), d(12, 20))

    /** Records (entry dates) the fake store holds. */
    private fun counter(vararg records: LocalDate) = { from: LocalDate?, to: LocalDate? ->
        records.count { (from == null || !it.isBefore(from)) && (to == null || it.isBefore(to)) }
    }

    @Test fun editFromTodayWithoutRecordsInRangeIsAllowed() =
        assertEquals(RevisionDecision.Allowed, RevisionPolicy.decideSave(d(12, 25), existing, counter(d(12, 5), d(12, 22))))

    @Test fun backdatedRevisionOverLoggedEntriesNeedsConfirmation() {
        // audit 3b: R2 on Dec 10 would re-interpret the entry of Dec 12
        val r = RevisionPolicy.decideSave(d(12, 10), existing, counter(d(12, 5), d(12, 12)))
        assertEquals(RevisionDecision.NeedsConfirmation(1), r)
    }

    @Test fun backdatedRevisionOverEmptyRangeIsAllowed() =
        assertEquals(RevisionDecision.Allowed, RevisionPolicy.decideSave(d(12, 10), existing, counter(d(12, 5))))

    @Test fun editingSameDayRevisionCountsEntriesOfThatRevision() {
        // audit 3c: second edit on Dec 20 updates that day's revision; entry on Dec 22 is inside it
        assertEquals(RevisionDecision.NeedsConfirmation(1), RevisionPolicy.decideSave(d(12, 20), existing, counter(d(12, 22))))
        assertEquals(RevisionDecision.Allowed, RevisionPolicy.decideSave(d(12, 20), existing, counter(d(12, 5))))
    }

    @Test fun newEarliestRevisionAlsoAffectsEntriesBeforeTheOldFirst() {
        // audit 3a: entries before the first revision fall back to the earliest revision
        val r = RevisionPolicy.decideSave(d(11, 1), existing, counter(d(11, 28), d(12, 5)))
        assertEquals(RevisionDecision.NeedsConfirmation(1), r) // Nov 28 re-interpreted; Dec 5 stays with the old first revision
    }

    @Test fun firstEverRevisionIsAlwaysAllowed() =
        assertEquals(RevisionDecision.Allowed, RevisionPolicy.decideSave(d(12, 1), emptyList(), counter(d(11, 28))))

    @Test fun todayWithRecordMeansTomorrow() {
        assertEquals(d(12, 22), RevisionPolicy.defaultEffectiveFrom(d(12, 21), todayHasRecord = true))
        assertEquals(d(12, 21), RevisionPolicy.defaultEffectiveFrom(d(12, 21), todayHasRecord = false))
    }

    @Test fun cannotDeleteOnlyRevision() =
        assertTrue(RevisionPolicy.decideDelete(d(12, 1), listOf(d(12, 1)), counter()) is RevisionDecision.Rejected)

    @Test fun cannotDeleteMiddleRevisionThatOwnsEntries() { // audit 3e
        val three = listOf(d(12, 1), d(12, 10), d(12, 20))
        assertTrue(RevisionPolicy.decideDelete(d(12, 10), three, counter(d(12, 12))) is RevisionDecision.Rejected)
        assertEquals(RevisionDecision.Allowed, RevisionPolicy.decideDelete(d(12, 10), three, counter(d(12, 5), d(12, 25))))
    }

    @Test fun deletingFirstRevisionCountsEntriesThatFallBackToIt() {
        val three = listOf(d(12, 1), d(12, 10), d(12, 20))
        assertTrue(RevisionPolicy.decideDelete(d(12, 1), three, counter(d(11, 28))) is RevisionDecision.Rejected)
    }
}
