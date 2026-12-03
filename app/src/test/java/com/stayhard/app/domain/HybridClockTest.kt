package com.stayhard.app.domain

import com.stayhard.app.domain.time.HybridClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridClockTest {
    private var wall = 1_000_000L
    private val day = 24L * 3600_000L
    private fun clock(initial: Long = 0L) = HybridClock({ wall }, initial, minPlausibleWallMillis = 0L)

    @Test fun followsWallClockWhenItMovesForward() {
        val c = clock()
        assertEquals(1_000_000L, c.now())
        wall = 2_000_000L
        assertEquals(2_000_000L, c.now())
    }

    @Test fun strictlyIncreasingWhenWallClockStandsStill() {
        val c = clock()
        val a = c.now(); val b = c.now(); val d = c.now()
        assertTrue(a < b && b < d)
    }

    @Test fun neverGoesBackwardsWhenUserSetsClockBack() {
        val c = clock()
        val before = c.now()
        wall -= 5 * day // user (or a bug) moves the system clock back
        assertTrue(c.now() > before)
    }

    @Test fun afterObservingRemoteStampLocalStampsAreNewer() {
        val c = clock()
        c.observe(wall + 3_600_000L) // another device, one hour ahead
        assertTrue(c.now() > wall + 3_600_000L)
    }

    @Test fun absurdFutureStampIsNotTrusted() {
        val c = clock()
        c.observe(wall + 400 * day) // device whose clock says year+1
        assertEquals(wall, c.now())
        assertTrue(c.isFuture(wall + 400 * day))
        assertFalse(c.isFuture(wall + day / 2))
    }

    @Test fun startsFromInitialHighWaterMark() {
        val c = clock(initial = wall + 10)
        assertEquals(wall + 11, c.now())
    }

    @Test fun highWaterMarkTracksLastStamp() {
        val c = clock()
        val s = c.now()
        assertEquals(s, c.highWaterMark())
    }

    // wall clock reset to the past (dead battery, manual change): stored 2026 stamps must not look like "future"
    @Test fun implausiblyOldWallClockDisablesFutureJudgementAndKeepsOrdering() {
        val stored2026 = HybridClock.BUILD_FLOOR_MILLIS + 5 * day
        val c = HybridClock({ 946_684_800_000L /* year 2000 */ }, 0L)
        assertFalse(c.wallLooksValid())
        assertFalse(c.isFuture(stored2026))
        c.observe(stored2026)
        assertTrue(c.now() > stored2026)
    }

    @Test fun plausibleWallClockStillJudgesFarFutureStamps() {
        val c = HybridClock({ HybridClock.BUILD_FLOOR_MILLIS + day }, 0L)
        assertTrue(c.wallLooksValid())
        assertTrue(c.isFuture(HybridClock.BUILD_FLOOR_MILLIS + 400 * day))
    }
}
