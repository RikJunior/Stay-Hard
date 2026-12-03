package com.stayhard.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.stayhard.app.data.db.entity.TombstoneEntity

@Dao
interface TombstoneDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(t: TombstoneEntity)
    @Query("SELECT * FROM tombstone WHERE tableName = :table AND entityId = :id") suspend fun get(table: String, id: String): TombstoneEntity?
    @Query("DELETE FROM tombstone WHERE tableName = :table AND entityId = :id") suspend fun remove(table: String, id: String)
}
