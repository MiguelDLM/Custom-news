package com.museovirtualnacional.strogoff.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.museovirtualnacional.strogoff.data.local.entity.ExplicitRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ExplicitRuleDao {
    @Query("SELECT * FROM explicit_rules ORDER BY updatedAt DESC")
    fun getAllRules(): Flow<List<ExplicitRuleEntity>>

    @Query("SELECT * FROM explicit_rules ORDER BY updatedAt DESC")
    suspend fun getAllRulesOnce(): List<ExplicitRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: ExplicitRuleEntity)

    @Query("DELETE FROM explicit_rules WHERE targetType = :targetType AND targetValue = :targetValue")
    suspend fun deleteRule(targetType: String, targetValue: String)
}
