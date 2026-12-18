package com.lumen.downloader

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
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
        removeStreamingExperiments()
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

    /**
     * La 0.23 tuvo experimentos con Netflix y Prime Video dentro de Lumen (ninguno se pudo usar).
     * Se borran las sesiones que hayan quedado, una sola vez cada uno, sin tocar la de YouTube.
     */
    private fun removeStreamingExperiments() {
        removeSiteData("netflix_web_cleaned", listOf("netflix.com"))
        removeSiteData("prime_web_cleaned", listOf("primevideo.com", "amazon.com.mx", "amazon.com"))
    }

    private fun removeSiteData(doneKey: String, sites: List<String>) {
        val prefs = getSharedPreferences("lumen_settings", MODE_PRIVATE)
        if (prefs.getBoolean(doneKey, false)) return
        runCatching {
            val cookies = CookieManager.getInstance()
            sites.forEach { site ->
                val url = "https://www.$site"
                cookies.getCookie(url).orEmpty().split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }
                    .forEach { name ->
                        listOf(".$site", "www.$site").forEach { domain ->
                            cookies.setCookie(url, "$name=; Max-Age=0; Domain=$domain; Path=/")
                        }
                        cookies.setCookie(url, "$name=; Max-Age=0; Path=/")
                    }
                WebStorage.getInstance().deleteOrigin(url)
            }
            cookies.flush()
        }.onFailure { Log.w("LumenApp", "cleanup $doneKey failed", it) }
        prefs.edit().putBoolean(doneKey, true).apply()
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
