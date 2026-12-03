package com.stayhard.app.data.backup

import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SnapshotStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun savedSnapshotReadsBackByteForByte() {
        val store = FileSnapshotStore(File(tmp.root, "snapshots"))
        val text = "{\"a\":\"кириллица ✓\"}"
        val id = store.save("pre-merge", text)
        assertEquals(text, store.load(id))
        assertEquals(listOf(id), store.list())
    }

    @Test fun noTempFileIsLeftBehind() {
        val dir = File(tmp.root, "s")
        FileSnapshotStore(dir).save("x", "1")
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun snapshotsAreNeverOverwritten() {
        val store = FileSnapshotStore(File(tmp.root, "s"))
        val a = store.save("same", "1")
        val b = store.save("same", "2")
        assertFalse(a == b)
        assertEquals("1", store.load(a))
        assertEquals("2", store.load(b))
    }

    @Test fun pathTraversalIsRejected() {
        val store = FileSnapshotStore(File(tmp.root, "s"))
        try { store.load("../secret.json"); fail() } catch (e: IllegalArgumentException) { /* ok */ }
    }

    @Test fun inMemoryStoreRoundTrips() {
        val s = InMemorySnapshotStore()
        val id = s.save("l", "t")
        assertEquals("t", s.load(id))
    }

    @Test fun snapshotOfACleanDatabaseTextPassesValidation() {
        val tables = JsonObject(mapOf("habit" to JsonArray(emptyList())))
        val text = BackupCodec.encode(tables, 1, "t", 1L)
        val f = BackupCodec.decode(text)
        assertTrue(BackupValidator.validateEnvelope(f, 1).ok)
        assertTrue(BackupValidator.validateTables(f.tables, TableRegistry.ALL, true).ok)
    }

    @Test fun corruptedSnapshotTextIsDetected() {
        val text = BackupCodec.encode(JsonObject(mapOf("habit" to JsonArray(emptyList()))), 1, "t", 1L)
        val damaged = text.replace("\"habit\":[]", "\"habit\":[{\"id\":\"x\"}]")
        assertFalse(BackupValidator.validateEnvelope(BackupCodec.decode(damaged), 1).ok)
    }
}
