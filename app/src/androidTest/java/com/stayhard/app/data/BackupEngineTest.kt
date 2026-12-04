package com.stayhard.app.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.stayhard.app.data.backup.*
import com.stayhard.app.data.db.AppDatabase
import com.stayhard.app.data.db.entity.*
import com.stayhard.app.domain.Ids
import com.stayhard.app.domain.model.MeasurementKind
import com.stayhard.app.domain.time.HybridClock
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** A "device": its own database, snapshot store and clock (whose wall time the test controls). */
class Device(var wall: Long, val store: SnapshotStore = InMemorySnapshotStore(), floor: Long = 0L) {
    val db: AppDatabase = newDb()
    val clock = HybridClock({ wall }, minPlausibleWallMillis = floor)
    val engine = BackupEngine(db, store, clock, "test")
    fun file(): BackupFile = BackupCodec.decode(runBlocking { engine.export() })
    fun checksum(): String = file().checksum
    fun merge(from: Device, dryRun: Boolean = false): MergeReport = runBlocking { engine.merge(from.file(), dryRun) }
    fun count(table: String, where: String = "1=1"): Int =
        db.openHelper.writableDatabase.query(SimpleSQLiteQuery("SELECT COUNT(*) FROM `$table` WHERE $where")).use { it.moveToFirst(); it.getInt(0) }
}

class BackupEngineTest {
    private val W = 1_800_000_000_000L
    private val day = d(2026, 12, 2)
    private lateinit var a: Device
    private lateinit var b: Device

    @Before fun setUp() { a = Device(W); b = Device(W) }
    @After fun tearDown() { a.db.close(); b.db.close() }

    private fun seed(dev: Device) = runBlocking {
        val db = dev.db
        db.seasonDao().insert(season()); db.seasonDao().insertMetric(metric())
        db.seasonDao().insertMeasurement(canonMeasurement("s1", "m1", MeasurementKind.BASELINE, 5.0, d(2026, 12, 1)))
        db.habitDao().insertHabit(habit()); db.habitDao().insertRevision(canonRev("h1", d(2026, 12, 1), "Run", "km", 3.0))
        db.habitDao().insertEntry(canonEntry("h1", day, 3.5))
        db.trainingDao().insertExercise(exercise()); db.trainingDao().insertExerciseRevision(exRev("xr1", "x1", d(2026, 12, 1), "Pull-ups"))
        db.trainingDao().insertPlanned(planned("p1", d(2026, 12, 3)))
        db.trainingDao().insertWorkout(workout("w1", d(2026, 12, 3)))
        db.trainingDao().insertSet(strengthSet("sA1", "w1", "x1", 0))
    }

    private fun synced() { seed(a); b.merge(a) }
    private fun eid(habit: String = "h1", date: java.time.LocalDate = day) = Ids.forKey("habit_entry", habit, date)
    private fun tomb(dev: Device, table: String, id: String, at: Long) = runBlocking { dev.db.tombstoneDao().put(TombstoneEntity(table, id, at)) }
    private fun entryOf(dev: Device) = runBlocking { dev.db.habitDao().entry("h1", day) }

    // ---------------------------------------------------------------- registry vs real schema

    @Test fun registryMatchesRealSchema() {
        val sql = a.db.openHelper.writableDatabase
        val names = mutableSetOf<String>()
        sql.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata','room_master_table')").use { while (it.moveToNext()) names += it.getString(0) }
        assertEquals(TableRegistry.ALL.map { it.name }.toSet(), names)
        for (spec in TableRegistry.ALL) {
            val fks = mutableSetOf<Triple<String, String, String>>()
            sql.query("PRAGMA foreign_key_list(`${spec.name}`)").use { c ->
                while (c.moveToNext()) fks += Triple(c.getString(c.getColumnIndexOrThrow("from")), c.getString(c.getColumnIndexOrThrow("table")), c.getString(c.getColumnIndexOrThrow("on_delete")).replace(' ', '_'))
            }
            assertEquals(spec.name, spec.fks.map { Triple(it.column, it.parent, it.onDelete.name) }.toSet(), fks)
            val unique = mutableListOf<List<String>>()
            sql.query("PRAGMA index_list(`${spec.name}`)").use { c ->
                val idx = mutableListOf<String>()
                while (c.moveToNext()) if (c.getInt(c.getColumnIndexOrThrow("unique")) == 1) idx += c.getString(c.getColumnIndexOrThrow("name"))
                for (n in idx) sql.query("PRAGMA index_info(`$n`)").use { ic -> val cols = mutableListOf<String>(); while (ic.moveToNext()) cols += ic.getString(ic.getColumnIndexOrThrow("name")); unique += cols }
            }
            spec.identityKey?.let { assertTrue("${spec.name} needs UNIQUE$it", it in unique) }
            if (spec.name in setOf("season_phase", "planned_set", "strength_set")) assertTrue("${spec.name}: ordering column must not be unique", unique.none { u -> u.any { it == "position" || it == "setIndex" } })
        }
    }

