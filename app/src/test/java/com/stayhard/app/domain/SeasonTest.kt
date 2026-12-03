package com.stayhard.app.domain

import com.stayhard.app.domain.model.SeasonPresets
import com.stayhard.app.domain.model.SeasonState
import com.stayhard.app.domain.model.SeasonProgress
import com.stayhard.app.domain.model.phaseOn
import com.stayhard.app.domain.model.progressOn
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeasonTest {
    private val season = SeasonPresets.winterArc2026()

    @Test fun winterArcHas90Days() = assertEquals(90, season.totalDays)

    @Test fun beforeStart() =
        assertEquals(SeasonProgress.NotStarted(1), season.progressOn(LocalDate.of(2026, 11, 30)))

    @Test fun firstAndLastDay() {
        assertEquals(SeasonProgress.Active(1, 90), season.progressOn(LocalDate.of(2026, 12, 1)))
        assertEquals(SeasonProgress.Active(90, 90), season.progressOn(LocalDate.of(2027, 2, 28)))
    }

    @Test fun afterEnd() =
        assertEquals(SeasonProgress.Finished(90), season.progressOn(LocalDate.of(2027, 3, 1)))

    @Test fun phases() {
        assertEquals("Foundation", season.phaseOn(LocalDate.of(2026, 12, 15))?.title)
        assertEquals("Development", season.phaseOn(LocalDate.of(2027, 1, 1))?.title)
        assertEquals("Execution", season.phaseOn(LocalDate.of(2027, 2, 28))?.title)
        assertNull(season.phaseOn(LocalDate.of(2027, 3, 1)))
    }

    @Test fun stateIsDerivedFromDatesAndArchive() {
        assertEquals(SeasonState.UPCOMING, season.stateOn(LocalDate.of(2026, 11, 30)))
        assertEquals(SeasonState.ACTIVE, season.stateOn(LocalDate.of(2027, 1, 10)))
        assertEquals(SeasonState.ENDED, season.stateOn(LocalDate.of(2027, 3, 1)))
        assertEquals(SeasonState.ARCHIVED, season.copy(archived = true).stateOn(LocalDate.of(2027, 1, 10)))
    }
}
