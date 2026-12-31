package io.github.cloudjah86.xbulkload.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Card
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.cloudjah86.xbulkload.XBulkLoadApp
import io.github.cloudjah86.xbulkload.data.MediaEntity
import io.github.cloudjah86.xbulkload.data.MediaState
import io.github.cloudjah86.xbulkload.download.DownloadScheduler
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as XBulkLoadApp
    val repo = app.repository

    val failed by repo.mediaDao.observeFailed().collectAsStateWithLifecycle(initialValue = emptyList())
    val workInfos by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(DownloadScheduler.UNIQUE_WORK_NAME)
        .collectAsState(initial = emptyList())
    val workInfo = workInfos.firstOrNull()

    val allMedia by repo.mediaDao.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val doneCount = allMedia.count { it.state == MediaState.DONE }
    val pendingCount = allMedia.count { it.state == MediaState.PENDING }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Downloads") }) }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InfoCard(title = "Status") {
                Text("Heruntergeladen: $doneCount", style = MaterialTheme.typography.bodyMedium)
                Text("Ausstehend: $pendingCount", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Fehlgeschlagen: ${failed.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (failed.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                workInfo?.let { info ->
                    val progress = info.progress.getInt("progress", 0)
                    val total = info.progress.getInt("total", 0)
                    if (total > 0) {
                        LinearProgressIndicator(
                            progress = progress.toFloat() / total.coerceAtLeast(1),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text("Worker: ${info.state}", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (failed.isNotEmpty()) {
                Text("Fehlgeschlagene Medien", style = MaterialTheme.typography.titleMedium)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(failed, key = { it.id }) { media ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("@${media.accountHandle} · ${media.tweetId}_${media.mediaIndex}")
                                    media.error?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                IconButton(onClick = {
                                    kotlinx.coroutines.runBlocking { repo.mediaDao.retryFailed(media.id) }
                                    DownloadScheduler.enqueue(
                                        context,
                                        io.github.cloudjah86.xbulkload.data.MediaSelection.BOTH,
                                        app.settings.wifiOnly.value
                                    )
                                }) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Erneut versuchen")
                                }
                            }
                        }
                    }
                }
            } else {
                Text("Keine fehlgeschlagenen Downloads.", style = MaterialTheme.typography.bodyMedium)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        kotlinx.coroutines.runBlocking { repo.mediaDao.retryAllFailed() }
                        DownloadScheduler.enqueue(
                            context,
                            io.github.cloudjah86.xbulkload.data.MediaSelection.BOTH,
                            app.settings.wifiOnly.value
                        )
                    }
                ) { Text("Alle fehlgeschlagenen erneut") }
                OutlinedButton(onClick = { DownloadScheduler.cancel(context) }) {
                    Text("Abbrechen")
                }
            }
        }
    }
}

@Composable
private fun rememberCount(block: () -> Int): Int {
    val state = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            state.value = block()
            kotlinx.coroutines.delay(2000)
        }
    }
    return state.value
}
