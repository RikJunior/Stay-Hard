# STAY HARD — database (stage 3.1)

Room, schema **version 1** (never shipped, so changed in place), **32 tables**, `exportSchema = true` (`app/schemas/`).
Not compiled or run in the authoring environment — see "Test status".

## 1. Design rules
- **Ids**: random UUID for everything user-created. **Deterministic UUIDv5** (`Ids.forKey`) only for rows whose logical key is stable by meaning (table below). Never for "similar" rows: same-name habits, same-day workouts, same-code metrics stay distinct.
- **Dates**: local `yyyy-MM-dd` text, never recomputed from timestamps. **Stamps** (`createdAt/updatedAt/deletedAt`): epoch-millis from `HybridClock` only.
- **Units**: meters, seconds, kg.
- **Plan vs Actual**: workouts = `planned_workout`(+`planned_set`) ↔ `workout`(+`strength_set`) linked by `workout.plannedWorkoutId` (unique, SET_NULL). Habits/exercises/goals = versioned definition (`*_revision`, date-resolved) ↔ actual rows. No duplicated data.
- **History is stable**: edit = new revision from a date; archive = `archivedAt`; hard delete of anything with history is blocked by RESTRICT.
- **No destructive migration**; `Migrations.ALL` explicit.
- **Ordering columns are never identity or unique** (`position`, `setIndex`).
- **Names are never identity** (`metric_definition.code`, `excuse_type.label`, habit names): no UNIQUE, no merge by name.

## 2. Deterministic vs random ids
| Deterministic (`Ids.forKey(table, …key)`) | Key |
|---|---|
| habit_entry | habitId, date |
| habit_revision / exercise_revision / goal_revision | parentId, effectiveFrom |
| goal_checkin / commitment_check | parentId, date |
| measurement | seasonId, metricId, kind, measuredOn |
| daily_checkin, journal_entry, discomfort | date |
| weekly_review | weekStart |
| principle_favorite / principle_focus | number / month+number |
| app_setting | `id` is the setting key itself |

All of these are leaves (nothing references them) — checked by a test — so re-normalising an id can never orphan a child. Everything else (habit, exercise, goal, season, phase, metric, workout, planned_workout, sets, notes, jars, commitments, excuse types/logs, personal records…) keeps random ids.

## 3. Time: `HybridClock`
`now() = max(wall, last+1)`; `observe(remote)` raises `last` only for stamps ≤ wall+24 h; the high-water mark is rebuilt from `MAX(stamp)` over all tables at start (`maintainTimestamps`). Therefore: stamps strictly increase even if the system clock goes back; after a sync, local edits are newer than anything seen; a device with a 2030 clock cannot pull others into 2030; stored stamps more than 24 h ahead are rewritten to a fresh stamp (content untouched); **if this device's own clock is before 2026-11-30 (reset to 1970/2000) nothing is judged "future" and nothing is rewritten**.

## 4. Delete rules
| Child → parent | Rule | Why |
|---|---|---|
| season_phase → season; *_revision → habit/exercise/goal | CASCADE | part of the parent |
| planned_set → planned_workout; strength_set → workout | CASCADE | part of a session |
| measurement → season, metric; habit_entry → habit; goal_checkin → goal; commitment_check → commitment; excuse_log → excuse_type; planned_set/strength_set/personal_record → exercise | RESTRICT | history blocks hard delete → archive |
| workout → planned_workout; personal_record → workout; goal/commitment → season | SET_NULL | the fact outlives the plan/source/grouping |

## 5. ER diagram
```mermaid
erDiagram
  season ||--o{ season_phase : has
  season ||--o{ measurement : has
  metric_definition ||--o{ measurement : measured
  season |o--o{ goal : groups
  season |o--o{ commitment : groups
  habit ||--|{ habit_revision : "plan versions"
  habit ||--o{ habit_entry : "actual"
  exercise ||--|{ exercise_revision : versions
  exercise ||--o{ planned_set : planned
  exercise ||--o{ strength_set : performed
  exercise |o--o{ personal_record : record
  planned_workout ||--o{ planned_set : contains
  planned_workout |o--o| workout : "realised by"
  workout ||--o{ strength_set : contains
  workout |o--o{ personal_record : source
  goal ||--|{ goal_revision : "plan versions"
  goal ||--o{ goal_checkin : "actual"
  commitment ||--o{ commitment_check : checked
  excuse_type ||--o{ excuse_log : logged
```
Standalone: `daily_checkin`, `journal_entry`, `note` (plain / Five Rings / Dokkōdō), `jar_entry`, `discomfort`, `after_action_report`, `weekly_review`, `principle_favorite`, `principle_focus`, `app_setting`, `tombstone`.

## 6. Tables
season(archivedAt; state derived from dates) · season_phase · metric_definition · measurement · daily_checkin · habit · habit_revision · habit_entry · exercise · exercise_revision · planned_workout · planned_set · workout · strength_set · personal_record · goal · goal_revision · goal_checkin · journal_entry · **note** (ring? / principleNumber?) · jar_entry · commitment · commitment_check · discomfort · after_action_report · excuse_type · excuse_log · weekly_review(weekStart; no seasonId) · principle_favorite · principle_focus · **app_setting** · tombstone.

