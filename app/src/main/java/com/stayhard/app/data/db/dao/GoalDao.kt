package com.stayhard.app.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.stayhard.app.data.db.entity.GoalCheckinEntity
import com.stayhard.app.data.db.entity.GoalEntity
import com.stayhard.app.data.db.entity.GoalRevisionEntity
import com.stayhard.app.domain.model.GoalStatus
import com.stayhard.app.domain.model.TargetDirection
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** A check-in together with the goal definition that applied on its date. */
data class GoalCheckinResult(
    val goalId: String,
    val date: LocalDate,
    val value: Double,
    val title: String,
    val unit: String?,
    val direction: TargetDirection,
    val targetValue: Double,
    val deadline: LocalDate?,
)

data class GoalProgress(
    val goalId: String,
    val seasonId: String?,
    val status: GoalStatus,
    val achievedOn: LocalDate?,
    val archivedAt: Long?,
    val title: String,
    val unit: String?,
    val direction: TargetDirection,
    val startValue: Double?,
    val targetValue: Double,
    val deadline: LocalDate?,
    val currentValue: Double?,
)

@Dao
interface GoalDao {
    @Insert suspend fun insertGoal(g: GoalEntity)
    @Update suspend fun updateGoal(g: GoalEntity)
    /** Fails (RESTRICT) when check-ins exist. */
    @Delete suspend fun deleteGoal(g: GoalEntity)
    @Query("UPDATE goal SET archivedAt = :ts, updatedAt = :ts WHERE id = :id") suspend fun archive(id: String, ts: Long)
    @Query("SELECT * FROM goal WHERE id = :id") suspend fun get(id: String): GoalEntity?

    @Insert suspend fun insertRevision(r: GoalRevisionEntity)
    @Update suspend fun updateRevision(r: GoalRevisionEntity)
    @Query("SELECT * FROM goal_revision WHERE goalId = :goalId ORDER BY effectiveFrom") suspend fun revisions(goalId: String): List<GoalRevisionEntity>
    @Query("SELECT * FROM goal_revision WHERE goalId = :goalId AND effectiveFrom <= :date ORDER BY effectiveFrom DESC LIMIT 1")
    suspend fun revisionInForce(goalId: String, date: LocalDate): GoalRevisionEntity?

    @Insert suspend fun insertCheckin(c: GoalCheckinEntity)
    @Update suspend fun updateCheckin(c: GoalCheckinEntity)
    @Delete suspend fun deleteCheckin(c: GoalCheckinEntity)
    @Query("SELECT * FROM goal_checkin WHERE goalId = :goalId ORDER BY date") suspend fun checkins(goalId: String): List<GoalCheckinEntity>
    @Query("SELECT * FROM goal_checkin WHERE goalId = :goalId AND date = :date") suspend fun checkin(goalId: String, date: LocalDate): GoalCheckinEntity?
    @Query("SELECT COUNT(*) FROM goal_checkin WHERE goalId = :goalId AND (:from IS NULL OR date >= :from) AND (:toExclusive IS NULL OR date < :toExclusive)")
    suspend fun checkinsInRange(goalId: String, from: LocalDate?, toExclusive: LocalDate?): Int
    @Query(
        """
        SELECT * FROM goal_revision WHERE goalId = :goalId
        ORDER BY (effectiveFrom <= :date) DESC, CASE WHEN effectiveFrom <= :date THEN effectiveFrom END DESC, effectiveFrom ASC LIMIT 1
        """,
    )
    suspend fun revisionForDisplay(goalId: String, date: LocalDate): GoalRevisionEntity?

    /** PLAN vs ACTUAL for goals; a check-in before the first revision falls back to the earliest revision. */
    @Query(
        """
        SELECT c.goalId AS goalId, c.date AS date, c.value AS value, r.title AS title, r.unit AS unit,
               r.direction AS direction, r.targetValue AS targetValue, r.deadline AS deadline
        FROM goal_checkin c
        JOIN goal_revision r ON r.goalId = c.goalId AND r.effectiveFrom = COALESCE(
            (SELECT MAX(r2.effectiveFrom) FROM goal_revision r2 WHERE r2.goalId = c.goalId AND r2.effectiveFrom <= c.date),
            (SELECT MIN(r3.effectiveFrom) FROM goal_revision r3 WHERE r3.goalId = c.goalId))
        WHERE c.goalId = :goalId ORDER BY c.date
        """,
    )
    suspend fun checkinPlanVsActual(goalId: String): List<GoalCheckinResult>

    @Query(
        """
        SELECT g.id AS goalId, g.seasonId AS seasonId, g.status AS status, g.achievedOn AS achievedOn, g.archivedAt AS archivedAt,
               r.title AS title, r.unit AS unit, r.direction AS direction, r.startValue AS startValue,
               r.targetValue AS targetValue, r.deadline AS deadline,
               (SELECT c.value FROM goal_checkin c WHERE c.goalId = g.id AND c.date <= :date ORDER BY c.date DESC LIMIT 1) AS currentValue
        FROM goal g
        JOIN goal_revision r ON r.goalId = g.id AND r.effectiveFrom = (
            SELECT MAX(r2.effectiveFrom) FROM goal_revision r2 WHERE r2.goalId = g.id AND r2.effectiveFrom <= :date)
        WHERE (:includeArchived = 1 OR g.archivedAt IS NULL)
        ORDER BY g.sortOrder, r.title
        """,
    )
    fun observeProgress(date: LocalDate, includeArchived: Boolean): Flow<List<GoalProgress>>
}
