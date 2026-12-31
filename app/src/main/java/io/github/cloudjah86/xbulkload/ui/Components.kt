package io.github.cloudjah86.xbulkload.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.cloudjah86.xbulkload.data.BatchAccountStatus
import io.github.cloudjah86.xbulkload.data.RunStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun Context.findActivity(): Activity? {
    var context: Context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

fun formatTime(millis: Long?): String {
    if (millis == null) return "–"
    return dateFormatter.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
}

fun batchAccountStatusLabel(status: BatchAccountStatus): String = when (status) {
    BatchAccountStatus.PENDING -> "Ausstehend"
    BatchAccountStatus.RUNNING -> "Läuft"
    BatchAccountStatus.DONE -> "Fertig"
    BatchAccountStatus.FAILED -> "Fehlgeschlagen"
    BatchAccountStatus.SKIPPED -> "Übersprungen"
}

fun runStatusLabel(status: RunStatus): String = when (status) {
    RunStatus.RUNNING -> "Läuft"
    RunStatus.COMPLETED -> "Fertig"
    RunStatus.FAILED -> "Fehlgeschlagen"
    RunStatus.CANCELLED -> "Abgebrochen"
}

@Composable
fun InfoCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
fun LabeledValue(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun VerticalGap(height: Int = 8) {
    Spacer(modifier = Modifier.height(height.dp))
}
