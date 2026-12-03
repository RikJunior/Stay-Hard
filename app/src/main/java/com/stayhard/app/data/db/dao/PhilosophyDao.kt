package com.stayhard.app.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.stayhard.app.data.db.entity.CommitmentCheckEntity
import com.stayhard.app.data.db.entity.CommitmentEntity
import com.stayhard.app.data.db.entity.ExcuseLogEntity
import com.stayhard.app.data.db.entity.ExcuseTypeEntity
import com.stayhard.app.data.db.entity.PrincipleFavoriteEntity
import com.stayhard.app.data.db.entity.PrincipleFocusEntity
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

data class ExcuseCount(val excuseTypeId: String, val label: String, val occurrences: Int)

@Dao
interface PhilosophyDao {
    // accountability mirror
    @Insert suspend fun insertCommitment(e: CommitmentEntity)
    @Update suspend fun updateCommitment(e: CommitmentEntity)
    @Delete suspend fun deleteCommitment(e: CommitmentEntity)
    @Query("UPDATE commitment SET archivedAt = :ts, updatedAt = :ts WHERE id = :id") suspend fun archiveCommitment(id: String, ts: Long)
    @Query("SELECT * FROM commitment WHERE archivedAt IS NULL ORDER BY sortOrder, createdAt") fun observeActiveCommitments(): Flow<List<CommitmentEntity>>
    @Insert suspend fun insertCommitmentCheck(e: CommitmentCheckEntity)
    @Update suspend fun updateCommitmentCheck(e: CommitmentCheckEntity)
    @Delete suspend fun deleteCommitmentCheck(e: CommitmentCheckEntity)
    @Query("SELECT * FROM commitment_check WHERE commitmentId = :id AND date BETWEEN :from AND :to ORDER BY date")
    suspend fun commitmentChecks(id: String, from: LocalDate, to: LocalDate): List<CommitmentCheckEntity>

    // excuse tracker
    @Insert suspend fun insertExcuseType(e: ExcuseTypeEntity)
    @Update suspend fun updateExcuseType(e: ExcuseTypeEntity)
    @Query("SELECT * FROM excuse_type WHERE archivedAt IS NULL ORDER BY label") fun observeExcuseTypes(): Flow<List<ExcuseTypeEntity>>
    @Insert suspend fun insertExcuseLog(e: ExcuseLogEntity)
    @Update suspend fun updateExcuseLog(e: ExcuseLogEntity)
    @Delete suspend fun deleteExcuseLog(e: ExcuseLogEntity)
    @Query(
        """
        SELECT t.id AS excuseTypeId, t.label AS label, COUNT(l.id) AS occurrences
        FROM excuse_type t JOIN excuse_log l ON l.excuseTypeId = t.id
        WHERE l.date BETWEEN :from AND :to GROUP BY t.id ORDER BY occurrences DESC
        """,
    )
    suspend fun excuseCounts(from: LocalDate, to: LocalDate): List<ExcuseCount>

    // dokkodo (reflections on rings/principles live in ReflectionDao notes)
    @Insert suspend fun insertFavorite(e: PrincipleFavoriteEntity)
    @Delete suspend fun deleteFavorite(e: PrincipleFavoriteEntity)
    @Query("SELECT * FROM principle_favorite") fun observeFavorites(): Flow<List<PrincipleFavoriteEntity>>
    @Insert suspend fun insertFocus(e: PrincipleFocusEntity)
    @Delete suspend fun deleteFocus(e: PrincipleFocusEntity)
    @Query("SELECT * FROM principle_focus WHERE month = :month") fun observeFocus(month: String): Flow<List<PrincipleFocusEntity>>
}
