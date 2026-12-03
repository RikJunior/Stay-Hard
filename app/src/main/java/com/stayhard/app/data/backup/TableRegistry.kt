package com.stayhard.app.data.backup

enum class FkAction { CASCADE, RESTRICT, SET_NULL }

data class Fk(val column: String, val parent: String, val onDelete: FkAction)

/**
 * Backup-side description of a table (must mirror the Room schema; an instrumented test compares them).
 *  - [identityKey]: columns whose values ARE the identity of the row by meaning ("habit + day"). Rows of such
 *    tables get a deterministic id (Ids.forKey) and must be leaves (nothing references them).
 *    Tables without it are identified by random UUID only and are never matched by name/date.
 *  - [archivable]: has an `archivedAt` column (a resurrected parent is restored as archived).
 */
data class TableSpec(
    val name: String,
    val pk: List<String> = listOf("id"),
    val fks: List<Fk> = emptyList(),
    val identityKey: List<String>? = null,
    val archivable: Boolean = false,
)

/** Order = dependency order: parents before children. Restore inserts in this order, deletes in reverse. */
object TableRegistry {
    private fun cascade(c: String, p: String) = Fk(c, p, FkAction.CASCADE)
    private fun restrict(c: String, p: String) = Fk(c, p, FkAction.RESTRICT)
    private fun setNull(c: String, p: String) = Fk(c, p, FkAction.SET_NULL)

    val ALL: List<TableSpec> = listOf(
        TableSpec("season", archivable = true),
        TableSpec("season_phase", fks = listOf(cascade("seasonId", "season"))),
        TableSpec("metric_definition", archivable = true),
        TableSpec(
            "measurement",
            fks = listOf(restrict("seasonId", "season"), restrict("metricId", "metric_definition")),
            identityKey = listOf("seasonId", "metricId", "kind", "measuredOn"),
        ),
        TableSpec("daily_checkin", identityKey = listOf("date")),
        TableSpec("habit", archivable = true),
        TableSpec("habit_revision", fks = listOf(cascade("habitId", "habit")), identityKey = listOf("habitId", "effectiveFrom")),
        TableSpec("habit_entry", fks = listOf(restrict("habitId", "habit")), identityKey = listOf("habitId", "date")),
        TableSpec("exercise", archivable = true),
        TableSpec("exercise_revision", fks = listOf(cascade("exerciseId", "exercise")), identityKey = listOf("exerciseId", "effectiveFrom")),
        TableSpec("planned_workout"),
        TableSpec("planned_set", fks = listOf(cascade("plannedWorkoutId", "planned_workout"), restrict("exerciseId", "exercise"))),
        TableSpec("workout", fks = listOf(setNull("plannedWorkoutId", "planned_workout"))),
        TableSpec("strength_set", fks = listOf(cascade("workoutId", "workout"), restrict("exerciseId", "exercise"))),
        TableSpec("personal_record", fks = listOf(restrict("exerciseId", "exercise"), setNull("workoutId", "workout"))),
        TableSpec("goal", fks = listOf(setNull("seasonId", "season")), archivable = true),
        TableSpec("goal_revision", fks = listOf(cascade("goalId", "goal")), identityKey = listOf("goalId", "effectiveFrom")),
        TableSpec("goal_checkin", fks = listOf(restrict("goalId", "goal")), identityKey = listOf("goalId", "date")),
        TableSpec("journal_entry", identityKey = listOf("date")),
        TableSpec("note"),
        TableSpec("jar_entry"),
        TableSpec("commitment", fks = listOf(setNull("seasonId", "season")), archivable = true),
        TableSpec("commitment_check", fks = listOf(restrict("commitmentId", "commitment")), identityKey = listOf("commitmentId", "date")),
        TableSpec("discomfort", identityKey = listOf("date")),
        TableSpec("after_action_report"),
        TableSpec("excuse_type", archivable = true),
        TableSpec("excuse_log", fks = listOf(restrict("excuseTypeId", "excuse_type"))),
        TableSpec("weekly_review", identityKey = listOf("weekStart")),
        TableSpec("principle_favorite", identityKey = listOf("principleNumber")),
        TableSpec("principle_focus", identityKey = listOf("month", "principleNumber")),
        TableSpec("app_setting"),
        TableSpec("tombstone", pk = listOf("tableName", "entityId")),
    )
}
