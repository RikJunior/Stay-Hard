package com.stayhard.app.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.stayhard.app.data.db.entity.HabitEntity
import com.stayhard.app.data.db.entity.HabitEntryEntity
import com.stayhard.app.data.db.entity.HabitRevisionEntity
import com.stayhard.app.domain.model.HabitType
import com.stayhard.app.domain.model.TargetDirection
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** Habit identity joined with the revision in force on a given date. */
data class HabitDefinition(
    val habitId: String,
    val sortOrder: Int,
    val archivedAt: Long?,
    val name: String,
    val type: HabitType,
    val unit: String?,
    val targetValue: Double?,
    val direction: TargetDirection,
    val scheduleMask: Int,
    val effectiveFrom: LocalDate,
)

/** One actual entry together with the PLAN that applied on that day. */
data class HabitDayResult(
    val habitId: String,
    val date: LocalDate,
    val actualValue: Double,
    val name: String,
    val type: HabitType,
    val unit: String?,
    val plannedValue: Double?,
    val direction: TargetDirection,
    val scheduleMask: Int,
)

@Dao
interface HabitDao {
    @Insert suspend fun insertHabit(h: HabitEntity)
    @Update suspend fun updateHabit(h: HabitEntity)
    /** Fails (RESTRICT) when entries exist. Use [archive] for anything with history. */
    @Delete suspend fun deleteHabit(h: HabitEntity)
    @Query("UPDATE habit SET archivedAt = :ts, updatedAt = :ts WHERE id = :id") suspend fun archive(id: String, ts: Long)
    @Query("UPDATE habit SET archivedAt = NULL, updatedAt = :ts WHERE id = :id") suspend fun unarchive(id: String, ts: Long)
    @Query("SELECT * FROM habit WHERE id = :id") suspend fun getHabit(id: String): HabitEntity?

    @Insert suspend fun insertRevision(r: HabitRevisionEntity)
    /** In-place correction (typo fix). Rewrites how history is displayed — use insertRevision for real changes. */
    @Update suspend fun updateRevision(r: HabitRevisionEntity)
    @Query("SELECT * FROM habit_revision WHERE habitId = :habitId ORDER BY effectiveFrom") suspend fun revisions(habitId: String): List<HabitRevisionEntity>
    @Query("SELECT * FROM habit_revision WHERE habitId = :habitId AND effectiveFrom <= :date ORDER BY effectiveFrom DESC LIMIT 1")
    suspend fun revisionInForce(habitId: String, date: LocalDate): HabitRevisionEntity?
    /** Strict lookup, but a date before the first revision resolves to the earliest revision. */
    @Query(
        """
        SELECT * FROM habit_revision WHERE habitId = :habitId
        ORDER BY (effectiveFrom <= :date) DESC, CASE WHEN effectiveFrom <= :date THEN effectiveFrom END DESC, effectiveFrom ASC LIMIT 1
        """,
    )
    suspend fun revisionForDisplay(habitId: String, date: LocalDate): HabitRevisionEntity?

    @Query(
        """
        SELECT h.id AS habitId, h.sortOrder AS sortOrder, h.archivedAt AS archivedAt,
               r.name AS name, r.type AS type, r.unit AS unit, r.targetValue AS targetValue,
               r.direction AS direction, r.scheduleMask AS scheduleMask, r.effectiveFrom AS effectiveFrom
        FROM habit h
        JOIN habit_revision r ON r.habitId = h.id AND r.effectiveFrom = (
            SELECT MAX(r2.effectiveFrom) FROM habit_revision r2 WHERE r2.habitId = h.id AND r2.effectiveFrom <= :date)
        WHERE (:includeArchived = 1 OR h.archivedAt IS NULL)
        ORDER BY h.sortOrder, r.name
        """,
    )
    fun observeDefinitions(date: LocalDate, includeArchived: Boolean): Flow<List<HabitDefinition>>

    @Insert suspend fun insertEntry(e: HabitEntryEntity)
    @Update suspend fun updateEntry(e: HabitEntryEntity)
    @Delete suspend fun deleteEntry(e: HabitEntryEntity)
    @Query("SELECT * FROM habit_entry WHERE habitId = :habitId AND date = :date") suspend fun entry(habitId: String, date: LocalDate): HabitEntryEntity?
    @Query("SELECT * FROM habit_entry WHERE habitId = :habitId AND date BETWEEN :from AND :to ORDER BY date")
    suspend fun entriesBetween(habitId: String, from: LocalDate, to: LocalDate): List<HabitEntryEntity>
    @Query("SELECT COUNT(*) FROM habit_entry WHERE habitId = :habitId") suspend fun entryCount(habitId: String): Int
    @Query("SELECT MAX(date) FROM habit_entry WHERE habitId = :habitId") suspend fun lastEntryDate(habitId: String): LocalDate?
    /** Entries in [from, toExclusive); null bound = unbounded. Used by RevisionPolicy. */
    @Query("SELECT COUNT(*) FROM habit_entry WHERE habitId = :habitId AND (:from IS NULL OR date >= :from) AND (:toExclusive IS NULL OR date < :toExclusive)")
    suspend fun entriesInRange(habitId: String, from: LocalDate?, toExclusive: LocalDate?): Int

    /**
     * PLAN vs ACTUAL with no duplicated data: each entry is joined to the revision in force on its date;
     * an entry dated before the first revision falls back to the earliest revision (it is never dropped).
     */
    @Query(
        """
        SELECT e.habitId AS habitId, e.date AS date, e.value AS actualValue,
               r.name AS name, r.type AS type, r.unit AS unit, r.targetValue AS plannedValue,
               r.direction AS direction, r.scheduleMask AS scheduleMask
        FROM habit_entry e
        JOIN habit_revision r ON r.habitId = e.habitId AND r.effectiveFrom = COALESCE(
            (SELECT MAX(r2.effectiveFrom) FROM habit_revision r2 WHERE r2.habitId = e.habitId AND r2.effectiveFrom <= e.date),
            (SELECT MIN(r3.effectiveFrom) FROM habit_revision r3 WHERE r3.habitId = e.habitId))
        WHERE e.date BETWEEN :from AND :to
        ORDER BY e.date, r.name
        """,
    )
    suspend fun planVsActual(from: LocalDate, to: LocalDate): List<HabitDayResult>
}
