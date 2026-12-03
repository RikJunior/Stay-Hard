package com.stayhard.app.data.backup

import android.database.Cursor
import android.database.sqlite.SQLiteConstraintException
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import com.stayhard.app.data.db.AppDatabase
import com.stayhard.app.domain.Ids
import com.stayhard.app.domain.time.HybridClock
import java.util.concurrent.Callable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

// ------------------------------------------------------------------------------------------------ report model

enum class MergeEventKind {
    /** Incoming version was newer: local version lost (see changes). */
    UPDATED_FROM_INCOMING,
    /** Incoming version was older: incoming version lost (see changes / loserRow). */
    KEPT_LOCAL,
    /** Equal timestamps, different content: winner chosen deterministically by fingerprint. */
    TIE_BROKEN_INCOMING_WON,
    TIE_BROKEN_LOCAL_WON,
    SKIPPED_DELETED,
    DELETED_BY_TOMBSTONE,
    TOMBSTONE_SUPERSEDED_BY_NEWER_ROW,
    TOMBSTONE_IGNORED_NEWER_LOCAL,
    /** A local child row is unknown to the deleting device (or was edited after its deletion): parent kept. */
    DELETE_SKIPPED_CHILD_WOULD_BE_LOST,
    DELETE_BLOCKED,
    PARENT_RESURRECTED,
    CHILD_RESTORED_WITH_PARENT,
    REFERENCE_CLEARED,
    ORPHAN_SKIPPED,
    ID_NORMALIZED,
    IDENTITY_KEY_MATCH,
    PLAN_LINK_DROPPED,
    CONSTRAINT_SKIPPED,
    FUTURE_TIMESTAMP_CLAMPED,
}

data class FieldChange(val column: String, val winner: Any?, val loser: Any?)

/** One thing that happened to one row during a merge, including what the losing version contained. */
data class MergeEntry(
    val table: String,
    val id: String,
    val kind: MergeEventKind,
    val message: String? = null,
    val winnerUpdatedAt: Long? = null,
    val loserUpdatedAt: Long? = null,
    val changes: List<FieldChange> = emptyList(),
    val loserRow: Map<String, Any?>? = null,
)

class TableMergeStats {
    var inserted = 0
    var updated = 0
    var identical = 0
    var keptLocal = 0
    var tieBreaks = 0
    var skippedDeleted = 0
    var orphans = 0
    var constraintSkipped = 0
    var deleted = 0
    var deleteBlocked = 0
    var resurrected = 0
    var referencesCleared = 0
    var normalizedIds = 0
}

class MergeReport {
    val tables = LinkedHashMap<String, TableMergeStats>()
    val entries = ArrayList<MergeEntry>()
    /** Id of the verified pre-merge snapshot (null for dry runs). Restore it with BackupEngine.restoreSnapshot. */
    var snapshotId: String? = null
    fun table(name: String): TableMergeStats = tables.getOrPut(name) { TableMergeStats() }
    fun add(e: MergeEntry) { entries += e }
    fun entries(kind: MergeEventKind): List<MergeEntry> = entries.filter { it.kind == kind }
}

data class RestoreReport(
    val rowCounts: Map<String, Int>,
    val snapshotId: String?,
    val repairedFutureStamps: Map<String, Int> = emptyMap(),
)

private class DryRunRollback(val report: MergeReport) : RuntimeException()

private class Ctx(val tables: JsonObject, val report: MergeReport) {
    /** table -> id -> row, for tables with a single `id` key. */
    val incomingIdx = HashMap<String, Map<String, JsonObject>>()
    /** table -> id -> deletedAt (future stamps clamped). */
    val incomingTombs = HashMap<String, HashMap<String, Long>>()
}

// ------------------------------------------------------------------------------------------------ engine

/**
 * Backup / restore / merge on top of raw SQLite, driven by [TableRegistry].
 *
 * Safety contract:
 *  - every write path first creates a VERIFIED snapshot of the current database (re-parsed, checksummed,
 *    foreign-key-closed, row counts compared, written, read back byte-for-byte) — if that fails nothing is changed;
 *  - every write path then runs inside ONE transaction; any exception rolls everything back;
 *  - nothing is silently dropped: whatever loses a conflict is described in the [MergeReport].
 */