    // ---------------------------------------------------------------- replace / snapshot (M7)

    @Test fun replaceReproducesDataAndTakesAVerifiedSnapshot() {
        seed(a)
        val r = runBlocking { b.engine.restoreReplace(a.file()) }
        assertEquals(a.checksum(), b.checksum())
        assertNotNull(r.snapshotId)
        assertEquals(1, b.store.list().size)
    }

    @Test fun replaceWithDanglingReferenceIsRefusedBeforeAnyWriteOrSnapshot() {
        seed(a); b.db.let { runBlocking { it.seasonDao().insert(season("keep")) } }
        val before = b.checksum()
        val tables = a.file().tables.toMutableMap().also { it["habit"] = JsonArray(emptyList()) }
        val broken = BackupFile(1, 1, "t", 1L, BackupCodec.checksum(JsonObject(tables)), JsonObject(tables))
        try { runBlocking { b.engine.restoreReplace(broken) }; fail() } catch (e: BackupException) { /* ok */ }
        assertEquals(before, b.checksum()); assertTrue(b.store.list().isEmpty())
    }

    @Test fun tamperedFileIsRejected() {
        seed(a)
        try { runBlocking { b.engine.restoreReplace(a.file().copy(checksum = "00")) }; fail() } catch (e: BackupException) { /* ok */ }
    }

    @Test fun backupFromNewerSchemaIsRefused() {
        seed(a)
        try { runBlocking { b.engine.merge(a.file().copy(dbSchemaVersion = AppDatabase.SCHEMA_VERSION + 1)) }; fail() } catch (e: BackupException) { /* ok */ }
    }

    @Test fun snapshotIsRestorableAndEqualsThePreMergeState() {
        seed(b); val before = b.checksum()
        seed(a); runBlocking { a.db.habitDao().insertHabit(habit("h2")) }
        val report = b.merge(a)
        assertTrue(b.checksum() != before)
        val snap = BackupCodec.decode(b.store.load(report.snapshotId!!))
        assertEquals(before, snap.checksum)
        runBlocking { b.engine.restoreSnapshot(report.snapshotId!!) }
        assertEquals(before, b.checksum())
    }

    @Test fun snapshotWriteFailureAbortsTheMergeBeforeAnyChange() {
        val failing = object : SnapshotStore {
            override fun save(label: String, text: String): String = throw java.io.IOException("disk full")
            override fun load(id: String): String = ""
            override fun list() = emptyList<String>()
        }
        val c = Device(W, failing); seed(a)
        val before = c.checksum()
        try { c.merge(a); fail() } catch (e: BackupException) { /* ok */ }
        assertEquals(before, c.checksum())
        c.db.close()
    }

    @Test fun snapshotThatReadsBackDifferentlyAbortsTheMerge() {
        val inner = InMemorySnapshotStore()
        val lying = object : SnapshotStore by inner { override fun load(id: String) = inner.load(id) + " " }
        val c = Device(W, lying); seed(a)
        val before = c.checksum()
        try { c.merge(a); fail() } catch (e: BackupException) { /* ok */ }
        assertEquals(before, c.checksum())
        c.db.close()
    }

    @Test fun dryRunReportsButChangesNothingAndTakesNoSnapshot() {
        seed(a)
        val before = b.checksum()
        val r = b.merge(a, dryRun = true)
        assertTrue(r.table("habit_entry").inserted == 1)
        assertEquals(before, b.checksum()); assertNull(r.snapshotId); assertTrue(b.store.list().isEmpty())
    }

