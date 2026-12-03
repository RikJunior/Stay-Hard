package com.stayhard.app.domain.time

import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Decides which calendar day an action belongs to *at the moment it is logged*.
 * The result is then stored as a plain LocalDate and never recomputed from a timestamp,
 * so changing time zone later cannot move history to a neighbouring day.
 * [dayStartHour] lets a 01:30 workout count for "yesterday" (0 = plain midnight).
 */
class DayClock(
    private val clock: Clock = Clock.systemDefaultZone(),
    private val dayStartHour: Int = 0,
) {
    init { require(dayStartHour in 0..11) { "dayStartHour must be 0..11" } }

    val zone: ZoneId get() = clock.zone

    fun today(): LocalDate = logicalDate(clock.instant(), clock.zone)

    fun logicalDate(instant: Instant, zone: ZoneId = clock.zone): LocalDate =
        instant.atZone(zone).minusHours(dayStartHour.toLong()).toLocalDate()

    fun weekStart(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
}
