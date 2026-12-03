package com.stayhard.app.data.db

import androidx.room.migration.Migration

/**
 * Rules for every schema change:
 *  1. bump AppDatabase.SCHEMA_VERSION;
 *  2. add Migration(old, new) here with explicit SQL (never destructive);
 *  3. commit the generated app/schemas/<version>.json;
 *  4. add a MigrationTest case + a BackupUpgrades step if the JSON shape changes.
 * New columns must be nullable or carry a DEFAULT so existing rows and old backups stay valid.
 */
object Migrations {
    val ALL: Array<Migration> = emptyArray()
}