    @Test fun malformedRowRollsBackTheWholeMerge() {
        seed(a)
        val good = a.file().tables
        val bad = JsonObject(mapOf("id" to JsonPrimitive("bad"), "habitId" to JsonPrimitive("h1"))) // NOT NULL columns missing
        val tables = JsonObject(good + ("habit_entry" to JsonArray((good["habit_entry"] as JsonArray) + bad)))
        val f = BackupFile(1, 1, "t", 1L, BackupCodec.checksum(tables), tables)
        val before = b.checksum()
        try { runBlocking { b.engine.merge(f) }; fail() } catch (e: BackupException) { /* ok */ }
        assertEquals(before, b.checksum())
    }

    // ---------------------------------------------------------------- merge basics + loser reporting

    @Test fun mergeIntoEmptyDeviceCopiesEverythingAndIsIdempotent() {
        seed(a)
        b.merge(a); assertEquals(a.checksum(), b.checksum())
        val again = b.merge(a)
        assertTrue(again.tables.values.all { it.inserted == 0 && it.updated == 0 && it.tieBreaks == 0 && it.constraintSkipped == 0 })
    }

    @Test fun newerIncomingWinsAndTheLosingLocalVersionIsReported() {
        synced()
        runBlocking { a.db.habitDao().updateEntry(canonEntry("h1", day, 9.0, updatedAt = 5_000L)) }
        val r = b.merge(a)
        assertEquals(9.0, entryOf(b)!!.value, 0.0)
        val e = r.entries(MergeEventKind.UPDATED_FROM_INCOMING).single { it.table == "habit_entry" }
        assertEquals(FieldChange("value", 9.0, 3.5), e.changes.single())
        assertEquals(3.5, e.loserRow!!["value"])
    }

    @Test fun olderIncomingLosesAndItsContentIsInTheReport() {
        synced()
        runBlocking { b.db.habitDao().updateEntry(canonEntry("h1", day, 1.0, updatedAt = 9_000L)) }
        runBlocking { a.db.habitDao().updateEntry(canonEntry("h1", day, 7.0, updatedAt = 5_000L)) }
        val r = b.merge(a)
        assertEquals(1.0, entryOf(b)!!.value, 0.0)
        val e = r.entries(MergeEventKind.KEPT_LOCAL).single { it.table == "habit_entry" }
        assertEquals(FieldChange("value", 1.0, 7.0), e.changes.single())
    }

    // ---------------------------------------------------------------- audit 1c: equal timestamps converge

    @Test fun equalTimestampsWithDifferentContentConvergeOnBothDevices() {
        synced()
        runBlocking { a.db.habitDao().updateEntry(canonEntry("h1", day, 3.0, updatedAt = 7_000L)) }
        runBlocking { b.db.habitDao().updateEntry(canonEntry("h1", day, 4.0, updatedAt = 7_000L)) }
        val ra = a.merge(b); b.merge(a)
        assertEquals(entryOf(a)!!.value, entryOf(b)!!.value, 0.0)
        assertEquals(a.checksum(), b.checksum())
        assertEquals(1, ra.entries.count { it.kind == MergeEventKind.TIE_BROKEN_INCOMING_WON || it.kind == MergeEventKind.TIE_BROKEN_LOCAL_WON })
    }

    // ---------------------------------------------------------------- audit 1a/1b: clocks

    @Test fun deviceWithClockBehindStillProducesNewerEditsAfterSeeingRemoteStamps() {
        val fast = Device(5_000_000L); val slow = Device(4_999_000L)
        runBlocking {
            fast.db.habitDao().insertHabit(habit()); fast.db.habitDao().insertRevision(canonRev("h1", d(2026, 12, 1), "Run"))
            fast.db.habitDao().insertEntry(canonEntry("h1", day, 1.0, updatedAt = 5_000_000L))
        }
        slow.merge(fast)
        val stamp = slow.clock.now()
        assertTrue(stamp > 5_000_000L) // even though slow's wall clock is behind
        runBlocking { slow.db.habitDao().updateEntry(canonEntry("h1", day, 2.0, updatedAt = stamp)) }
        fast.merge(slow)
        assertEquals(2.0, entryOf(fast)!!.value, 0.0)
        fast.db.close(); slow.db.close()
    }

