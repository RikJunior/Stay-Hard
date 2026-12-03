package com.stayhard.app.domain.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A period of the program. Winter Arc is only the first one; users can create more. */
data class SeasonPhase(
    val title: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
)

data class Season(
    val id: String,
    val name: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val phases: List<SeasonPhase> = emptyList(),
    val archived: Boolean = false,
) {
    init {
        require(!endDate.isBefore(startDate)) { "Season end must not be before start" }
    }

    val totalDays: Int get() = (ChronoUnit.DAYS.between(startDate, endDate) + 1).toInt()

    fun stateOn(date: LocalDate): SeasonState = when {
        archived -> SeasonState.ARCHIVED
        date.isBefore(startDate) -> SeasonState.UPCOMING
        date.isAfter(endDate) -> SeasonState.ENDED
        else -> SeasonState.ACTIVE
    }
}

sealed interface SeasonProgress {
    data class NotStarted(val daysUntilStart: Long) : SeasonProgress
    data class Active(val dayNumber: Int, val totalDays: Int) : SeasonProgress {
        val fraction: Float get() = dayNumber.toFloat() / totalDays
    }
    data class Finished(val totalDays: Int) : SeasonProgress
}

fun Season.progressOn(date: LocalDate): SeasonProgress = when {
    date.isBefore(startDate) ->
        SeasonProgress.NotStarted(ChronoUnit.DAYS.between(date, startDate))
    date.isAfter(endDate) -> SeasonProgress.Finished(totalDays)
    else -> SeasonProgress.Active(
        dayNumber = (ChronoUnit.DAYS.between(startDate, date) + 1).toInt(),
        totalDays = totalDays,
    )
}

fun Season.phaseOn(date: LocalDate): SeasonPhase? =
    phases.firstOrNull { !date.isBefore(it.startDate) && !date.isAfter(it.endDate) }

object SeasonPresets {
    /** Default first season; replaced by user-created seasons from the database in stage 4. */
    fun winterArc2026(): Season = Season(
        id = "winter-arc-2026",
        name = "Winter Arc",
        startDate = LocalDate.of(2026, 12, 1),
        endDate = LocalDate.of(2027, 2, 28),
        phases = listOf(
            SeasonPhase("Foundation", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)),
            SeasonPhase("Development", LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31)),
            SeasonPhase("Execution", LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28)),
        ),
    )
}
