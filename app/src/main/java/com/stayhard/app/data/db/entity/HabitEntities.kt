package com.stayhard.app.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.stayhard.app.domain.model.HabitType
import com.stayhard.app.domain.model.ScheduleMask
import com.stayhard.app.domain.model.TargetDirection
import java.time.LocalDate

/** Identity + lifecycle only. Everything user-visible lives in [HabitRevisionEntity]. */
@Entity(tableName = "habit", indices = [Index("archivedAt")])
data class HabitEntity(
    @PrimaryKey val id: String,
    val sortOrder: Int = 0,
    val archivedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * The PLAN side: a versioned definition (name, unit, target, schedule).
 * The revision in force on date D is the one with the greatest effectiveFrom <= D.
 */
@Entity(
    tableName = "habit_revision",
    foreignKeys = [ForeignKey(entity = HabitEntity::class, parentColumns = ["id"], childColumns = ["habitId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["habitId", "effectiveFrom"], unique = true)],
)
data class HabitRevisionEntity(
    @PrimaryKey val id: String,
    val habitId: String,
    val effectiveFrom: LocalDate,
    val name: String,
    val description: String? = null,
    val type: HabitType,
    val unit: String? = null,
    val targetValue: Double? = null,
    val direction: TargetDirection = TargetDirection.AT_LEAST,
    val scheduleMask: Int = ScheduleMask.DAILY,
    val createdAt: Long,
    val updatedAt: Long,
)

/** The ACTUAL side. A habit with entries can never be hard-deleted (RESTRICT) — archive it instead. */
@Entity(
    tableName = "habit_entry",
    foreignKeys = [ForeignKey(entity = HabitEntity::class, parentColumns = ["id"], childColumns = ["habitId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(value = ["habitId", "date"], unique = true), Index("date")],
)
data class HabitEntryEntity(
    @PrimaryKey val id: String,
    val habitId: String,
    val date: LocalDate,
    val value: Double,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)
