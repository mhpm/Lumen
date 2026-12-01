package com.lumen.downloader.account

import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Sesión de YouTube del usuario. Inicia sesión en la página oficial de Google (dentro de Lumen)
 * y se guardan las cookies de youtube.com en un archivo privado de la app, que yt-dlp usa
 * solo para leer el historial, las listas y las suscripciones.
 *
 * Las búsquedas, vistas previas y descargas NO usan la cuenta: siguen siendo anónimas, así
 * YouTube no asocia esa actividad automatizada a la cuenta.
 */
object YoutubeAccount {
    private const val TAG = "LumenAccount"
    private const val YOUTUBE = "https://www.youtube.com"

    private lateinit var appContext: Context

    private val _signedIn = MutableStateFlow(false)
    val signedIn = _signedIn.asStateFlow()

    /** Archivo de cookies en formato Netscape (el que entiende yt-dlp). */
    val cookieFile: File get() = File(appContext.filesDir, "youtube_cookies.txt")

    fun init(context: Context, scope: CoroutineScope) {
        appContext = context.applicationContext
        scope.launch(Dispatchers.IO) { _signedIn.value = cookieFile.exists() }
    }

    /** Si las cookies del navegador ya son las de una sesión iniciada. */
    fun hasSession(): Boolean = CookieManager.getInstance().getCookie(YOUTUBE).orEmpty().let {
        "SAPISID=" in it || "__Secure-3PAPISID=" in it
    }

    /** Guarda la sesión del navegador para yt-dlp. false si todavía no se inició sesión. */
    suspend fun saveSession(): Boolean {
        val raw = withContext(Dispatchers.Main) {
            CookieManager.getInstance().apply { flush() }.getCookie(YOUTUBE)
        } ?: return false
        if ("SAPISID=" !in raw && "__Secure-3PAPISID=" !in raw) return false
        return withContext(Dispatchers.IO) {
            // CookieManager no da dominio ni caducidad: todas son de .youtube.com y se dan por válidas un año
            val expires = System.currentTimeMillis() / 1000 + 365L * 24 * 3600
            val lines = raw.split(';').mapNotNull { pair ->
                val name = pair.substringBefore('=').trim()
                val value = pair.substringAfter('=', "").trim()
                if (name.isEmpty()) null else ".youtube.com\tTRUE\t/\tTRUE\t$expires\t$name\t$value"
            }
            val tmp = File(appContext.filesDir, "youtube_cookies.tmp")
            tmp.writeText((listOf("# Netscape HTTP Cookie File") + lines).joinToString("\n", postfix = "\n"))
            if (!tmp.renameTo(cookieFile)) {
                tmp.delete()
                Log.w(TAG, "no se pudo guardar la sesión")
                return@withContext false
            }
            _signedIn.value = true
            true
        }
    }

    /** Cierra la sesión: borra las cookies de Lumen y las del navegador. */
    suspend fun signOut() {
        withContext(Dispatchers.IO) { cookieFile.delete() }
        withContext(Dispatchers.Main) {
            CookieManager.getInstance().apply {
                removeAllCookies(null)
                flush()
            }
        }
        _signedIn.value = false
    }
}
