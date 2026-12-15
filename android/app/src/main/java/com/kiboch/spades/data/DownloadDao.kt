package com.kiboch.spades.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC") fun observeAll(): Flow<List<DownloadEntity>>
    @Query("SELECT * FROM downloads WHERE id = :id") suspend fun findById(id: String): DownloadEntity?
    @Query("SELECT * FROM downloads") suspend fun all(): List<DownloadEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(item: DownloadEntity)
    @Query("UPDATE downloads SET status = :status, progress = :progress, error = :error, savedUri = :uri WHERE id = :id")
    suspend fun updateState(id: String, status: String, progress: Int, error: String? = null, uri: String? = null)
    @Query("UPDATE downloads SET mimeType = :mimeType WHERE id = :id") suspend fun updateMimeType(id: String, mimeType: String)
    @Query("DELETE FROM downloads WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM downloads") suspend fun deleteAll()
}
