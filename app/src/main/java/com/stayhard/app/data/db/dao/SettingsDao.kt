package com.stayhard.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.stayhard.app.data.db.entity.AppSettingEntity
import kotlinx.coroutines.flow.Flow

/** Keys of portable settings. Device-local settings (theme, permissions) stay in DataStore. */
object SettingKeys {
    const val DASHBOARD_LAYOUT = "dashboard.layout"
    const val DAY_START_HOUR = "day.startHour"
    const val UNITS = "units.system"
    const val DEFAULT_SEASON = "season.default"
    /** Values are versioned JSON ({"v":1,…}); readers must tolerate unknown/missing fields and fall back to defaults. */
    const val MAX_VALUE_CHARS = 64_000
}

@Dao
interface SettingsDao {
    /** No children reference settings, so REPLACE is safe here. */
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(s: AppSettingEntity)
    @Query("SELECT * FROM app_setting WHERE id = :key") suspend fun get(key: String): AppSettingEntity?
    @Query("SELECT * FROM app_setting WHERE id = :key") fun observe(key: String): Flow<AppSettingEntity?>
    @Query("SELECT * FROM app_setting ORDER BY id") fun observeAll(): Flow<List<AppSettingEntity>>
    @Query("DELETE FROM app_setting WHERE id = :key") suspend fun delete(key: String)
}
