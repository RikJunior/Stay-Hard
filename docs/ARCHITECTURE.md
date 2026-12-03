# STAY HARD — architecture decisions

Package `com.stayhard.app`: `data` (Room, DataStore, backup) · `domain` (models, rules) · `ui` (theme, components, screens) · `di` (manual container).

## Cross-cutting rules
1. **Seasons are data, not constants.** `season` (id, name, start, end, status ACTIVE/COMPLETED/ARCHIVED) + `season_phase`. Winter Arc is the first row. Any user can create a season with any length; finished seasons stay readable and feed their own Final Report.
2. **Baseline.** `metric_definition` (user-defined metric: key, name, unit, higher_is_better) + `measurement` (season_id, metric_id, value, measured_on, kind BASELINE | CHECKPOINT | FINAL). Final Report = BASELINE vs FINAL per metric.
3. **Planned vs Actual are separate tables.**
   - Workouts: `planned_workout` / `workout_log` (+ `run_log`, `strength_set_log`); log may reference a plan, or exist unplanned.
   - Habits: `habit` + `habit_target` (planned value, schedule, effective_from) / `habit_entry` (actual).
   - Goals: `goal` + `goal_target` (planned value, deadline) / `goal_checkin` (actual value).
4. **Everything editable.** Every row has `created_at`, `updated_at`; names, units, targets, schedules, phases are user data.
5. **Stable IDs.** All primary keys are UUID strings (not autoincrement) so backups merge across devices without collisions.
6. **History is never lost.** Habits/exercises are archived (`archived_at`), not deleted. Definitions are versioned (`*_revision`) and resolved by date, so later edits don't rewrite the past. Permanent delete requires explicit confirmation and offers a backup first.
7. **Backup.** One JSON envelope: `{format:"stayhard-backup", schemaVersion, appVersion, exportedAt, checksum, tables:{...}}` (kotlinx.serialization). Restore runs in one Room transaction; modes: *Replace* and *Merge* (by id, newer `updated_at` wins). Older schema versions are upgraded through explicit upgraders; unknown fields are ignored. Restore is verified by row counts + SHA-256.
8. **Dashboard** is a user-ordered list of widgets stored in DataStore (Season progress, Today plan, Habits today, Next workout, up to 3 quick stats, Daily Discomfort). Default: 3 widgets. Full analytics lives only in the Analytics tab.
9. **Dates**: `LocalDate` stored as ISO text (`yyyy-MM-dd`), timestamps as epoch-millis UTC; stored dates are never recomputed from timestamps. Details: docs/DATABASE.md.

## Stages
2 skeleton + design system (done) · 3 / 3.1 schema + DAOs + backup engine, hardened after audit (done, see docs/DATABASE.md) · 4 repositories · 5 Seasons, Baseline, Dashboard · 6 Habits, Training · 7 Goggins/Musashi sections · 8 Analytics · 9 Backup/Restore · 10 tests · 11 APK.
