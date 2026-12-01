package com.lumen.downloader.util

import androidx.compose.ui.graphics.Color

enum class Platform(val label: String, val color: Color) {
    YOUTUBE("YouTube", Color(0xFFFF3B3B)),
    INSTAGRAM("Instagram", Color(0xFFE1306C)),
    FACEBOOK("Facebook", Color(0xFF1877F2)),
    TIKTOK("TikTok", Color(0xFF25F4EE)),
    SPOTIFY("Spotify", Color(0xFF1DB954)),
    OTHER("Web", Color(0xFF8B6CFF));

    companion object {
        fun fromUrl(url: String): Platform {
            val u = url.lowercase()
            return when {
                "youtube.com" in u || "youtu.be" in u -> YOUTUBE
                "instagram.com" in u -> INSTAGRAM
                "tiktok.com" in u -> TIKTOK
                "spotify.com" in u || "spotify.link" in u -> SPOTIFY
                "facebook.com" in u || "fb.watch" in u || "fb.com" in u -> FACEBOOK
                else -> OTHER
            }
        }
    }
}

object Links {
    private val urlRegex = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Saca la primera URL de un texto compartido ("Mira esto: https://…"). */
    fun extractUrl(text: String?): String? =
        text?.let { urlRegex.find(it)?.value?.trimEnd('.', ',', ')', ']') }

    fun isSupported(url: String): Boolean = Platform.fromUrl(url) != Platform.OTHER
}

/** Reconoce enlaces de YouTube que no son un video sino una colección. */
fun Links.youtubePlaylist(url: String): String? {
    val uri = android.net.Uri.parse(url)
    if (!isYoutubeHost(uri.host)) return null
    // watch?v=…&list=… es un video dentro de una lista: se trata como video
    if (uri.path != "/playlist") return null
    val list = uri.getQueryParameter("list")?.takeIf { Regex("[A-Za-z0-9_-]{10,}").matches(it) } ?: return null
    return "https://www.youtube.com/playlist?list=$list"
}

/** youtube.com/@usuario, /channel/UC…, /c/… o /user/… (con o sin /videos al final). */
fun Links.youtubeChannel(url: String): String? {
    val uri = android.net.Uri.parse(url)
    if (!isYoutubeHost(uri.host)) return null
    val segments = uri.pathSegments
    val first = segments.firstOrNull() ?: return null
    val base = when {
        first.startsWith("@") && first.length > 1 -> first
        first in setOf("channel", "c", "user") && segments.size >= 2 -> "$first/${segments[1]}"
        else -> return null
    }
    return "https://www.youtube.com/$base"
}

private fun isYoutubeHost(host: String?): Boolean {
    val h = host?.lowercase() ?: return false
    return h == "youtube.com" || h.endsWith(".youtube.com")
}
