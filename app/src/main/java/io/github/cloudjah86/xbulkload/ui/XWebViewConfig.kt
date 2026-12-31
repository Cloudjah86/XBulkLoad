package io.github.cloudjah86.xbulkload.ui

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

const val X_WEBVIEW_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0.0.0 Mobile Safari/537.36"

@SuppressLint("SetJavaScriptEnabled")
fun WebView.configureXWebView(
    multiWindow: Boolean,
    webViewClient: WebViewClient,
    webChromeClient: WebChromeClient = WebChromeClient()
) {
    settings.apply {
        userAgentString = X_WEBVIEW_USER_AGENT
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        javaScriptCanOpenWindowsAutomatically = true
        setSupportMultipleWindows(multiWindow)
        loadWithOverviewMode = true
        useWideViewPort = true
        cacheMode = WebSettings.LOAD_DEFAULT
    }
    CookieManager.getInstance().apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(this@configureXWebView, true)
    }
    this.webViewClient = webViewClient
    this.webChromeClient = webChromeClient
}

fun WebView.isDebuggableApp(): Boolean =
    (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
