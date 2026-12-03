package com.stayhard.app.domain

import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdsTest {
    @Test fun uuidV5MatchesPublishedTestVector() {
        // RFC 4122 DNS namespace + "python.org" (value confirmed with Python's uuid.uuid5)
        val dns = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8")
        assertEquals("886313e1-3b8a-5372-9b90-0c9aee199e5d", Ids.uuidV5(dns, "python.org"))
    }

    // Golden values: if these change, every deterministic id ever issued changes. Never edit them.
    @Test fun goldenIdsAreStable() {
        assertEquals("0422d9cc-99f0-5214-872f-817b537114ba", Ids.forKey("habit_entry", "h1", "2026-12-02"))
        assertEquals("7cf003d7-65ce-564f-ba43-1ea72c70b1a4", Ids.forKey("daily_checkin", "2026-12-02"))
        assertEquals("ea4c70fe-5928-592f-a538-07b2c8cfe27c", Ids.forKey("principle_focus", "2027-01", 3))
    }

    @Test fun sameLogicalKeyGivesSameIdRegardlessOfPartType() {
        val a = Ids.forKey("habit_entry", "h1", LocalDate.of(2026, 12, 2))
        val b = Ids.forKey("habit_entry", "h1", "2026-12-02")
        assertEquals(a, b)
        assertEquals(Ids.forKey("principle_focus", "2027-01", 3), Ids.forKey("principle_focus", "2027-01", 3L))
    }

    @Test fun differentTableOrPartsGiveDifferentIds() {
        assertNotEquals(Ids.forKey("habit_entry", "h1", "2026-12-02"), Ids.forKey("goal_checkin", "h1", "2026-12-02"))
        assertNotEquals(Ids.forKey("habit_entry", "h1", "2026-12-02"), Ids.forKey("habit_entry", "h2", "2026-12-02"))
        assertNotEquals(Ids.forKey("habit_entry", "h1", "2026-12-02"), Ids.forKey("habit_entry", "h1", "2026-12-03"))
    }

    @Test fun partsCannotBeShiftedAcrossBoundaries() =
        assertNotEquals(Ids.forKey("t", "ab", "c"), Ids.forKey("t", "a", "bc"))

    @Test fun randomIdsAreUnique() = assertNotEquals(Ids.new(), Ids.new())

    @Test fun idsAreValidUuids() = assertTrue(UUID.fromString(Ids.forKey("t", "x")).version() == 5)
}
