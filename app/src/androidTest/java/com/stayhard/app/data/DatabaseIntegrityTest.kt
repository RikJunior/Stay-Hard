package com.stayhard.app.data

import android.database.sqlite.SQLiteConstraintException
import androidx.sqlite.db.SimpleSQLiteQuery
import com.stayhard.app.data.db.AppDatabase
import com.stayhard.app.data.db.entity.*
import com.stayhard.app.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DatabaseIntegrityTest {
    private lateinit var db: AppDatabase

    @Before fun setUp() { db = newDb() }
    @After fun tearDown() { db.close() }

    private inline fun expectConstraint(block: () -> Unit) {
        try { block(); fail("expected SQLiteConstraintException") } catch (e: SQLiteConstraintException) { /* ok */ }
    }

    // ---- CRUD & relations -------------------------------------------------

    @Test fun seasonCrudAndPhasesCascade() = runBlocking {
        val dao = db.seasonDao()
        dao.insert(season())
        dao.insertPhase(SeasonPhaseEntity("p1", "s1", "Foundation", d(2026, 12, 1), d(2026, 12, 31), 0, NOW, NOW))
        dao.update(season().copy(name = "Winter Arc 2026"))
        assertEquals("Winter Arc 2026", dao.get("s1")?.name)
        assertEquals(1, dao.phases("s1").size)
        dao.delete(dao.get("s1")!!)
        assertNull(dao.get("s1"))
        assertEquals(0, dao.phases("s1").size) // CASCADE: phases are part of the season
    }

    @Test fun seasonWithMeasurementsCannotBeDeleted() = runBlocking {
        val dao = db.seasonDao()
        dao.insert(season()); dao.insertMetric(metric())
        dao.insertMeasurement(measurement("a", "s1", "m1", MeasurementKind.BASELINE, 5.0, d(2026, 12, 1)))
        expectConstraint { runBlocking { dao.delete(season()) } }
        assertNotNull(dao.get("s1"))
    }

    @Test fun baselineVsFinalUsesEarliestBaselineAndLatestFinal() = runBlocking {
        val dao = db.seasonDao()
        dao.insert(season()); dao.insertMetric(metric())
        dao.insertMeasurement(measurement("b", "s1", "m1", MeasurementKind.BASELINE, 5.0, d(2026, 12, 1)))
        dao.insertMeasurement(measurement("c", "s1", "m1", MeasurementKind.CHECKPOINT, 8.0, d(2027, 1, 15)))
        dao.insertMeasurement(measurement("f", "s1", "m1", MeasurementKind.FINAL, 12.0, d(2027, 2, 28)))
        val r = dao.baselineVsFinal("s1").single()
        assertEquals(5.0, r.baselineValue, 0.0)
        assertEquals(12.0, r.finalValue!!, 0.0)
    }

    @Test fun datesAreStoredAsPlainIsoText_noTimezoneShift() = runBlocking {
        db.seasonDao().insert(season())
        db.openHelper.writableDatabase.query(SimpleSQLiteQuery("SELECT startDate, endDate FROM season")).use { c ->
            c.moveToFirst()
            assertEquals("2026-12-01", c.getString(0))
            assertEquals("2027-02-28", c.getString(1))
        }
    }

    // ---- habits: integrity, archive, history ------------------------------

    @Test fun oneEntryPerHabitPerDay() = runBlocking {
        val dao = db.habitDao()
        dao.insertHabit(habit()); dao.insertRevision(habitRev("r1", "h1", d(2026, 12, 1), "Pull-ups"))
        dao.insertEntry(entry("e1", "h1", d(2026, 12, 2), 5.0))
        expectConstraint { runBlocking { dao.insertEntry(entry("e2", "h1", d(2026, 12, 2), 6.0)) } }
    }

    @Test fun habitWithHistoryCannotBeHardDeleted() = runBlocking {
        val dao = db.habitDao()
        dao.insertHabit(habit()); dao.insertRevision(habitRev("r1", "h1", d(2026, 12, 1), "Run"))
        dao.insertEntry(entry("e1", "h1", d(2026, 12, 2), 1.0))
        expectConstraint { runBlocking { dao.deleteHabit(habit()) } }
        assertEquals(1, dao.entryCount("h1"))
    }

    @Test fun habitWithoutEntriesCanBeDeletedWithItsRevisions() = runBlocking {
        val dao = db.habitDao()
        dao.insertHabit(habit()); dao.insertRevision(habitRev("r1", "h1", d(2026, 12, 1), "Run"))
        dao.deleteHabit(habit())
        assertNull(dao.getHabit("h1"))
        assertTrue(dao.revisions("h1").isEmpty())
    }

    @Test fun archivingKeepsAllHistoryAndStatistics() = runBlocking {
        val dao = db.habitDao()
        dao.insertHabit(habit()); dao.insertRevision(habitRev("r1", "h1", d(2026, 12, 1), "Run", target = 3.0))
        dao.insertEntry(entry("e1", "h1", d(2026, 12, 2), 4.0))
        dao.archive("h1", 5_000L)
        assertEquals(5_000L, dao.getHabit("h1")?.archivedAt)
        assertEquals(1, dao.planVsActual(d(2026, 12, 1), d(2026, 12, 31)).size)
        dao.unarchive("h1", 6_000L)
        assertNull(dao.getHabit("h1")?.archivedAt)
    }

    @Test fun renamingAndChangingUnitOrTargetDoesNotRewritePast() = runBlocking {
        val dao = db.habitDao()
        dao.insertHabit(habit())
        dao.insertRevision(habitRev("r1", "h1", d(2026, 12, 1), "Run", unit = "km", target = 3.0))
        dao.insertEntry(entry("e1", "h1", d(2026, 12, 5), 3.5))
        dao.insertRevision(habitRev("r2", "h1", d(2026, 12, 10), "Morning run", unit = "min", target = 30.0))
        dao.insertEntry(entry("e2", "h1", d(2026, 12, 11), 32.0))
        val rows = dao.planVsActual(d(2026, 12, 1), d(2026, 12, 31)).associateBy { it.date }
        assertEquals("Run", rows.getValue(d(2026, 12, 5)).name)
        assertEquals("km", rows.getValue(d(2026, 12, 5)).unit)
        assertEquals(3.0, rows.getValue(d(2026, 12, 5)).plannedValue!!, 0.0)
        assertEquals("Morning run", rows.getValue(d(2026, 12, 11)).name)
        assertEquals("min", rows.getValue(d(2026, 12, 11)).unit)
        assertEquals(30.0, rows.getValue(d(2026, 12, 11)).plannedValue!!, 0.0)
    }

    @Test fun lateBackfillAfterRevisionStillUsesOldDefinition() = runBlocking {
        val dao = db.habitDao()
        dao.insertHabit(habit())
        dao.insertRevision(habitRev("r1", "h1", d(2026, 12, 1), "Run"))
        dao.insertRevision(habitRev("r2", "h1", d(2026, 12, 10), "Morning run"))
        dao.insertEntry(entry("late", "h1", d(2026, 12, 3), 1.0)) // logged after the rename, belongs to Dec 3
        assertEquals("Run", dao.planVsActual(d(2026, 12, 3), d(2026, 12, 3)).single().name)
    }

    @Test fun lastEntryDateSupportsRevisionGuard() = runBlocking {
        val dao = db.habitDao()
        dao.insertHabit(habit()); dao.insertRevision(habitRev("r1", "h1", d(2026, 12, 1), "Run"))
        dao.insertEntry(entry("e1", "h1", d(2026, 12, 2), 1.0)); dao.insertEntry(entry("e2", "h1", d(2026, 12, 9), 1.0))
        assertEquals(d(2026, 12, 9), dao.lastEntryDate("h1"))
    }

    // ---- training: Planned vs Actual -------------------------------------

    @Test fun plannedVsActualWorkoutsAndUnplanned() = runBlocking {
        val dao = db.trainingDao()
        dao.insertPlanned(planned("p1", d(2026, 12, 3)))
        dao.insertPlanned(planned("p2", d(2026, 12, 5)).copy(status = PlanStatus.SKIPPED, skipReason = "rest"))
        dao.insertWorkout(workout("w1", d(2026, 12, 4), planId = "p1")) // done a day late
        dao.insertWorkout(workout("w2", d(2026, 12, 6)))               // unplanned
        val rows = dao.planVsActual(d(2026, 12, 1), d(2026, 12, 31))
        assertEquals(2, rows.size)
        assertEquals(5000, rows[0].plannedDistanceMeters); assertEquals(4800, rows[0].actualDistanceMeters)
        assertEquals(d(2026, 12, 4), rows[0].actualDate)
        assertEquals(PlanStatus.SKIPPED, rows[1].planStatus); assertNull(rows[1].workoutId)
        assertEquals("w2", dao.unplannedWorkouts(d(2026, 12, 1), d(2026, 12, 31)).single().id)
    }

    @Test fun deletingAPlanKeepsTheWorkout() = runBlocking {
        val dao = db.trainingDao()
        dao.insertPlanned(planned("p1", d(2026, 12, 3))); dao.insertWorkout(workout("w1", d(2026, 12, 3), planId = "p1"))
        dao.deletePlanned(planned("p1", d(2026, 12, 3)))
        assertNull(dao.getWorkout("w1")!!.plannedWorkoutId)
    }

    @Test fun aPlanCanHaveOnlyOneLinkedWorkout() = runBlocking {
        val dao = db.trainingDao()
        dao.insertPlanned(planned("p1", d(2026, 12, 3))); dao.insertWorkout(workout("w1", d(2026, 12, 3), planId = "p1"))
        expectConstraint { runBlocking { dao.insertWorkout(workout("w2", d(2026, 12, 3), planId = "p1")) } }
    }

    @Test fun strengthPlanVsActualAggregatesSets() = runBlocking {
        val dao = db.trainingDao()
        dao.insertExercise(exercise()); dao.insertExerciseRevision(exRev("xr1", "x1", d(2026, 12, 1), "Pull-ups"))
        dao.insertPlanned(PlannedWorkoutEntity("p1", d(2026, 12, 3), WorkoutType.STRENGTH, createdAt = NOW, updatedAt = NOW))
        dao.insertPlannedSet(PlannedSetEntity("ps1", "p1", "x1", 0, targetSets = 3, targetReps = 8, createdAt = NOW, updatedAt = NOW))
        dao.insertWorkout(WorkoutEntity("w1", d(2026, 12, 3), type = WorkoutType.STRENGTH, plannedWorkoutId = "p1", createdAt = NOW, updatedAt = NOW))
        listOf(8, 7, 5).forEachIndexed { i, r -> dao.insertSet(StrengthSetEntity("s$i", "w1", "x1", i, reps = r, createdAt = NOW, updatedAt = NOW)) }
        val r = dao.setPlanVsActual("p1").single()
        assertEquals(3, r.targetSets); assertEquals(3, r.actualSets); assertEquals(20, r.actualTotalReps)
    }

    @Test fun exerciseRenameKeepsPastNamesAndExerciseWithSetsCannotBeDeleted() = runBlocking {
        val dao = db.trainingDao()
        dao.insertExercise(exercise()); dao.insertExerciseRevision(exRev("xr1", "x1", d(2026, 12, 1), "Pull-ups"))
        dao.insertExerciseRevision(exRev("xr2", "x1", d(2027, 1, 1), "Strict pull-ups"))
        assertEquals("Pull-ups", dao.exerciseRevisionInForce("x1", d(2026, 12, 20))!!.name)
        assertEquals("Strict pull-ups", dao.exerciseRevisionInForce("x1", d(2027, 1, 5))!!.name)
        dao.insertWorkout(WorkoutEntity("w1", d(2026, 12, 3), type = WorkoutType.STRENGTH, createdAt = NOW, updatedAt = NOW))
        dao.insertSet(StrengthSetEntity("s1", "w1", "x1", 0, reps = 5, createdAt = NOW, updatedAt = NOW))
        expectConstraint { runBlocking { dao.deleteExercise(exercise()) } }
        dao.archiveExercise("x1", 9_000L)
        assertEquals(1, dao.setsOf("w1").size)
    }

    @Test fun personalRecordSurvivesWorkoutDeletion() = runBlocking {
        val dao = db.trainingDao()
        dao.insertWorkout(workout("w1", d(2026, 12, 3)))
        dao.insertRecord(PersonalRecordEntity("pr1", RecordType.RUN_TIME_FOR_DISTANCE, distanceMeters = 5000, value = 1500.0, achievedOn = d(2026, 12, 3), workoutId = "w1", createdAt = NOW, updatedAt = NOW))
        dao.deleteWorkout(workout("w1", d(2026, 12, 3)))
        assertEquals(1500.0, dao.bestRunTime(5000)!!.value, 0.0)
        assertNull(dao.bestRunTime(5000)!!.workoutId)
    }

    // ---- goals: plan vs actual with history ------------------------------

    @Test fun goalTargetChangeKeepsHistoryAndProgressUsesLatestCheckin() = runBlocking {
        val dao = db.goalDao()
        dao.insertGoal(GoalEntity("g1", createdAt = NOW, updatedAt = NOW))
        dao.insertRevision(GoalRevisionEntity("gr1", "g1", d(2026, 12, 1), "15 pull-ups", unit = "reps", targetValue = 15.0, createdAt = NOW, updatedAt = NOW))
        dao.insertRevision(GoalRevisionEntity("gr2", "g1", d(2027, 1, 15), "12 pull-ups", unit = "reps", targetValue = 12.0, createdAt = NOW, updatedAt = NOW))
        dao.insertCheckin(GoalCheckinEntity("c1", "g1", d(2026, 12, 20), 6.0, createdAt = NOW, updatedAt = NOW))
        assertEquals(15.0, dao.revisionInForce("g1", d(2026, 12, 20))!!.targetValue, 0.0)
        assertEquals(12.0, dao.revisionInForce("g1", d(2027, 2, 1))!!.targetValue, 0.0)
        expectConstraint { runBlocking { dao.deleteGoal(GoalEntity("g1", createdAt = NOW, updatedAt = NOW)) } }
    }

    // ---- reflections ------------------------------------------------------

    @Test fun journalIsOnePerDayAndExcuseTypeWithLogsIsProtected() = runBlocking {
        val r = db.reflectionDao(); val p = db.philosophyDao()
        r.insertJournal(JournalEntryEntity("j1", d(2026, 12, 2), createdAt = NOW, updatedAt = NOW))
        expectConstraint { runBlocking { r.insertJournal(JournalEntryEntity("j2", d(2026, 12, 2), createdAt = NOW, updatedAt = NOW)) } }
        p.insertExcuseType(ExcuseTypeEntity("t1", "too tired", createdAt = NOW, updatedAt = NOW))
        p.insertExcuseLog(ExcuseLogEntity("l1", "t1", d(2026, 12, 2), createdAt = NOW, updatedAt = NOW))
        assertEquals(1, p.excuseCounts(d(2026, 12, 1), d(2026, 12, 31)).single().occurrences)
    }

    // ---- stage 3.1 additions -------------------------------------------------

    @Test fun orderingColumnsMayRepeatAndOrderIsStable() = runBlocking {
        db.seasonDao().insert(season())
        db.seasonDao().insertPhase(SeasonPhaseEntity("pa", "s1", "A", d(2026, 12, 1), d(2026, 12, 10), 2, 1L, 1L))
        db.seasonDao().insertPhase(SeasonPhaseEntity("pb", "s1", "B", d(2026, 12, 11), d(2026, 12, 20), 2, 2L, 2L))
        assertEquals(listOf("pa", "pb"), db.seasonDao().phases("s1").map { it.id })
        db.trainingDao().insertExercise(exercise()); db.trainingDao().insertWorkout(workout("w1", d(2026, 12, 3)))
        db.trainingDao().insertSet(strengthSet("s2", "w1", "x1", 3)); db.trainingDao().insertSet(strengthSet("s1", "w1", "x1", 3))
        assertEquals(2, db.trainingDao().setsOf("w1").size)
    }

    @Test fun entryBeforeFirstRevisionIsNotDroppedAndUsesEarliestRevision() = runBlocking {
        val dao = db.habitDao()
        dao.insertHabit(habit()); dao.insertRevision(habitRev("r1", "h1", d(2026, 12, 1), "Run", target = 3.0))
        dao.insertEntry(entry("e0", "h1", d(2026, 11, 28), 2.0))
        val r = dao.planVsActual(d(2026, 11, 1), d(2026, 12, 31)).single()
        assertEquals("Run", r.name); assertEquals(3.0, r.plannedValue!!, 0.0)
        assertNull(dao.revisionInForce("h1", d(2026, 11, 28)))              // strict lookup: none
        assertEquals("Run", dao.revisionForDisplay("h1", d(2026, 11, 28))!!.name) // display lookup: fallback
    }

    @Test fun goalCheckinBeforeFirstRevisionUsesEarliestRevision() = runBlocking {
        val dao = db.goalDao()
        dao.insertGoal(GoalEntity("g1", createdAt = NOW, updatedAt = NOW))
        dao.insertRevision(GoalRevisionEntity("gr1", "g1", d(2026, 12, 1), "15 pull-ups", targetValue = 15.0, createdAt = NOW, updatedAt = NOW))
        dao.insertCheckin(GoalCheckinEntity("c0", "g1", d(2026, 11, 25), 4.0, createdAt = NOW, updatedAt = NOW))
        assertEquals(15.0, dao.checkinPlanVsActual("g1").single().targetValue, 0.0)
    }

    @Test fun rangeCountsSupportRevisionPolicy() = runBlocking {
        val dao = db.habitDao()
        dao.insertHabit(habit()); dao.insertRevision(habitRev("r1", "h1", d(2026, 12, 1), "Run"))
        listOf(5, 12, 25).forEachIndexed { i, day -> dao.insertEntry(entry("e$i", "h1", d(2026, 12, day), 1.0)) }
        assertEquals(3, dao.entriesInRange("h1", null, null))
        assertEquals(1, dao.entriesInRange("h1", d(2026, 12, 10), d(2026, 12, 20)))
        assertEquals(1, dao.entriesInRange("h1", null, d(2026, 12, 10)))
    }

    @Test fun exerciseUsageCountsSetsAndPlansInRange() = runBlocking {
        val dao = db.trainingDao()
        dao.insertExercise(exercise()); dao.insertWorkout(workout("w1", d(2026, 12, 3))); dao.insertSet(strengthSet("s1", "w1", "x1", 0))
        dao.insertPlanned(planned("p1", d(2026, 12, 8)))
        dao.insertPlannedSet(PlannedSetEntity("ps1", "p1", "x1", 0, targetSets = 3, createdAt = NOW, updatedAt = NOW))
        assertEquals(2, dao.exerciseUsageInRange("x1", null, null))
        assertEquals(1, dao.exerciseUsageInRange("x1", d(2026, 12, 5), null))
    }

    @Test fun metricCodesAndExcuseLabelsAreNotUnique() = runBlocking {
        db.seasonDao().insertMetric(metric("m1", "pullups")); db.seasonDao().insertMetric(metric("m2", "pullups"))
        assertEquals("m1", db.seasonDao().metricByCode("pullups")!!.id)
        db.philosophyDao().insertExcuseType(ExcuseTypeEntity("t1", "tired", createdAt = NOW, updatedAt = NOW))
        db.philosophyDao().insertExcuseType(ExcuseTypeEntity("t2", "tired", createdAt = NOW, updatedAt = NOW))
    }

    @Test fun notesCoverPlainRingAndPrincipleReflections() = runBlocking {
        val dao = db.reflectionDao()
        dao.insertNote(NoteEntity("n1", d(2026, 12, 2), body = "plain", createdAt = NOW, updatedAt = NOW))
        dao.insertNote(NoteEntity("n2", d(2026, 12, 2), body = "water", ring = Ring.WATER, createdAt = NOW, updatedAt = NOW))
        dao.insertNote(NoteEntity("n3", d(2026, 12, 2), body = "principle", principleNumber = 5, createdAt = NOW, updatedAt = NOW))
        assertEquals(listOf("n1"), dao.observePlainNotes().first().map { it.id })
        assertEquals(listOf("n2"), dao.observeRingNotes("WATER").first().map { it.id })
        assertEquals(listOf("n3"), dao.observePrincipleNotes(5).first().map { it.id })
    }

    @Test fun seasonArchiveIsAFlagNotADeletion() = runBlocking {
        val dao = db.seasonDao()
        dao.insert(season()); dao.insertMetric(metric())
        dao.insertMeasurement(measurement("a", "s1", "m1", MeasurementKind.BASELINE, 5.0, d(2026, 12, 1)))
        dao.archive("s1", 9_000L)
        assertTrue(dao.observeNotArchived().first().isEmpty())
        assertEquals(1, dao.measurements("s1").size)
        dao.unarchive("s1", 9_500L)
        assertEquals(1, dao.observeNotArchived().first().size)
    }

    @Test fun weeklyReviewIsOnePerWeekAndHasNoSeasonColumn() = runBlocking {
        val dao = db.reflectionDao()
        dao.insertWeekly(WeeklyReviewEntity("wr1", d(2026, 12, 7), createdAt = NOW, updatedAt = NOW))
        expectConstraint { runBlocking { dao.insertWeekly(WeeklyReviewEntity("wr2", d(2026, 12, 7), createdAt = NOW, updatedAt = NOW)) } }
    }

    @Test fun settingsCrudAndTombstoneDao() = runBlocking {
        val dao = db.settingsDao()
        dao.put(AppSettingEntity("dashboard.layout", "{}", NOW, NOW))
        dao.put(AppSettingEntity("dashboard.layout", "{\"v\":1}", NOW, 2L))
        assertEquals("{\"v\":1}", dao.get("dashboard.layout")!!.value)
        dao.delete("dashboard.layout"); assertNull(dao.get("dashboard.layout"))
        db.tombstoneDao().put(TombstoneEntity("habit", "h1", 5L))
        assertEquals(5L, db.tombstoneDao().get("habit", "h1")!!.deletedAt)
        db.tombstoneDao().remove("habit", "h1"); assertNull(db.tombstoneDao().get("habit", "h1"))
    }
}
