package com.lumen.downloader.engine

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Lo que dice la sección "Acerca de" de un canal. */
data class ChannelAbout(
    val subscribers: Long?,
    val totalViews: Long?,
    val videoCount: Long?,
    /** "jul 2010" */
    val joined: String?,
    val joinedYear: Int?,
    val country: String?,
    val description: String,
    /** Título → enlace tal como lo muestra YouTube ("ve42.co/YTBio") */
    val links: List<Pair<String, String>>,
    /** Botón "Unirse": el canal tiene membresías (solo canales del Programa de socios) */
    val hasJoinButton: Boolean,
    val verified: Boolean,
)

/** Lo que dice la página de un video: si lleva anuncios y sus etiquetas. */
data class VideoSignals(val hasAds: Boolean, val keywords: List<String>)

/**
 * Datos del análisis de canal que yt-dlp no da. Salen de las páginas públicas de YouTube
 * (en inglés, para que los números tengan siempre el mismo formato). Si algo falla, null.
 */
object ChannelWeb {
    private const val TAG = "LumenChannelWeb"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"

    private val MONTHS = mapOf(
        "jan" to "ene", "feb" to "feb", "mar" to "mar", "apr" to "abr", "may" to "may", "jun" to "jun",
        "jul" to "jul", "aug" to "ago", "sep" to "sep", "oct" to "oct", "nov" to "nov", "dec" to "dic",
    )

    suspend fun about(channelUrl: String): ChannelAbout? =
        fetch(channelUrl.substringBefore('?').trimEnd('/') + "/about?hl=en&gl=US", ::parseAbout)

    suspend fun videoSignals(videoId: String): VideoSignals? =
        fetch("https://www.youtube.com/watch?v=$videoId&hl=en&gl=US", ::parseWatch)

    /** Vistas de los Shorts más recientes (yt-dlp no las da). Vacío si falla. */
    suspend fun shortsViews(channelUrl: String): Map<String, Long> =
        fetch(channelUrl.substringBefore('?').trimEnd('/') + "/shorts?hl=en&gl=US", ::parseShortsViews).orEmpty()

    /** Id del Short → vistas, de la pestaña Shorts ("460K views"). */
    fun parseShortsViews(html: String): Map<String, Long> {
        val data = initialJson(html, "ytInitialData") ?: return emptyMap()
        return buildMap {
            findAll(data, "shortsLockupViewModel").forEach { lockup ->
                val id = (findFirst(lockup, "reelWatchEndpoint") as? JSONObject)?.optString("videoId").orEmpty()
                val parts = (findFirst(lockup, "secondRow") as? JSONObject)?.optJSONArray("metadataParts")
                val text = parts?.optJSONObject(0)?.optJSONObject("text")?.optString("content").orEmpty()
                val views = parseCount(text) ?: return@forEach
                if (id.length == 11) put(id, views)
            }
        }
    }

