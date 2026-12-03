package com.stayhard.app.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.stayhard.app.domain.model.ExerciseTracking
import com.stayhard.app.domain.model.PlanStatus
import com.stayhard.app.domain.model.RecordType
import com.stayhard.app.domain.model.RunType
import com.stayhard.app.domain.model.WorkoutType
import java.time.LocalDate

/** Canonical units everywhere: meters, seconds, kilograms. Display units are a UI concern. */
@Entity(tableName = "exercise", indices = [Index("archivedAt")])
data class ExerciseEntity(
    @PrimaryKey val id: String,
    val sortOrder: Int = 0,
    val archivedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "exercise_revision",
    foreignKeys = [ForeignKey(entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exerciseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["exerciseId", "effectiveFrom"], unique = true)],
)
data class ExerciseRevisionEntity(
    @PrimaryKey val id: String,
    val exerciseId: String,
    val effectiveFrom: LocalDate,
    val name: String,
    val tracking: ExerciseTracking,
    val allowsAddedWeight: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

/** PLAN: an intended session. "Done" is derived from a linked [WorkoutEntity]; only SKIPPED is stored. */
@Entity(tableName = "planned_workout", indices = [Index("date")])
data class PlannedWorkoutEntity(
    @PrimaryKey val id: String,
    val date: LocalDate,
    val type: WorkoutType,
    val title: String? = null,
    val runType: RunType? = null,
    val plannedDistanceMeters: Int? = null,
    val plannedDurationSeconds: Int? = null,
    val status: PlanStatus = PlanStatus.PLANNED,
    val skipReason: String? = null,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "planned_set",
    foreignKeys = [
        ForeignKey(entity = PlannedWorkoutEntity::class, parentColumns = ["id"], childColumns = ["plannedWorkoutId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exerciseId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(value = ["plannedWorkoutId", "position"]), Index("exerciseId")], // position = ordering only
)
data class PlannedSetEntity(
    @PrimaryKey val id: String,
    val plannedWorkoutId: String,
    val exerciseId: String,
    val position: Int,
    val targetSets: Int,
    val targetReps: Int? = null,
    val targetHoldSeconds: Int? = null,
    val targetAddedWeightKg: Double? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * ACTUAL: a performed session. `date` is the user's local day, chosen at logging time.
 * `startTimeLocal` ("HH:mm") and `zoneId` are informational only. Pace is derived, never stored.
 */
@Entity(
    tableName = "workout",
    foreignKeys = [ForeignKey(entity = PlannedWorkoutEntity::class, parentColumns = ["id"], childColumns = ["plannedWorkoutId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index(value = ["plannedWorkoutId"], unique = true), Index("date")],
)
data class WorkoutEntity(
    @PrimaryKey val id: String,
    val date: LocalDate,
    val startTimeLocal: String? = null,
    val zoneId: String? = null,
    val type: WorkoutType,
    val title: String? = null,
    val runType: RunType? = null,
    val distanceMeters: Int? = null,
    val durationSeconds: Int? = null,
    val rpe: Int? = null,
    val note: String? = null,
    val plannedWorkoutId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "strength_set",
    foreignKeys = [
        ForeignKey(entity = WorkoutEntity::class, parentColumns = ["id"], childColumns = ["workoutId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exerciseId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(value = ["workoutId", "setIndex"]), Index("exerciseId")], // setIndex = ordering only
)
data class StrengthSetEntity(
    @PrimaryKey val id: String,
    val workoutId: String,
    val exerciseId: String,
    val setIndex: Int,
    val reps: Int? = null,
    val holdSeconds: Int? = null,
    val addedWeightKg: Double? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Records are events: they survive deletion of the workout they came from (SET_NULL). */
@Entity(
    tableName = "personal_record",
    foreignKeys = [
        ForeignKey(entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exerciseId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = WorkoutEntity::class, parentColumns = ["id"], childColumns = ["workoutId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("exerciseId"), Index("workoutId"), Index("recordType")],
)
data class PersonalRecordEntity(
    @PrimaryKey val id: String,
    val recordType: RecordType,
    val exerciseId: String? = null,
    val distanceMeters: Int? = null,
    val value: Double,
    val achievedOn: LocalDate,
    val workoutId: String? = null,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)
