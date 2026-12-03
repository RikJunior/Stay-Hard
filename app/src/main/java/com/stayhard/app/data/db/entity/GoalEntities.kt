package com.stayhard.app.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.stayhard.app.domain.model.GoalStatus
import com.stayhard.app.domain.model.TargetDirection
import java.time.LocalDate

@Entity(
    tableName = "goal",
    foreignKeys = [ForeignKey(entity = SeasonEntity::class, parentColumns = ["id"], childColumns = ["seasonId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("seasonId")],
)
data class GoalEntity(
    @PrimaryKey val id: String,
    val seasonId: String? = null,
    val status: GoalStatus = GoalStatus.ACTIVE,
    val achievedOn: LocalDate? = null,
    val sortOrder: Int = 0,
    val archivedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** PLAN side of a goal: title, unit, start/target value, deadline — versioned by effectiveFrom. */
@Entity(
    tableName = "goal_revision",
    foreignKeys = [ForeignKey(entity = GoalEntity::class, parentColumns = ["id"], childColumns = ["goalId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["goalId", "effectiveFrom"], unique = true)],
)
data class GoalRevisionEntity(
    @PrimaryKey val id: String,
    val goalId: String,
    val effectiveFrom: LocalDate,
    val title: String,
    val description: String? = null,
    val unit: String? = null,
    val direction: TargetDirection = TargetDirection.AT_LEAST,
    val startValue: Double? = null,
    val targetValue: Double,
    val deadline: LocalDate? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** ACTUAL side: measured progress values. */
@Entity(
    tableName = "goal_checkin",
    foreignKeys = [ForeignKey(entity = GoalEntity::class, parentColumns = ["id"], childColumns = ["goalId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(value = ["goalId", "date"], unique = true)],
)
data class GoalCheckinEntity(
    @PrimaryKey val id: String,
    val goalId: String,
    val date: LocalDate,
    val value: Double,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)