    fun parseAbout(html: String): ChannelAbout? {
        val data = initialJson(html, "ytInitialData") ?: return null
        val about = findFirst(data, "aboutChannelViewModel") as? JSONObject ?: return null
        val joinedMatch = Regex("([A-Za-z]{3})[a-z]* \\d{1,2}, (\\d{4})")
            .find(about.optJSONObject("joinedDateText")?.optString("content").orEmpty())
        val joinedYear = joinedMatch?.groupValues?.get(2)?.toIntOrNull()
        val month = joinedMatch?.groupValues?.get(1)?.lowercase()?.let { MONTHS[it] }
        val links = about.optJSONArray("links")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val link = arr.optJSONObject(i)?.optJSONObject("channelExternalLinkViewModel") ?: return@mapNotNull null
                val title = link.optJSONObject("title")?.optString("content").orEmpty()
                val target = link.optJSONObject("link")?.optString("content").orEmpty()
                if (target.isBlank()) null else title.ifBlank { target } to target
            }
        }.orEmpty()
        val headerTitle = (findFirst(data, "pageHeaderViewModel") as? JSONObject)?.optJSONObject("title")?.toString().orEmpty()
        return ChannelAbout(
            subscribers = parseCount(about.optString("subscriberCountText")),
            totalViews = parseCount(about.optString("viewCountText")),
            videoCount = parseCount(about.optString("videoCountText")),
            joined = if (month != null && joinedYear != null) "$month $joinedYear" else null,
            joinedYear = joinedYear,
            country = about.optString("country").ifBlank { null },
            description = about.optString("description"),
            links = links,
            hasJoinButton = "\"iconName\":\"SPONSORSHIP_STAR\"" in html,
            verified = "CHECK_CIRCLE_FILLED" in headerTitle,
        )
    }

    fun parseWatch(html: String): VideoSignals? {
        val player = initialJson(html, "ytInitialPlayerResponse") ?: return null
        val keywords = player.optJSONObject("videoDetails")?.optJSONArray("keywords")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).ifBlank { null } }
        }.orEmpty()
        // "yt_ad" no sirve: aparece incluso en videos sin anuncios
        val ads = player.optJSONArray("adPlacements")
        return VideoSignals(hasAds = ads != null && ads.length() > 0, keywords = keywords)
    }

    /** "4,831,604,528 views" → 4831604528; "21.5M subscribers" → 21500000; "1.2K" → 1200. */
    fun parseCount(text: String): Long? {
        val m = Regex("([\\d][\\d.,]*)[\\s\\u00A0\\u202F]*([KMB])?\\b").find(text) ?: return null
        val number = m.groupValues[1]
        val multiplier = when (m.groupValues[2]) { "K" -> 1e3; "M" -> 1e6; "B" -> 1e9; else -> null }
        return if (multiplier == null) number.replace(",", "").replace(".", "").toLongOrNull()
        else number.replace(",", "").toDoubleOrNull()?.let { Math.round(it * multiplier) }
    }

    /** Etiqueta <script type="application/json"> que algunas páginas usan en lugar de asignar el objeto. */
    private val SCRIPT_IDS = mapOf("ytInitialData" to "yt-initial-data", "ytInitialPlayerResponse" to "yt-initial-player-response")

    /**
     * El objeto JSON de [name] en la página: en su etiqueta <script> propia o asignado en código
     * ("var ytInitialData = {…}"), leído llave por llave (las cadenas pueden traer "};").
     */
    private fun initialJson(html: String, name: String): JSONObject? {
        SCRIPT_IDS[name]?.let { id ->
            Regex("""<script[^>]*id="$id"[^>]*>""").find(html)?.let { tag ->
                objectAt(html, tag.range.last + 1)?.let { return it }
            }
        }
        // Solo asignaciones de un objeto: "window['ytInitialData'] = JSON.parse(…)" no sirve
        return Regex("""(?:var\s+|window\[["'])$name(?:["']\])?\s*=\s*(?=\{)""").findAll(html)
            .firstNotNullOfOrNull { objectAt(html, it.range.last + 1) }
    }

    /** El objeto JSON que empieza en [from] (saltando espacios), o null. */
    private fun objectAt(html: String, from: Int): JSONObject? {
        var start = from
        while (start < html.length && html[start].isWhitespace()) start++
        if (start >= html.length || html[start] != '{') return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val c = html[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> if (--depth == 0) {
                    return runCatching { JSONObject(html.substring(start, i + 1)) }.getOrNull()
                }
            }
        }
        return null
    }

    private fun findAll(node: Any?, key: String, out: MutableList<JSONObject> = mutableListOf()): List<JSONObject> {
        when (node) {
            is JSONObject -> for (k in node.keys()) {
                val child = node.opt(k)
                if (k == key && child is JSONObject) out += child else findAll(child, key, out)
            }
            is JSONArray -> for (i in 0 until node.length()) findAll(node.opt(i), key, out)
        }
        return out
    }

    private fun findFirst(node: Any?, key: String): Any? {
        when (node) {
            is JSONObject -> {
                node.opt(key)?.let { return it }
                for (k in node.keys()) findFirst(node.opt(k), key)?.let { return it }
            }
            is JSONArray -> for (i in 0 until node.length()) findFirst(node.opt(i), key)?.let { return it }
        }
        return null
    }

    /** Descarga [url] y la lee con [parse] fuera del hilo principal (las páginas pesan varios MB). */
    private suspend fun <T> fetch(url: String, parse: (String) -> T?): T? = try {
        val html = withContext(Dispatchers.IO) {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept-Language", "en")
                // Salta la página de consentimiento de cookies
                setRequestProperty("Cookie", "SOCS=CAI; CONSENT=YES+1")
            }
            try {
                check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
                connection.inputStream.bufferedReader(Charsets.UTF_8).readText()
            } finally {
                connection.disconnect()
            }
        }
        withContext(Dispatchers.Default) { parse(html) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "fetch failed: $url", e)
        null
    }
}
