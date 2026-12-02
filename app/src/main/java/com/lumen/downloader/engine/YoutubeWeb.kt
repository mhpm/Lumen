package com.lumen.downloader.engine

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Datos de los resultados de búsqueda que yt-dlp no da: la foto del canal de cada video y el
 * artista, álbum y reproducciones de cada canción. Salen del mismo buscador que usa la web de
 * YouTube. Si algo falla, se devuelve vacío y los resultados se muestran sin esos datos.
 */
object YoutubeWeb {
    private const val TAG = "LumenYoutubeWeb"

    data class Song(val artist: String?, val album: String?, val plays: String?)

    /** Video → foto de su canal. */
    suspend fun channelAvatars(query: String): Map<String, String> = safely {
        val body = search(
            "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
            client = "WEB", version = "2.20251120.01.00", query = query,
        )
        buildMap {
            renderers(body, "videoRenderer").forEach { v ->
                val id = v.optString("videoId").ifBlank { return@forEach }
                val thumbs = v.optJSONObject("channelThumbnailSupportedRenderers")
                    ?.optJSONObject("channelThumbnailWithLinkRenderer")
                    ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                largest(thumbs)?.let { put(id, it) }
            }
        }
    }

    /** Canción → artista, álbum y reproducciones (sección "Canciones" de YouTube Music). */
    suspend fun songDetails(query: String): Map<String, Song> = safely {
        val body = search(
            "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
            client = "WEB_REMIX", version = "1.20251119.01.00", query = query,
            params = "EgWKAQIIAWoKEAoQAxAEEAkQBQ==",
        )
        buildMap {
            renderers(body, "musicResponsiveListItemRenderer").forEach { r ->
                val id = r.optJSONObject("playlistItemData")?.optString("videoId").orEmpty().ifBlank { return@forEach }
                val columns = r.optJSONArray("flexColumns") ?: return@forEach
                fun column(i: Int) = columns.optJSONObject(i)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")?.optJSONArray("runs")
                    ?.let { runs -> (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() } }
                    ?.replace(' ', ' ')?.trim()
                // "Ed Sheeran • ÷ (Deluxe) • 3:54": artista, álbum y duración
                val parts = column(1).orEmpty().split(" • ").map { it.trim() }.filter { it.isNotEmpty() }
                put(
                    id,
                    Song(
                        artist = parts.firstOrNull(),
                        album = parts.getOrNull(1)?.takeIf { parts.size >= 3 },
                        plays = column(2)?.ifBlank { null },
                    ),
                )
            }
        }
    }

    /** Lo último pedido, para no repetir peticiones al borrar y volver a escribir */
    private val suggestCache = object : LinkedHashMap<String, List<String>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>) = size > 60
    }

    /**
     * Sugerencias mientras escribes, las mismas que da el buscador de YouTube. En el idioma en que
     * escribes (no se fija ninguno). Vacío si falla: las sugerencias nunca deben estorbar.
     */
    suspend fun suggestions(query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        synchronized(suggestCache) { suggestCache[q.lowercase()] }?.let { return it }
        return try {
            withContext(Dispatchers.IO) {
                val url = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&ie=utf8&oe=utf8&q=" +
                    java.net.URLEncoder.encode(q, "UTF-8")
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4_000
                    readTimeout = 4_000
                }
                try {
                    check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    val list = JSONArray(body).optJSONArray(1)
                    val out = if (list == null) emptyList() else (0 until list.length()).mapNotNull { list.optString(it).ifBlank { null } }
                    synchronized(suggestCache) { suggestCache[q.lowercase()] = out }
                    out
                } finally {
                    connection.disconnect()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "suggestions failed", e)
            emptyList()
        }
    }

    private suspend fun <T> safely(block: suspend () -> Map<String, T>): Map<String, T> = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "search extras failed", e)
        emptyMap()
    }

    private fun search(url: String, client: String, version: String, query: String, params: String? = null): JSONObject {
        val payload = JSONObject().apply {
            put("context", JSONObject().put("client", JSONObject().put("clientName", client).put("clientVersion", version).put("hl", "es")))
            put("query", query)
            params?.let { put("params", it) }
        }
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 10_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Origin", url.substringBefore("/youtubei"))
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray()) }
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            return JSONObject(connection.inputStream.bufferedReader().readText())
        } finally {
            connection.disconnect()
        }
    }

    /** Todos los objetos [key] dentro de la respuesta, estén donde estén. */
    private fun renderers(root: Any, key: String): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    node.optJSONObject(key)?.let { out += it }
                    node.keys().forEach { if (it != key) walk(node.opt(it)) }
                }
                is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
            }
        }
        walk(root)
        return out
    }

    private fun largest(thumbs: JSONArray?): String? {
        thumbs ?: return null
        val url = (0 until thumbs.length()).mapNotNull { thumbs.optJSONObject(it) }
            .maxByOrNull { it.optInt("width") }?.optString("url")?.ifBlank { null } ?: return null
        return if (url.startsWith("//")) "https:$url" else url
    }
}
