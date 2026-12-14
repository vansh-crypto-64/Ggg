package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "scenes")
data class SceneEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val triangleCount: Int,
    val vertexCount: Int,
    val boneCount: Int,
    val payloadJson: String,
    val updatedAt: Long = System.currentTimeMillis()
)