    @Test fun rowStampedInTheFarFutureIsClampedAndDoesNotBlockLaterEdits() {
        synced()
        runBlocking { a.db.habitDao().updateEntry(canonEntry("h1", day, 6.0, updatedAt = 9_000_000_000_000_000L)) }
        val r = b.merge(a)
        assertTrue(r.entries(MergeEventKind.FUTURE_TIMESTAMP_CLAMPED).isNotEmpty())
        assertEquals(6.0, entryOf(b)!!.value, 0.0)
        assertTrue(entryOf(b)!!.updatedAt <= W + 24L * 3600_000L)
        runBlocking { b.db.habitDao().updateEntry(canonEntry("h1", day, 8.0, updatedAt = b.clock.now())) }
        b.merge(a) // the poisoned file again
        assertEquals(8.0, entryOf(b)!!.value, 0.0)
    }

    @Test fun maintainTimestampsRepairsFutureStampsAndKeepsContent() {
        seed(a)
        runBlocking { a.db.habitDao().updateEntry(canonEntry("h1", day, 6.0, updatedAt = 9_000_000_000_000_000L)) }
        val repaired = runBlocking { a.engine.maintainTimestamps() }
        assertEquals(1, repaired["habit_entry"])
        assertEquals(6.0, entryOf(a)!!.value, 0.0)
        assertTrue(entryOf(a)!!.updatedAt in W..(W + 24L * 3600_000L))
    }

    @Test fun wrongSystemClockNeverRewritesStoredStamps() {
        val dev = Device(946_684_800_000L, floor = HybridClock.BUILD_FLOOR_MILLIS) // clock reset to year 2000
        runBlocking {
            dev.db.habitDao().insertHabit(habit()); dev.db.habitDao().insertRevision(canonRev("h1", d(2026, 12, 1), "Run"))
            dev.db.habitDao().insertEntry(canonEntry("h1", day, 1.0, updatedAt = HybridClock.BUILD_FLOOR_MILLIS + 5_000L))
            assertTrue(dev.engine.maintainTimestamps().isEmpty())
            assertEquals(HybridClock.BUILD_FLOOR_MILLIS + 5_000L, dev.db.habitDao().entry("h1", day)!!.updatedAt)
        }
        assertTrue(dev.clock.now() > HybridClock.BUILD_FLOOR_MILLIS + 5_000L) // new stamps still sort after stored ones
        dev.db.close()
    }

    // ---------------------------------------------------------------- M1: deterministic ids, no name/date merging

    @Test fun legacyRandomIdOfAStableKeyRowIsNormalisedToTheDeterministicId() {
        synced()
        runBlocking { a.db.habitDao().deleteEntry(canonEntry("h1", day, 3.5)); a.db.habitDao().insertEntry(entry("legacy-1", "h1", day, 3.5)) }
        val r = b.merge(a)
        assertEquals(eid(), entryOf(b)!!.id)
        assertTrue(r.entries(MergeEventKind.ID_NORMALIZED).isNotEmpty())
    }

    @Test fun tombstoneReachesTheSameLogicalRowOnAnotherDevice() { // audit T2
        synced()
        runBlocking { a.db.habitDao().deleteEntry(canonEntry("h1", day, 3.5)) }; tomb(a, "habit_entry", eid(), 5_000L)
        b.merge(a)
        assertNull(entryOf(b))
    }

    @Test fun independentlyCreatedObjectsAreNeverMergedByNameOrDate() {
        runBlocking {
            a.db.habitDao().insertHabit(habit("hA")); a.db.habitDao().insertRevision(canonRev("hA", d(2026, 12, 1), "Cold shower"))
            b.db.habitDao().insertHabit(habit("hB")); b.db.habitDao().insertRevision(canonRev("hB", d(2026, 12, 1), "Cold shower"))
            a.db.trainingDao().insertWorkout(workout("wA", day)); b.db.trainingDao().insertWorkout(workout("wB", day))
            a.db.seasonDao().insertMetric(metric("mA", "pullups")); b.db.seasonDao().insertMetric(metric("mB", "pullups"))
            a.db.philosophyDao().insertExcuseType(ExcuseTypeEntity("tA", "tired", createdAt = NOW, updatedAt = NOW))
            b.db.philosophyDao().insertExcuseType(ExcuseTypeEntity("tB", "tired", createdAt = NOW, updatedAt = NOW))
        }
        a.merge(b)
        assertEquals(2, a.count("habit")); assertEquals(2, a.count("workout")); assertEquals(2, a.count("metric_definition", "code='pullups'")); assertEquals(2, a.count("excuse_type", "label='tired'"))
    }

