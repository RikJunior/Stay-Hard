package com.stayhard.app.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.stayhard.app.domain.model.MeasurementKind
import java.time.LocalDate

@Entity(tableName = "season", indices = [Index("archivedAt")])
data class SeasonEntity(
    @PrimaryKey val id: String,
    val name: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val notes: String? = null,
    val archivedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "season_phase",
    foreignKeys = [ForeignKey(entity = SeasonEntity::class, parentColumns = ["id"], childColumns = ["seasonId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["seasonId", "position"])], // ordering only: duplicates are allowed, never identity
)
data class SeasonPhaseEntity(
    @PrimaryKey val id: String,
    val seasonId: String,
    val title: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val position: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * User-defined baseline metric. `unit` and `higherIsBetter` are frozen once measurements exist (repository rule).
 * `code` is NOT unique: two devices may independently create the same code; they stay two metrics (never merged by name).
 */
@Entity(tableName = "metric_definition", indices = [Index("code")])
data class MetricDefinitionEntity(
    @PrimaryKey val id: String,
    val code: String,
    val name: String,
    val unit: String?,
    val higherIsBetter: Boolean,
    val archivedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "measurement",
    foreignKeys = [
        ForeignKey(entity = SeasonEntity::class, parentColumns = ["id"], childColumns = ["seasonId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = MetricDefinitionEntity::class, parentColumns = ["id"], childColumns = ["metricId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(value = ["seasonId", "metricId", "kind", "measuredOn"], unique = true), Index("metricId")],
)
data class MeasurementEntity(
    @PrimaryKey val id: String,
    val seasonId: String,
    val metricId: String,
    val kind: MeasurementKind,
    val value: Double,
    val measuredOn: LocalDate,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** One row per local day: sleep, mood, energy, rest flag. Actual-only (no plan). */
@Entity(tableName = "daily_checkin", indices = [Index(value = ["date"], unique = true)])
data class DailyCheckinEntity(
    @PrimaryKey val id: String,
    val date: LocalDate,
    val sleepMinutes: Int? = null,
    val sleepQuality: Int? = null,
    val mood: Int? = null,
    val energy: Int? = null,
    val isRestDay: Boolean = false,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Portable user configuration (dashboard layout, day start hour, units…). `id` IS the setting key.
 * Device-local settings (theme, permissions) stay in DataStore. Value = versioned JSON, see SettingKeys.
 */
@Entity(tableName = "app_setting")
data class AppSettingEntity(
    @PrimaryKey val id: String,
    val value: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Written by the repository on every hard delete — INCLUDING every row removed by CASCADE — so that merges
 * know what the deleting device knew. Never purged.
 */
@Entity(tableName = "tombstone", primaryKeys = ["tableName", "entityId"])
data class TombstoneEntity(
    val tableName: String,
    val entityId: String,
    val deletedAt: Long,
)
