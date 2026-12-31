package io.github.cloudjah86.xbulkload.ui

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Message
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

private const val LOGIN_START_URL = "https://x.com/i/flow/login"
private const val LOG_TAG = "XLoginWebView"

data class LoginUiState(
    val loggedIn: Boolean = false,
    val userId: String? = null,
    val message: String? = null,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val errorMessage: String? = null,
    val currentUrl: String? = null,
    val pageTitle: String? = null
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
                message = "Session gespeichert.",
                isLoading = false,
                progress = 100,
                errorMessage = null
            )
        }
    }

    fun onPageStarted(url: String?) {
        _state.update {
            it.copy(
                isLoading = true,
                progress = 0,
                errorMessage = null,
                currentUrl = url
            )
        }
    }

    fun onPageFinished(url: String?, title: String?) {
        _state.update {
            it.copy(
                isLoading = false,
                progress = 100,
                currentUrl = url,
                pageTitle = title?.takeIf { value -> value.isNotBlank() } ?: it.pageTitle
            )
        }
    }

    fun onProgressChanged(progress: Int) {
        _state.update {
            it.copy(progress = progress, isLoading = progress < 100)
        }
    }

    fun onPageError(errorCode: Int, description: String, url: String?) {
        _state.update {
            it.copy(
                isLoading = false,
                errorMessage = "Fehler $errorCode: $description",
                currentUrl = url ?: it.currentUrl
            )
        }
    }

    fun onHttpError(statusCode: Int, url: String?) {
        _state.update {
            it.copy(
                isLoading = false,
                errorMessage = "HTTP-Fehler $statusCode",
                currentUrl = url ?: it.currentUrl
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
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

    var webView by remember { mutableStateOf<WebView?>(null) }
    var popupWebView by remember { mutableStateOf<WebView?>(null) }
    var popupHint by remember { mutableStateOf<String?>(null) }

    fun closePopup() {
        popupWebView = null
    }

    BackHandler(enabled = popupWebView != null) {
        closePopup()
    }

    LaunchedEffect(state.loggedIn) {
        while (isActive && !state.loggedIn) {
            delay(1500)
            vm.checkWebViewSession()
        }
    }

    LaunchedEffect(state.loggedIn, popupWebView) {
        if (state.loggedIn && popupWebView != null) {
            closePopup()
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
                if (state.isLoading) {
                    LinearProgressIndicator(
                        progress = (state.progress.coerceIn(0, 100) / 100f),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                state.errorMessage?.let { error ->
                    InfoCard(title = "Ladefehler") {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        state.currentUrl?.let {
                            Text("URL: $it", style = MaterialTheme.typography.bodySmall)
                        }
                        state.pageTitle?.let {
                            Text("Titel: $it", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            "Falls die Seite leer bleibt, aktualisiere Android System WebView bzw. Chrome " +
                                "über den Play Store und lade erneut.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(onClick = {
                            vm.clearError()
                            webView?.reload()
                        }) { Text("Erneut laden") }
                    }
                }
                popupHint?.let { hint ->
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AndroidView(
                        factory = { ctx ->
                            val debuggable =
                                (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                            WebView(ctx).apply {
                                configureXWebView(
                                    multiWindow = true,
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(
                                            view: WebView?,
                                            url: String?,
                                            favicon: Bitmap?
                                        ) {
                                            vm.onPageStarted(url)
                                            super.onPageStarted(view, url, favicon)
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            vm.onPageFinished(url, view?.title)
                                            vm.checkWebViewSession()
                                            super.onPageFinished(view, url)
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?
                                        ) {
                                            if (request?.isForMainFrame == true) {
                                                vm.onPageError(
                                                    error?.errorCode ?: 0,
                                                    error?.description?.toString().orEmpty(),
                                                    request.url?.toString()
                                                )
                                            }
                                            super.onReceivedError(view, request, error)
                                        }

                                        override fun onReceivedHttpError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            errorResponse: WebResourceResponse?
                                        ) {
                                            if (request?.isForMainFrame == true &&
                                                (errorResponse?.statusCode ?: 0) >= 400
                                            ) {
                                                vm.onHttpError(
                                                    errorResponse?.statusCode ?: 0,
                                                    request.url?.toString()
                                                )
                                            }
                                            super.onReceivedHttpError(view, request, errorResponse)
                                        }
                                    },
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            vm.onProgressChanged(newProgress)
                                            super.onProgressChanged(view, newProgress)
                                        }

                                        override fun onConsoleMessage(
                                            consoleMessage: ConsoleMessage?
                                        ): Boolean {
                                            if (debuggable) {
                                                Log.d(
                                                    LOG_TAG,
                                                    "${consoleMessage?.messageLevel()}: " +
                                                        "${consoleMessage?.message()} " +
                                                        "(${consoleMessage?.sourceId()}:${consoleMessage?.lineNumber()})"
                                                )
                                            }
                                            return super.onConsoleMessage(consoleMessage)
                                        }

                                        override fun onCreateWindow(
                                            view: WebView?,
                                            isDialog: Boolean,
                                            isUserGesture: Boolean,
                                            resultMsg: Message?
                                        ): Boolean {
                                            val host = view ?: return false
                                            val message = resultMsg ?: return false
                                            val transport =
                                                message.obj as? WebView.WebViewTransport
                                            if (transport == null) {
                                                popupHint = "Popup-Fenster konnte nicht geöffnet werden. " +
                                                    "Nutze bitte Benutzername und Passwort."
                                                return false
                                            }
                                            val popup = WebView(host.context)
                                            popup.configureXWebView(
                                                multiWindow = true,
                                                webViewClient = object : WebViewClient() {
                                                    override fun onPageFinished(
                                                        popupView: WebView?,
                                                        url: String?
                                                    ) {
                                                        vm.onPageFinished(url, popupView?.title)
                                                        vm.checkWebViewSession()
                                                        super.onPageFinished(popupView, url)
                                                    }

                                                    override fun onReceivedError(
                                                        popupView: WebView?,
                                                        request: WebResourceRequest?,
                                                        error: WebResourceError?
                                                    ) {
                                                        if (request?.isForMainFrame == true) {
                                                            vm.onPageError(
                                                                error?.errorCode ?: 0,
                                                                error?.description?.toString().orEmpty(),
                                                                request.url?.toString()
                                                            )
                                                        }
                                                        super.onReceivedError(popupView, request, error)
                                                    }
                                                },
                                                webChromeClient = object : WebChromeClient() {
                                                    override fun onCloseWindow(window: WebView) {
                                                        if (popupWebView === window) {
                                                            closePopup()
                                                        } else {
                                                            window.destroy()
                                                        }
                                                        vm.checkWebViewSession()
                                                        super.onCloseWindow(window)
                                                    }

                                                    override fun onConsoleMessage(
                                                        consoleMessage: ConsoleMessage?
                                                    ): Boolean {
                                                        if (host.isDebuggableApp()) {
                                                            Log.d(
                                                                LOG_TAG,
                                                                "Popup: ${consoleMessage?.messageLevel()}: " +
                                                                    "${consoleMessage?.message()}"
                                                            )
                                                        }
                                                        return super.onConsoleMessage(consoleMessage)
                                                    }
                                                }
                                            )
                                            transport.webView = popup
                                            message.sendToTarget()
                                            popupWebView = popup
                                            popupHint = null
                                            return true
                                        }

                                        override fun onCloseWindow(window: WebView) {
                                            if (popupWebView === window) {
                                                closePopup()
                                            } else {
                                                window.destroy()
                                            }
                                            vm.checkWebViewSession()
                                            super.onCloseWindow(window)
                                        }
                                    }
                                )
                                webView = this
                                loadUrl(LOGIN_START_URL)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                state.currentUrl?.let { currentUrl ->
                    Text(
                        text = "Seite: ${state.pageTitle?.takeIf { it.isNotBlank() } ?: "–"} · $currentUrl",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2
                    )
                }
                state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.checkWebViewSession() }) { Text("Cookies prüfen") }
                    OutlinedButton(onClick = {
                        vm.clearError()
                        webView?.reload()
                    }) { Text("Erneut laden") }
                }
            }
        }
    }

    popupWebView?.let { popup ->
        Dialog(
            onDismissRequest = { closePopup() },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("X-Anmeldung", style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = { closePopup() }) { Text("Schließen") }
                    }
                    AndroidView(
                        factory = { popup },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onRelease = { it.destroy() }
                    )
                }
            }
        }
    }
}
