package com.museovirtualnacional.strogoff.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "explicit_rules",
    indices = [Index(value = ["targetType", "targetValue"], unique = true)]
)
data class ExplicitRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val targetType: String, // "SOURCE", "KEYWORD", "CATEGORY"
    val targetValue: String,
    val sentiment: Int, // +1 = LIKE (green), -1 = DISLIKE (red)
    val updatedAt: Long = System.currentTimeMillis()
)
