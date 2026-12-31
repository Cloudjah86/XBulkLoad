package io.github.cloudjah86.xbulkload

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import io.github.cloudjah86.xbulkload.data.AppDatabase
import io.github.cloudjah86.xbulkload.data.AppRepository
import io.github.cloudjah86.xbulkload.data.SecureCookieStore
import io.github.cloudjah86.xbulkload.data.SettingsStore
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class XBulkLoadApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    val cookieStore: SecureCookieStore by lazy { SecureCookieStore(this) }
    val repository: AppRepository by lazy { AppRepository(database, settings, cookieStore) }
    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                DOWNLOAD_CHANNEL_ID,
                "Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Fortschritt der XBulkLoad-Downloads"
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "xbulkload_downloads"
    }
}