class BackupEngine(
    private val db: AppDatabase,
    private val snapshots: SnapshotStore,
    private val clock: HybridClock,
    private val appVersion: String,
    private val registry: List<TableSpec> = TableRegistry.ALL,
) {
    private val sql: SupportSQLiteDatabase get() = db.openHelper.writableDatabase
    private val specs = registry.associateBy { it.name }

    private class Col(val name: String, val notNull: Boolean)
    private val colCache = HashMap<String, List<Col>>()

    // ---------------------------------------------------------------- public API

    suspend fun export(): String = withContext(Dispatchers.IO) { exportWithCounts().first }

    /** Rebuilds the clock's high-water mark from stored stamps and repairs far-future stamps. Call at start-up. */
    suspend fun maintainTimestamps(): Map<String, Int> = withContext(Dispatchers.IO) {
        db.runInTransaction(
            Callable {
                TimestampGuard.seed(sql, registry, clock)
                TimestampGuard.repairFuture(sql, registry, clock)
            },
        )
    }

    /** Replace-all restore. Refuses before touching data if the file is invalid or has dangling references. */
    suspend fun restoreReplace(file: BackupFile): RestoreReport = withContext(Dispatchers.IO) {
        val tables = prepare(file, requireClosed = true)
        val snapshotId = createVerifiedSnapshot("pre-restore", strict = false)
        val result = db.runInTransaction(
            Callable {
                sql.execSQL("PRAGMA defer_foreign_keys = ON")
                registry.asReversed().forEach { sql.execSQL("DELETE FROM `${it.name}`") }
                val counts = LinkedHashMap<String, Int>()
                for (spec in registry) {
                    val rows = tables[spec.name] as? JsonArray ?: continue
                    val cols = columns(spec.name)
                    for (el in rows) insertRow(spec, cols, rowFromJson(spec, cols, el as JsonObject))
                    counts[spec.name] = rows.size
                }
                val repaired = TimestampGuard.repairFuture(sql, registry, clock)
                verifyForeignKeys()
                RestoreReport(counts, snapshotId, repaired)
            },
        )
        TimestampGuard.seed(sql, registry, clock) // high-water mark = newest stamp now stored
        result
    }

    /** Puts the database back into the state captured by a snapshot (e.g. [MergeReport.snapshotId]). */
    suspend fun restoreSnapshot(id: String): RestoreReport = restoreReplace(BackupCodec.decode(snapshots.load(id)))

    /** Merge-import. With [dryRun] the exact same algorithm runs and is then rolled back (no snapshot needed). */
    suspend fun merge(file: BackupFile, dryRun: Boolean = false): MergeReport = withContext(Dispatchers.IO) {
        val tables = prepare(file, requireClosed = false)
        val snapshotId = if (dryRun) null else createVerifiedSnapshot("pre-merge", strict = true)
        val report = try {
            db.runInTransaction(Callable { mergeInto(tables).also { if (dryRun) throw DryRunRollback(it) } })
        } catch (e: DryRunRollback) {
            e.report
        }
        report.snapshotId = snapshotId
        if (!dryRun) TimestampGuard.seed(sql, registry, clock) // later local edits are newer than anything just stored
        report
    }

    // ---------------------------------------------------------------- snapshot

    private fun exportWithCounts(): Pair<String, Map<String, Int>> = db.runInTransaction(
        Callable {
            val counts = LinkedHashMap<String, Int>()
            val tables = buildJsonObject {
                registry.forEach { spec ->
                    val arr = readTable(spec)
                    counts[spec.name] = arr.size
                    put(spec.name, arr)
                }
            }
            Pair(BackupCodec.encode(tables, AppDatabase.SCHEMA_VERSION, appVersion, clock.wallNow()), counts)
        },
    )

    private fun createVerifiedSnapshot(label: String, strict: Boolean): String {
        val (text, counts) = exportWithCounts()
        val file = BackupCodec.decode(text)
        val env = BackupValidator.validateEnvelope(file, AppDatabase.SCHEMA_VERSION)
        if (!env.ok) throw BackupException("Снимок не прошёл проверку: ${env.errors.joinToString("; ")}")
        if (strict) {
            val v = BackupValidator.validateTables(file.tables, registry, requireClosed = true)
            if (!v.ok) throw BackupException("Текущая база не прошла проверку целостности, изменения не начаты:\n" + v.errors.joinToString("\n"))
            for (spec in registry) {
                val n = (file.tables[spec.name] as? JsonArray)?.size ?: 0
                if (n != counts[spec.name]) throw BackupException("Снимок: число строк ${spec.name} не совпало ($n ≠ ${counts[spec.name]})")
            }
        }
        val id = try { snapshots.save(label, text) } catch (e: Exception) {
            throw BackupException("Не удалось сохранить снимок, изменения не начаты: ${e.message}")
        }
        val back = try { snapshots.load(id) } catch (e: Exception) {
            throw BackupException("Снимок записан, но не читается, изменения не начаты: ${e.message}")
        }
        if (back != text) throw BackupException("Снимок записан с искажением, изменения не начаты")
        return id
    }

    // ---------------------------------------------------------------- merge

    private fun mergeInto(tables: JsonObject): MergeReport {
        val report = MergeReport()
        val ctx = buildCtx(tables, report)
        sql.execSQL("PRAGMA defer_foreign_keys = ON")
        TimestampGuard.repairFuture(sql, registry, clock).forEach { (t, n) ->
            report.add(MergeEntry(t, "*", MergeEventKind.FUTURE_TIMESTAMP_CLAMPED, "локально исправлено строк с «будущей» меткой: $n"))
        }
        applyTombstones(ctx)
        for (spec in registry) {
            if (spec.name == "tombstone") continue
            val rows = tables[spec.name] as? JsonArray ?: continue
            val cols = columns(spec.name)
            for (el in rows) mergeRow(ctx, spec, cols, rowFromJson(spec, cols, el as JsonObject))
        }
        verifyForeignKeys()
        return report
    }

    private fun buildCtx(tables: JsonObject, report: MergeReport): Ctx {
        val ctx = Ctx(tables, report)
        for (spec in registry) {
            if (spec.pk != listOf("id")) continue
            val rows = tables[spec.name] as? JsonArray ?: continue
            val m = LinkedHashMap<String, JsonObject>()
            for (r in rows) {
                val o = r as JsonObject
                m[(o["id"] as JsonPrimitive).content] = o
            }
            ctx.incomingIdx[spec.name] = m
        }
        (tables["tombstone"] as? JsonArray)?.forEach { r ->
            val o = r as JsonObject
            val table = (o["tableName"] as? JsonPrimitive)?.content ?: return@forEach
            val id = (o["entityId"] as? JsonPrimitive)?.content ?: return@forEach
            var at = (o["deletedAt"] as? JsonPrimitive)?.content?.toLongOrNull() ?: return@forEach
            if (clock.isFuture(at)) {
                report.add(MergeEntry(table, id, MergeEventKind.FUTURE_TIMESTAMP_CLAMPED, "deletedAt $at → ${clock.wallNow()}"))
                at = clock.wallNow()
            }
            ctx.incomingTombs.getOrPut(table) { HashMap() }[id] = at
        }
        return ctx
    }

    /** Tombstones are applied children-first. A deletion never takes away data the deleting device did not know. */
    private fun applyTombstones(ctx: Ctx) {
        for (spec in registry.asReversed()) {
            if (spec.name == "tombstone") continue
            val list = ctx.incomingTombs[spec.name] ?: continue
            val stats = ctx.report.table(spec.name)
            for ((id, at) in list) {
                // a row in the same file that is newer than its own tombstone = resurrection: tombstone is stale
                val inc = ctx.incomingIdx[spec.name]?.get(id)
                val incUpdated = inc?.let { clampStamp((it["updatedAt"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L) }
                if (incUpdated != null && incUpdated > at) {
                    ctx.report.add(MergeEntry(spec.name, id, MergeEventKind.TOMBSTONE_SUPERSEDED_BY_NEWER_ROW, "строка в файле новее удаления"))
                    continue
                }
                val local = findById(spec.name, id)
                if (local != null) {
                    val lu = local["updatedAt"] as? Long ?: 0L
                    if (lu > at) {
                        ctx.report.add(MergeEntry(spec.name, id, MergeEventKind.TOMBSTONE_IGNORED_NEWER_LOCAL, "локальная правка новее удаления", winnerUpdatedAt = lu, loserUpdatedAt = at))
                        continue
                    }
                    val blockers = childrenBlockingDelete(ctx, spec.name, id)
                    if (blockers.isNotEmpty()) {
                        ctx.report.add(MergeEntry(spec.name, id, MergeEventKind.DELETE_SKIPPED_CHILD_WOULD_BE_LOST, "удаление пропущено: ${blockers.joinToString(", ")}"))
                        continue
                    }
                    val cascaded = cascadedChildIds(spec.name, id)
                    try {
                        sql.execSQL("DELETE FROM `${spec.name}` WHERE id = ?", arrayOf<Any?>(id))
                    } catch (e: SQLiteConstraintException) {
                        stats.deleteBlocked++
                        ctx.report.add(MergeEntry(spec.name, id, MergeEventKind.DELETE_BLOCKED, "на запись ссылаются другие данные; удаление отклонено", loserRow = local))
                        continue
                    }
                    stats.deleted++
                    ctx.report.add(MergeEntry(spec.name, id, MergeEventKind.DELETED_BY_TOMBSTONE, "каскадно удалено дочерних строк: ${cascaded.size}", loserUpdatedAt = lu, loserRow = local))
                    for ((ct, cid) in cascaded) putTombstone(ct, cid, at) // remember what this device deleted
                }
                putTombstone(spec.name, id, at)
            }
        }
    }

    private fun childrenBlockingDelete(ctx: Ctx, parent: String, id: String): List<String> {
        val out = ArrayList<String>()
        for (child in registry) for (fk in child.fks) {
            if (fk.parent != parent || fk.onDelete != FkAction.CASCADE) continue
            sql.query(SimpleSQLiteQuery("SELECT id, updatedAt FROM `${child.name}` WHERE `${fk.column}` = ?", arrayOf<Any?>(id))).use { c ->
                while (c.moveToNext()) {
                    val cid = c.getString(0)
                    val cu = c.getLong(1)
                    val deletedAt = ctx.incomingTombs[child.name]?.get(cid)
                    val presentInFile = ctx.incomingIdx[child.name]?.containsKey(cid) == true
                    when {
                        deletedAt == null && !presentInFile -> out += "${child.name}/$cid неизвестна удалившей стороне"
                        deletedAt != null && cu > deletedAt -> out += "${child.name}/$cid изменена после удаления"
                    }
                }
            }
        }
        return out
    }

    private fun cascadedChildIds(parent: String, id: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (child in registry) for (fk in child.fks) {
            if (fk.parent != parent || fk.onDelete != FkAction.CASCADE) continue
            sql.query(SimpleSQLiteQuery("SELECT id FROM `${child.name}` WHERE `${fk.column}` = ?", arrayOf<Any?>(id))).use { c ->
                while (c.moveToNext()) out += child.name to c.getString(0)
            }
        }
        return out
    }

    private fun mergeRow(ctx: Ctx, spec: TableSpec, cols: List<Col>, incoming: LinkedHashMap<String, Any?>) {
        val report = ctx.report
        val stats = report.table(spec.name)
        var id = incoming["id"] as String
        val rawUpdated = (incoming["updatedAt"] as? Number)?.toLong() ?: throw BackupException("${spec.name}/$id: нет updatedAt")
        var incomingUpdated = rawUpdated
        if (clock.isFuture(rawUpdated)) {
            incomingUpdated = clock.wallNow()
            incoming["updatedAt"] = incomingUpdated
            report.add(MergeEntry(spec.name, id, MergeEventKind.FUTURE_TIMESTAMP_CLAMPED, "updatedAt $rawUpdated → $incomingUpdated"))
        }

        // 1. deterministic id for rows whose logical key is stable by meaning
        canonicalId(spec, incoming)?.let { canonical ->
            if (canonical != id) {
                stats.normalizedIds++
                report.add(MergeEntry(spec.name, id, MergeEventKind.ID_NORMALIZED, "id → $canonical"))
                incoming["id"] = canonical
                id = canonical
            }
        }

        // 2. SET_NULL references to missing parents are cleared first: exactly what the database would have done
        for (fk in spec.fks) {
            if (fk.onDelete != FkAction.SET_NULL) continue
            val v = incoming[fk.column] as? String ?: continue
            if (findById(fk.parent, v) == null) {
                incoming[fk.column] = null
                stats.referencesCleared++
                report.add(MergeEntry(spec.name, id, MergeEventKind.REFERENCE_CLEARED, "${fk.column}: родитель ${fk.parent}/$v отсутствует, ссылка очищена"))
            }
        }

        // 3. find the local counterpart and decide
        var local = findById(spec.name, id)
        if (local == null && spec.identityKey != null) {
            findByIdentityKey(spec, incoming)?.let { m ->
                report.add(MergeEntry(spec.name, id, MergeEventKind.IDENTITY_KEY_MATCH, "та же логическая запись под локальным id ${m["id"]}"))
                incoming["id"] = m["id"]
                id = m["id"] as String
                local = m
            }
        }
        val tomb = tombstoneAt(spec.name, id)
        val action = MergePolicy.decide(
            localUpdatedAt = local?.get("updatedAt") as? Long,
            incomingUpdatedAt = incomingUpdated,
            localFingerprint = local?.let { Fingerprint.of(it) },
            incomingFingerprint = Fingerprint.of(incoming),
            tombstoneAt = tomb,
        )
        val lu = local?.get("updatedAt") as? Long
        when (action) {
            MergeAction.SKIP_IDENTICAL -> { stats.identical++; return }
            MergeAction.KEEP_LOCAL -> {
                stats.keptLocal++
                report.add(MergeEntry(spec.name, id, MergeEventKind.KEPT_LOCAL, "входящая версия старше", winnerUpdatedAt = lu, loserUpdatedAt = incomingUpdated, changes = diff(local!!, incoming), loserRow = incoming))
                return
            }
            MergeAction.TIE_LOCAL_WINS -> {
                stats.tieBreaks++
                report.add(MergeEntry(spec.name, id, MergeEventKind.TIE_BROKEN_LOCAL_WON, "одинаковое время, победила локальная (по отпечатку содержимого)", winnerUpdatedAt = lu, loserUpdatedAt = incomingUpdated, changes = diff(local!!, incoming), loserRow = incoming))
                return
            }
            MergeAction.SKIP_DELETED -> {
                stats.skippedDeleted++
                report.add(MergeEntry(spec.name, id, MergeEventKind.SKIPPED_DELETED, "запись удалена раньше (tombstone $tomb)", loserUpdatedAt = incomingUpdated, loserRow = incoming))
                return
            }
            else -> Unit
        }

        // 4. parents with RESTRICT/CASCADE must exist; a deleted parent is brought back (archived) rather than losing the child
        var resurrectedAny = false
        for (fk in spec.fks) {
            if (fk.onDelete == FkAction.SET_NULL) continue
            val v = incoming[fk.column] as? String ?: continue
            if (findById(fk.parent, v) != null) continue
            if (!resurrectParent(ctx, fk.parent, v, spec.name, id)) {
                stats.orphans++
                report.add(MergeEntry(spec.name, id, MergeEventKind.ORPHAN_SKIPPED, "нет родителя ${fk.parent}/$v ни здесь, ни в файле", loserUpdatedAt = incomingUpdated, loserRow = incoming))
                return
            }
            resurrectedAny = true
        }
        // restoring the parent also restored its cascade children from the file — possibly this very row
        if (resurrectedAny && local == null && findById(spec.name, id) != null) { stats.identical++; return }

        // 5. write
        val toWrite = LinkedHashMap(incoming)
        if (local != null) toWrite["createdAt"] = minOf((local!!["createdAt"] as? Number)?.toLong() ?: Long.MAX_VALUE, (incoming["createdAt"] as? Number)?.toLong() ?: Long.MAX_VALUE)
        val ok = writeWithConflictHandling(ctx, spec, cols, toWrite, isInsert = local == null)
        if (!ok) return
        if (tomb != null) deleteTombstone(spec.name, id)
        when (action) {
            MergeAction.INSERT -> stats.inserted++
            MergeAction.UPDATE -> {
                stats.updated++
                report.add(MergeEntry(spec.name, id, MergeEventKind.UPDATED_FROM_INCOMING, "входящая версия новее, локальная заменена", winnerUpdatedAt = incomingUpdated, loserUpdatedAt = lu, changes = diff(incoming, local!!), loserRow = local))
            }
            MergeAction.TIE_INCOMING_WINS -> {
                stats.tieBreaks++
                report.add(MergeEntry(spec.name, id, MergeEventKind.TIE_BROKEN_INCOMING_WON, "одинаковое время, победила входящая (по отпечатку содержимого)", winnerUpdatedAt = incomingUpdated, loserUpdatedAt = lu, changes = diff(incoming, local!!), loserRow = local))
            }
            else -> Unit
        }
    }

    private fun writeWithConflictHandling(ctx: Ctx, spec: TableSpec, cols: List<Col>, row: LinkedHashMap<String, Any?>, isInsert: Boolean): Boolean {
        val stats = ctx.report.table(spec.name)
        fun attempt() { if (isInsert) insertRow(spec, cols, row) else updateRow(spec, cols, row) }
        try {
            attempt()
            return true
        } catch (e: SQLiteConstraintException) {
            // statement-level failure: the surrounding transaction is still usable
            if (spec.name == "workout" && row["plannedWorkoutId"] != null) {
                val plan = row["plannedWorkoutId"]
                row["plannedWorkoutId"] = null
                try {
                    attempt()
                    ctx.report.add(MergeEntry(spec.name, row["id"] as String, MergeEventKind.PLAN_LINK_DROPPED, "план $plan уже связан с другой тренировкой: тренировка импортирована без привязки"))
                    if (isInsert) stats.inserted++ else stats.updated++
                    return false // already counted; caller must not count again
                } catch (e2: SQLiteConstraintException) { /* fall through */ }
            }
            stats.constraintSkipped++
            ctx.report.add(MergeEntry(spec.name, row["id"] as String, MergeEventKind.CONSTRAINT_SKIPPED, "нарушено ограничение уникальности; строка не импортирована, её содержимое сохранено в отчёте", loserRow = row))
            return false
        }
    }

    /** Restores a deleted parent (archived, if it can be) from the file because a child still needs it. */
    private fun resurrectParent(ctx: Ctx, table: String, id: String, childTable: String, childId: String): Boolean {
        val raw = ctx.incomingIdx[table]?.get(id) ?: return false
        val pspec = specs[table] ?: return false
        val cols = columns(table)
        val row = rowFromJson(pspec, cols, raw)
        for (fk in pspec.fks) {
            val v = row[fk.column] as? String ?: continue
            if (findById(fk.parent, v) != null) continue
            if (fk.onDelete == FkAction.SET_NULL) { row[fk.column] = null; continue }
            if (!resurrectParent(ctx, fk.parent, v, table, id)) return false
        }
        val now = clock.now()
        if (pspec.archivable && row["archivedAt"] == null) row["archivedAt"] = now
        row["updatedAt"] = now
        try { insertRow(pspec, cols, row) } catch (e: SQLiteConstraintException) { return false }
        deleteTombstone(table, id)
        ctx.report.table(table).resurrected++
        ctx.report.add(MergeEntry(table, id, MergeEventKind.PARENT_RESURRECTED, "восстановлен${if (pspec.archivable) " (в архиве)" else ""}: $childTable/$childId ещё нужен другому устройству"))
        restoreCascadeChildren(ctx, pspec, id)
        return true
    }

    private fun restoreCascadeChildren(ctx: Ctx, parent: TableSpec, parentId: String) {
        for (child in registry) for (fk in child.fks) {
            if (fk.parent != parent.name || fk.onDelete != FkAction.CASCADE) continue
            val rows = ctx.incomingIdx[child.name]?.values ?: continue
            val cols = columns(child.name)
            for (obj in rows) {
                if ((obj[fk.column] as? JsonPrimitive)?.content != parentId) continue
                val row = rowFromJson(child, cols, obj)
                canonicalId(child, row)?.let { row["id"] = it }
                val cid = row["id"] as String
                if (findById(child.name, cid) != null) continue
                var ok = true
                for (other in child.fks) {
                    if (other === fk || other.onDelete == FkAction.SET_NULL) continue
                    val v = row[other.column] as? String ?: continue
                    if (findById(other.parent, v) == null && !resurrectParent(ctx, other.parent, v, child.name, cid)) ok = false
                }
                if (!ok) continue
                row["updatedAt"] = clampStamp((row["updatedAt"] as? Number)?.toLong() ?: 0L)
                try {
                    insertRow(child, cols, row)
                    deleteTombstone(child.name, cid)
                    ctx.report.add(MergeEntry(child.name, cid, MergeEventKind.CHILD_RESTORED_WITH_PARENT, "восстановлен вместе с ${parent.name}/$parentId"))
                } catch (e: SQLiteConstraintException) {
                    ctx.report.table(child.name).constraintSkipped++
                    ctx.report.add(MergeEntry(child.name, cid, MergeEventKind.CONSTRAINT_SKIPPED, "не удалось восстановить вместе с родителем", loserRow = row))
                }
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun clampStamp(v: Long): Long = if (clock.isFuture(v)) clock.wallNow() else v

    private fun canonicalId(spec: TableSpec, row: Map<String, Any?>): String? {
        val keyCols = spec.identityKey ?: return null
        val parts = keyCols.map { row[it] ?: throw BackupException("${spec.name}.$it: часть логического ключа отсутствует") }
        return Ids.forKey(spec.name, *parts.toTypedArray())
    }

    private fun diff(winner: Map<String, Any?>, loser: Map<String, Any?>): List<FieldChange> =
        winner.keys.filter { it != "id" && it != "createdAt" && it != "updatedAt" && Fingerprint.canon(winner[it]) != Fingerprint.canon(loser[it]) }
            .map { FieldChange(it, winner[it], loser[it]) }

    private fun prepare(file: BackupFile, requireClosed: Boolean): JsonObject {
        val env = BackupValidator.validateEnvelope(file, AppDatabase.SCHEMA_VERSION)
        if (!env.ok) throw BackupException(env.errors.joinToString("\n"))
        val upgraded = BackupUpgrade.upgrade(file.tables, file.dbSchemaVersion, AppDatabase.SCHEMA_VERSION, BackupUpgrades.STEPS)
        val v = BackupValidator.validateTables(upgraded, registry, requireClosed)
        if (!v.ok) throw BackupException(v.errors.joinToString("\n"))
        return upgraded
    }

    private fun readTable(spec: TableSpec): JsonArray {
        val order = spec.pk.joinToString(", ") { "`$it`" }
        val out = ArrayList<JsonElement>()
        sql.query("SELECT * FROM `${spec.name}` ORDER BY $order").use { c ->
            val names = c.columnNames
            while (c.moveToNext()) out += JsonObject(names.indices.associate { i -> names[i] to cellToJson(c, i) })
        }
        return JsonArray(out)
    }

    private fun cellToJson(c: Cursor, i: Int): JsonElement = when (c.getType(i)) {
        Cursor.FIELD_TYPE_NULL -> JsonNull
        Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(c.getLong(i))
        Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(c.getDouble(i))
        Cursor.FIELD_TYPE_STRING -> JsonPrimitive(c.getString(i))
        else -> throw BackupException("BLOB-значения в бэкапе не поддерживаются")
    }

    private fun cellToAny(c: Cursor, i: Int): Any? = when (c.getType(i)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
        Cursor.FIELD_TYPE_STRING -> c.getString(i)
        else -> throw BackupException("BLOB-значения не поддерживаются")
    }

    private fun columns(table: String): List<Col> = colCache.getOrPut(table) {
        val out = ArrayList<Col>()
        sql.query("PRAGMA table_info(`$table`)").use { c ->
            val n = c.getColumnIndexOrThrow("name")
            val nn = c.getColumnIndexOrThrow("notnull")
            while (c.moveToNext()) out += Col(c.getString(n), c.getInt(nn) == 1)
        }
        out
    }

    /** Unknown incoming columns are ignored; a missing NOT NULL value is an error. */
    private fun rowFromJson(spec: TableSpec, cols: List<Col>, json: JsonObject): LinkedHashMap<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (c in cols) {
            val v = toAny(spec.name, c.name, json[c.name])
            if (v == null && c.notNull) throw BackupException("${spec.name}.${c.name}: отсутствует обязательное значение")
            out[c.name] = v
        }
        return out
    }

    private fun toAny(table: String, col: String, el: JsonElement?): Any? = when {
        el == null || el is JsonNull -> null
        el is JsonPrimitive && el.isString -> el.content
        el is JsonPrimitive -> el.content.toLongOrNull() ?: el.content.toDoubleOrNull()
            ?: throw BackupException("$table.$col: некорректное число")
        else -> throw BackupException("$table.$col: вложенные значения не поддерживаются")
    }

    private fun insertRow(spec: TableSpec, cols: List<Col>, row: Map<String, Any?>) {
        val names = cols.joinToString(", ") { "`${it.name}`" }
        val marks = cols.joinToString(", ") { "?" }
        sql.execSQL("INSERT INTO `${spec.name}` ($names) VALUES ($marks)", cols.map { row[it.name] }.toTypedArray())
    }

    private fun updateRow(spec: TableSpec, cols: List<Col>, row: Map<String, Any?>) {
        val set = cols.filter { it.name != "id" }
        val args = ArrayList<Any?>(set.map { row[it.name] }).apply { add(row["id"]) }
        sql.execSQL("UPDATE `${spec.name}` SET ${set.joinToString(", ") { "`${it.name}` = ?" }} WHERE id = ?", args.toTypedArray())
    }

    private fun queryRow(query: String, args: Array<Any?>): LinkedHashMap<String, Any?>? =
        sql.query(SimpleSQLiteQuery(query, args)).use { c ->
            if (!c.moveToFirst()) return null
            val m = LinkedHashMap<String, Any?>()
            for (i in 0 until c.columnCount) m[c.getColumnName(i)] = cellToAny(c, i)
            m
        }

    private fun findById(table: String, id: String) = queryRow("SELECT * FROM `$table` WHERE id = ? LIMIT 1", arrayOf(id))

    private fun findByIdentityKey(spec: TableSpec, incoming: Map<String, Any?>): LinkedHashMap<String, Any?>? {
        val key = spec.identityKey ?: return null
        val values = key.map { incoming[it] ?: return null }
        val where = key.joinToString(" AND ") { "`$it` = ?" }
        return queryRow("SELECT * FROM `${spec.name}` WHERE $where LIMIT 1", values.toTypedArray())
    }

    private fun tombstoneAt(table: String, id: String): Long? =
        queryRow("SELECT deletedAt FROM tombstone WHERE tableName = ? AND entityId = ?", arrayOf(table, id))?.get("deletedAt") as? Long

    private fun putTombstone(table: String, id: String, at: Long) {
        val existing = tombstoneAt(table, id)
        if (existing == null || existing < at) {
            sql.execSQL("INSERT OR REPLACE INTO tombstone (tableName, entityId, deletedAt) VALUES (?, ?, ?)", arrayOf<Any?>(table, id, at))
        }
    }

    private fun deleteTombstone(table: String, id: String) {
        sql.execSQL("DELETE FROM tombstone WHERE tableName = ? AND entityId = ?", arrayOf<Any?>(table, id))
    }

    private fun verifyForeignKeys() {
        sql.query("PRAGMA foreign_key_check").use { c ->
            if (c.moveToFirst()) throw BackupException("Нарушение внешних ключей в таблице '${c.getString(0)}' — операция отменена")
        }
    }
}
