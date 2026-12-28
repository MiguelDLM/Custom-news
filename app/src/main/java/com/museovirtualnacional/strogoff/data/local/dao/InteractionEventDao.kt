package com.museovirtualnacional.strogoff.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.museovirtualnacional.strogoff.data.local.entity.InteractionEventEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface InteractionEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: InteractionEventEntity)

    @Query("SELECT * FROM interaction_events WHERE timestamp >= :sinceMillis ORDER BY timestamp DESC")
    fun getRecentEvents(sinceMillis: Long): Flow<List<InteractionEventEntity>>

    @Query("SELECT * FROM interaction_events WHERE timestamp >= :sinceMillis ORDER BY timestamp DESC")
    suspend fun getRecentEventsOnce(sinceMillis: Long): List<InteractionEventEntity>

    @Query("DELETE FROM interaction_events WHERE timestamp < :cutoffMillis")
    suspend fun pruneOlderThan(cutoffMillis: Long)
}
