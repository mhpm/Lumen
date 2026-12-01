package com.lumen.downloader.engine

import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Spotify cifra su música (DRM): no se puede descargar. Lo que sí es público es el nombre de la
 * canción, el álbum o el artista, y con eso Lumen busca el equivalente en YouTube.
 */
object Spotify {
    enum class Kind { TRACK, ALBUM, PLAYLIST, ARTIST, OTHER }

    data class Lookup(
        val kind: Kind,
        val title: String,
        val artist: String?,
        val image: String?,
    ) {
        /** Qué se busca en YouTube y en qué pestaña. */
        val query: String
            get() = when (kind) {
                Kind.TRACK -> listOfNotNull(artist, title).joinToString(" - ")
                Kind.ALBUM -> listOfNotNull(artist, title).joinToString(" ")
                else -> title
            }

        val searchesPlaylists: Boolean get() = kind == Kind.ALBUM || kind == Kind.PLAYLIST

        /** Texto para explicar al usuario de dónde salen los resultados. */
        val description: String
            get() = when (kind) {
                Kind.TRACK -> "Canción «$title»" + (artist?.let { " de $it" } ?: "")
                Kind.ALBUM -> "Álbum «$title»" + (artist?.let { " de $it" } ?: "")
                Kind.PLAYLIST -> "Playlist «$title»"
                Kind.ARTIST -> "Artista $title"
                Kind.OTHER -> "«$title»"
            }
    }

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

    fun isSpotify(url: String): Boolean {
        val host = runCatching { URL(url).host.lowercase() }.getOrDefault("")
        return host == "spotify.link" || host == "open.spotify.com" || host.endsWith(".spotify.com") || host == "spotify.com"
    }

    /** open.spotify.com/[intl-es/]track/ID → tipo e ID */
    private val ITEM = Regex("open\\.spotify\\.com/(?:intl-[A-Za-z-]+/)?(track|album|playlist|artist)/([A-Za-z0-9]{10,})")

    /** Enlace limpio, sin ?si= ni idioma: con esos extras Spotify redirige a su app en vez de dar los datos. */
    private fun canonical(text: String): String? =
        ITEM.find(text)?.let { "https://open.spotify.com/${it.groupValues[1]}/${it.groupValues[2]}" }

    /** Los enlaces cortos (spotify.link) se siguen paso a paso hasta encontrar el enlace real. */
    private fun resolveShortLink(url: String): String? {
        var current = url
        repeat(6) {
            val connection = open(current).apply { instanceFollowRedirects = false }
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location") ?: return null
                    canonical(URLDecoder.decode(location, "UTF-8"))?.let { return it }
                    current = URL(URL(current), location).toString()
                } else {
                    // Algunas páginas intermedias traen el enlace dentro del HTML
                    val body = connection.inputStream.bufferedReader().use { r -> r.readText().take(300_000) }
                    return canonical(URLDecoder.decode(body, "UTF-8"))
                }
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 15_000
        setRequestProperty("User-Agent", USER_AGENT)
        // En inglés: Spotify no redirige y el formato de los títulos es estable
        setRequestProperty("Accept-Language", "en")
    }

    /** Lee los datos públicos de la página de Spotify (los mismos que usan las vistas previas de enlaces). */
    suspend fun lookup(url: String): Lookup = withContext(Dispatchers.IO) {
        val target = canonical(url) ?: resolveShortLink(url)
            ?: error("Solo se pueden usar enlaces de canciones, álbumes, playlists o artistas")
        // Spotify puede redirigir a la versión en otro idioma (/intl-es/…): se sigue solo dentro de
        // open.spotify.com, nunca hacia su app (spotify.app.link), que no trae los datos
        var pageUrl = target
        var connection = open(pageUrl).apply { instanceFollowRedirects = false }
        repeat(4) {
            if (connection.responseCode !in 300..399) return@repeat
            val next = connection.getHeaderField("Location")?.let { URL(URL(pageUrl), it) }
            connection.disconnect()
            if (next == null || next.host != "open.spotify.com") error("Spotify redirigió fuera de su web")
            pageUrl = next.toString()
            connection = open(pageUrl).apply { instanceFollowRedirects = false }
        }
        val html = try {
            if (connection.responseCode !in 200..299) error("Spotify respondió ${connection.responseCode}")
            connection.inputStream.bufferedReader().use { reader ->
                // Los datos están en el <head>: no hace falta leer toda la página
                buildString {
                    val buffer = CharArray(8_192)
                    while (length < 200_000) {
                        val n = reader.read(buffer)
                        if (n < 0) break
                        append(buffer, 0, n)
                        if (contains("</head>")) break
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        val finalUrl = target

        val ogTitle = meta(html, "og:title")
        val ogDescription = meta(html, "og:description")
        val ogType = meta(html, "og:type")
        val pageTitle = Regex("<title>([^<]*)</title>").find(html)?.groupValues?.get(1)?.let(::unescape)
        val kind = when {
            ogType == "music.song" || "/track/" in finalUrl -> Kind.TRACK
            ogType == "music.album" || "/album/" in finalUrl -> Kind.ALBUM
            ogType == "music.playlist" || "/playlist/" in finalUrl -> Kind.PLAYLIST
            "/artist/" in finalUrl -> Kind.ARTIST
            else -> Kind.OTHER
        }
        // "Artista · Álbum · Song · 1987" → el primer dato es el artista
        val artistFromDescription = ogDescription?.substringBefore(" · ")?.trim()?.takeIf { it.isNotBlank() }

        val lookup = when (kind) {
            Kind.TRACK -> Lookup(
                kind, ogTitle ?: pageTitle?.substringBefore(" - ").orEmpty(),
                artistFromDescription ?: pageTitle?.let { Regex(" by (.+?) \\| Spotify").find(it)?.groupValues?.get(1) },
                meta(html, "og:image"),
            )
            Kind.ALBUM -> {
                // "Listen to Nombre - Album by Artista | Spotify"
                // (en español: "Escucha Nombre - Álbum, de Artista")
                val match = Regex("^(?:Listen to |Escucha )?(.+?) - (?:Album|Álbum),? (?:by|de) (.+?)(?: \\| Spotify)?$")
                    .find(ogTitle ?: pageTitle.orEmpty())
                Lookup(kind, match?.groupValues?.get(1) ?: ogTitle.orEmpty(), match?.groupValues?.get(2) ?: artistFromDescription, meta(html, "og:image"))
            }
            else -> Lookup(
                kind,
                (ogTitle ?: pageTitle.orEmpty()).removePrefix("Listen to ").removePrefix("Escucha ").substringBefore(" | Spotify").trim(),
                null,
                meta(html, "og:image"),
            )
        }
        if (lookup.title.isBlank()) error("No se encontró el nombre en la página")
        lookup
    }

    private fun meta(html: String, property: String): String? =
        Regex("<meta property=\"${Regex.escape(property)}\" content=\"([^\"]*)\"").find(html)
            ?.groupValues?.get(1)?.let(::unescape)?.trim()?.takeIf { it.isNotBlank() }

    private fun unescape(text: String) = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString()
}
