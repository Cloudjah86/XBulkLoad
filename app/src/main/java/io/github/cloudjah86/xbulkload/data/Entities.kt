package io.github.cloudjah86.xbulkload.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MediaKind { PHOTO, VIDEO, GIF }

enum class MediaState { PENDING, IN_PROGRESS, DONE, FAILED, SKIPPED }

enum class MediaSelection {
    IMAGES, VIDEOS, BOTH;

    fun accepts(kind: MediaKind): Boolean = when (this) {
        IMAGES -> kind == MediaKind.PHOTO
        VIDEOS -> kind == MediaKind.VIDEO || kind == MediaKind.GIF
        BOTH -> true
    }

    fun kinds(): List<String> = MediaKind.entries.filter { accepts(it) }.map { it.name }

    fun labelDe(): String = when (this) {
        IMAGES -> "Nur Bilder"
        VIDEOS -> "Nur Videos"
        BOTH -> "Beides"
    }
}

enum class BatchStatus { RUNNING, PAUSED, COMPLETED, CANCELLED, SESSION_EXPIRED }

enum class BatchAccountStatus { PENDING, RUNNING, DONE, FAILED, SKIPPED }

enum class RunStatus { RUNNING, COMPLETED, FAILED, CANCELLED }

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val handle: String,
    val addedAt: Long,
    val selectedForBatch: Boolean = true,
    val position: Int = 0,
    val lastRunAt: Long? = null,
    val lastStatus: String? = null,
    val lastError: String? = null
)

@Entity(
    tableName = "media",
    indices = [
        Index(value = ["accountHandle", "tweetId", "mediaIndex"], unique = true),
        Index(value = ["state"]),
        Index(value = ["accountHandle"])
    ]
)
data class MediaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountHandle: String,
    val tweetId: String,
    val mediaIndex: Int,
    val kind: MediaKind,
    val sourceUrl: String,
    val extension: String,
    val state: MediaState = MediaState.PENDING,
    val savedUri: String? = null,
    val error: String? = null,
    val discoveredAt: Long
)

@Entity(tableName = "seen_tweets", primaryKeys = ["accountHandle", "tweetId"])
data class SeenTweetEntity(
    val accountHandle: String,
    val tweetId: String
)

@Entity(tableName = "batches")
data class BatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val status: BatchStatus = BatchStatus.RUNNING,
    val mediaSelection: MediaSelection = MediaSelection.BOTH,
    val fullRescan: Boolean = false
)

@Entity(
    tableName = "batch_accounts",
    primaryKeys = ["batchId", "handle"],
    indices = [Index(value = ["batchId"])]
)
data class BatchAccountEntity(
    val batchId: Long,
    val handle: String,
    val position: Int,
    val status: BatchAccountStatus = BatchAccountStatus.PENDING,
    val error: String? = null
)

@Entity(tableName = "runs")
data class RunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: Long? = null,
    val accountHandle: String,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val status: RunStatus = RunStatus.RUNNING,
    val discovered: Int = 0,
    val downloaded: Int = 0,
    val failed: Int = 0,
    val fullRescan: Boolean = false,
    val mediaSelection: MediaSelection = MediaSelection.BOTH
)
