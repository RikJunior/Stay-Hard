# STAY HARD — re-audit after stage 3.1

## 0. How to read this
- **Written** = test code exists. **Executed** = it was run. In this environment (no Gradle, Kotlin compiler, Android SDK, device) **no Kotlin/JUnit test was executed**.
- What *did* execute: (a) a script cross-checking entities ↔ `@Database` ↔ backup registry (FK actions, unique indexes of stable keys, archivable columns, updatedAt) ↔ DAO SQL; (b) real-SQLite experiments for the SQL and constraint behaviour; (c) `tools/merge_reference_model.py`, a Python re-implementation of the merge rules run on 24 scenarios (24/24 pass). (c) validates the **design**, not the Kotlin code.

## 1. Changes M1–M7, S1–S3

| # | Change | Where |
|---|---|---|
| **M1** | Deterministic UUIDv5 ids only for stable-key leaf tables (14 tables); registry carries `identityKey`; engine normalises legacy ids; name-based UNIQUEs on `metric_definition.code` / `excuse_type.label` removed so nothing is ever merged by name; golden-value tests pin the id format | `Ids.kt`, `TableRegistry.kt`, entities, `BackupEngine` |
| **M2** | Equal `updatedAt` + different content → deterministic tie-break by content fingerprint (timestamps excluded, numbers normalised); identical content with different stamps is "identical" | `MergePolicy.kt` |
| **M3** | `HybridClock`: strictly monotonic, causal, bounded trust in remote stamps, high-water mark rebuilt from the DB; future stamps clamped on import and repaired locally; **plus** a guard so a wrong *local* clock cannot cause mass rewrites | `HybridClock.kt`, `TimestampGuard.kt`, `BackupEngine` |
| **M4** | UNIQUE removed from ordering columns (`season_phase`, `planned_set`, `strength_set`); no natural keys on them; workout plan-link conflict imports the workout unlinked; stable ordering `ORDER BY position, createdAt, id` | entities, DAOs, `BackupEngine` |
| **M5** | Revision lookups fall back to the earliest revision (entries are never dropped); `RevisionPolicy` (save/delete/default start) + DAO range counters; goals get a plan-vs-actual query | DAOs, `RevisionPolicy.kt` |
| **M6** | Tombstones: per-id resolution against the file; deletion blocked by cascade children unknown to the deleting device or edited after their deletion; deleted parent resurrected (archived, with cascade children) when a child still needs it; SET_NULL references cleared instead of dropping the child; cascade deletions write child tombstones; never purged | `BackupEngine` |
| **M7** | Mandatory verified snapshot (re-parse, checksum, FK closure, row counts, durable write, byte-for-byte read-back) before every merge/replace; `restoreSnapshot`; full report: per-column winner/loser values and loser rows for every lost conflict | `SnapshotStore.kt`, `BackupEngine` |
| **S1** | `app_setting` table + `SettingsDao` + `SettingKeys`; included in backup/merge/replace | entities, DAO, registry |
| **S2** | `ring_reflection`, `principle_reflection`, `free_note` → one `note` table | entities, DAOs |
| **S3** | `weekly_review.seasonId` removed; `season.status` replaced by `archivedAt` + derived `SeasonState` | entities, DAO, `Season.kt` |

Net: 33 → **32 tables**.

## 2. Findings of the first audit → fix → evidence

