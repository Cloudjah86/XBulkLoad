package io.github.cloudjah86.xbulkload.ui

import android.annotation.SuppressLint
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.cloudjah86.xbulkload.collector.CollectorScripts
import io.github.cloudjah86.xbulkload.collector.CollectorUiState
import io.github.cloudjah86.xbulkload.collector.CollectorViewModel
import io.github.cloudjah86.xbulkload.collector.CollectorViewModel.factory
import io.github.cloudjah86.xbulkload.data.BatchAccountStatus

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectorScreen(
    batchId: Long,
    onClose: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenDownloads: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as io.github.cloudjah86.xbulkload.XBulkLoadApp
    val vm: CollectorViewModel = viewModel(
        key = "collector-$batchId",
        factory = factory(app, batchId)
    )
    val state by vm.uiState.collectAsStateWithLifecycle()

    val activity = context.findActivity()
    var webView by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> vm.onAppForegrounded()
                Lifecycle.Event.ON_STOP -> vm.onAppBackgrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.currentHandle?.let { "Sammeln: @$it" } ?: "Sammeln") },
                navigationIcon = {
                    IconButton(onClick = {
                        if (!state.finished) vm.pauseBatch()
                        onClose()
                    }) {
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
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InfoCard(title = "Fortschritt") {
                Text(
                    "Account ${if (state.accounts.isEmpty()) 0 else state.currentIndex + 1} von ${state.accounts.size}: " +
                        (state.currentHandle?.let { "@$it" } ?: "–"),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (state.accounts.size > 0) {
                    LinearProgressIndicator(
                        progress = (state.currentIndex + 1).toFloat() / state.accounts.size.coerceAtLeast(1),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    "Seite ${state.pageCount} · ${state.mediaFound} neue Medien",
                    style = MaterialTheme.typography.bodySmall
                )
                if (state.waitingForConfirmation) {
                    Text(
                        state.waitingMessage ?: "Warten auf Bestätigung",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                state.message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.databaseEnabled = true
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                    addJavascriptInterface(
                                        object {
                                            @android.webkit.JavascriptInterface
                                            fun onUserMedia(json: String) {
                                                vm.onUserMediaRaw(json)
                                            }
                                        },
                                        "XBulkBridge"
                                    )
                                    webViewClient = object : android.webkit.WebViewClient() {
                                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                            vm.onPageStarted(url)
                                            super.onPageStarted(view, url, favicon)
                                        }
                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            vm.onPageFinished(url)
                                            super.onPageFinished(view, url)
                                        }
                                    }
                                    webChromeClient = android.webkit.WebChromeClient()
                                    vm.attachWebView(this)
                                    webView = this
                                    webViewCompatAddDocumentStartJavaScript(this)
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                items(state.accounts, key = { it.handle }) { account ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("@${account.handle}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            batchAccountStatusLabel(account.status),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.canContinueScrolling) {
                    OutlinedButton(
                        onClick = { vm.continueScrolling() },
                        modifier = Modifier.weight(1f)
                    ) { Text("Weiter scrollen") }
                }
                if (state.waitingForConfirmation) {
                    Button(
                        onClick = { vm.reloadCurrentAccount() },
                        modifier = Modifier.weight(1f)
                    ) { Text("Erneut versuchen") }
                }
                if (!state.finished) {
                    OutlinedButton(
                        onClick = { vm.cancelBatch() },
                        modifier = Modifier.weight(1f)
                    ) { Text("Abbrechen") }
                } else {
                    OutlinedButton(
                        onClick = {
                            if (state.sessionExpired) onOpenLogin()
                            else onOpenDownloads()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.sessionExpired) "Erneut anmelden" else "Downloads")
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.let { vm.detachWebView() }
            webView = null
        }
    }
}

private fun webViewCompatAddDocumentStartJavaScript(view: WebView) {
    runCatching {
        androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
            view,
            CollectorScripts.HOOK_SCRIPT,
            setOf("*")
        )
    }
}

@Suppress("UNUSED_PARAMETER")
private fun CollectorUiState.use() = this