    // ---------------------------------------------------------------- M4

    @Test fun planLinkConflictKeepsBothWorkouts() { // audit 1f
        runBlocking { a.db.trainingDao().insertPlanned(planned("p1", d(2026, 12, 3))) }; b.merge(a)
        runBlocking { a.db.trainingDao().insertWorkout(workout("wA", d(2026, 12, 3), planId = "p1")); b.db.trainingDao().insertWorkout(workout("wB", d(2026, 12, 3), planId = "p1")) }
        val r = a.merge(b)
        assertEquals(2, a.count("workout"))
        assertEquals("p1", runBlocking { a.db.trainingDao().getWorkout("wA") }!!.plannedWorkoutId)
        assertNull(runBlocking { a.db.trainingDao().getWorkout("wB") }!!.plannedWorkoutId)
        assertTrue(r.entries(MergeEventKind.PLAN_LINK_DROPPED).isNotEmpty())
    }

    @Test fun setsWithTheSameIndexFromTwoDevicesAreBothKept() { // audit 1g
        synced()
        runBlocking { a.db.trainingDao().insertSet(strengthSet("sX", "w1", "x1", 3)); b.db.trainingDao().insertSet(strengthSet("sY", "w1", "x1", 3)) }
        a.merge(b)
        assertEquals(2, a.count("strength_set", "setIndex = 3"))
    }

    // ---------------------------------------------------------------- M6: tombstones, parents, children

    @Test fun staleBackupDoesNotResurrectADeletedRow() { // audit T1
        synced(); val old = a.file()
        runBlocking { a.db.habitDao().deleteEntry(canonEntry("h1", day, 3.5)) }; tomb(a, "habit_entry", eid(), 5_000L)
        b.merge(a); assertNull(entryOf(b))
        val r = runBlocking { b.engine.merge(old) }
        assertNull(entryOf(b)); assertTrue(r.entries(MergeEventKind.SKIPPED_DELETED).isNotEmpty())
    }

    @Test fun tombstoneAndNewerCopyInTheSameFileKeepsLocalOnlyChildren() { // audit T6
        synced()
        runBlocking { a.db.trainingDao().deleteWorkout(workout("w1", d(2026, 12, 3))) }
        tomb(a, "workout", "w1", 5_000L); tomb(a, "strength_set", "sA1", 5_000L)
        runBlocking { a.db.trainingDao().insertWorkout(workout("w1", d(2026, 12, 3)).copy(updatedAt = 6_000L)) } // re-created, newer than tombstone
        runBlocking { b.db.trainingDao().insertSet(strengthSet("sB1", "w1", "x1", 1)) }                         // exists only on B
        val r = b.merge(a)
        assertEquals(1, b.count("strength_set", "id = 'sB1'"))
        assertTrue(r.entries(MergeEventKind.TOMBSTONE_SUPERSEDED_BY_NEWER_ROW).isNotEmpty())
    }

    @Test fun parentDeletedOnOneDeviceAndChildAddedOnAnotherIsNotLost() { // audit T7
        runBlocking { a.db.habitDao().insertHabit(habit()); a.db.habitDao().insertRevision(canonRev("h1", d(2026, 12, 1), "Run")) }
        b.merge(a)
        runBlocking { a.db.habitDao().deleteHabit(habit()) }
        tomb(a, "habit", "h1", 5_000L); tomb(a, "habit_revision", Ids.forKey("habit_revision", "h1", d(2026, 12, 1)), 5_000L)
        runBlocking { b.db.habitDao().insertEntry(canonEntry("h1", day, 2.0, updatedAt = 6_000L)) }
        val r = a.merge(b)
        val h = runBlocking { a.db.habitDao().getHabit("h1") }
        assertNotNull(h); assertNotNull(h!!.archivedAt)
        assertNotNull(entryOf(a)); assertEquals(1, a.count("habit_revision"))
        assertNull(runBlocking { a.db.tombstoneDao().get("habit", "h1") })
        assertTrue(r.entries(MergeEventKind.PARENT_RESURRECTED).isNotEmpty())
        b.merge(a) // converge
        assertEquals(h.archivedAt, runBlocking { b.db.habitDao().getHabit("h1") }!!.archivedAt)
    }

