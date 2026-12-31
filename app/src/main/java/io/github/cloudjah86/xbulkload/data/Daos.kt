package io.github.cloudjah86.xbulkload.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY position, addedAt")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY position, addedAt")
    suspend fun getAll(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE handle = :handle")
    suspend fun get(handle: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE selectedForBatch = 1 ORDER BY position, addedAt")
    suspend fun getSelected(): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(account: AccountEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Delete
    suspend fun delete(account: AccountEntity)

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MAX(position), 0) + 1 FROM accounts")
    suspend fun nextPosition(): Int

    @Query("UPDATE accounts SET selectedForBatch = :selected")
    suspend fun setAllSelected(selected: Boolean)

    @Query("UPDATE accounts SET lastRunAt = :at, lastStatus = :status, lastError = :error WHERE handle = :handle")
    suspend fun updateLastRun(handle: String, at: Long, status: String, error: String?)
}

@Dao
interface MediaDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<MediaEntity>): List<Long>

    @Query("SELECT * FROM media WHERE accountHandle = :handle")
    suspend fun forAccount(handle: String): List<MediaEntity>

    @Query("SELECT * FROM media WHERE accountHandle = :handle AND tweetId = :tweetId")
    fun observeForTweet(handle: String, tweetId: String): Flow<List<MediaEntity>>

    @Query("SELECT DISTINCT tweetId FROM media WHERE accountHandle = :handle")
    suspend fun knownTweetIds(handle: String): List<String>

    @Query("SELECT * FROM media ORDER BY id")
    fun observeAll(): Flow<List<MediaEntity>>

    @Query("SELECT * FROM media WHERE state = 'FAILED' ORDER BY id DESC")
    fun observeFailed(): Flow<List<MediaEntity>>

    @Query("SELECT COUNT(*) FROM media WHERE accountHandle = :handle AND state = :state")
    suspend fun countByState(handle: String, state: String): Int

    @Query("UPDATE media SET state = 'PENDING', error = NULL WHERE state = 'IN_PROGRESS'")
    suspend fun resetInProgress()

    @Query("UPDATE media SET state = 'PENDING', error = NULL WHERE state = 'FAILED'")
    suspend fun retryAllFailed()

    @Query("UPDATE media SET state = 'PENDING', error = NULL WHERE id = :id AND state = 'FAILED'")
    suspend fun retryFailed(id: Long)

    @Query("SELECT * FROM media WHERE state = 'PENDING' AND kind IN (:kinds) ORDER BY id LIMIT :limit")
    suspend fun nextPending(kinds: List<String>, limit: Int): List<MediaEntity>

    @Query("UPDATE media SET state = 'IN_PROGRESS' WHERE id = :id")
    suspend fun markInProgress(id: Long)

    @Query("UPDATE media SET state = 'DONE', savedUri = :savedUri, error = NULL WHERE id = :id")
    suspend fun markDone(id: Long, savedUri: String)

    @Query("UPDATE media SET state = 'FAILED', error = :error WHERE id = :id")
    suspend fun markFailed(id: Long, error: String)

    @Query("UPDATE media SET state = 'FAILED', error = :error WHERE state = 'PENDING' AND kind IN (:kinds)")
    suspend fun markPendingFailed(kinds: List<String>, error: String)

    @Query("DELETE FROM media WHERE accountHandle = :handle")
    suspend fun deleteForAccount(handle: String)

    @Query("SELECT COUNT(*) FROM media WHERE state = 'PENDING' AND kind IN (:kinds)")
    suspend fun pendingCount(kinds: List<String>): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSeenTweets(items: List<SeenTweetEntity>)

    @Query("SELECT tweetId FROM seen_tweets WHERE accountHandle = :handle")
    suspend fun seenTweetIds(handle: String): List<String>

    @Query("DELETE FROM seen_tweets WHERE accountHandle = :handle")
    suspend fun deleteSeenTweets(handle: String)
}

@Dao
interface BatchDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBatch(batch: BatchEntity): Long

    @Query("SELECT * FROM batches WHERE id = :id")
    suspend fun getBatch(id: Long): BatchEntity?

    @Query("SELECT * FROM batches ORDER BY startedAt DESC")
    fun observeBatches(): Flow<List<BatchEntity>>

    @Query("SELECT * FROM batches WHERE status IN ('RUNNING', 'PAUSED') ORDER BY startedAt DESC LIMIT 1")
    suspend fun activeBatch(): BatchEntity?

    @Query("UPDATE batches SET status = :status, finishedAt = :finishedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: BatchStatus, finishedAt: Long?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccounts(accounts: List<BatchAccountEntity>)

    @Query("SELECT * FROM batch_accounts WHERE batchId = :batchId ORDER BY position")
    suspend fun accountsForBatch(batchId: Long): List<BatchAccountEntity>

    @Query("SELECT * FROM batch_accounts WHERE batchId = :batchId ORDER BY position")
    fun observeAccountsForBatch(batchId: Long): Flow<List<BatchAccountEntity>>

    @Query("UPDATE batch_accounts SET status = :status, error = :error WHERE batchId = :batchId AND handle = :handle")
    suspend fun updateAccountStatus(batchId: Long, handle: String, status: BatchAccountStatus, error: String?)

    @Query("UPDATE batch_accounts SET status = 'PENDING', error = NULL WHERE batchId = :batchId AND status = 'RUNNING'")
    suspend fun resetRunningAccounts(batchId: Long)

    @Query("UPDATE batch_accounts SET status = 'SKIPPED', error = :error WHERE batchId = :batchId AND status = 'PENDING'")
    suspend fun skipPendingAccounts(batchId: Long, error: String)
}

@Dao
interface RunDao {
    @Insert
    suspend fun insert(run: RunEntity): Long

    @Update
    suspend fun update(run: RunEntity)

    @Query("SELECT * FROM runs WHERE id = :id")
    suspend fun get(id: Long): RunEntity?

    @Query("SELECT * FROM runs ORDER BY startedAt DESC LIMIT 200")
    fun observeRecent(): Flow<List<RunEntity>>
}
