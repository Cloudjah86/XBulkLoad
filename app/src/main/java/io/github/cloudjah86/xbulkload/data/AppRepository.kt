package io.github.cloudjah86.xbulkload.data

import androidx.room.withTransaction
import io.github.cloudjah86.xbulkload.domain.HandleNormalizer

data class AddHandlesResult(
    val added: List<String>,
    val duplicates: List<String>,
    val invalid: List<String>
)

class AppRepository(
    val database: AppDatabase,
    val settings: SettingsStore,
    val cookieStore: SecureCookieStore
) {
    val accountDao: AccountDao get() = database.accountDao()
    val mediaDao: MediaDao get() = database.mediaDao()
    val batchDao: BatchDao get() = database.batchDao()
    val runDao: RunDao get() = database.runDao()

    suspend fun addHandles(input: String): AddHandlesResult {
        val (valid, invalid) = HandleNormalizer.parseInput(input)
        val added = mutableListOf<String>()
        val duplicates = mutableListOf<String>()
        for (handle in valid) {
            if (accountDao.get(handle) != null) {
                duplicates += handle
                continue
            }
            val rowId = accountDao.insertIgnore(
                AccountEntity(
                    handle = handle,
                    addedAt = System.currentTimeMillis(),
                    selectedForBatch = true,
                    position = accountDao.nextPosition()
                )
            )
            if (rowId == -1L) duplicates += handle else added += handle
        }
        return AddHandlesResult(added, duplicates, invalid)
    }

    suspend fun deleteAccount(handle: String, deleteData: Boolean) {
        val account = accountDao.get(handle) ?: return
        accountDao.delete(account)
        if (deleteData) {
            mediaDao.deleteForAccount(handle)
            mediaDao.deleteSeenTweets(handle)
        }
    }

    suspend fun createBatch(
        handles: List<String>,
        selection: MediaSelection,
        fullRescan: Boolean
    ): Long {
        val normalized = handles.mapNotNull { HandleNormalizer.normalize(it) }.distinct()
        require(normalized.isNotEmpty()) { "Keine Accounts ausgewählt" }
        return database.withTransaction {
            val batchId = batchDao.upsertBatch(
                BatchEntity(
                    startedAt = System.currentTimeMillis(),
                    status = BatchStatus.RUNNING,
                    mediaSelection = selection,
                    fullRescan = fullRescan
                )
            )
            val batchAccounts = normalized.mapIndexed { index, handle ->
                BatchAccountEntity(
                    batchId = batchId,
                    handle = handle,
                    position = index,
                    status = BatchAccountStatus.PENDING
                )
            }
            batchDao.upsertAccounts(batchAccounts)
            batchId
        }
    }

    suspend fun latestAccountStatus(handle: String): AccountEntity? = accountDao.get(handle)
}
