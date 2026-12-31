package io.github.cloudjah86.xbulkload.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cloudjah86.xbulkload.XBulkLoadApp

@Composable
fun HistoryScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as XBulkLoadApp
    val runs by app.repository.runDao.observeRecent().collectAsStateWithLifecycle(initialValue = emptyList())

    Scaffold(
        topBar = { TopAppBar(title = { Text("Verlauf") }) }
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (runs.isEmpty()) {
                Text("Noch keine Läufe.", style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(runs, key = { it.id }) { run ->
                        InfoCard(title = "@${run.accountHandle} · ${run.mediaSelection.labelDe()}") {
                            LabeledValue("Gestartet", formatTime(run.startedAt))
                            LabeledValue("Beendet", formatTime(run.finishedAt))
                            LabeledValue("Status", runStatusLabel(run.status))
                            LabeledValue("Gefunden", run.discovered.toString())
                            LabeledValue("Heruntergeladen", run.downloaded.toString())
                            LabeledValue("Fehlgeschlagen", run.failed.toString())
                            if (run.fullRescan) Text("Vollständiger Neuscan", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
