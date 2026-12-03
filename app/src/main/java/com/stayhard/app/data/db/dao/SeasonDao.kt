package com.stayhard.app.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.stayhard.app.data.db.entity.DailyCheckinEntity
import com.stayhard.app.data.db.entity.MeasurementEntity
import com.stayhard.app.data.db.entity.MetricDefinitionEntity
import com.stayhard.app.data.db.entity.SeasonEntity
import com.stayhard.app.data.db.entity.SeasonPhaseEntity
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

data class BaselineVsFinal(
    val metricId: String,
    val name: String,
    val unit: String?,
    val higherIsBetter: Boolean,
    val baselineValue: Double,
    val finalValue: Double?,
)

@Dao
interface SeasonDao {
    // seasons
    @Insert suspend fun insert(season: SeasonEntity)
    @Update suspend fun update(season: SeasonEntity)
    /** Fails with a constraint error while measurements exist (RESTRICT) — archive instead. */
    @Delete suspend fun delete(season: SeasonEntity)
    @Query("SELECT * FROM season WHERE id = :id") suspend fun get(id: String): SeasonEntity?
    @Query("SELECT * FROM season ORDER BY startDate DESC") fun observeAll(): Flow<List<SeasonEntity>>
    @Query("SELECT * FROM season WHERE archivedAt IS NULL ORDER BY startDate DESC") fun observeNotArchived(): Flow<List<SeasonEntity>>
    @Query("UPDATE season SET archivedAt = :ts, updatedAt = :ts WHERE id = :id") suspend fun archive(id: String, ts: Long)
    @Query("UPDATE season SET archivedAt = NULL, updatedAt = :ts WHERE id = :id") suspend fun unarchive(id: String, ts: Long)

    // phases
    @Insert suspend fun insertPhase(phase: SeasonPhaseEntity)
    @Update suspend fun updatePhase(phase: SeasonPhaseEntity)
    @Delete suspend fun deletePhase(phase: SeasonPhaseEntity)
    @Query("SELECT * FROM season_phase WHERE seasonId = :seasonId ORDER BY position, createdAt, id") suspend fun phases(seasonId: String): List<SeasonPhaseEntity>

    // metrics
    @Insert suspend fun insertMetric(metric: MetricDefinitionEntity)
    @Update suspend fun updateMetric(metric: MetricDefinitionEntity)
    /** code is not unique: the oldest metric with this code is returned. */
    @Query("SELECT * FROM metric_definition WHERE code = :code ORDER BY createdAt, id LIMIT 1") suspend fun metricByCode(code: String): MetricDefinitionEntity?
    @Query("SELECT * FROM metric_definition WHERE archivedAt IS NULL ORDER BY name") fun observeMetrics(): Flow<List<MetricDefinitionEntity>>
    @Query("SELECT COUNT(*) FROM measurement WHERE metricId = :metricId") suspend fun measurementCount(metricId: String): Int

    // measurements
    @Insert suspend fun insertMeasurement(m: MeasurementEntity)
    @Update suspend fun updateMeasurement(m: MeasurementEntity)
    @Delete suspend fun deleteMeasurement(m: MeasurementEntity)
    @Query("SELECT * FROM measurement WHERE seasonId = :seasonId ORDER BY measuredOn, kind") suspend fun measurements(seasonId: String): List<MeasurementEntity>

    /** Earliest BASELINE vs latest FINAL per metric of one season. */
    @Query(
        """
        SELECT m.id AS metricId, m.name AS name, m.unit AS unit, m.higherIsBetter AS higherIsBetter,
               b.value AS baselineValue, f.value AS finalValue
        FROM metric_definition m
        JOIN measurement b ON b.id = (
            SELECT b2.id FROM measurement b2
            WHERE b2.seasonId = :seasonId AND b2.metricId = m.id AND b2.kind = 'BASELINE'
            ORDER BY b2.measuredOn ASC, b2.updatedAt ASC LIMIT 1)
        LEFT JOIN measurement f ON f.id = (
            SELECT f2.id FROM measurement f2
            WHERE f2.seasonId = :seasonId AND f2.metricId = m.id AND f2.kind = 'FINAL'
            ORDER BY f2.measuredOn DESC, f2.updatedAt DESC LIMIT 1)
        ORDER BY m.name
        """,
    )
    suspend fun baselineVsFinal(seasonId: String): List<BaselineVsFinal>

    // daily check-in (sleep / mood / energy / rest)
    @Insert suspend fun insertCheckin(c: DailyCheckinEntity)
    @Update suspend fun updateCheckin(c: DailyCheckinEntity)
    @Delete suspend fun deleteCheckin(c: DailyCheckinEntity)
    @Query("SELECT * FROM daily_checkin WHERE date = :date") suspend fun checkinOn(date: LocalDate): DailyCheckinEntity?
    @Query("SELECT * FROM daily_checkin WHERE date BETWEEN :from AND :to ORDER BY date") fun observeCheckins(from: LocalDate, to: LocalDate): Flow<List<DailyCheckinEntity>>
}
