package io.github.cloudjah86.xbulkload.collector

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.cloudjah86.xbulkload.XBulkLoadApp
import io.github.cloudjah86.xbulkload.data.BatchAccountEntity
import io.github.cloudjah86.xbulkload.data.BatchAccountStatus
import io.github.cloudjah86.xbulkload.data.BatchEntity
import io.github.cloudjah86.xbulkload.data.BatchStatus
import io.github.cloudjah86.xbulkload.data.MediaEntity
import io.github.cloudjah86.xbulkload.data.MediaSelection
import io.github.cloudjah86.xbulkload.data.MediaState
import io.github.cloudjah86.xbulkload.data.RunEntity
import io.github.cloudjah86.xbulkload.data.RunStatus
import io.github.cloudjah86.xbulkload.data.SeenTweetEntity
import io.github.cloudjah86.xbulkload.download.DownloadScheduler
import io.github.cloudjah86.xbulkload.domain.IncrementalStopTracker
import io.github.cloudjah86.xbulkload.parser.ParsedTimelinePage
import io.github.cloudjah86.xbulkload.parser.TimelineParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONTokener

data class CollectorUiState(
    val batchId: Long = 0,
    val loading: Boolean = true,
    val batchStatus: BatchStatus = BatchStatus.RUNNING,
    val mediaSelection: MediaSelection = MediaSelection.BOTH,
    val fullRescan: Boolean = false,
    val accounts: List<BatchAccountEntity> = emptyList(),
    val currentIndex: Int = -1,
    val currentHandle: String? = null,
    val pageCount: Int = 0,
    val mediaFound: Int = 0,
    val waitingForConfirmation: Boolean = false,
    val waitingMessage: String? = null,
    val paused: Boolean = false,
    val sessionExpired: Boolean = false,
    val finished: Boolean = false,
    val canContinueScrolling: Boolean = false,
    val message: String? = null
)

