package com.pdfreader.app.data.local

import androidx.room.*
import com.pdfreader.app.data.model.ReadingProgress
import kotlinx.coroutines.flow.Flow

@Dao
interface ProgressDao {
    // The azkar PDF guides (bookId azkar-guide-*) open in the reader and keep their page here, but are not library books: every list, count, statistic and sync query below leaves them out.

    @Query("SELECT * FROM reading_progress WHERE bookId = :bookId AND ownerName = :owner LIMIT 1")
    suspend fun getProgress(bookId: String, owner: String): ReadingProgress?

    @Query("SELECT * FROM reading_progress WHERE ownerName = :owner AND bookId NOT LIKE 'azkar-guide-%' ORDER BY lastReadTimestamp DESC")
    fun getAllProgressForOwner(owner: String): Flow<List<ReadingProgress>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProgress(progress: ReadingProgress)

    @Query("DELETE FROM reading_progress WHERE bookId = :bookId AND ownerName = :owner")
    suspend fun deleteProgress(bookId: String, owner: String)

    /** Settings > Clear data: every page, reading time and "finished" mark of this person on this phone (the PDF guides too). */
    @Query("DELETE FROM reading_progress WHERE ownerName = :owner")
    suspend fun deleteAllFor(owner: String): Int

    /**
     * Mark synced ONLY if the row was not modified while the upload was in flight.
     * Returns the number of rows updated (0 = a newer local edit exists → stays pending).
     */
    @Query("UPDATE reading_progress SET isSynced = 1 WHERE bookId = :bookId AND ownerName = :owner AND updatedAt = :updatedAt")
    suspend fun markSyncedIfUnchanged(bookId: String, owner: String, updatedAt: Long): Int

    @Query("SELECT * FROM reading_progress WHERE ownerName = :owner AND bookId NOT LIKE 'azkar-guide-%'")
    suspend fun getAllProgressOnce(owner: String): List<ReadingProgress>

    @Query("SELECT * FROM reading_progress WHERE ownerName = :owner AND bookId NOT LIKE 'azkar-guide-%' AND bookId NOT LIKE 'local-%' AND isSynced = 0")
    suspend fun getUnsynced(owner: String): List<ReadingProgress>

    @Query("SELECT COUNT(*) FROM reading_progress WHERE ownerName = :owner AND bookId NOT LIKE 'azkar-guide-%' AND bookId NOT LIKE 'local-%' AND isSynced = 0")
    fun countUnsyncedFlow(owner: String): Flow<Int>

    @Query("SELECT * FROM reading_progress WHERE ownerName = :owner AND bookId NOT LIKE 'azkar-guide-%' AND finishedAt > 0 ORDER BY finishedAt DESC")
    fun getFinishedFlow(owner: String): Flow<List<ReadingProgress>>

    // Books of a guest (id local-*) wait for their upload before anything of them is synced.
    @Query("UPDATE reading_progress SET ownerName = :to, isSynced = 0, updatedAt = :now WHERE ownerName = :from")
    suspend fun changeOwner(from: String, to: String, now: Long)

    @Query("UPDATE OR REPLACE reading_progress SET bookId = :to, isSynced = 0, updatedAt = :now WHERE bookId = :from")
    suspend fun changeBook(from: String, to: String, now: Long)
}
