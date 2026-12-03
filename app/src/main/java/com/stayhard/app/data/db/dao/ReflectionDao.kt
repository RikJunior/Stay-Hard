package com.stayhard.app.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.stayhard.app.data.db.entity.AfterActionReportEntity
import com.stayhard.app.data.db.entity.DiscomfortEntity
import com.stayhard.app.data.db.entity.NoteEntity
import com.stayhard.app.data.db.entity.JarEntryEntity
import com.stayhard.app.data.db.entity.JournalEntryEntity
import com.stayhard.app.data.db.entity.WeeklyReviewEntity
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

@Dao
interface ReflectionDao {
    @Insert suspend fun insertJournal(e: JournalEntryEntity)
    @Update suspend fun updateJournal(e: JournalEntryEntity)
    @Delete suspend fun deleteJournal(e: JournalEntryEntity)
    @Query("SELECT * FROM journal_entry WHERE date = :date") suspend fun journalOn(date: LocalDate): JournalEntryEntity?
    @Query("SELECT * FROM journal_entry ORDER BY date DESC") fun observeJournal(): Flow<List<JournalEntryEntity>>

    @Insert suspend fun insertNote(e: NoteEntity)
    @Update suspend fun updateNote(e: NoteEntity)
    @Delete suspend fun deleteNote(e: NoteEntity)
    @Query("SELECT * FROM note WHERE ring IS NULL AND principleNumber IS NULL ORDER BY date DESC, createdAt DESC") fun observePlainNotes(): Flow<List<NoteEntity>>
    @Query("SELECT * FROM note WHERE ring = :ring ORDER BY date DESC, createdAt DESC") fun observeRingNotes(ring: String): Flow<List<NoteEntity>>
    @Query("SELECT * FROM note WHERE principleNumber = :n ORDER BY date DESC, createdAt DESC") fun observePrincipleNotes(n: Int): Flow<List<NoteEntity>>

    @Insert suspend fun insertJar(e: JarEntryEntity)
    @Update suspend fun updateJar(e: JarEntryEntity)
    @Delete suspend fun deleteJar(e: JarEntryEntity)
    @Query("SELECT * FROM jar_entry WHERE jar = :jar ORDER BY date DESC, createdAt DESC") fun observeJar(jar: String): Flow<List<JarEntryEntity>>

    @Insert suspend fun insertAar(e: AfterActionReportEntity)
    @Update suspend fun updateAar(e: AfterActionReportEntity)
    @Delete suspend fun deleteAar(e: AfterActionReportEntity)
    @Query("SELECT * FROM after_action_report ORDER BY date DESC, createdAt DESC") fun observeAar(): Flow<List<AfterActionReportEntity>>

    @Insert suspend fun insertWeekly(e: WeeklyReviewEntity)
    @Update suspend fun updateWeekly(e: WeeklyReviewEntity)
    @Delete suspend fun deleteWeekly(e: WeeklyReviewEntity)
    @Query("SELECT * FROM weekly_review WHERE weekStart = :weekStart") suspend fun weeklyFor(weekStart: LocalDate): WeeklyReviewEntity?
    @Query("SELECT * FROM weekly_review ORDER BY weekStart DESC") fun observeWeekly(): Flow<List<WeeklyReviewEntity>>

    @Insert suspend fun insertDiscomfort(e: DiscomfortEntity)
    @Update suspend fun updateDiscomfort(e: DiscomfortEntity)
    @Delete suspend fun deleteDiscomfort(e: DiscomfortEntity)
    @Query("SELECT * FROM discomfort WHERE date = :date") suspend fun discomfortOn(date: LocalDate): DiscomfortEntity?
    @Query("SELECT * FROM discomfort WHERE date BETWEEN :from AND :to ORDER BY date") fun observeDiscomfort(from: LocalDate, to: LocalDate): Flow<List<DiscomfortEntity>>
}
