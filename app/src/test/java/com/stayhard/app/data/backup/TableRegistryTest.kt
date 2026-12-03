package com.stayhard.app.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TableRegistryTest {
    private val all = TableRegistry.ALL

    @Test fun thirtyTwoTablesWithUniqueNames() {
        assertEquals(32, all.size)
        assertEquals(all.size, all.map { it.name }.toSet().size)
    }

    @Test fun parentsComeBeforeChildren() {
        val position = all.withIndex().associate { it.value.name to it.index }
        for (t in all) for (fk in t.fks) {
            val p = position[fk.parent] ?: error("${t.name}: unknown parent ${fk.parent}")
            assertTrue("${t.name} must come after ${fk.parent}", p < position.getValue(t.name))
        }
    }

    @Test fun tombstoneIsLastAndHasCompositeKey() {
        assertEquals("tombstone", all.last().name)
        assertEquals(listOf("tableName", "entityId"), all.last().pk)
    }

    // M1: deterministic ids are only legal for leaf tables (nothing references them), so renormalising an id can't orphan children
    @Test fun identityKeyTablesAreLeaves() {
        val referenced = all.flatMap { t -> t.fks.map { it.parent } }.toSet()
        for (t in all.filter { it.identityKey != null }) assertFalse("${t.name} is referenced as a parent", t.name in referenced)
    }

    // condition 1: nothing that is created independently by the user may be matched by name/date
    @Test fun userCreatedObjectsHaveNoIdentityKey() {
        val random = listOf("habit", "exercise", "goal", "workout", "planned_workout", "planned_set", "strength_set",
            "season", "season_phase", "metric_definition", "excuse_type", "excuse_log", "note", "jar_entry",
            "commitment", "after_action_report", "personal_record", "app_setting")
        for (name in random) assertEquals("$name must keep random ids", null, all.first { it.name == name }.identityKey)
    }

    // M4: ordering columns are never part of an identity
    @Test fun orderingColumnsAreNotIdentity() {
        val ordering = setOf("position", "setIndex")
        for (t in all) assertTrue(t.name, t.identityKey.orEmpty().none { it in ordering })
    }

    @Test fun identityKeyFieldsAreRealStableKeys() {
        val byName = all.associateBy { it.name }
        assertEquals(listOf("habitId", "date"), byName.getValue("habit_entry").identityKey)
        assertEquals(listOf("date"), byName.getValue("journal_entry").identityKey)
        assertEquals(listOf("weekStart"), byName.getValue("weekly_review").identityKey)
    }

    @Test fun deleteRulesMatchTheDocumentedModel() {
        val byName = all.associateBy { it.name }
        fun action(t: String, c: String) = byName.getValue(t).fks.first { it.column == c }.onDelete
        assertEquals(FkAction.RESTRICT, action("habit_entry", "habitId"))
        assertEquals(FkAction.CASCADE, action("habit_revision", "habitId"))
        assertEquals(FkAction.SET_NULL, action("workout", "plannedWorkoutId"))
        assertEquals(FkAction.CASCADE, action("strength_set", "workoutId"))
        assertEquals(FkAction.SET_NULL, action("personal_record", "workoutId"))
    }

    @Test fun archivableTablesAreTheExpectedOnes() =
        assertEquals(setOf("season", "metric_definition", "habit", "exercise", "goal", "commitment", "excuse_type"),
            all.filter { it.archivable }.map { it.name }.toSet())
}
