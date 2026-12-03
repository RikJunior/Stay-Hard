package com.stayhard.app.di

import android.content.Context
import com.stayhard.app.data.backup.BackupEngine
import com.stayhard.app.data.backup.FileSnapshotStore
import com.stayhard.app.data.db.AppDatabase
import com.stayhard.app.data.settings.SettingsRepository
import com.stayhard.app.domain.time.HybridClock
import java.io.File

/** Manual DI container. Repositories are added in stage 4. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settings: SettingsRepository = SettingsRepository(appContext)

    /** The ONLY source of createdAt/updatedAt/deletedAt stamps (repositories must not call System.currentTimeMillis). */
    val clock: HybridClock = HybridClock()

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }

    val backupEngine: BackupEngine by lazy {
        val version = runCatching { appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName }.getOrNull() ?: "unknown"
        BackupEngine(database, FileSnapshotStore(File(appContext.filesDir, "snapshots")), clock, version)
    }
}
