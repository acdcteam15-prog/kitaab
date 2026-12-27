package com.pdfreader.app.data.local

import androidx.room.*
import com.pdfreader.app.data.model.Highlight
import kotlinx.coroutines.flow.Flow

@Dao
interface HighlightDao {

    @Query("SELECT * FROM highlights WHERE bookId = :bookId AND ownerName = :owner AND isDeleted = 0 ORDER BY page, top")
    fun forBook(bookId: String, owner: String): Flow<List<Highlight>>

    @Query("SELECT * FROM highlights WHERE bookId = :bookId AND ownerName = :owner")
    suspend fun allIncludingDeleted(bookId: String, owner: String): List<Highlight>

    @Query("SELECT * FROM highlights WHERE ownerName = :owner AND bookId NOT LIKE 'azkar-guide-%'")
    suspend fun allForOwner(owner: String): List<Highlight>

    @Query("SELECT * FROM highlights WHERE uid = :uid LIMIT 1")
    suspend fun byUid(uid: String): Highlight?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(h: Highlight)

    @Query("SELECT DISTINCT bookId FROM highlights WHERE ownerName = :owner AND bookId NOT LIKE 'azkar-guide-%' AND bookId NOT LIKE 'local-%' AND isSynced = 0")
    suspend fun booksWithUnsynced(owner: String): List<String>

    /** Not in Drive after all (another phone wrote over it): it is sent again. */
    @Query("UPDATE highlights SET isSynced = 0 WHERE uid = :uid")
    suspend fun markPending(uid: String)

    @Query("UPDATE highlights SET isSynced = 1 WHERE uid = :uid AND updatedAt = :updatedAt")
    suspend fun markSyncedIfUnchanged(uid: String, updatedAt: Long)

    @Query("SELECT COUNT(*) FROM highlights WHERE ownerName = :owner AND bookId NOT LIKE 'azkar-guide-%' AND bookId NOT LIKE 'local-%' AND isSynced = 0")
    fun countUnsyncedFlow(owner: String): Flow<Int>

    // Books of a guest (id local-*) wait for their upload before anything of them is synced.
    @Query("UPDATE highlights SET ownerName = :to, isSynced = 0 WHERE ownerName = :from")
    suspend fun changeOwner(from: String, to: String)

    @Query("UPDATE OR REPLACE highlights SET bookId = :to, isSynced = 0 WHERE bookId = :from")
    suspend fun changeBook(from: String, to: String)
}
