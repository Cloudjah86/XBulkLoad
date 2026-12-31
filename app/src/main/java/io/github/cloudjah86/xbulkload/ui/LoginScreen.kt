package io.github.cloudjah86.xbulkload.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.cloudjah86.xbulkload.XBulkLoadApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.URLDecoder

data class LoginUiState(
    val loggedIn: Boolean = false,
    val userId: String? = null,
    val message: String? = null
)

class LoginViewModel(private val app: XBulkLoadApp) : ViewModel() {
    private val _state = MutableStateFlow(
        LoginUiState(
            loggedIn = app.cookieStore.hasSession(),
            userId = readUserIdFromCookieManager()
        )
    )
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    fun checkWebViewSession() {
        val header = CookieManager.getInstance().getCookie("https://x.com") ?: return
        val cookies = parseCookieHeader(header)
        val authToken = cookies["auth_token"] ?: return
        val ct0 = cookies["ct0"] ?: return
        if (authToken.isBlank() || ct0.isBlank()) return
        app.cookieStore.save(authToken, ct0)
        _state.update {
            it.copy(
                loggedIn = true,
                userId = extractUserId(cookies["twid"]) ?: it.userId,
                message = "Session gespeichert."
            )
        }
    }

    fun logout() {
        viewModelScope.launch {
            val manager = CookieManager.getInstance()
            manager.removeAllCookies(null)
            manager.flush()
            WebStorage.getInstance().deleteAllData()
            app.cookieStore.clear()
            _state.update { LoginUiState(loggedIn = false, userId = null, message = "Abgemeldet.") }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    companion object {
        private val LOGIN_URLS = listOf(
            "https://x.com/login",
            "https://x.com/i/flow/login",
            "https://twitter.com/login"
        )

        fun factory(app: XBulkLoadApp): ViewModelProvider.Factory = viewModelFactory {
            initializer { LoginViewModel(app) }
        }

        fun parseCookieHeader(header: String): Map<String, String> {
            return header.split(';').mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) null
                else part.substring(0, index).trim() to part.substring(index + 1).trim()
            }.toMap()
        }

        private fun extractUserId(twid: String?): String? {
            if (twid == null) return null
            val decoded = runCatching { URLDecoder.decode(twid, "UTF-8") }.getOrDefault(twid)
            return Regex("u=(\\d+)").find(decoded)?.groupValues?.getOrNull(1)
        }

        private fun readUserIdFromCookieManager(): String? {
            val header = CookieManager.getInstance().getCookie("https://x.com") ?: return null
            return extractUserId(parseCookieHeader(header)["twid"])
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as XBulkLoadApp
    val vm: LoginViewModel = viewModel(factory = LoginViewModel.factory(app))
    val state by vm.state.collectAsState()

    LaunchedEffect(state.loggedIn) {
        while (isActive && !state.loggedIn) {
            delay(1500)
            vm.checkWebViewSession()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("X-Login") },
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
                .padding(16.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.loggedIn) {
                InfoCard(title = "Bei X angemeldet") {
                    Text(
                        text = state.userId?.let { "Angemeldet als Benutzer-ID $it" }
                            ?: "Session gespeichert und verschlüsselt auf diesem Gerät abgelegt.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Die angemeldete Session wird nur für den Zugriff auf die Medientimelines " +
                            "der von dir gewählten Accounts verwendet.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.logout() }) { Text("Abmelden") }
                    Button(onClick = onBack) { Text("Fertig") }
                }
                state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            } else {
                InfoCard(title = "Anmeldung bei X") {
                    Text(
                        "Melde dich hier mit deinem X-Benutzernamen und Passwort an. " +
                            "Die Session wird verschlüsselt gespeichert. " +
                            "Google-/Apple-Anmeldung funktioniert in eingebetteten WebViews oft nicht – " +
                            "nutze bitte Benutzername und Passwort.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Hinweis: Die App nutzt die X-Web-Session und keine offizielle X-API. " +
                            "Nutze sie nur für eigene Inhalte oder Inhalte, für die du eine Erlaubnis hast.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = true
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        vm.checkWebViewSession()
                                    }
                                }
                                loadUrl("https://x.com/login")
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.checkWebViewSession() }) { Text("Cookies prüfen") }
                }
            }
        }
    }
}
