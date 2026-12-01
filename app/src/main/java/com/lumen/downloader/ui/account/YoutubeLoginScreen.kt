package com.lumen.downloader.ui.account

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.lumen.downloader.account.YoutubeAccount
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.theme.Lumen

/** Página oficial de Google para iniciar sesión; al terminar vuelve a YouTube y Lumen guarda la sesión. */
private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=true&hl=es" +
        "&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Dm%26hl%3Des" +
        "%26next%3Dhttps%253A%252F%252Fm.youtube.com%252F"

/** Solo se navega por páginas de Google y YouTube, siempre cifradas. */
private fun allowed(uri: Uri): Boolean {
    if (uri.scheme != "https") return false
    val host = uri.host.orEmpty()
    return listOf("google.com", "youtube.com", "gstatic.com", "googleusercontent.com").any { host == it || host.endsWith(".$it") } ||
        // Google de cada país (google.com.mx, google.es…)
        Regex("""(^|\.)google\.[a-z.]+$""").containsMatchIn(host)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YoutubeLoginScreen(vm: MainViewModel) {
    var progress by remember { mutableStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var done by remember { mutableStateOf(false) }

    BackHandler {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else vm.closeYoutubeLogin()
    }

    Surface(Modifier.fillMaxSize(), color = Lumen.Bg) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm::closeYoutubeLogin) { Icon(Icons.Rounded.Close, "Cerrar", tint = Lumen.TextHigh) }
                Column(Modifier.weight(1f)) {
                    Text("Iniciar sesión en YouTube", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, null, tint = Lumen.Mint, modifier = Modifier.padding(end = 4.dp).size(12.dp))
                        Text("accounts.google.com · tu contraseña solo la ve Google", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (progress in 1..99) {
                LinearProgressIndicator(progress = { progress / 100f }, color = Lumen.Violet, modifier = Modifier.fillMaxWidth())
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            // Google no deja iniciar sesión en vistas web incrustadas: se presenta como Chrome móvil
                            settings.userAgentString = settings.userAgentString
                                .replace("; wv", "")
                                .replace(Regex("""Version/\d+(\.\d+)* """), "")
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
                            }
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                    !allowed(request.url)

                                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                    progress = 10
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    progress = 100
                                    val host = url?.let(Uri::parse)?.host.orEmpty()
                                    // De vuelta en YouTube con sesión: listo
                                    if (!done && host.endsWith("youtube.com") && YoutubeAccount.hasSession()) {
                                        done = true
                                        vm.completeYoutubeLogin()
                                    }
                                }
                            }
                            webChromeClient = object : android.webkit.WebChromeClient() {
                                override fun onProgressChanged(view: WebView, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            loadUrl(LOGIN_URL)
                            webView = this
                        }
                    },
                    onRelease = { it.stopLoading(); it.destroy() },
                )
            }
        }
    }
}