class CollectorViewModel(
    private val app: XBulkLoadApp,
    private val batchId: Long
) : ViewModel() {

    private val repo = app.repository
    private val parser = TimelineParser()

    private val _uiState = MutableStateFlow(CollectorUiState(batchId = batchId))
    val uiState: StateFlow<CollectorUiState> = _uiState.asStateFlow()

    private var batch: BatchEntity? = null
    private var accounts: List<BatchAccountEntity> = emptyList()
    private var current: BatchAccountEntity? = null
    private var webView: WebView? = null
    private var pendingUrl: String? = null
    private var tracker: IncrementalStopTracker? = null
    private var scrollJob: Job? = null
    private var waitJob: Job? = null
    private var currentRunId: Long? = null
    private var runNewMedia = 0
    private var sawResponse = false
    private var waitingForConfirmation = false
    private var paused = false
    private var cancelRequested = false
    private var sessionExpired = false
    private var scrollsSinceProgress = 0
    private var finishing = false

    init {
        viewModelScope.launch { loadBatch() }
    }

    private suspend fun loadBatch() {
        val loaded = repo.batchDao.getBatch(batchId)
        if (loaded == null) {
            _uiState.update { it.copy(loading = false, finished = true, message = "Batch nicht gefunden") }
            return
        }
        batch = loaded
        val resumable = loaded.status == BatchStatus.RUNNING || loaded.status == BatchStatus.PAUSED
        if (resumable) {
            repo.batchDao.resetRunningAccounts(batchId)
            repo.batchDao.updateStatus(batchId, BatchStatus.RUNNING, null)
            batch = loaded.copy(status = BatchStatus.RUNNING)
        }
        accounts = repo.batchDao.accountsForBatch(batchId)
        _uiState.update {
            it.copy(
                loading = false,
                batchStatus = batch?.status ?: loaded.status,
                mediaSelection = loaded.mediaSelection,
                fullRescan = loaded.fullRescan,
                accounts = accounts,
                finished = !resumable
            )
        }
        if (!resumable) return
        ensureCookies()
        if (sessionExpired) return
        startNextAccount()
    }

    private fun ensureCookies() {
        val manager = CookieManager.getInstance()
        manager.setAcceptCookie(true)
        val existing = manager.getCookie("https://x.com") ?: ""
        if (existing.contains("auth_token=") && existing.contains("ct0=")) return
        val session = app.cookieStore.load()
        if (session == null) {
            sessionExpired = true
            viewModelScope.launch { markSessionExpired() }
            return
        }
        manager.setCookie("https://x.com", "auth_token=${session.authToken}; path=/; domain=.x.com; secure")
        manager.setCookie("https://x.com", "ct0=${session.ct0}; path=/; domain=.x.com; secure")
        manager.flush()
    }

    fun attachWebView(view: WebView) {
        webView = view
        val url = pendingUrl
        if (url != null && current != null) {
            pendingUrl = null
            view.loadUrl(url)
        }
    }

    fun detachWebView() {
        webView = null
    }

    private fun startNextAccount() {
        if (sessionExpired) return
        if (cancelRequested) {
            viewModelScope.launch {
                repo.batchDao.skipPendingAccounts(batchId, "Abgebrochen")
                finishBatch(BatchStatus.CANCELLED)
            }
            return
        }
        val next = accounts.firstOrNull { it.status == BatchAccountStatus.PENDING }
        if (next == null) {
            viewModelScope.launch { finishBatch(BatchStatus.COMPLETED) }
            return
        }
        current = next
        finishing = false
        sawResponse = false
        waitingForConfirmation = false
        paused = false
        scrollsSinceProgress = 0
        runNewMedia = 0
        currentRunId = null
        tracker = null
        accounts = accounts.map {
            if (it.handle == next.handle) it.copy(status = BatchAccountStatus.RUNNING, error = null) else it
        }
        val index = accounts.indexOfFirst { it.handle == next.handle }
        _uiState.update {
            it.copy(
                accounts = accounts,
                currentIndex = index,
                currentHandle = next.handle,
                pageCount = 0,
                mediaFound = 0,
                waitingForConfirmation = false,
                waitingMessage = null,
                canContinueScrolling = false,
                message = null
            )
        }
        viewModelScope.launch {
            val handle = next.handle
            repo.batchDao.updateAccountStatus(batchId, handle, BatchAccountStatus.RUNNING, null)
            val runId = repo.runDao.insert(
                RunEntity(
                    batchId = batchId,
                    accountHandle = handle,
                    startedAt = System.currentTimeMillis(),
                    status = RunStatus.RUNNING,
                    fullRescan = batch?.fullRescan ?: false,
                    mediaSelection = batch?.mediaSelection ?: MediaSelection.BOTH
                )
            )
            currentRunId = runId
            val known = repo.mediaDao.seenTweetIds(handle).toSet()
            tracker = IncrementalStopTracker(batch?.fullRescan ?: false, known)
            loadAccount(handle)
        }
    }

    private fun loadAccount(handle: String) {
        scrollJob?.cancel()
        waitJob?.cancel()
        loadUrl("https://x.com/$handle/media")
    }

    private fun loadUrl(url: String) {
        val wv = webView
        if (wv == null) {
            pendingUrl = url
            return
        }
        pendingUrl = null
        wv.stopLoading()
        wv.loadUrl(url)
    }

    fun reloadCurrentAccount() {
        val cur = current ?: return
        sawResponse = false
        waitingForConfirmation = false
        _uiState.update { it.copy(waitingForConfirmation = false, waitingMessage = null) }
        loadAccount(cur.handle)
    }

    fun skipCurrentAccount() {
        if (current == null) return
        viewModelScope.launch {
            finishCurrentAccount(BatchAccountStatus.FAILED, "Keine Timeline-Antworten erkannt")
        }
    }

    fun onPageStarted(url: String?) {
        if (url == null) return
        if (current == null) return
        if (url.contains("/i/flow/login") || url.contains("/login") || url.contains("/account/access")) {
            sessionExpired = true
            viewModelScope.launch { markSessionExpired() }
        }
    }

    fun onPageFinished(url: String?) {
        if (current == null) return
        if (url?.contains("/i/flow/login") == true || url?.contains("/login") == true) {
            sessionExpired = true
            viewModelScope.launch { markSessionExpired() }
            return
        }
        if (sawResponse) return
        waitJob?.cancel()
        waitJob = viewModelScope.launch {
            delay(RESPONSE_TIMEOUT_MS)
            if (current == null || sawResponse || waitingForConfirmation) return@launch
            val wv = webView
            if (wv == null) {
                setWaiting("Warten auf die X-Timeline – bitte im Fenster bestätigen.")
                return@launch
            }
            wv.evaluateJavascript(CollectorScripts.READ_BODY_SCRIPT) { raw ->
                val text = decodeJsString(raw)
                viewModelScope.launch(Dispatchers.Main) { onBodyDiagnostics(text) }
            }
        }
    }

    private fun onBodyDiagnostics(text: String) {
        if (current == null || sawResponse) return
        val lower = text.lowercase()
        when {
            lower.contains("account doesn't exist") ||
                lower.contains("account doesn’t exist") ||
                lower.contains("konto existiert nicht") ||
                lower.contains("something went wrong") -> {
                viewModelScope.launch {
                    finishCurrentAccount(BatchAccountStatus.FAILED, "Account nicht gefunden oder nicht verfügbar")
                }
            }
            lower.contains("these posts are protected") ||
                lower.contains("this account is private") ||
                lower.contains("geschützte") -> {
                viewModelScope.launch {
                    finishCurrentAccount(
                        BatchAccountStatus.FAILED,
                        "Geschützter Account – keine sichtbaren Medien"
                    )
                }
            }
            lower.contains("sensitive content") ||
                lower.contains("potentially sensitive") ||
                lower.contains("sensible inhalte") -> {
                setWaiting(
                    "Warten auf Bestätigung – bitte die Hinweisseite im Fenster bestätigen. " +
                        "Die Sammlung läuft danach automatisch weiter."
                )
            }
            else -> {
                setWaiting(
                    "Warten auf Bestätigung – bitte im Fenster bestätigen. " +
                        "Falls die Seite nicht lädt, erneut versuchen oder Account überspringen."
                )
            }
        }
    }

    private fun setWaiting(message: String) {
        waitingForConfirmation = true
        _uiState.update {
            it.copy(waitingForConfirmation = true, waitingMessage = message)
        }
    }

    fun onUserMediaRaw(json: String) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            val parsed = withContext(Dispatchers.Default) { parser.parse(json) } ?: return@launch
            handleParsedPage(parsed)
        }
    }

    private suspend fun handleParsedPage(page: ParsedTimelinePage) {
        val cur = current ?: return
        if (sessionExpired) return
        val tr = tracker ?: return
        sawResponse = true
        waitJob?.cancel()
        waitJob = null
        if (waitingForConfirmation) {
            waitingForConfirmation = false
            _uiState.update { it.copy(waitingForConfirmation = false, waitingMessage = null) }
        }

        if (!page.timelinePresent) {
            finishCurrentAccount(BatchAccountStatus.FAILED, "Keine Timeline-Antworten erkannt")
            return
        }

        val evaluation = tr.onPage(page.tweetIds)
        if (page.tweetIds.isNotEmpty()) {
            repo.mediaDao.insertSeenTweets(page.tweetIds.map { SeenTweetEntity(cur.handle, it) })
        }
        val now = System.currentTimeMillis()
        val newEntities = page.media.map { media ->
            MediaEntity(
                accountHandle = cur.handle,
                tweetId = media.tweetId,
                mediaIndex = media.mediaIndex,
                kind = media.kind,
                sourceUrl = media.sourceUrl,
                extension = media.extension,
                state = MediaState.PENDING,
                discoveredAt = now
            )
        }
        val newCount = if (newEntities.isEmpty()) 0 else {
            repo.mediaDao.insertAll(newEntities).count { it != -1L }
        }
        if (newCount > 0) {
            runNewMedia += newCount
            DownloadScheduler.enqueue(app, batch?.mediaSelection ?: MediaSelection.BOTH, app.settings.wifiOnly.value)
        }

        _uiState.update {
            it.copy(
                pageCount = it.pageCount + 1,
                mediaFound = it.mediaFound + newCount,
                canContinueScrolling = true
            )
        }

        if (evaluation.stopIncremental) {
            finishCurrentAccount(BatchAccountStatus.DONE, null)
            return
        }
        if (page.tweetIds.isEmpty() && page.media.isEmpty()) {
            finishCurrentAccount(BatchAccountStatus.DONE, null)
            return
        }
        if (evaluation.hasNewForRun) {
            scrollsSinceProgress = 0
        }
        startScrollLoopIfNeeded()
    }

    private fun startScrollLoopIfNeeded() {
        if (scrollJob?.isActive == true) return
        scrollJob = viewModelScope.launch {
            while (isActive && current != null && !waitingForConfirmation) {
                delay(SCROLL_INTERVAL_MS)
                if (paused || _uiState.value.batchStatus != BatchStatus.RUNNING) continue
                scrollsSinceProgress++
                if (scrollsSinceProgress >= MAX_SCROLLS_WITHOUT_PROGRESS) {
                    if (finishCurrentAccount(BatchAccountStatus.DONE, null)) break
                    continue
                }
                webView?.evaluateJavascript(CollectorScripts.SCROLL_SCRIPT, null)
            }
        }
    }

    fun continueScrolling() {
        if (current == null) return
        scrollsSinceProgress = 0
        _uiState.update { it.copy(canContinueScrolling = false) }
        if (sawResponse) {
            webView?.evaluateJavascript(CollectorScripts.SCROLL_SCRIPT, null)
            startScrollLoopIfNeeded()
        }
    }

    private suspend fun finishCurrentAccount(status: BatchAccountStatus, error: String?): Boolean {
        val cur = current ?: return false
        if (finishing) return false
        finishing = true
        scrollJob?.cancel()
        scrollJob = null
        waitJob?.cancel()
        waitJob = null
        webView?.post { webView?.stopLoading() }
        current = null
        waitingForConfirmation = false
        val now = System.currentTimeMillis()
        repo.batchDao.updateAccountStatus(batchId, cur.handle, status, error)
        repo.accountDao.updateLastRun(cur.handle, now, status.name, error)
        currentRunId?.let { id ->
            repo.runDao.get(id)?.let { run ->
                repo.runDao.update(
                    run.copy(
                        finishedAt = now,
                        status = when (status) {
                            BatchAccountStatus.DONE -> RunStatus.COMPLETED
                            BatchAccountStatus.FAILED -> RunStatus.FAILED
                            else -> RunStatus.CANCELLED
                        },
                        discovered = runNewMedia,
                        downloaded = repo.mediaDao.countByState(cur.handle, MediaState.DONE.name),
                        failed = repo.mediaDao.countByState(cur.handle, MediaState.FAILED.name)
                    )
                )
            }
        }
        accounts = accounts.map {
            if (it.handle == cur.handle) it.copy(status = status, error = error) else it
        }
        finishing = false
        _uiState.update {
            it.copy(
                accounts = accounts,
                currentHandle = null,
                waitingForConfirmation = false,
                waitingMessage = null,
                canContinueScrolling = false,
                message = if (status == BatchAccountStatus.FAILED && error != null) "@${cur.handle}: $error" else null
            )
        }
        if (sessionExpired) {
            markSessionExpired()
            return true
        }
        if (cancelRequested) {
            repo.batchDao.skipPendingAccounts(batchId, "Abgebrochen")
            finishBatch(BatchStatus.CANCELLED)
            return true
        }
        delay(400)
        startNextAccount()
        return true
    }

    private suspend fun markSessionExpired() {
        if (_uiState.value.sessionExpired) return
        scrollJob?.cancel()
        scrollJob = null
        waitJob?.cancel()
        waitJob = null
        val cur = current
        if (cur != null) {
            repo.batchDao.updateAccountStatus(batchId, cur.handle, BatchAccountStatus.SKIPPED, "Sitzung abgelaufen")
            repo.accountDao.updateLastRun(cur.handle, System.currentTimeMillis(), BatchAccountStatus.SKIPPED.name, "Sitzung abgelaufen")
            current = null
        }
        repo.batchDao.skipPendingAccounts(batchId, "Sitzung abgelaufen")
        accounts = repo.batchDao.accountsForBatch(batchId)
        repo.batchDao.updateStatus(batchId, BatchStatus.SESSION_EXPIRED, System.currentTimeMillis())
        _uiState.update {
            it.copy(
                accounts = accounts,
                batchStatus = BatchStatus.SESSION_EXPIRED,
                sessionExpired = true,
                finished = true,
                currentHandle = null,
                waitingForConfirmation = false,
                message = "Sitzung abgelaufen – bitte erneut bei X anmelden."
            )
        }
    }

    private suspend fun finishBatch(status: BatchStatus) {
        scrollJob?.cancel()
        scrollJob = null
        waitJob?.cancel()
        waitJob = null
        repo.batchDao.updateStatus(batchId, status, System.currentTimeMillis())
        accounts = repo.batchDao.accountsForBatch(batchId)
        _uiState.update {
            it.copy(
                accounts = accounts,
                batchStatus = status,
                finished = true,
                currentHandle = null,
                waitingForConfirmation = false,
                sessionExpired = status == BatchStatus.SESSION_EXPIRED,
                message = when (status) {
                    BatchStatus.CANCELLED -> "Batch abgebrochen."
                    BatchStatus.COMPLETED -> "Batch abgeschlossen."
                    BatchStatus.SESSION_EXPIRED -> "Sitzung abgelaufen – bitte erneut bei X anmelden."
                    else -> it.message
                }
            )
        }
    }

    fun cancelBatch() {
        cancelRequested = true
        if (current == null) {
            viewModelScope.launch {
                repo.batchDao.skipPendingAccounts(batchId, "Abgebrochen")
                finishBatch(BatchStatus.CANCELLED)
            }
        } else {
            _uiState.update { it.copy(message = "Abbruch läuft – aktueller Account wird noch beendet.") }
        }
    }

    fun onAppBackgrounded() {
        if (current == null || _uiState.value.finished) return
        paused = true
        viewModelScope.launch {
            repo.batchDao.updateStatus(batchId, BatchStatus.PAUSED, null)
            _uiState.update { it.copy(batchStatus = BatchStatus.PAUSED, paused = true) }
        }
    }

    fun onAppForegrounded() {
        if (!paused) return
        paused = false
        viewModelScope.launch {
            if (_uiState.value.batchStatus == BatchStatus.PAUSED) {
                repo.batchDao.updateStatus(batchId, BatchStatus.RUNNING, null)
                _uiState.update { it.copy(batchStatus = BatchStatus.RUNNING, paused = false) }
            }
        }
    }

    fun pauseBatch() {
        if (current == null || _uiState.value.finished) return
        paused = true
        viewModelScope.launch {
            repo.batchDao.updateStatus(batchId, BatchStatus.PAUSED, null)
            _uiState.update { it.copy(batchStatus = BatchStatus.PAUSED, paused = true) }
        }
    }

    private fun decodeJsString(raw: String?): String {
        if (raw == null) return ""
        return runCatching {
            when (val value = JSONTokener(raw).nextValue()) {
                is String -> value
                else -> raw
            }
        }.getOrDefault(raw)
    }

    companion object {
        private const val RESPONSE_TIMEOUT_MS = 10_000L
        private const val SCROLL_INTERVAL_MS = 2_000L
        private const val MAX_SCROLLS_WITHOUT_PROGRESS = 3

        fun factory(app: XBulkLoadApp, batchId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer { CollectorViewModel(app, batchId) }
        }
    }
}
