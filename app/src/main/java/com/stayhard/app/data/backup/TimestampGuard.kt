package com.stayhard.app.data.backup

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import com.stayhard.app.domain.time.HybridClock

/** Keeps stored stamps trustworthy: rebuilds the clock's high-water mark and repairs far-future stamps. */
object TimestampGuard {
    private fun stampColumn(spec: TableSpec) = if (spec.name == "tombstone") "deletedAt" else "updatedAt"

    fun maxStamp(db: SupportSQLiteDatabase, registry: List<TableSpec>): Long {
        var max = 0L
        for (spec in registry) {
            db.query(SimpleSQLiteQuery("SELECT MAX(`${stampColumn(spec)}`) FROM `${spec.name}`")).use { c ->
                if (c.moveToFirst() && !c.isNull(0)) max = maxOf(max, c.getLong(0))
            }
        }
        return max
    }

    /** Lets the clock know the newest stamp already in the database (bounded: poisoned stamps are not trusted). */
    fun seed(db: SupportSQLiteDatabase, registry: List<TableSpec>, clock: HybridClock) {
        clock.observe(maxStamp(db, registry))
    }

    /**
     * Stamps further ahead than the allowed skew are replaced by a fresh stamp (content is untouched), so a row
     * written by a device with a wrong clock cannot win every future conflict. Returns rows repaired per table.
     */
    fun repairFuture(db: SupportSQLiteDatabase, registry: List<TableSpec>, clock: HybridClock): Map<String, Int> {
        if (!clock.wallLooksValid()) return emptyMap() // wrong system clock: never rewrite stored stamps
        val limit = clock.wallNow() + clock.maxFutureSkewMillis
        val stamp by lazy { clock.now() } // only issued when something really needs repair
        val out = LinkedHashMap<String, Int>()
        for (spec in registry) {
            val col = stampColumn(spec)
            val n = db.compileStatement("UPDATE `${spec.name}` SET `$col` = ? WHERE `$col` > ?").use { st ->
                st.bindLong(1, stamp)
                st.bindLong(2, limit)
                st.executeUpdateDelete()
            }
            if (n > 0) out[spec.name] = n
        }
        return out
    }
}
