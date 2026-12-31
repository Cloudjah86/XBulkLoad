package io.github.cloudjah86.xbulkload.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.cloudjah86.xbulkload.XBulkLoadApp
import io.github.cloudjah86.xbulkload.data.MediaSelection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BatchOptionsUiState(
    val accounts: List<String> = emptyList(),
    val selection: MediaSelection = MediaSelection.BOTH,
    val fullRescan: Boolean = false,
    val wifiOnly: Boolean = false,
    val folderUri: String? = null,
    val folderName: String? = null,
    val starting: Boolean = false,
    val error: String? = null,
    val startedBatchId: Long? = null
)

class BatchOptionsViewModel(
    private val app: XBulkLoadApp,
    private val singleHandle: String?
) : ViewModel() {
    private val repo = app.repository
    private val _state = MutableStateFlow(
        BatchOptionsUiState(
            wifiOnly = app.settings.wifiOnly.value,
            folderUri = app.settings.folderUri.value,
            folderName = app.settings.folderName.value
        )
    )
    val state: StateFlow<BatchOptionsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val handles = if (singleHandle != null) {
                listOf(singleHandle)
            } else {
                repo.accountDao.getSelected().map { it.handle }
            }
            _state.update { it.copy(accounts = handles) }
        }
    }

    fun setSelection(selection: MediaSelection) {
        _state.update { it.copy(selection = selection) }
    }

    fun setFullRescan(value: Boolean) {
        _state.update { it.copy(fullRescan = value) }
    }

    fun setWifiOnly(value: Boolean) {
        app.settings.setWifiOnly(value)
        _state.update { it.copy(wifiOnly = value) }
    }

    fun setFolder(uri: String, name: String) {
        app.settings.setFolder(uri, name)
        _state.update { it.copy(folderUri = uri, folderName = name, error = null) }
    }

    fun startBatch() {
        val current = _state.value
        if (current.accounts.isEmpty()) {
            _state.update { it.copy(error = "Keine Accounts ausgewählt.") }
            return
        }
        if (current.folderUri.isNullOrBlank()) {
            _state.update { it.copy(error = "Bitte zuerst einen Zielordner auswählen.") }
            return
        }
        if (current.starting) return
        _state.update { it.copy(starting = true, error = null) }
        viewModelScope.launch {
            runCatching {
                repo.createBatch(current.accounts, current.selection, current.fullRescan)
            }.onSuccess { batchId ->
                _state.update { it.copy(starting = false, startedBatchId = batchId) }
            }.onFailure { error ->
                _state.update { it.copy(starting = false, error = error.message ?: "Batch konnte nicht gestartet werden") }
            }
        }
    }

    companion object {
        fun factory(app: XBulkLoadApp, singleHandle: String?): ViewModelProvider.Factory = viewModelFactory {
            initializer { BatchOptionsViewModel(app, singleHandle) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchOptionsScreen(
    singleHandle: String?,
    onBack: () -> Unit,
    onBatchStarted: (Long) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as XBulkLoadApp
    val vm: BatchOptionsViewModel = viewModel(
        key = "batch-options-${singleHandle ?: "selected"}",
        factory = BatchOptionsViewModel.factory(app, singleHandle)
    )
    val state by vm.state.collectAsState()

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val name = runCatching { DocumentFile.fromTreeUri(context, uri)?.name }.getOrNull()
                ?: uri.lastPathSegment
                ?: "Zielordner"
            vm.setFolder(uri.toString(), name)
        }
    }

    LaunchedEffect(state.startedBatchId) {
        state.startedBatchId?.let { onBatchStarted(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Batch-Optionen") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Zurück")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InfoCard(title = "Accounts (${state.accounts.size})") {
                Text(
                    text = if (state.accounts.isEmpty()) "Keine Accounts ausgewählt."
                    else state.accounts.joinToString(", ") { "@$it" },
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            InfoCard(title = "Medienauswahl") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val options = MediaSelection.entries
                    options.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = state.selection == option,
                            onClick = { vm.setSelection(option) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(option.labelDe(), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Text(
                    "GIFs zählen zu Videos. Nicht gewählte Medien bleiben gespeichert und können später " +
                        "mit anderer Auswahl nachgeladen werden.",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            InfoCard(title = "Zielordner") {
                Text(
                    text = state.folderName?.let { "Ausgewählt: $it" } ?: "Kein Ordner ausgewählt",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(onClick = { folderPicker.launch(null) }) {
                    Text(if (state.folderName == null) "Ordner auswählen" else "Ordner ändern")
                }
                Text(
                    "Pro Account wird ein Unterordner angelegt. Downloads werden im Hintergrund fortgesetzt.",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            InfoCard(title = "Optionen") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Nur WLAN", modifier = Modifier.weight(1f))
                    Switch(checked = state.wifiOnly, onCheckedChange = { vm.setWifiOnly(it) })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Alles neu suchen")
                        Text(
                            "Ignoriert bekannte Tweets und lädt bekannte Medien erneut in die Prüfung.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(checked = state.fullRescan, onCheckedChange = { vm.setFullRescan(it) })
                }
            }

            Text(
                "Hinweis: Der Zugriff erfolgt über die X-Web-Session und kann gegen X-ToS verstoßen. " +
                    "Lade nur eigene Inhalte oder Inhalte, für die du eine Erlaubnis hast. " +
                    "Beachte das Urheberrecht.",
                style = MaterialTheme.typography.bodySmall
            )

            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Button(
                onClick = { vm.startBatch() },
                enabled = !state.starting && state.accounts.isNotEmpty() && !state.folderUri.isNullOrBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.starting) "Startet …" else "Batch starten")
            }
        }
    }
}
