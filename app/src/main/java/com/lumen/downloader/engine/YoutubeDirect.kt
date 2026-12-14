package com.lumen.downloader.engine

import android.util.Log
import com.lumen.downloader.account.YoutubeAccount
import com.lumen.downloader.util.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * El camino rápido a YouTube: buscar y preparar un video pidiéndoselo directamente a YouTube (su
 * API interna), sin arrancar yt-dlp. Tarda medio segundo en vez de varios. Cuando algo falla
 * devuelve null y quien llama usa yt-dlp como siempre: nunca debe ser peor que antes.
 */
object YoutubeDirect {
    private const val TAG = "LumenDirect"
    private const val ORIGIN = "https://www.youtube.com"
    private const val DAY = 86_400L

    private const val WEB_VERSION = "2.20251120.01.00"

    // Cliente de visionOS: da enlaces directos sin JavaScript ni token (el mismo que usa yt-dlp)
    private const val VISION_VERSION = "1.02"
    internal const val VISION_UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"

    /**
     * Identificador de visitante que YouTube da en cada respuesta. Sin él, YouTube a veces pide
     * "confirma que no eres un bot". [onVisitorData] lo guarda para la próxima vez que se abra la app.
     */
    @Volatile var visitorData: String? = null
    @Volatile var onVisitorData: ((String) -> Unit)? = null

    // ---------------------------------------------------------------- Búsqueda

    /** Resultados de YouTube para [query] (Shorts si [shorts]); null si falló y hay que usar yt-dlp. */
    suspend fun search(query: String, shorts: Boolean): List<SearchResult>? {
        val q = if (shorts) "$query #shorts" else query
        val payload = JSONObject()
            .put("context", JSONObject().put("client", webClient()))
            .put("query", q)
        val root = try {
            withContext(Dispatchers.IO) {
                val session = if (YoutubeAccount.signedIn.value) sessionHeaders() else null
                // Con la sesión, los resultados salen personalizados. Si YouTube la rechaza, sin ella;
                // si es la red, no se insiste (yt-dlp lo intentará). Su visitorData no se guarda: es de la cuenta.
                if (session == null) post("search", payload, emptyMap())
                else try {
                    post("search", payload, session, keepVisitor = false)
                } catch (e: HttpStatusException) {
                    if (e.code != 401 && e.code != 403) throw e
                    post("search", payload, emptyMap())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "search failed", e)
            return null
        }
        val results = withContext(Dispatchers.Default) { parseSearch(root, shorts, System.currentTimeMillis() / 1000) }
        return results.ifEmpty { null }
    }

    fun parseSearch(root: JSONObject, shorts: Boolean, nowSec: Long): List<SearchResult> {
        val videos = findAll(root, "videoRenderer").mapNotNull { videoResult(it, nowSec) }
        if (!shorts) return videos.distinctBy { it.id }
        val lockups = findAll(root, "shortsLockupViewModel").mapNotNull(::shortResult)
        return (lockups + videos.filter { it.durationSec in 1..180 }.map { it.copy(isShort = true, url = "https://www.youtube.com/shorts/${it.id}") })
            .distinctBy { it.id }
    }

    private fun videoResult(v: JSONObject, nowSec: Long): SearchResult? {
        val id = v.optString("videoId")
        if (id.length != 11) return null
        // Sin duración: en vivo o estreno, no se puede ver ni descargar como un video normal
        val length = v.optJSONObject("lengthText")?.optString("simpleText").orEmpty()
        if (length.isBlank()) return null
        val owner = v.optJSONObject("ownerText")?.optJSONArray("runs")?.optJSONObject(0)
        val browseId = owner?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
        val avatars = v.optJSONObject("channelThumbnailSupportedRenderers")?.optJSONObject("channelThumbnailWithLinkRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        return SearchResult(
            id = id,
            url = "https://www.youtube.com/watch?v=$id",
            title = runs(v.optJSONObject("title")),
            channel = owner?.optString("text")?.ifBlank { null },
            durationSec = parseClock(length),
            views = parseCountEs(text(v.optJSONObject("viewCountText"))),
            thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            platform = Platform.YOUTUBE,
            publishedAt = parseAgoEs(text(v.optJSONObject("publishedTimeText")), nowSec),
            channelAvatar = largest(avatars),
            channelUrl = browseId.takeIf { it.startsWith("UC") }?.let { "https://www.youtube.com/channel/$it" },
        )
    }

    private fun shortResult(s: JSONObject): SearchResult? {
        val id = (findFirst(s, "reelWatchEndpoint") as? JSONObject)?.optString("videoId").orEmpty()
        if (id.length != 11) return null
        val meta = s.optJSONObject("overlayMetadata")
        val views = meta?.optJSONObject("secondRow")?.optJSONArray("metadataParts")?.optJSONObject(0)
            ?.optJSONObject("text")?.optString("content").orEmpty().substringBefore(" · ")
        return SearchResult(
            id = id,
            url = "https://www.youtube.com/shorts/$id",
            title = meta?.optJSONObject("primaryText")?.optString("content").orEmpty(),
            channel = null,
            durationSec = 0,
            views = parseCountEs(views),
            thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            platform = Platform.YOUTUBE,
            isShort = true,
        )
    }

    /** "237.425 visualizaciones" → 237425; "3,5 K" → 3500; "1,2 M de…" → 1200000; "Sin visualizaciones" → 0. */
    fun parseCountEs(text: String): Long? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val m = Regex("""(\d[\d.,]*)[\s  ]*(mil[\s ]+millones|mil[\s ]+M|millones|mill\.?|mil|[KkMm])?(?!\p{L})""").find(t)
            ?: return if (t.lowercase().startsWith("sin ")) 0 else null
        val number = m.groupValues[1]
        val multiplier = when (m.groupValues[2].lowercase().replace(' ', ' ')) {
            "" -> null
            "k", "mil" -> 1e3
            "m", "mill", "mill.", "millones" -> 1e6
            else -> 1e9 // mil millones
        }
        return if (multiplier == null) number.filter(Char::isDigit).toLongOrNull()
        else number.replace(".", "").replace(',', '.').toDoubleOrNull()?.let { Math.round(it * multiplier) }
    }