## 7. Versioned definitions (habit / exercise / goal)
Revision with `effectiveFrom F` applies to records dated in `[F, next)`; the **earliest revision also applies to anything before it** (queries fall back to it — entries are never dropped). `RevisionPolicy` (pure, tested) decides edits: allowed when no logged record is re-interpreted, otherwise needs explicit confirmation with the count; deleting a revision that owns records is rejected; the default start is *tomorrow* if today already has a record. DAO counters: `entriesInRange`, `checkinsInRange`, `exerciseUsageInRange`.

## 8. Snapshot protocol (before every merge and every replace)
1. export the live database in one read transaction; 2. re-parse it, validate envelope + checksum + (for merge) foreign-key closure + per-table row counts against `COUNT(*)`; 3. write via `SnapshotStore` (file store: temp file → fsync → rename, never overwritten, never auto-deleted); 4. **read it back and compare byte-for-byte**; only then start the write transaction. Any failure aborts with nothing changed. `restoreSnapshot(id)` returns the database to that state (and itself takes a snapshot first). Dry-run merges need no snapshot.

## 9. Merge algorithm (one transaction; `dryRun` = same code then rollback)
Per row (parents before children), after validation of the file:
1. future stamps (> wall+24 h) are clamped and reported;
2. stable-key tables: id normalised to the deterministic id (reported);
3. `SET_NULL` references to missing parents are cleared (the child is kept);
4. same id exists → `MergePolicy`: identical content (timestamps ignored) → skip; newer `updatedAt` wins; older loses; **equal time + different content → deterministic tie-break by content fingerprint** (both devices pick the same winner → convergence);
5. `RESTRICT`/`CASCADE` parent missing locally → the parent is **resurrected from the file (archived where possible, with its cascade children)** — a child is never dropped because its parent was deleted elsewhere; only if the file has no such parent the child is skipped and reported;
6. write; on a unique conflict a workout's plan link is dropped (workout kept), anything else is skipped **with its full content in the report**.

Tombstones (applied children-first): ignored if a newer row for the same id is in the file or local data is newer; **a parent is not deleted while any local cascade child is unknown to the deleting device (no row/tombstone for it in the file) or was edited after its own deletion**; RESTRICT children block deletion (reported); a successful cascade deletion writes tombstones for the cascaded children (that is what "known to the deleting device" means). Tombstones are never purged. A newer row clears a tombstone.

**Report**: every event has table, id, kind, winner/loser stamps, per-column `FieldChange(winner, loser)` and the loser row; kinds: UPDATED_FROM_INCOMING, KEPT_LOCAL, TIE_BROKEN_*, SKIPPED_DELETED, DELETED_BY_TOMBSTONE, TOMBSTONE_SUPERSEDED/IGNORED, DELETE_SKIPPED_CHILD_WOULD_BE_LOST, DELETE_BLOCKED, PARENT_RESURRECTED, CHILD_RESTORED_WITH_PARENT, REFERENCE_CLEARED, ORPHAN_SKIPPED, ID_NORMALIZED, IDENTITY_KEY_MATCH, PLAN_LINK_DROPPED, CONSTRAINT_SKIPPED, FUTURE_TIMESTAMP_CLAMPED. Plus the id of the verified pre-merge snapshot.

**Replace**: validation incl. FK closure inside the file before anything is touched → snapshot → delete all in reverse order, insert in order, repair future stamps, `foreign_key_check`, commit.

## 10. Settings (S1)
`app_setting(id = key, value = versioned JSON, createdAt, updatedAt)` is in backup/merge/replace like any table (per-key newest wins). Portable keys in `SettingKeys` (dashboard layout, day start hour, units, default season). Device-local settings (theme, permissions) stay in DataStore. Readers must tolerate unknown/missing fields and dangling ids and fall back to defaults.

## 11. Rules the stage-4 repositories must follow
1. All stamps from `AppContainer.clock`, never `System.currentTimeMillis()`.
2. Stable-key rows get `Ids.forKey`; everything else `Ids.new()`.
3. Hard delete writes tombstones for the row **and for every cascade-deleted child**; delete is idempotent; re-inserting an id removes its local tombstone.
4. Hard delete is offered only for objects that never had history; otherwise archive.
5. Revisions go through `RevisionPolicy` (+ DAO counters); a second edit on the same day updates that day's revision.
6. `metric_definition.unit/higherIsBetter` frozen once measurements exist; commitment text immutable (edit = archive + new); `note.ring` and `note.principleNumber` mutually exclusive; one BASELINE per metric per season.
7. Before any merge/replace call the engine (it snapshots itself); never write the DB around it during an import.

## 12. Test status — see DATABASE_AUDIT.md
75 JVM tests + 62 instrumented tests are written; **none has been executed** (no Gradle/Kotlin/Android SDK here). What did run: a static schema/registry cross-check script, real-SQLite experiments, and a Python reference model of the merge rules (24/24 scenarios) — `tools/merge_reference_model.py`.

## 13. Known limitations
- Row-level last-write-wins: concurrent edits of *different fields* of one row keep the newer row; the other fields are in the report, not merged.
- Concurrent revisions of one habit at *different* effectiveFrom are both kept (no data loss) but the later snapshot can restate an older name/target; no special warning yet.
- Snapshots are never deleted automatically (retention UI belongs to stage 9).
- A repository that forgets cascade tombstones fails safe (a parent may come back archived), never by losing data.
