package com.stayhard.app.domain

import com.stayhard.app.domain.model.ScheduleMask
import com.stayhard.app.domain.time.DayClock
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DayClockTest {
    private val almaty = ZoneId.of("Asia/Almaty")
    private val instant = Instant.parse("2027-01-09T19:30:00Z") // 2027-01-10 00:30 in Almaty (UTC+5)

    @Test fun midnightBoundaryUsesLocalZone() {
        val clock = DayClock(Clock.fixed(instant, almaty))
        assertEquals(LocalDate.of(2027, 1, 10), clock.today())
    }

    @Test fun lateNightWorkoutCountsForPreviousDayWithDayStartHour() {
        val clock = DayClock(Clock.fixed(instant, almaty), dayStartHour = 4)
        assertEquals(LocalDate.of(2027, 1, 9), clock.today())
    }

    @Test fun sameInstantGivesDifferentDatesInDifferentZones_soStoredDateMustNotBeRecomputed() {
        val clock = DayClock(Clock.fixed(instant, almaty))
        assertEquals(LocalDate.of(2027, 1, 10), clock.logicalDate(instant, almaty))
        assertEquals(LocalDate.of(2027, 1, 9), clock.logicalDate(instant, ZoneId.of("UTC")))
    }

    @Test fun weekStartIsMonday() {
        val clock = DayClock(Clock.fixed(instant, almaty))
        assertEquals(LocalDate.of(2027, 1, 4), clock.weekStart(LocalDate.of(2027, 1, 10))) // Sunday -> Monday
        assertEquals(LocalDate.of(2027, 1, 4), clock.weekStart(LocalDate.of(2027, 1, 4)))
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsBadDayStart() { DayClock(dayStartHour = 12) }

    @Test fun scheduleMask() {
        val mon = ScheduleMask.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)
        assertTrue(ScheduleMask.isScheduled(mon, DayOfWeek.MONDAY))
        assertTrue(ScheduleMask.isScheduled(mon, DayOfWeek.FRIDAY))
        assertFalse(ScheduleMask.isScheduled(mon, DayOfWeek.SUNDAY))
        assertTrue(DayOfWeek.entries.all { ScheduleMask.isScheduled(ScheduleMask.DAILY, it) })
    }
}
