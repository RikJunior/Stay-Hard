package com.stayhard.app.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.stayhard.app.domain.model.DiscomfortStatus
import com.stayhard.app.domain.model.JarType
import com.stayhard.app.domain.model.Ring
import java.time.LocalDate

@Entity(tableName = "journal_entry", indices = [Index(value = ["date"], unique = true)])
data class JournalEntryEntity(
    @PrimaryKey val id: String,
    val date: LocalDate,
    val wentWell: String? = null,
    val wentBadly: String? = null,
    val learned: String? = null,
    val feeling: String? = null,
    val changeTomorrow: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Free notes, Five Rings reflections and Dokkōdō reflections in one table.
 * At most one of `ring` / `principleNumber` is set (repository rule); both null = plain note.
 */
@Entity(tableName = "note", indices = [Index("date"), Index(value = ["ring", "date"]), Index(value = ["principleNumber", "date"])])
data class NoteEntity(
    @PrimaryKey val id: String,
    val date: LocalDate,
    val title: String? = null,
    val body: String,
    val ring: Ring? = null,
    val principleNumber: Int? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Cookie jar (wins) and shit jar (failures + lessons). */
@Entity(tableName = "jar_entry", indices = [Index(value = ["jar", "date"])])
data class JarEntryEntity(
    @PrimaryKey val id: String,
    val jar: JarType,
    val date: LocalDate,
    val title: String,
    val body: String? = null,
    val lesson: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Commitment text is immutable by rule: "editing" = archive + create new, so past checks keep their meaning. */
@Entity(
    tableName = "commitment",
    foreignKeys = [ForeignKey(entity = SeasonEntity::class, parentColumns = ["id"], childColumns = ["seasonId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("seasonId")],
)
data class CommitmentEntity(
    @PrimaryKey val id: String,
    val seasonId: String? = null,
    val text: String,
    val sortOrder: Int = 0,
    val archivedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "commitment_check",
    foreignKeys = [ForeignKey(entity = CommitmentEntity::class, parentColumns = ["id"], childColumns = ["commitmentId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(value = ["commitmentId", "date"], unique = true)],
)
data class CommitmentCheckEntity(
    @PrimaryKey val id: String,
    val commitmentId: String,
    val date: LocalDate,
    val kept: Boolean,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Daily voluntary discomfort: title = plan, status = actual. */
@Entity(tableName = "discomfort", indices = [Index(value = ["date"], unique = true)])
data class DiscomfortEntity(
    @PrimaryKey val id: String,
    val date: LocalDate,
    val title: String,
    val status: DiscomfortStatus = DiscomfortStatus.PLANNED,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "after_action_report", indices = [Index("date")])
data class AfterActionReportEntity(
    @PrimaryKey val id: String,
    val date: LocalDate,
    val title: String,
    val whatHappened: String? = null,
    val why: String? = null,
    val underMyControl: String? = null,
    val whatICanChange: String? = null,
    val nextTime: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Excuse categories are a taxonomy: relabelling/merging them is intentional and applies to old logs. */
@Entity(tableName = "excuse_type", indices = [Index("label")]) // label is not unique: never merged by name
data class ExcuseTypeEntity(
    @PrimaryKey val id: String,
    val label: String,
    val archivedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "excuse_log",
    foreignKeys = [ForeignKey(entity = ExcuseTypeEntity::class, parentColumns = ["id"], childColumns = ["excuseTypeId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("excuseTypeId"), Index("date")],
)
data class ExcuseLogEntity(
    @PrimaryKey val id: String,
    val excuseTypeId: String,
    val date: LocalDate,
    val context: String? = null,
    val whatIDid: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** `weekStart` is the Monday of the week (local date). */
@Entity(tableName = "weekly_review", indices = [Index(value = ["weekStart"], unique = true)])
data class WeeklyReviewEntity(
    @PrimaryKey val id: String,
    val weekStart: LocalDate,
    val results: String? = null,
    val mistakes: String? = null,
    val achievements: String? = null,
    val plans: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Dokkōdō principle texts are static app content; the DB stores only the user's relation to them (1..21). */
@Entity(tableName = "principle_favorite", indices = [Index(value = ["principleNumber"], unique = true)])
data class PrincipleFavoriteEntity(
    @PrimaryKey val id: String,
    val principleNumber: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

/** `month` = "yyyy-MM". */
@Entity(tableName = "principle_focus", indices = [Index(value = ["month", "principleNumber"], unique = true)])
data class PrincipleFocusEntity(
    @PrimaryKey val id: String,
    val month: String,
    val principleNumber: Int,
    val createdAt: Long,
    val updatedAt: Long,
)
