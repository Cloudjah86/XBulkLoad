package io.github.cloudjah86.xbulkload.download

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import io.github.cloudjah86.xbulkload.XBulkLoadApp
import io.github.cloudjah86.xbulkload.data.MediaEntity
import io.github.cloudjah86.xbulkload.data.MediaSelection
import io.github.cloudjah86.xbulkload.domain.MediaNaming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val app: XBulkLoadApp get() = applicationContext as XBulkLoadApp

    override suspend fun doWork(): Result {
        val selection = runCatching {
            MediaSelection.valueOf(inputData.getString(DownloadScheduler.KEY_SELECTION) ?: MediaSelection.BOTH.name)
        }.getOrDefault(MediaSelection.BOTH)
        val mediaDao = app.repository.mediaDao
        mediaDao.resetInProgress()
        val kinds = selection.kinds()

        val folderUri = app.settings.folderUri.value
        val tree = folderUri?.let { runCatching { DocumentFile.fromTreeUri(app, Uri.parse(it)) }.getOrNull() }
        if (tree == null || !tree.exists() || !tree.canWrite()) {
            mediaDao.markPendingFailed(kinds, "Zielordner nicht verfügbar – bitte Ordner erneut auswählen")
            return Result.failure()
        }

        setForeground(createForegroundInfo(0, mediaDao.pendingCount(kinds)))

        while (!isStopped) {
            val items = mediaDao.nextPending(kinds, 12)
            if (items.isEmpty()) break
            val semaphore = Semaphore(3)
            coroutineScope {
                items.map { media ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit { processMedia(media, tree, selection) }
                    }
                }.awaitAll()
            }
            val remaining = mediaDao.pendingCount(kinds)
            setForeground(createForegroundInfo(0, remaining))
        }
        return Result.success()
    }

    private suspend fun processMedia(media: MediaEntity, tree: DocumentFile, selection: MediaSelection) {
        if (!selection.accepts(media.kind)) return
        val mediaDao = app.repository.mediaDao
        mediaDao.markInProgress(media.id)
        val accountDir = getOrCreateAccountDir(tree, media.accountHandle)
        if (accountDir == null) {
            mediaDao.markFailed(media.id, "Zielordner nicht verfügbar")
            return
        }
        val fileName = MediaNaming.fileName(media.tweetId, media.mediaIndex, media.extension)
        val existing = accountDir.findFile(fileName)
        if (existing != null && existing.isFile) {
            mediaDao.markDone(media.id, existing.uri.toString())
            return
        }
        val mime = mimeFor(media.extension)
        var lastError: String? = null
        var attempt = 0
        while (attempt < MAX_ATTEMPTS) {
            if (isStopped) {
                mediaDao.markFailed(media.id, "Abgebrochen")
                return
            }
            attempt++
            try {
                val savedUri = downloadToSaf(media, accountDir, fileName, mime)
                mediaDao.markDone(media.id, savedUri)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Http429Exception) {
                lastError = "Rate-Limit (429)"
                delay(e.retryAfterMillis.coerceIn(1000L, 120_000L))
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                if (attempt < MAX_ATTEMPTS) delay(1000L * attempt)
            }
        }
        mediaDao.markFailed(media.id, lastError ?: "Unbekannter Fehler")
    }

    private suspend fun downloadToSaf(
        media: MediaEntity,
        accountDir: DocumentFile,
        fileName: String,
        mime: String
    ): String {
        var response = executeRequest(media, withCookies = false)
        if (response.code == 403) {
            response.close()
            response = executeRequest(media, withCookies = true)
        }
        response.use { resp ->
            if (resp.code == 429) {
                val seconds = resp.header("Retry-After")?.trim()?.toLongOrNull() ?: 30L
                throw Http429Exception(seconds * 1000L)
            }
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val temp = accountDir.createFile(mime, "$fileName.part")
                ?: throw IOException("Temporäre Datei konnte nicht erstellt werden")
            try {
                val body = resp.body ?: throw IOException("Leere Antwort")
                val output = app.contentResolver.openOutputStream(temp.uri, "wt")
                    ?: throw IOException("Schreiben in den Zielordner nicht möglich")
                output.use { out ->
                    body.byteStream().use { input -> input.copyTo(out) }
                }
            } catch (e: Exception) {
                temp.delete()
                throw e
            }
            return finalizeFile(accountDir, temp, fileName, mime)
        }
    }

    private fun executeRequest(media: MediaEntity, withCookies: Boolean): Response {
        val builder = Request.Builder()
            .url(media.sourceUrl)
            .header("User-Agent", BROWSER_UA)
            .header("Referer", "https://x.com/")
        if (withCookies) {
            app.cookieStore.load()?.let { session ->
                builder.header("Cookie", "auth_token=${session.authToken}; ct0=${session.ct0}")
            }
        }
        return client().newCall(builder.build()).execute()
    }

    private fun client(): OkHttpClient = app.httpClient

    private fun finalizeFile(accountDir: DocumentFile, temp: DocumentFile, fileName: String, mime: String): String {
        val renamed = runCatching { temp.renameTo(fileName) }.getOrDefault(false)
        if (renamed) {
            accountDir.findFile(fileName)?.let { return it.uri.toString() }
        }
        val finalDoc = accountDir.createFile(mime, fileName)
        if (finalDoc == null) {
            temp.delete()
            throw IOException("Datei konnte nicht erstellt werden")
        }
        val resolver = app.contentResolver
        val input = resolver.openInputStream(temp.uri) ?: run {
            temp.delete()
            finalDoc.delete()
            throw IOException("Temporäre Datei nicht lesbar")
        }
        input.use { source ->
            val output = resolver.openOutputStream(finalDoc.uri, "wt") ?: run {
                temp.delete()
                finalDoc.delete()
                throw IOException("Schreiben nicht möglich")
            }
            output.use { target -> source.copyTo(target) }
        }
        temp.delete()
        return finalDoc.uri.toString()
    }

    private fun getOrCreateAccountDir(tree: DocumentFile, handle: String): DocumentFile? {
        val existing = tree.findFile(handle)
        if (existing != null) return if (existing.isDirectory) existing else null
        return runCatching { tree.createDirectory(handle) }.getOrNull()
    }

    private fun mimeFor(extension: String): String = when (extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        else -> "application/octet-stream"
    }

    private fun createForegroundInfo(progress: Int, total: Int): ForegroundInfo {
        val notification: Notification = NotificationCompat.Builder(app, XBulkLoadApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("XBulkLoad lädt herunter")
            .setContentText(if (total > 0) "Noch $total Medien in der Warteschlange" else "Warteschlange wird geprüft")
            .setProgress(total, progress, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private class Http429Exception(val retryAfterMillis: Long) : Exception()

    companion object {
        private const val NOTIFICATION_ID = 4101
        private const val MAX_ATTEMPTS = 3
        private const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