    @Test fun cascadeChildUnknownToTheDeletingDeviceBlocksTheParentDeletion() {
        synced()
        runBlocking { a.db.trainingDao().deleteWorkout(workout("w1", d(2026, 12, 3))) }
        tomb(a, "workout", "w1", 5_000L); tomb(a, "strength_set", "sA1", 5_000L)
        runBlocking { b.db.trainingDao().insertSet(strengthSet("sB1", "w1", "x1", 1)) }
        val rb = b.merge(a)
        assertEquals(1, b.count("workout", "id = 'w1'")); assertEquals(1, b.count("strength_set", "id = 'sB1'")); assertEquals(0, b.count("strength_set", "id = 'sA1'"))
        assertTrue(rb.entries(MergeEventKind.DELETE_SKIPPED_CHILD_WOULD_BE_LOST).isNotEmpty())
        a.merge(b) // the deleting device gets the workout back because of the child it never knew
        assertEquals(1, a.count("workout", "id = 'w1'")); assertEquals(1, a.count("strength_set", "id = 'sB1'"))
    }

    @Test fun deletedPlanDoesNotDropAWorkoutThatReferencedIt() {
        runBlocking { a.db.trainingDao().insertPlanned(planned("p1", d(2026, 12, 3))) }; b.merge(a)
        runBlocking { b.db.trainingDao().insertWorkout(workout("wB", d(2026, 12, 3), planId = "p1")) }
        runBlocking { a.db.trainingDao().deletePlanned(planned("p1", d(2026, 12, 3))) }; tomb(a, "planned_workout", "p1", 5_000L)
        val r = a.merge(b)
        assertEquals(1, a.count("workout", "id = 'wB'")); assertNull(runBlocking { a.db.trainingDao().getWorkout("wB") }!!.plannedWorkoutId)
        assertTrue(r.entries(MergeEventKind.REFERENCE_CLEARED).isNotEmpty())
    }

    @Test fun localEditNewerThanDeletionBeatsTheTombstone() {
        synced()
        runBlocking { b.db.habitDao().updateEntry(canonEntry("h1", day, 4.0, updatedAt = 9_000L)) }
        tomb(a, "habit_entry", eid(), 5_000L); runBlocking { a.db.habitDao().deleteEntry(canonEntry("h1", day, 3.5)) }
        val r = b.merge(a)
        assertEquals(4.0, entryOf(b)!!.value, 0.0)
        assertTrue(r.entries(MergeEventKind.TOMBSTONE_IGNORED_NEWER_LOCAL).isNotEmpty())
    }

    // ---------------------------------------------------------------- S1 settings

    @Test fun settingsMergePerKeyNewestWins() {
        runBlocking {
            a.db.settingsDao().put(AppSettingEntity("dashboard.layout", "{\"v\":1,\"w\":\"A\"}", NOW, 5_000L))
            a.db.settingsDao().put(AppSettingEntity("day.startHour", "4", NOW, 9_000L))
            b.db.settingsDao().put(AppSettingEntity("dashboard.layout", "{\"v\":1,\"w\":\"B\"}", NOW, 6_000L))
            b.db.settingsDao().put(AppSettingEntity("day.startHour", "0", NOW, 1_000L))
        }
        b.merge(a)
        assertEquals("{\"v\":1,\"w\":\"B\"}", runBlocking { b.db.settingsDao().get("dashboard.layout") }!!.value)
        assertEquals("4", runBlocking { b.db.settingsDao().get("day.startHour") }!!.value)
    }

    @Test fun settingsTravelThroughReplaceRestore() {
        runBlocking { a.db.settingsDao().put(AppSettingEntity("units.system", "metric", NOW, NOW)) }
        runBlocking { b.engine.restoreReplace(a.file()) }
        assertEquals("metric", runBlocking { b.db.settingsDao().get("units.system") }!!.value)
    }
}
