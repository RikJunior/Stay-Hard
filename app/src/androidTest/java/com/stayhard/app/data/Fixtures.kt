package com.stayhard.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.stayhard.app.data.db.AppDatabase
import com.stayhard.app.data.db.entity.*
import com.stayhard.app.domain.Ids
import com.stayhard.app.domain.model.*
import java.time.LocalDate

const val NOW = 1_000L

fun newDb(): AppDatabase {
    val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    return Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
}

fun d(y: Int, m: Int, day: Int): LocalDate = LocalDate.of(y, m, day)

fun season(id: String = "s1") = SeasonEntity(id = id, name = "Winter Arc", startDate = d(2026, 12, 1), endDate = d(2027, 2, 28), createdAt = NOW, updatedAt = NOW)
fun habit(id: String = "h1") = HabitEntity(id = id, createdAt = NOW, updatedAt = NOW)
fun habitRev(id: String, habitId: String, from: LocalDate, name: String, unit: String? = null, target: Double? = null) =
    HabitRevisionEntity(id = id, habitId = habitId, effectiveFrom = from, name = name, type = HabitType.QUANTITY, unit = unit, targetValue = target, createdAt = NOW, updatedAt = NOW)
fun entry(id: String, habitId: String, date: LocalDate, value: Double, updatedAt: Long = NOW) =
    HabitEntryEntity(id = id, habitId = habitId, date = date, value = value, createdAt = NOW, updatedAt = updatedAt)
fun exercise(id: String = "x1") = ExerciseEntity(id = id, createdAt = NOW, updatedAt = NOW)
fun exRev(id: String, exerciseId: String, from: LocalDate, name: String) =
    ExerciseRevisionEntity(id = id, exerciseId = exerciseId, effectiveFrom = from, name = name, tracking = ExerciseTracking.REPS, createdAt = NOW, updatedAt = NOW)
fun planned(id: String, date: LocalDate, meters: Int? = 5000) =
    PlannedWorkoutEntity(id = id, date = date, type = WorkoutType.RUN, plannedDistanceMeters = meters, createdAt = NOW, updatedAt = NOW)
fun workout(id: String, date: LocalDate, planId: String? = null, meters: Int? = 4800, seconds: Int? = 1500) =
    WorkoutEntity(id = id, date = date, type = WorkoutType.RUN, distanceMeters = meters, durationSeconds = seconds, plannedWorkoutId = planId, createdAt = NOW, updatedAt = NOW)
fun metric(id: String = "m1", code: String = "pullups") =
    MetricDefinitionEntity(id = id, code = code, name = code, unit = "reps", higherIsBetter = true, createdAt = NOW, updatedAt = NOW)
fun measurement(id: String, seasonId: String, metricId: String, kind: MeasurementKind, value: Double, on: LocalDate) =
    MeasurementEntity(id = id, seasonId = seasonId, metricId = metricId, kind = kind, value = value, measuredOn = on, createdAt = NOW, updatedAt = NOW)

// ---- canonical (deterministic-id) variants: what repositories will create
fun canonRev(habitId: String, from: LocalDate, name: String, unit: String? = null, target: Double? = null) =
    habitRev(Ids.forKey("habit_revision", habitId, from), habitId, from, name, unit, target)
fun canonEntry(habitId: String, date: LocalDate, value: Double, updatedAt: Long = NOW) =
    entry(Ids.forKey("habit_entry", habitId, date), habitId, date, value, updatedAt)
fun canonMeasurement(seasonId: String, metricId: String, kind: MeasurementKind, value: Double, on: LocalDate) =
    measurement(Ids.forKey("measurement", seasonId, metricId, kind, on), seasonId, metricId, kind, value, on)
fun strengthSet(id: String, workoutId: String, exerciseId: String, index: Int, reps: Int = 5, updatedAt: Long = NOW) =
    StrengthSetEntity(id = id, workoutId = workoutId, exerciseId = exerciseId, setIndex = index, reps = reps, createdAt = NOW, updatedAt = updatedAt)
