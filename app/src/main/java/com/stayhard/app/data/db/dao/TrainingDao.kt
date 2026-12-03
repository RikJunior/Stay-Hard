package com.stayhard.app.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.stayhard.app.data.db.entity.ExerciseEntity
import com.stayhard.app.data.db.entity.ExerciseRevisionEntity
import com.stayhard.app.data.db.entity.PersonalRecordEntity
import com.stayhard.app.data.db.entity.PlannedSetEntity
import com.stayhard.app.data.db.entity.PlannedWorkoutEntity
import com.stayhard.app.data.db.entity.StrengthSetEntity
import com.stayhard.app.data.db.entity.WorkoutEntity
import com.stayhard.app.domain.model.ExerciseTracking
import com.stayhard.app.domain.model.PlanStatus
import com.stayhard.app.domain.model.WorkoutType
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

data class ExerciseDefinition(
    val exerciseId: String,
    val sortOrder: Int,
    val archivedAt: Long?,
    val name: String,
    val tracking: ExerciseTracking,
    val allowsAddedWeight: Boolean,
    val effectiveFrom: LocalDate,
)

data class WorkoutPlanVsActual(
    val plannedId: String,
    val plannedDate: LocalDate,
    val type: WorkoutType,
    val planStatus: PlanStatus,
    val skipReason: String?,
    val plannedDistanceMeters: Int?,
    val plannedDurationSeconds: Int?,
    val workoutId: String?,
    val actualDate: LocalDate?,
    val actualDistanceMeters: Int?,
    val actualDurationSeconds: Int?,
    val rpe: Int?,
)

data class SetPlanVsActual(
    val plannedSetId: String,
    val exerciseId: String,
    val targetSets: Int,
    val targetReps: Int?,
    val targetHoldSeconds: Int?,
    val targetAddedWeightKg: Double?,
    val actualSets: Int,
    val actualTotalReps: Int?,
    val actualTotalHoldSeconds: Int?,
)

@Dao
interface TrainingDao {
    // exercises
    @Insert suspend fun insertExercise(e: ExerciseEntity)
    @Update suspend fun updateExercise(e: ExerciseEntity)
    /** Fails (RESTRICT) when sets or plans reference it. */
    @Delete suspend fun deleteExercise(e: ExerciseEntity)
    @Query("UPDATE exercise SET archivedAt = :ts, updatedAt = :ts WHERE id = :id") suspend fun archiveExercise(id: String, ts: Long)
    @Query("UPDATE exercise SET archivedAt = NULL, updatedAt = :ts WHERE id = :id") suspend fun unarchiveExercise(id: String, ts: Long)
    @Insert suspend fun insertExerciseRevision(r: ExerciseRevisionEntity)
    @Update suspend fun updateExerciseRevision(r: ExerciseRevisionEntity)
    @Query("SELECT * FROM exercise_revision WHERE exerciseId = :exerciseId AND effectiveFrom <= :date ORDER BY effectiveFrom DESC LIMIT 1")
    suspend fun exerciseRevisionInForce(exerciseId: String, date: LocalDate): ExerciseRevisionEntity?
    @Query(
        """
        SELECT * FROM exercise_revision WHERE exerciseId = :exerciseId
        ORDER BY (effectiveFrom <= :date) DESC, CASE WHEN effectiveFrom <= :date THEN effectiveFrom END DESC, effectiveFrom ASC LIMIT 1
        """,
    )
    suspend fun exerciseRevisionForDisplay(exerciseId: String, date: LocalDate): ExerciseRevisionEntity?

    /** Performed sets + planned sets of an exercise dated in [from, toExclusive); null bound = unbounded. */
    @Query(
        """
        SELECT (SELECT COUNT(*) FROM strength_set s JOIN workout w ON w.id = s.workoutId
                WHERE s.exerciseId = :exerciseId AND (:from IS NULL OR w.date >= :from) AND (:toExclusive IS NULL OR w.date < :toExclusive))
             + (SELECT COUNT(*) FROM planned_set ps JOIN planned_workout p ON p.id = ps.plannedWorkoutId
                WHERE ps.exerciseId = :exerciseId AND (:from IS NULL OR p.date >= :from) AND (:toExclusive IS NULL OR p.date < :toExclusive))
        """,
    )
    suspend fun exerciseUsageInRange(exerciseId: String, from: LocalDate?, toExclusive: LocalDate?): Int

    @Query(
        """
        SELECT x.id AS exerciseId, x.sortOrder AS sortOrder, x.archivedAt AS archivedAt, r.name AS name,
               r.tracking AS tracking, r.allowsAddedWeight AS allowsAddedWeight, r.effectiveFrom AS effectiveFrom
        FROM exercise x
        JOIN exercise_revision r ON r.exerciseId = x.id AND r.effectiveFrom = (
            SELECT MAX(r2.effectiveFrom) FROM exercise_revision r2 WHERE r2.exerciseId = x.id AND r2.effectiveFrom <= :date)
        WHERE (:includeArchived = 1 OR x.archivedAt IS NULL)
        ORDER BY x.sortOrder, r.name
        """,
    )
    fun observeExercises(date: LocalDate, includeArchived: Boolean): Flow<List<ExerciseDefinition>>

