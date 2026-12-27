package com.index.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books WHERE deletedAtEpochMs IS NULL ORDER BY addedAtEpochMs DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE deletedAtEpochMs IS NULL ORDER BY addedAtEpochMs DESC")
    suspend fun getAllSnapshot(): List<BookEntity>

    @Query("SELECT * FROM books ORDER BY addedAtEpochMs DESC")
    suspend fun getAllIncludingDeleted(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :id AND deletedAtEpochMs IS NULL LIMIT 1")
    suspend fun getById(id: Long): BookEntity?

    @Query("SELECT * FROM books WHERE syncId = :syncId LIMIT 1")
    suspend fun findBySyncId(syncId: String): BookEntity?

    @Query("SELECT * FROM books WHERE isbn13 = :isbn13 AND deletedAtEpochMs IS NULL LIMIT 1")
    suspend fun findByIsbn13(isbn13: String): BookEntity?

    @Query("SELECT * FROM books WHERE hardcoverId = :hardcoverId AND deletedAtEpochMs IS NULL LIMIT 1")
    suspend fun findByHardcoverId(hardcoverId: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(book: BookEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(books: List<BookEntity>): List<Long>

    @Update
    suspend fun update(book: BookEntity)

    @Delete
    suspend fun delete(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM books")
    suspend fun deleteAll()

    @Query("UPDATE books SET deletedAtEpochMs = :deletedAt, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun softDeleteById(id: Long, deletedAt: Long, updatedAt: Long)

    @Query("DELETE FROM books WHERE deletedAtEpochMs IS NOT NULL AND deletedAtEpochMs < :cutoffEpochMs")
    suspend fun purgeExpiredTombstones(cutoffEpochMs: Long): Int
}
