package com.lumen.downloader

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import com.lumen.downloader.account.YoutubeAccount
import com.lumen.downloader.download.Downloads
import com.lumen.downloader.engine.Engine
import com.lumen.downloader.library.Library
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class LumenApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        createChannels()
        removeLegacyBrowserData()
        Downloads.init(this)
        Library.init(this)
        appScope.launch { runCatching { Library.sync() }.onFailure { Log.w("LumenApp", "library sync failed", it) } }
        Engine.init(this, appScope)
        YoutubeAccount.init(this, appScope)
    }

    /**
     * Hasta la versión 0.2 Lumen tenía un navegador interno. Se borran las sesiones que haya
     * dejado, UNA sola vez: desde la 0.11 el inicio de sesión de YouTube usa WebView y borrarlo
     * en cada arranque cerraría esa sesión.
     */
    private fun removeLegacyBrowserData() {
        appScope.launch(Dispatchers.IO) {
            val prefs = getSharedPreferences("lumen_settings", MODE_PRIVATE)
            if (prefs.getBoolean("legacy_browser_cleaned", false)) return@launch
            File(cacheDir, "cookies.txt").delete()
            File(cacheDir, "WebView").deleteRecursively()
            File(dataDir, "app_webview").deleteRecursively()
            prefs.edit().remove("use_browser_session").putBoolean("legacy_browser_cleaned", true).apply()
        }
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(Downloads.CHANNEL_PROGRESS, "Descargas en curso", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(Downloads.CHANNEL_DONE, "Descargas completadas", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }
}