    // plan
    @Insert suspend fun insertPlanned(p: PlannedWorkoutEntity)
    @Update suspend fun updatePlanned(p: PlannedWorkoutEntity)
    /** Linked workout survives (SET_NULL); planned sets are removed with the plan (CASCADE). */
    @Delete suspend fun deletePlanned(p: PlannedWorkoutEntity)
    @Insert suspend fun insertPlannedSet(s: PlannedSetEntity)
    @Update suspend fun updatePlannedSet(s: PlannedSetEntity)
    @Delete suspend fun deletePlannedSet(s: PlannedSetEntity)
    @Query("SELECT * FROM planned_workout WHERE date BETWEEN :from AND :to ORDER BY date") fun observePlanned(from: LocalDate, to: LocalDate): Flow<List<PlannedWorkoutEntity>>
    @Query("SELECT * FROM planned_set WHERE plannedWorkoutId = :id ORDER BY position, createdAt, id") suspend fun plannedSets(id: String): List<PlannedSetEntity>

    // actual
    @Insert suspend fun insertWorkout(w: WorkoutEntity)
    @Update suspend fun updateWorkout(w: WorkoutEntity)
    @Delete suspend fun deleteWorkout(w: WorkoutEntity)
    @Insert suspend fun insertSet(s: StrengthSetEntity)
    @Update suspend fun updateSet(s: StrengthSetEntity)
    @Delete suspend fun deleteSet(s: StrengthSetEntity)
    @Query("SELECT * FROM workout WHERE date BETWEEN :from AND :to ORDER BY date, startTimeLocal") fun observeWorkouts(from: LocalDate, to: LocalDate): Flow<List<WorkoutEntity>>
    @Query("SELECT * FROM workout WHERE id = :id") suspend fun getWorkout(id: String): WorkoutEntity?
    @Query("SELECT * FROM strength_set WHERE workoutId = :workoutId ORDER BY setIndex, createdAt, id") suspend fun setsOf(workoutId: String): List<StrengthSetEntity>
    @Query("SELECT * FROM workout WHERE plannedWorkoutId IS NULL AND date BETWEEN :from AND :to ORDER BY date")
    suspend fun unplannedWorkouts(from: LocalDate, to: LocalDate): List<WorkoutEntity>

    @Query(
        """
        SELECT p.id AS plannedId, p.date AS plannedDate, p.type AS type, p.status AS planStatus, p.skipReason AS skipReason,
               p.plannedDistanceMeters AS plannedDistanceMeters, p.plannedDurationSeconds AS plannedDurationSeconds,
               w.id AS workoutId, w.date AS actualDate, w.distanceMeters AS actualDistanceMeters,
               w.durationSeconds AS actualDurationSeconds, w.rpe AS rpe
        FROM planned_workout p LEFT JOIN workout w ON w.plannedWorkoutId = p.id
        WHERE p.date BETWEEN :from AND :to ORDER BY p.date
        """,
    )
    suspend fun planVsActual(from: LocalDate, to: LocalDate): List<WorkoutPlanVsActual>

    @Query(
        """
        SELECT ps.id AS plannedSetId, ps.exerciseId AS exerciseId, ps.targetSets AS targetSets, ps.targetReps AS targetReps,
               ps.targetHoldSeconds AS targetHoldSeconds, ps.targetAddedWeightKg AS targetAddedWeightKg,
               (SELECT COUNT(*) FROM strength_set s WHERE s.workoutId = w.id AND s.exerciseId = ps.exerciseId) AS actualSets,
               (SELECT SUM(s.reps) FROM strength_set s WHERE s.workoutId = w.id AND s.exerciseId = ps.exerciseId) AS actualTotalReps,
               (SELECT SUM(s.holdSeconds) FROM strength_set s WHERE s.workoutId = w.id AND s.exerciseId = ps.exerciseId) AS actualTotalHoldSeconds
        FROM planned_set ps JOIN workout w ON w.plannedWorkoutId = ps.plannedWorkoutId
        WHERE ps.plannedWorkoutId = :plannedWorkoutId ORDER BY ps.position
        """,
    )
    suspend fun setPlanVsActual(plannedWorkoutId: String): List<SetPlanVsActual>

    // personal records
    @Insert suspend fun insertRecord(r: PersonalRecordEntity)
    @Update suspend fun updateRecord(r: PersonalRecordEntity)
    @Delete suspend fun deleteRecord(r: PersonalRecordEntity)
    @Query("SELECT * FROM personal_record ORDER BY achievedOn DESC") fun observeRecords(): Flow<List<PersonalRecordEntity>>
    @Query("SELECT * FROM personal_record WHERE recordType = 'RUN_TIME_FOR_DISTANCE' AND distanceMeters = :meters ORDER BY value ASC LIMIT 1")
    suspend fun bestRunTime(meters: Int): PersonalRecordEntity?
    @Query("SELECT * FROM personal_record WHERE recordType = :type AND exerciseId = :exerciseId ORDER BY value DESC LIMIT 1")
    suspend fun bestForExercise(type: String, exerciseId: String): PersonalRecordEntity?
}
