package com.museovirtualnacional.strogoff.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "interaction_events",
    indices = [
        Index(value = ["articleId"]),
        Index(value = ["feedId"]),
        Index(value = ["timestamp"])
    ]
)
data class InteractionEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val articleId: Long? = null,
    val feedId: Int? = null,
    val articleLink: String? = null,
    val eventType: String, // OPEN, READ, BOUNCE, SAVE, UNSAVE, SHARE, HIDE, BOOST_SOURCE, MUTE_SOURCE, BOOST_TOPIC, MUTE_TOPIC
    val dwellTimeMs: Long = 0L,
    val payload: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
