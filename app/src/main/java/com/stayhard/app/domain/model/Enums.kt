package com.stayhard.app.domain.model

import java.time.DayOfWeek

/** Derived, never stored: only `archivedAt` is stored on a season. */
enum class SeasonState { UPCOMING, ACTIVE, ENDED, ARCHIVED }
enum class MeasurementKind { BASELINE, CHECKPOINT, FINAL }
enum class HabitType { CHECK, QUANTITY }
/** AT_LEAST: reach/exceed target. AT_MOST: stay at or below target. */
enum class TargetDirection { AT_LEAST, AT_MOST }
enum class ExerciseTracking { REPS, HOLD_SECONDS }
enum class WorkoutType { RUN, STRENGTH, OTHER }
enum class RunType { EASY, LONG, TEMPO, INTERVAL, RECOVERY, RACE }
enum class PlanStatus { PLANNED, SKIPPED }
enum class GoalStatus { ACTIVE, ACHIEVED, ABANDONED }
enum class RecordType { RUN_TIME_FOR_DISTANCE, EXERCISE_MAX_REPS, EXERCISE_MAX_HOLD, EXERCISE_MAX_WEIGHT }
enum class JarType { COOKIE, SHIT }
enum class DiscomfortStatus { PLANNED, DONE, SKIPPED }
enum class Ring { EARTH, WATER, FIRE, WIND, VOID }

/** Bit 0 = Monday … bit 6 = Sunday. */
object ScheduleMask {
    const val DAILY = 127
    fun isScheduled(mask: Int, day: DayOfWeek): Boolean = (mask shr (day.value - 1)) and 1 == 1
    fun of(vararg days: DayOfWeek): Int = days.fold(0) { acc, d -> acc or (1 shl (d.value - 1)) }
}
