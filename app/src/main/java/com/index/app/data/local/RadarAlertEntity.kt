package com.index.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.index.app.domain.model.RadarAlertType

@Entity(
    tableName = "radar_alerts",
    indices = [Index(value = ["alertKey"], unique = true)],
)
data class RadarAlertEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val alertKey: String,
    val type: RadarAlertType,
    val title: String,
    val message: String,
    val actionUrl: String? = null,
    val isNotified: Boolean = false,
    val isDismissed: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val targetKind: String? = null,
    val targetItemId: Long? = null,
)