| Audit item | Fix | Written tests | Model |
|---|---|---|---|
| 1a clock ahead/behind loses newer edit | M3 | `HybridClockTest` (×9), `BackupEngineTest.deviceWithClockBehind…` | ✔ |
| 1b far-future stamp blocks all edits | M3 | `rowStampedInTheFarFuture…`, `maintainTimestampsRepairsFuture…` | ✔ |
| 1c equal time → permanent divergence | M2 | `MergePolicyTest.tie…`, `equalTimestampsWithDifferentContentConverge…` | ✔ |
| 1d field-level concurrent edits | accepted; loser values in report | `newerIncomingWins…`, `olderIncomingLoses…` | ✔ |
| 1e/T2 same logical row, different ids; tombstone misses it | M1 | `IdsTest` (×7), `legacyRandomId…`, `tombstoneReachesTheSameLogicalRow` | ✔ |
| 1f two workouts → one plan dropped one | M4 | `planLinkConflictKeepsBothWorkouts` | ✔ |
| 1g duplicate set index dropped one | M4 | `orderingColumnsMayRepeat…`, `setsWithTheSameIndex…` | ✔ |
| 2 wrong-merge risk of name/ordering keys | M1/M4 | `TableRegistryTest` (leaf rule, no identity on user objects/ordering), `independentlyCreatedObjects…` | ✔ |
| 3a entry before first revision dropped | M5 | `entryBeforeFirstRevision…`, `goalCheckinBeforeFirstRevision…` | ✔ (SQL on real SQLite) |
| 3b–3e backdated / same-day / delete revisions | M5 | `RevisionPolicyTest` (×10), `rangeCounts…`, `exerciseUsage…` | — |
| 3f concurrent revisions at different dates | **not changed** (see §4) | — | — |
| T1 stale backup | existing rule | `staleBackupDoesNotResurrect…` | ✔ |
| T3/T4 repeat delete, re-create | deterministic id + clear tombstone on win | `rowEditedAfterDeletion…` (via `localEditNewerThanDeletion…`) | ✔ |
| T5 skew vs delete | M3 | as 1a | ✔ |
| T6 tombstone + newer copy in one file | M6 | `tombstoneAndNewerCopy…` | ✔ |
| T7 parent deleted vs child added elsewhere | M6 | `parentDeletedOnOneDeviceAndChildAdded…`, `cascadeChildUnknown…` | ✔ |
| T8/T9/T10 replace, retention, archive | no purge; documented | `replaceReproduces…`, `settingsTravelThroughReplace…` | — |
| §5 settings in backup | S1 | `settingsMergePerKey…`, `settingsCrudAndTombstoneDao` | ✔ |
| §6 redundancy | S2, S3 | `notesCover…`, `seasonArchiveIsAFlag…`, `weeklyReview…`, `SeasonTest` | — |
| Safety: snapshot before merge | M7 | `snapshotIsRestorable…`, `snapshotWriteFailureAborts…`, `snapshotThatReadsBackDifferently…`, `dryRun…`, `replaceWithDangling…` (no snapshot, no change), `SnapshotStoreTest` (×7) | — |

## 3. New problems found while implementing (all fixed)
1. **Wrong local clock** (reset to 2000): every stored stamp would have looked "future" and `repairFuture` would have rewritten the whole database's order. → clock-plausibility floor; test `wrongSystemClockNeverRewritesStoredStamps`.
2. **SET_NULL children were dropped as orphans** when their parent was deleted elsewhere (workout of a deleted plan). → reference cleared, row kept.
3. **Cascade-deleted children left no tombstones**, so a device could not tell what the deleter knew. → required repository rule + engine writes them; failure mode is safe (parent returns archived).
4. **A resurrected parent without its cascade children** (a habit without revisions) would have been invisible. → children restored with the parent.
5. **Double insert after resurrection** (the child itself was restored with its parent, then inserted again → false CONSTRAINT_SKIPPED). → re-check after resurrection (found with the reference model's logic).
6. **Name-based UNIQUE indexes** (metric code, excuse label) would have silently dropped a row on merge. → removed.

## 4. Remaining risks (not fixed on purpose / needs your decision)
- **3f**: two devices add revisions of the same habit at *different* dates; both are kept (no loss) but the later full snapshot can restate an old name/target. No special warning (S5 was not in the approved list).
- **1d**: field-level concurrent edits resolve per row; the loser's values are only in the report.
- **3g**: `goal.status = ACHIEVED` is not recomputed when the target is raised (UI/repository concern).
- Snapshots accumulate (never auto-deleted) — retention policy is stage 9.
- The Python model proves the rules are coherent; it cannot prove the Kotlin compiles or matches it. Treat the first Gradle build + instrumented run as the real verification.

## 5. Test status (honest)
| Suite | Tests | Executed |
|---|---|---|
| JVM: DayClock 6, Ids 7, HybridClock 9, RevisionPolicy 10, Season 6, MergePolicy 10, TableRegistry 9, SnapshotStore 7, BackupCodec 11 | **75** | **no** |
| Instrumented: DatabaseIntegrity 29, BackupEngine 31, Migration 2 | **62** | **no** (need a device/emulator) |
| Static schema/registry/DAO cross-check script | — | yes, passed |
| Real-SQLite experiments (queries, constraints; two sessions) | 15 | yes, as expected |
| Python merge reference model | 24 | yes, 24/24 |

Total written: **137**; executed as Kotlin/JUnit: **0**.

## 6. Verdict
Design problems found by the audit are fixed in code and covered by written tests; the algorithm passes its reference model. Stage 3.1 is **complete as a design and a code drop, unverified by a compiler**. Recommended before stage 4: run `./gradlew testDebugUnitTest connectedDebugAndroidTest` once on a machine with the Android SDK and send the first error list; stage-4 repositories then follow the 7 rules in DATABASE.md §11.
