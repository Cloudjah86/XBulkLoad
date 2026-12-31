package io.github.cloudjah86.xbulkload.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.cloudjah86.xbulkload.XBulkLoadApp
import io.github.cloudjah86.xbulkload.data.AccountEntity
import io.github.cloudjah86.xbulkload.data.BatchEntity
import io.github.cloudjah86.xbulkload.data.BatchStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AccountsUiState(
    val accounts: List<AccountEntity> = emptyList(),
    val selectedCount: Int = 0,
    val activeBatch: BatchEntity? = null,
    val feedback: String? = null
)

class AccountsViewModel(private val app: XBulkLoadApp) : ViewModel() {
    private val repo = app.repository
    private val feedback = MutableStateFlow<String?>(null)

    val state: StateFlow<AccountsUiState> = combine(
        repo.accountDao.observeAll(),
        repo.batchDao.observeBatches(),
        feedback
    ) { accounts, batches, message ->
        AccountsUiState(
            accounts = accounts,
            selectedCount = accounts.count { it.selectedForBatch },
            activeBatch = batches.firstOrNull {
                it.status == BatchStatus.RUNNING || it.status == BatchStatus.PAUSED
            },
            feedback = message
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountsUiState())

    fun addHandles(input: String) {
        viewModelScope.launch {
            val result = repo.addHandles(input)
            val parts = mutableListOf<String>()
            if (result.added.isNotEmpty()) parts += "${result.added.size} hinzugefügt"
            if (result.duplicates.isNotEmpty()) parts += "${result.duplicates.size} bereits vorhanden"
            if (result.invalid.isNotEmpty()) parts += "Ungültig: ${result.invalid.joinToString(", ")}"
            feedback.value = if (parts.isEmpty()) "Keine Handles erkannt." else parts.joinToString(" · ")
        }
    }

    fun toggle(account: AccountEntity, selected: Boolean) {
        viewModelScope.launch {
            repo.accountDao.upsert(account.copy(selectedForBatch = selected))
        }
    }

    fun setAll(selected: Boolean) {
        viewModelScope.launch { repo.accountDao.setAllSelected(selected) }
    }

    fun deleteAccount(handle: String, deleteData: Boolean) {
        viewModelScope.launch {
            repo.deleteAccount(handle, deleteData)
            feedback.value = if (deleteData) "@$handle und zugehörige Daten gelöscht."
            else "@$handle entfernt."
        }
    }

    fun clearFeedback() {
        feedback.value = null
    }

    companion object {
        fun factory(app: XBulkLoadApp): ViewModelProvider.Factory = viewModelFactory {
            initializer { AccountsViewModel(app) }
        }
    }
}

private fun accountStatusLabel(raw: String?): String {
    if (raw == null) return "Noch nicht gelaufen"
    return runCatching {
        batchAccountStatusLabel(io.github.cloudjah86.xbulkload.data.BatchAccountStatus.valueOf(raw))
    }.getOrDefault(raw)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    onOpenLogin: () -> Unit,
    onStartBatchOptions: (String?) -> Unit,
    onResumeBatch: (Long) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as XBulkLoadApp
    val vm: AccountsViewModel = viewModel(factory = AccountsViewModel.factory(app))
    val state by vm.state.collectAsStateWithLifecycle()

    var showAddDialog by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<AccountEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("XBulkLoad") },
                actions = {
                    IconButton(onClick = onOpenLogin) {
                        Icon(Icons.Default.AccountCircle, contentDescription = "X-Login")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Handles hinzufügen")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            state.feedback?.let { message ->
                Card(modifier = Modifier.padding(vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { vm.clearFeedback() }) { Text("OK") }
                    }
                }
            }

            state.activeBatch?.let { batch ->
                Card(modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Unterbrochener Batch", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Gestartet ${formatTime(batch.startedAt)} · ${batch.mediaSelection.labelDe()}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(onClick = { onResumeBatch(batch.id) }) { Text("Fortsetzen") }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Accounts (${state.selectedCount}/${state.accounts.size} ausgewählt)",
                    style = MaterialTheme.typography.titleMedium
                )
                Row {
                    TextButton(onClick = { vm.setAll(true) }) { Text("Alle") }
                    TextButton(onClick = { vm.setAll(false) }) { Text("Keine") }
                }
            }

            if (state.accounts.isEmpty()) {
                Text(
                    "Noch keine Accounts. Füge Handles über den Plus-Button hinzu.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.accounts, key = { it.handle }) { account ->
                        AccountRow(
                            account = account,
                            onToggle = { vm.toggle(account, it) },
                            onStart = { onStartBatchOptions(account.handle) },
                            onDelete = { deleteTarget = account }
                        )
                    }
                }
            }

            Button(
                onClick = { onStartBatchOptions(null) },
                enabled = state.selectedCount > 0,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
            ) {
                Text("Batch starten (${state.selectedCount} ausgewählt)")
            }
        }
    }

    if (showAddDialog) {
        AddHandlesDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { input ->
                vm.addHandles(input)
                showAddDialog = false
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Account löschen?") },
            text = {
                Text("Soll @${target.handle} inklusive gespeicherter Medien- und Verlaufsdaten gelöscht werden?")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteAccount(target.handle, deleteData = true)
                    deleteTarget = null
                }) { Text("Mit Daten löschen") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        vm.deleteAccount(target.handle, deleteData = false)
                        deleteTarget = null
                    }) { Text("Nur Account") }
                    TextButton(onClick = { deleteTarget = null }) { Text("Abbrechen") }
                }
            }
        )
    }
}

@Composable
private fun AccountRow(
    account: AccountEntity,
    onToggle: (Boolean) -> Unit,
    onStart: () -> Unit,
    onDelete: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = account.selectedForBatch, onCheckedChange = onToggle)
            Column(modifier = Modifier.weight(1f)) {
                Text("@${account.handle}", fontWeight = FontWeight.SemiBold)
                Text(
                    text = accountStatusLabel(account.lastStatus) + " · " + formatTime(account.lastRunAt),
                    style = MaterialTheme.typography.bodySmall
                )
                account.lastError?.takeIf { it.isNotBlank() }?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            IconButton(onClick = onStart) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Einzelstart")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Löschen")
            }
        }
    }
}

@Composable
private fun AddHandlesDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Handles hinzufügen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Ein Handle pro Zeile oder durch Komma/Leerzeichen getrennt. " +
                        "@name und URLs wie https://x.com/name werden akzeptiert.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Handles") },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(input) },
                enabled = input.isNotBlank()
            ) { Text("Hinzufügen") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Abbrechen") }
        }
    )
}
