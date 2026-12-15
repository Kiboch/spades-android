package com.kiboch.spades.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val sourceUrl: String,
    val title: String,
    val thumbnail: String?,
    val selectedFormatId: String,
    val quality: String,
    val mimeType: String,
    val needsMux: Boolean = false,
    val hyper: Boolean = false,
    val status: String = "queued",
    val progress: Int = 0,
    val error: String? = null,
    val savedUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)
