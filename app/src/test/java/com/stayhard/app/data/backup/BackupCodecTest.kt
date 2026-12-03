package com.stayhard.app.data.backup

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupCodecTest {
    private fun row(vararg p: Pair<String, String?>) =
        JsonObject(p.associate { (k, v) -> k to (if (v == null) JsonNull else JsonPrimitive(v)) })

    private fun tables(vararg p: Pair<String, List<JsonObject>>) = JsonObject(p.associate { (k, v) -> k to JsonArray(v) })

    private val sample = tables(
        "habit" to listOf(row("id" to "h1")),
        "habit_entry" to listOf(row("id" to "e1", "habitId" to "h1")),
    )

    private fun file(t: JsonObject = sample, format: Int = 1, schema: Int = 1, checksum: String = BackupCodec.checksum(t)) =
        BackupFile(format, schema, "0.3.0", 1L, checksum, t)

    @Test fun encodeDecodeRoundTrip() {
        val text = BackupCodec.encode(sample, 1, "0.3.0", 123L)
        val f = BackupCodec.decode(text)
        assertEquals(1, f.formatVersion)
        assertEquals(1, f.dbSchemaVersion)
        assertEquals(123L, f.exportedAt)
        assertEquals(sample, f.tables)
        assertTrue(BackupValidator.validateEnvelope(f, 1).ok)
    }

    @Test fun decodeRejectsGarbageAndForeignFormats() {
        for (bad in listOf("not json", "[]", """{"format":"other"}""")) {
            try { BackupCodec.decode(bad); fail("expected failure for $bad") } catch (e: BackupException) { /* ok */ }
        }
    }

    @Test fun tamperedDataFailsChecksum() {
        val f = file(checksum = "deadbeef")
        assertFalse(BackupValidator.validateEnvelope(f, 1).ok)
    }

    @Test fun newerFormatOrSchemaIsRefused() {
        assertFalse(BackupValidator.validateEnvelope(file(format = 2), 1).ok)
        assertFalse(BackupValidator.validateEnvelope(file(schema = 2), 1).ok)
    }

    @Test fun duplicateIdsAreErrors() {
        val t = tables("habit" to listOf(row("id" to "h1"), row("id" to "h1")))
        assertFalse(BackupValidator.validateTables(t, TableRegistry.ALL, false).ok)
    }

    @Test fun missingPrimaryKeyIsError() {
        val t = tables("habit" to listOf(row("id" to null)))
        assertFalse(BackupValidator.validateTables(t, TableRegistry.ALL, false).ok)
    }

    @Test fun danglingReferenceRejectedOnlyWhenClosureRequired() {
        val t = tables("habit_entry" to listOf(row("id" to "e1", "habitId" to "missing")))
        assertFalse(BackupValidator.validateTables(t, TableRegistry.ALL, true).ok)
        assertTrue(BackupValidator.validateTables(t, TableRegistry.ALL, false).ok)
    }

    @Test fun closedFileIsValid() = assertTrue(BackupValidator.validateTables(sample, TableRegistry.ALL, true).ok)

    @Test fun nullForeignKeyIsAllowed() {
        val t = tables("workout" to listOf(row("id" to "w1", "plannedWorkoutId" to null)))
        assertTrue(BackupValidator.validateTables(t, TableRegistry.ALL, true).ok)
    }

    @Test fun unknownTablesProduceWarningNotError() {
        val t = JsonObject(sample + ("future_table" to JsonArray(emptyList())))
        val r = BackupValidator.validateTables(t, TableRegistry.ALL, true)
        assertTrue(r.ok)
        assertEquals(1, r.warnings.size)
    }

    @Test fun upgradeAppliesStepsInOrderAndRefusesGaps() {
        val steps = mapOf<Int, (JsonObject) -> JsonObject>(
            1 to { t -> JsonObject(t + ("a" to JsonPrimitive("1"))) },
            2 to { t -> JsonObject(t + ("b" to JsonPrimitive("2"))) },
        )
        val out = BackupUpgrade.upgrade(JsonObject(emptyMap()), 1, 3, steps)
        assertEquals(listOf("a", "b"), out.keys.toList())
        assertEquals(sample, BackupUpgrade.upgrade(sample, 1, 1, emptyMap()))
        try { BackupUpgrade.upgrade(sample, 1, 2, emptyMap()); fail() } catch (e: BackupException) { /* ok */ }
    }
}
