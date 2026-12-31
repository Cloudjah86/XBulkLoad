package io.github.cloudjah86.xbulkload.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _folderUri = MutableStateFlow(prefs.getString(KEY_FOLDER_URI, null))
    val folderUri: StateFlow<String?> = _folderUri

    private val _folderName = MutableStateFlow(prefs.getString(KEY_FOLDER_NAME, null))
    val folderName: StateFlow<String?> = _folderName

    private val _wifiOnly = MutableStateFlow(prefs.getBoolean(KEY_WIFI_ONLY, false))
    val wifiOnly: StateFlow<Boolean> = _wifiOnly

    fun setFolder(uri: String, displayName: String) {
        prefs.edit()
            .putString(KEY_FOLDER_URI, uri)
            .putString(KEY_FOLDER_NAME, displayName)
            .apply()
        _folderUri.value = uri
        _folderName.value = displayName
    }

    fun clearFolder() {
        prefs.edit().remove(KEY_FOLDER_URI).remove(KEY_FOLDER_NAME).apply()
        _folderUri.value = null
        _folderName.value = null
    }

    fun setWifiOnly(value: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()
        _wifiOnly.value = value
    }

    companion object {
        private const val KEY_FOLDER_URI = "folder_uri"
        private const val KEY_FOLDER_NAME = "folder_name"
        private const val KEY_WIFI_ONLY = "wifi_only"
    }
}