    /** "hace 8 meses" → hace unos 8×30 días (como lo da YouTube, aproximado). */
    fun parseAgoEs(text: String, nowSec: Long): Long? {
        val m = Regex("""hace\s+(\d+)\s+(segundo|minuto|hora|día|dia|semana|mes|año|ano)""").find(text.lowercase()) ?: return null
        val n = m.groupValues[1].toLong()
        val unit = when (m.groupValues[2]) {
            "segundo" -> 1L
            "minuto" -> 60L
            "hora" -> 3600L
            "día", "dia" -> DAY
            "semana" -> 7 * DAY
            "mes" -> 30 * DAY
            else -> 365 * DAY
        }
        return nowSec - n * unit
    }

    /** "1:02:50" → 3770 segundos. */
    fun parseClock(text: String): Long =
        text.trim().split(':').mapNotNull { it.toLongOrNull() }.fold(0L) { acc, part -> acc * 60 + part }

    /** Firma que YouTube pide para usar la sesión del usuario en su API. */
    fun sapisidHash(sapisid: String, origin: String, nowSec: Long): String {
        val sha = MessageDigest.getInstance("SHA-1").digest("$nowSec $sapisid $origin".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${nowSec}_$sha"
    }

    /** Cookies de YouTube de la sesión guardada (formato Netscape) y su firma; null si no sirven. */
    private fun sessionHeaders(): Map<String, String>? {
        val file = YoutubeAccount.cookieFile
        if (!file.exists()) return null
        val cookies = file.readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { line -> line.split('\t').takeIf { it.size >= 7 && "youtube.com" in it[0] }?.let { it[5] to it[6] } }
            .toMap()
        val sapisid = cookies["SAPISID"] ?: cookies["__Secure-3PAPISID"] ?: return null
        return mapOf(
            "Cookie" to cookies.entries.joinToString("; ") { "${it.key}=${it.value}" },
            "Authorization" to sapisidHash(sapisid, ORIGIN, System.currentTimeMillis() / 1000),
            "X-Origin" to ORIGIN,
        )
    }

    // ---------------------------------------------------------------- Video

    /**
     * Los datos de un video (calidades, enlaces, audio, subtítulos) en el mismo JSON que da yt-dlp,
     * para leerlos con Engine.parseInfo. null si YouTube no lo da por aquí: hay que usar yt-dlp.
     */
    suspend fun player(videoId: String): JSONObject? = try {
        withContext(Dispatchers.IO) {
            var root = post("player", playerPayload(videoId), visionHeaders())
            val now = System.currentTimeMillis()
            if (isBotCheck(root) && now - lastVisitorRefresh > VISITOR_REFRESH_MS) {
                // "Confirma que no eres un bot": se pide un identificador de visitante nuevo (sin
                // mandar el viejo, o YouTube devuelve el mismo) y se reintenta una vez
                lastVisitorRefresh = now
                visitorData = null
                runCatching { post("search", JSONObject().put("context", JSONObject().put("client", webClient())).put("query", "a"), emptyMap()) }
                root = post("player", playerPayload(videoId), visionHeaders())
            }
            withContext(Dispatchers.Default) { toYtDlpJson(root) }.also {
                if (it == null) Log.i(TAG, "player $videoId not usable: ${status(root)}")
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "player failed for $videoId", e)
        null
    }

    /** El id (11 caracteres) del video de un enlace de YouTube; null si no es un video. */
    fun videoId(url: String): String? {
        val m = Regex("""^https?://(?:(?:www|m|music)\.)?(?:youtube\.com/(?:watch\?(?:.*&)?v=|shorts/)|youtu\.be/)([A-Za-z0-9_-]{11})(?:[?&#/].*)?$""")
            .find(url.trim()) ?: return null
        return m.groupValues[1]
    }

    /** Como mucho un identificador de visitante nuevo cada 5 minutos. */
    private const val VISITOR_REFRESH_MS = 5 * 60 * 1000L
    @Volatile private var lastVisitorRefresh = 0L

    /** YouTube pide "confirma que no eres un bot" (no por edad ni por ser de miembros). */
    fun isBotCheck(root: JSONObject): Boolean {
        val p = root.optJSONObject("playabilityStatus") ?: return false
        return p.optString("status") == "LOGIN_REQUIRED" && Regex("\\bbot\\b").containsMatchIn(p.optString("reason").lowercase())
    }

    private fun status(root: JSONObject) = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()

    private fun playerPayload(videoId: String) = JSONObject()
        .put(
            "context", JSONObject().put(
                "client", JSONObject()
                    .put("clientName", "VISIONOS").put("clientVersion", VISION_VERSION)
                    .put("deviceMake", "Apple").put("deviceModel", "RealityDevice17,1")
                    .put("userAgent", VISION_UA).put("osName", "visionOS").put("osVersion", "26.5.23O471")
                    .put("hl", "es")
                    .apply { visitorData?.let { put("visitorData", it) } }
            )
        )
        .put("videoId", videoId)
        .put("contentCheckOk", true)
        .put("racyCheckOk", true)

    private fun visionHeaders() = mapOf(
        "User-Agent" to VISION_UA,
        "X-YouTube-Client-Name" to "101",
        "X-YouTube-Client-Version" to VISION_VERSION,
    )

    fun toYtDlpJson(player: JSONObject): JSONObject? {
        if (status(player) != "OK") return null
        val details = player.optJSONObject("videoDetails") ?: return null
        val streaming = player.optJSONObject("streamingData") ?: return null
        val raw = listOfNotNull(streaming.optJSONArray("formats"), streaming.optJSONArray("adaptiveFormats"))
            .flatMap { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
            .filter { it.optString("url").startsWith("https") && !it.optBoolean("isDrc") }
        if (raw.isEmpty()) return null
        // En vivo: sin tamaño fijo, solo se puede seguir por HLS (lo hace yt-dlp)
        if (details.optBoolean("isLiveContent") && raw.none { it.has("contentLength") }) return null

        val converted = raw.map(::format)
        // Si falta el video o el audio (el resto vino cifrado), mejor yt-dlp
        if (converted.none { it.optString("vcodec") != "none" && it.optInt("height") > 0 }) return null
        if (converted.none { it.optString("acodec") != "none" }) return null
        val formats = JSONArray()
        converted.forEach { formats.put(it) }
        // Idioma del video: el de la pista de audio original
        val language = raw.firstNotNullOfOrNull { f ->
            f.optJSONObject("audioTrack")?.takeIf { it.optBoolean("audioIsDefault") }?.optString("id")?.substringBefore('.')
        }

        val id = details.optString("videoId")
        val captions = player.optJSONObject("captions")?.optJSONObject("playerCaptionsTracklistRenderer")?.optJSONArray("captionTracks")
        val subtitles = JSONObject()
        val automatic = JSONObject()
        if (captions != null) for (i in 0 until captions.length()) {
            val c = captions.optJSONObject(i) ?: continue
            val base = c.optString("baseUrl").takeIf { it.startsWith("https") } ?: continue
            val lang = c.optString("languageCode").ifBlank { continue }
            val entry = JSONArray().put(JSONObject().put("ext", "vtt").put("url", "$base&fmt=vtt"))
            if (c.optString("kind") == "asr") automatic.put("$lang-orig", entry) else subtitles.put(lang, entry)
        }

        return JSONObject()
            .put("id", id)
            .put("title", details.optString("title"))
            .put("duration", details.optString("lengthSeconds").toDoubleOrNull() ?: 0.0)
            .put("uploader", details.optString("author"))
            .put("channel", details.optString("author"))
            .put("channel_id", details.optString("channelId"))
            .put("webpage_url", "https://www.youtube.com/watch?v=$id")
            .put("thumbnail", "https://i.ytimg.com/vi/$id/hqdefault.jpg")
            .put("view_count", details.optString("viewCount").toLongOrNull() ?: 0)
            .put("description", details.optString("shortDescription"))
            .apply { musicTrack(details.optString("shortDescription"))?.let { (track, artist) -> put("track", track).put("artist", artist) } }
            .apply { language?.let { put("language", it) } }
            .put("http_headers", JSONObject().put("User-Agent", VISION_UA))
            .put("formats", formats)
            .put("subtitles", subtitles)
            .put("automatic_captions", automatic)
    }

    /**
     * Canciones que YouTube publica solo (las de YouTube Music): la descripción empieza con
     * "Provided to YouTube by …" y el segundo párrafo es "Canción · Artista · …". Igual que yt-dlp.
     */
    private fun musicTrack(description: String): Pair<String, String>? {
        if (!description.startsWith("Provided to YouTube by")) return null
        val line = description.split("\n\n").getOrNull(1)?.trim() ?: return null
        val parts = line.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        return parts[0] to parts[1]
    }

    /** Un formato de YouTube con los nombres de campo de yt-dlp. */
    private fun format(f: JSONObject): JSONObject {
        val mime = f.optString("mimeType")
        val type = mime.substringBefore(';').trim()
        val codecs = Regex("codecs=\"([^\"]*)\"").find(mime)?.groupValues?.get(1).orEmpty().split(',').map { it.trim() }
        val isAudio = type.startsWith("audio")
        val track = f.optJSONObject("audioTrack")
        val tbr = (f.optLong("averageBitrate").takeIf { it > 0 } ?: f.optLong("bitrate")) / 1000.0
        val out = JSONObject()
            .put("format_id", f.optInt("itag").toString() + (track?.optString("id")?.ifBlank { null }?.let { "-$it" } ?: ""))
            .put("url", f.optString("url"))
            .put("protocol", "https")
            .put("ext", when { type == "audio/mp4" -> "m4a"; type.endsWith("webm") -> "webm"; else -> "mp4" })
            .put("tbr", tbr)
            .put("http_headers", JSONObject().put("User-Agent", VISION_UA))
        f.optString("contentLength").toLongOrNull()?.let { out.put("filesize", it) }
        if (isAudio) {
            out.put("vcodec", "none").put("acodec", codecs.firstOrNull().orEmpty().ifBlank { "none" }).put("abr", tbr)
        } else {
            out.put("vcodec", codecs.firstOrNull().orEmpty())
                .put("acodec", codecs.getOrNull(1) ?: "none")
                .put("width", f.optInt("width")).put("height", f.optInt("height"))
            if (f.optInt("fps") > 0) out.put("fps", f.optInt("fps"))
        }
        if (track != null) {
            out.put("language", track.optString("id").substringBefore('.'))
            out.put("language_preference", if (track.optBoolean("audioIsDefault")) 10 else -1)
            val tags = runCatching { String(java.util.Base64.getUrlDecoder().decode(f.optString("xtags").trimEnd('='))) }.getOrDefault("")
            when {
                "original" in tags -> out.put("format_note", "original")
                "dubbed-auto" in tags -> out.put("format_note", "dubbed-auto")
                "dubbed" in tags -> out.put("format_note", "dubbed")
            }
        }
        return out
    }

    // ---------------------------------------------------------------- Red

    private fun webClient() = JSONObject()
        .put("clientName", "WEB").put("clientVersion", WEB_VERSION).put("hl", "es")
        .apply { visitorData?.let { put("visitorData", it) } }

    /** POST a la API de YouTube; guarda el visitorData que venga. Lanza excepción si falla. */
    /** YouTube respondió con un código HTTP de error. */
    class HttpStatusException(val code: Int) : java.io.IOException("HTTP $code")

    /**
     * POST a la API de YouTube; guarda el visitorData que venga (salvo [keepVisitor] = false).
     * Lanza excepción si falla. Tiempos cortos: si YouTube no contesta rápido, mejor ir a yt-dlp.
     */
    internal fun post(endpoint: String, payload: JSONObject, headers: Map<String, String>, keepVisitor: Boolean = true): JSONObject {
        val connection = (URL("$ORIGIN/youtubei/v1/$endpoint?prettyPrint=false").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 4_000
            readTimeout = 5_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Origin", ORIGIN)
            visitorData?.let { setRequestProperty("X-Goog-Visitor-Id", it) }
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray()) }
            if (connection.responseCode != 200) throw HttpStatusException(connection.responseCode)
            val root = JSONObject(connection.inputStream.bufferedReader().readText())
            if (keepVisitor) root.optJSONObject("responseContext")?.optString("visitorData")?.ifBlank { null }?.let { fresh ->
                if (fresh != visitorData) {
                    visitorData = fresh
                    onVisitorData?.invoke(fresh)
                }
            }
            return root
        } finally {
            connection.disconnect()
        }
    }

    // ---------------------------------------------------------------- JSON

    private fun text(o: JSONObject?): String = o?.optString("simpleText")?.ifBlank { null } ?: runs(o)

    private fun runs(o: JSONObject?): String {
        val arr = o?.optJSONArray("runs") ?: return o?.optString("simpleText").orEmpty()
        return (0 until arr.length()).joinToString("") { arr.optJSONObject(it)?.optString("text").orEmpty() }
    }

    private fun largest(thumbs: JSONArray?): String? {
        thumbs ?: return null
        val url = (0 until thumbs.length()).mapNotNull { thumbs.optJSONObject(it) }
            .maxByOrNull { it.optInt("width") }?.optString("url")?.ifBlank { null } ?: return null
        return if (url.startsWith("//")) "https:$url" else url
    }

    internal fun findAll(node: Any?, key: String, out: MutableList<JSONObject> = mutableListOf()): List<JSONObject> {
        when (node) {
            is JSONObject -> for (k in node.keys()) {
                val child = node.opt(k)
                if (k == key && child is JSONObject) out += child else findAll(child, key, out)
            }
            is JSONArray -> for (i in 0 until node.length()) findAll(node.opt(i), key, out)
        }
        return out
    }

    internal fun findFirst(node: Any?, key: String): Any? {
        when (node) {
            is JSONObject -> {
                node.opt(key)?.let { return it }
                for (k in node.keys()) findFirst(node.opt(k), key)?.let { return it }
            }
            is JSONArray -> for (i in 0 until node.length()) findFirst(node.opt(i), key)?.let { return it }
        }
        return null
    }
}
