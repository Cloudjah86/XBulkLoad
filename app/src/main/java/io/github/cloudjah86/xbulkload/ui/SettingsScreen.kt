package io.github.cloudjah86.xbulkload.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.cloudjah86.xbulkload.XBulkLoadApp

@Composable
fun SettingsScreen(onOpenLogin: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as XBulkLoadApp
    val wifiOnly by app.settings.wifiOnly.collectAsState()
    val folderName by app.settings.folderName.collectAsState()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Einstellungen") }) }
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InfoCard(title = "Zielordner") {
                Text(folderName ?: "Kein Ordner ausgewählt", style = MaterialTheme.typography.bodyMedium)
            }
            InfoCard(title = "Downloads") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Nur WLAN")
                    Switch(
                        checked = wifiOnly,
                        onCheckedChange = { app.settings.setWifiOnly(it) }
                    )
                }
            }
            InfoCard(title = "Session") {
                Text(
                    "Status: ${if (app.cookieStore.hasSession()) "Angemeldet" else "Nicht angemeldet"}",
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(onClick = onOpenLogin) { Text("Anmelden / Abmelden") }
            }
            InfoCard(title = "Über XBulkLoad") {
                Text(
                    "XBulkLoad nutzt die X-Web-Session, keine offizielle X-API. " +
                        "Lade nur eigene Inhalte oder Inhalte mit Erlaubnis. " +
                        "Beachte Urheberrecht und X-ToS. " +
                        "Sensible Inhalte müssen in den X-Einstellungen aktiviert werden " +
                        "und werden manuell im Fenster bestätigt.",
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://x.com/settings/privacy_and_safety"))
                    context.startActivity(intent)
                }) { Text("X-Einstellungen öffnen") }
            }
        }
    }
}
