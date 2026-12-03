package com.stayhard.app.domain.model

import java.time.LocalDate

sealed interface RevisionDecision {
    data object Allowed : RevisionDecision
    /** Allowed only after the user confirms that [affectedRecords] already-logged records will be re-interpreted. */
    data class NeedsConfirmation(val affectedRecords: Int) : RevisionDecision
    data class Rejected(val reason: String) : RevisionDecision
}

/**
 * Rules for versioned definitions (habit / exercise / goal revisions).
 * A revision with effectiveFrom F applies to records dated in [F, nextRevision). The earliest revision also
 * applies to anything dated before it. A new/edited/deleted revision therefore re-interprets exactly the records
 * in that interval; the policy counts them via [countInRange] (from == null means "unbounded below",
 * toExclusive == null means "unbounded above").
 */
object RevisionPolicy {
    /** "From today", unless today already has a record: then "from tomorrow" so today's record keeps its old definition. */
    fun defaultEffectiveFrom(today: LocalDate, todayHasRecord: Boolean): LocalDate =
        if (todayHasRecord) today.plusDays(1) else today

    fun decideSave(
        newFrom: LocalDate,
        existingFrom: List<LocalDate>,
        countInRange: (from: LocalDate?, toExclusive: LocalDate?) -> Int,
    ): RevisionDecision {
        val sorted = existingFrom.sorted()
        if (sorted.isEmpty()) return RevisionDecision.Allowed
        val next = sorted.firstOrNull { it > newFrom }
        val from = if (sorted.none { it < newFrom }) null else newFrom
        val affected = countInRange(from, next)
        return if (affected == 0) RevisionDecision.Allowed else RevisionDecision.NeedsConfirmation(affected)
    }

    fun decideDelete(
        revisionFrom: LocalDate,
        existingFrom: List<LocalDate>,
        countInRange: (from: LocalDate?, toExclusive: LocalDate?) -> Int,
    ): RevisionDecision {
        val sorted = existingFrom.sorted()
        if (sorted.size <= 1) return RevisionDecision.Rejected("Нельзя удалить единственную версию")
        val next = sorted.firstOrNull { it > revisionFrom }
        val from = if (sorted.none { it < revisionFrom }) null else revisionFrom
        val affected = countInRange(from, next)
        return if (affected == 0) RevisionDecision.Allowed
        else RevisionDecision.Rejected("Удаление изменит трактовку $affected записей; удалить версию с историей нельзя")
    }
}
