package com.lumen.downloader.engine

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.lumen.downloader.util.Platform
import com.lumen.downloader.util.Prefs
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

sealed interface EngineStatus {
    data object Starting : EngineStatus
    data class Ready(val version: String?) : EngineStatus
    data class Updating(val version: String?) : EngineStatus
    data class Failed(val message: String) : EngineStatus
}

/**
 * Envoltura de yt-dlp (vía youtubedl-android). Todo lo pesado corre en Dispatchers.IO.
 */
object Engine {
    private const val TAG = "LumenEngine"
    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Starting)
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private lateinit var appContext: Context
    private val ydl get() = YoutubeDL.getInstance()

    fun init(context: Context, scope: CoroutineScope) {
        appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            try {
                // La primera vez descomprime Python + yt-dlp (unos segundos)
                ydl.init(appContext)
                FFmpeg.getInstance().init(appContext)
                _status.value = EngineStatus.Ready(version())
                maybeAutoUpdate()
            } catch (e: Exception) {
                Log.e(TAG, "init failed", e)
                _status.value = EngineStatus.Failed(e.message ?: "No se pudo iniciar yt-dlp")
            }
        }
    }

    /**
     * Toda petición a yt-dlp pasa por aquí. Sin --cache-dir, la librería añade --no-cache-dir y
     * yt-dlp vuelve a descargar el reproductor de YouTube y a resolver su firma en CADA análisis.
     * Con caché eso se hace una vez y se reutiliza: los análisis siguientes son mucho más rápidos.
     */
    fun newRequest(url: String): YoutubeDLRequest = YoutubeDLRequest(url).apply {
        addOption("--cache-dir", File(appContext.cacheDir, "yt-dlp").absolutePath)
    }

    private fun version(): String? = runCatching { ydl.version(appContext) }.getOrNull()

    private suspend fun awaitReady() {
        val s = status.first { it is EngineStatus.Ready || it is EngineStatus.Failed }
        if (s is EngineStatus.Failed) throw IllegalStateException(s.message)
    }

    private suspend fun maybeAutoUpdate() {
        val prefs = Prefs(appContext)
        val day = 24 * 3600 * 1000L
        if (prefs.autoUpdateEngine && System.currentTimeMillis() - prefs.lastEngineUpdate > day) {
            update()
        }
    }

    /** Actualiza yt-dlp a la última versión estable. Devuelve un mensaje legible. */
    suspend fun update(): String = withContext(Dispatchers.IO) {
        awaitReady()
        val before = version()
        _status.value = EngineStatus.Updating(before)
        try {
            val result = ydl.updateYoutubeDL(appContext, YoutubeDL.UpdateChannel._STABLE)
            Prefs(appContext).lastEngineUpdate = System.currentTimeMillis()
            val now = version()
            _status.value = EngineStatus.Ready(now)
            if (result.toString() == "ALREADY_UP_TO_DATE") "yt-dlp ya está al día ($now)"
            else "yt-dlp actualizado a $now"
        } catch (e: Exception) {
            Log.w(TAG, "update failed", e)
            _status.value = EngineStatus.Ready(before)
            "No se pudo actualizar: ${cleanError(e)}"
        }
    }

    // ---------------------------------------------------------------- Análisis

    suspend fun fetchInfo(url: String): MediaInfo = withContext(Dispatchers.IO) {
        awaitReady()
        val startedAt = SystemClock.elapsedRealtime()
        val req = newRequest(url).apply {
            addOption("--dump-single-json")
            addOption("--no-playlist")
            // Un post de Instagram solo con fotos no tiene video: sin esto yt-dlp lo daría por error
            if (Platform.fromUrl(url) == Platform.INSTAGRAM) addOption("--ignore-no-formats-error")
            addOption("--no-warnings")
        }
        val json = try {
            JSONObject(ydl.execute(req).out)
        } catch (e: Exception) {
            throw IllegalStateException(friendlyError(url, e))
        }
        Log.d(TAG, "análisis de $url: ${SystemClock.elapsedRealtime() - startedAt} ms")
        parseInfo(url, json)
    }

    private fun parseInfo(url: String, root: JSONObject): MediaInfo {
        // Carruseles de Instagram / playlists: usamos el primer elemento con video
        // Carruseles: el primer elemento con video es el que se descarga como video
        val entryArray = root.optJSONArray("entries")
        val entries = if (entryArray == null) emptyList() else (0 until entryArray.length()).mapNotNull { entryArray.optJSONObject(it) }
        val json = entries.firstOrNull { it.formatCount() > 0 } ?: root
        // Fotos: los elementos sin video (en un post de una sola foto, la raíz)
        val images = (entries.ifEmpty { listOf(root) })
            .mapIndexedNotNull { index, e -> if (e.formatCount() == 0) bestImage(e, index) else null }

        val formats = json.optJSONArray("formats") ?: JSONArray()
        var bestAudio: Long? = null
        val byHeight = sortedMapOf<Int, VideoOption>(reverseOrder())
        var anyVideo = false
        var anyAudio = false

        for (i in 0 until formats.length()) {
            val f = formats.getJSONObject(i)
            val vcodec = f.optString("vcodec", "")
            val acodec = f.optString("acodec", "")
            val size = f.optLong("filesize", 0).takeIf { it > 0 }
                ?: f.optLong("filesize_approx", 0).takeIf { it > 0 }
            val height = f.optInt("height", 0)
            val hasV = vcodec != "none" && (height > 0 || vcodec.isNotEmpty())
            val hasA = acodec != "none" && acodec.isNotEmpty()
            if (hasA) anyAudio = true
            if (hasA && !hasV && size != null) bestAudio = maxOf(bestAudio ?: 0L, size)
            if (hasV && height > 0) {
                anyVideo = true
                val fps = f.optDouble("fps", 0.0).toInt().takeIf { it > 0 }
                val prev = byHeight[height]
                byHeight[height] = VideoOption(
                    height = height,
                    fps = maxOf(prev?.fps ?: 0, fps ?: 0).takeIf { it > 0 },
                    approxBytes = listOfNotNull(prev?.approxBytes, size).maxOrNull(),
                )
            } else if (hasV) {
                anyVideo = true
            }
        }

        val onlyImages = formats.length() == 0 && images.isNotEmpty()

        // Tamaño aprox. = video + mejor audio (si el video viene sin audio)
        val options = byHeight.values
            .filter { it.height != null && it.height >= 144 }
            .map { it.copy(approxBytes = it.approxBytes?.plus(bestAudio ?: 0L)) }
            .ifEmpty { if (!onlyImages && (anyVideo || formats.length() == 0)) listOf(VideoOption(null, null, null)) else emptyList() }

        return MediaInfo(
            url = json.optString("webpage_url", url).ifBlank { url },
            id = json.optString("id"),
            title = json.optString("title").ifBlank { json.optString("description").take(80) }
                .ifBlank { "Video" },
            uploader = json.optString("uploader").ifBlank { json.optString("channel") }.ifBlank { null },
            thumbnail = json.optString("thumbnail").ifBlank { null },
            durationSec = json.optDouble("duration", 0.0).toLong(),
            platform = Platform.fromUrl(url),
            videoOptions = options,
            hasAudio = !onlyImages && (anyAudio || formats.length() == 0),
            bestAudioBytes = bestAudio,
            stream = pickStream(json, PREVIEW_MAX_HEIGHT),
            lowStream = pickStream(json, DATA_SAVER_MAX_HEIGHT),
            images = images,
            subtitles = parseSubtitles(json),
        )
    }

    /**
     * Subtítulos que se pueden mostrar en la vista previa: los que subió el autor y los automáticos
     * en el idioma original. Las traducciones automáticas de YouTube no llegan como archivo (son HLS).
     */
    private fun parseSubtitles(json: JSONObject): List<SubtitleTrack> {
        val spanish = java.util.Locale.forLanguageTag("es")
        fun label(code: String) = java.util.Locale.forLanguageTag(code).getDisplayName(spanish)
            .replaceFirstChar { it.titlecase(spanish) }.ifBlank { code }
        fun vtt(list: org.json.JSONArray?): String? = list?.let { l ->
            (0 until l.length()).mapNotNull { l.optJSONObject(it) }.firstOrNull { it.str("ext") == "vtt" }?.str("url")
        }?.takeIf { it.startsWith("https") }
        val tracks = mutableListOf<SubtitleTrack>()
        json.optJSONObject("subtitles")?.let { o ->
            o.keys().asSequence().filter { it != "live_chat" }.forEach { code ->
                vtt(o.optJSONArray(code))?.let { tracks += SubtitleTrack(code, label(code), it, auto = false) }
            }
        }
        json.optJSONObject("automatic_captions")?.let { o ->
            o.keys().asSequence().filter { it.endsWith("-orig") }.forEach { key ->
                val code = key.removeSuffix("-orig")
                vtt(o.optJSONArray(key))?.let { tracks += SubtitleTrack(code, "${label(code)} (automáticos)", it, auto = true) }
            }
        }
        // Español primero; los del autor antes que los automáticos
        return tracks.sortedWith(compareBy({ !it.lang.startsWith("es") }, { it.auto }, { it.label }))
    }

    // ---------------------------------------------------------------- Vista previa

    /** Altura máxima de la vista previa: se ve bien y gasta pocos datos. */
    private const val PREVIEW_MAX_HEIGHT = 720

    /** Calidad estándar para ahorrar datos móviles. */
    private const val DATA_SAVER_MAX_HEIGHT = 360

    /**
     * Elige qué reproducir antes de descargar. Prefiere H.264 (lo reproduce cualquier teléfono)
     * y archivos HTTP directos; descarta HLS y DASH, que necesitarían otros módulos.
     */
    private fun pickStream(json: JSONObject, maxHeight: Int): StreamInfo? {
        val baseHeaders = json.optJSONObject("http_headers").toHeaders()
        val array = json.optJSONArray("formats")
        val formats = if (array == null) emptyList() else (0 until array.length()).map { array.getJSONObject(it) }
        val direct = formats.filter { it.isDirectHttp() }
        if (direct.isEmpty()) {
            // Algunos sitios entregan un único archivo y su URL viene en la raíz
            if (formats.isNotEmpty() || !json.isDirectHttp()) return null
            return StreamInfo(json.str("url"), null, baseHeaders, json.optInt("width"), json.optInt("height"))
        }

        val muxed = direct.filter { it.hasVideo() && it.str("acodec") != "none" && it.fits(maxHeight) }
            .maxWithOrNull(compareBy<JSONObject>({ it.isH264() }, { it.optInt("height") }, { it.optDouble("tbr", 0.0) }))
        val videoOnly = direct.filter { it.hasVideo() && it.str("acodec") == "none" && it.fits(maxHeight) && it.isDecodable() }
            .maxWithOrNull(compareBy<JSONObject>({ it.optInt("height") }, { it.isH264() }, { it.optDouble("tbr", 0.0) }))
        val audioOnly = direct.filter { it.str("vcodec") == "none" && it.str("acodec").let { a -> a.isNotEmpty() && a != "none" } }
            .maxWithOrNull(
                compareBy<JSONObject>(
                    // Con doblajes, YouTube da una pista por idioma: primero la original (yt-dlp le da preferencia 10)
                    { it.optInt("language_preference", 0) },
                    { "original" in it.str("format_note").lowercase() },
                    { it.str("ext") == "m4a" },
                    { it.optDouble("abr", 0.0) },
                )
            )

        // Video y audio separados solo si así se ve mejor que el archivo combinado
        val split = videoOnly != null && audioOnly != null &&
            (muxed == null || videoOnly.optInt("height") > muxed.optInt("height"))
        val chosen = if (split) videoOnly!! else muxed ?: return null
        return StreamInfo(
            videoUrl = chosen.str("url"),
            audioUrl = if (split) audioOnly!!.str("url") else null,
            headers = chosen.optJSONObject("http_headers")?.toHeaders() ?: baseHeaders,
            width = chosen.optInt("width"),
            height = chosen.optInt("height"),
        )
    }

    /** Como optString, pero un valor null de JSON no se convierte en el texto "null". */
    private fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key)

    private fun JSONObject.isDirectHttp(): Boolean {
        val url = str("url")
        val protocol = str("protocol")
        return url.startsWith("http") && (protocol.isEmpty() || protocol == "https" || protocol == "http") &&
            ".m3u8" !in url
    }

    private fun JSONObject.hasVideo(): Boolean {
        val codec = str("vcodec")
        return codec != "none" && (codec.isNotEmpty() || optInt("height") > 0)
    }

    private fun JSONObject.fits(maxHeight: Int) = optInt("height") <= maxHeight

    private fun JSONObject.isH264() = str("vcodec").lowercase().let { it.startsWith("avc") || it.startsWith("h264") }

    /** AV1 no lo decodifican muchos teléfonos: se evita. */
    private fun JSONObject.isDecodable(): Boolean {
        val codec = str("vcodec").lowercase()
        return codec.isEmpty() || listOf("avc", "h264", "vp9", "vp09", "hev", "hvc", "h265").any { codec.startsWith(it) }
    }

    private fun JSONObject?.toHeaders(): Map<String, String> {
        this ?: return emptyMap()
        return keys().asSequence()
            .filterNot { it.equals("Accept-Encoding", true) || it.equals("Range", true) }
            .associateWith { optString(it) }
    }

    // ---------------------------------------------------------------- Búsqueda

    suspend fun searchYouTube(query: String, limit: Int = 25): List<SearchResult> =
        flatEntries("ytsearch$limit:$query").mapNotNull(::youtubeResult)

    /**
     * Solo canciones, como en YouTube Music: pistas oficiales de audio, no videoclips.
     * El buscador rápido de YouTube Music solo da el título (el artista aparece al abrirla).
     */
    suspend fun searchMusic(query: String, limit: Int = 30): List<SearchResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        // Sección "songs" del buscador de YouTube Music
        return flatEntries("https://music.youtube.com/search?q=$q&sp=EgWKAQIIAWoKEAoQAxAEEAkQBQ%3D%3D", playlistEnd = limit)
            .mapNotNull(::youtubeResult)
            .map { it.copy(channel = null, isShort = false) }
    }

    /** Videos cortos. Los que YouTube marca como Short aparecen primero. */
    suspend fun searchShorts(query: String, limit: Int = 40): List<SearchResult> =
        flatEntries("ytsearch$limit:$query #shorts").mapNotNull(::youtubeResult)
            .filter { it.isShort || it.durationSec in 1..180 }
            .sortedByDescending { it.isShort }
            .map { it.copy(isShort = true) }

    /**
     * Videos públicos de una cuenta de TikTok. TikTok no permite buscar por palabras
     * sin iniciar sesión, así que se busca por usuario.
     */
    suspend fun tiktokProfile(handle: String, limit: Int = 30): List<SearchResult> {
        val entries = try {
            flatEntries("https://www.tiktok.com/@$handle", playlistEnd = limit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("No se pudo abrir @$handle. Revisa el nombre y que la cuenta sea pública.")
        }
        return entries.mapNotNull { e ->
            val id = e.str("id")
            val url = listOf(e.str("url"), e.str("webpage_url")).firstOrNull { it.startsWith("http") }
                ?: if (id.isNotBlank()) "https://www.tiktok.com/@$handle/video/$id" else return@mapNotNull null
            SearchResult(
                id = id.ifBlank { url },
                url = url,
                title = e.str("title").ifBlank { e.str("description") }.ifBlank { "Video de @$handle" },
                channel = "@$handle",
                durationSec = e.optDouble("duration", 0.0).toLong(),
                views = e.optLong("view_count", -1).takeIf { it >= 0 },
                thumbnail = bestThumbnail(e),
                platform = Platform.TIKTOK,
                isShort = true,
            )
        }
    }

    private suspend fun flatEntries(target: String, playlistEnd: Int? = null): List<JSONObject> =
        withContext(Dispatchers.IO) {
            awaitReady()
            val req = newRequest(target).apply {
                addOption("--flat-playlist")
                addOption("--dump-single-json")
                addOption("--no-warnings")
                playlistEnd?.let { addOption("--playlist-end", it.toString()) }
            }
            val json = try {
                JSONObject(ydl.execute(req).out)
            } catch (e: Exception) {
                throw IllegalStateException(if (isNetworkError(e)) NO_CONNECTION else "La búsqueda falló: ${cleanError(e)}")
            }
            val entries = json.optJSONArray("entries") ?: return@withContext emptyList()
            (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
        }

    private fun youtubeResult(e: JSONObject): SearchResult? {
        val id = e.str("id")
        if (id.length != 11) return null // descarta canales y playlists
        val url = e.str("url").takeIf { "/shorts/" in it } ?: "https://www.youtube.com/watch?v=$id"
        return SearchResult(
            id = id,
            url = url,
            title = e.str("title"),
            channel = e.str("channel").ifBlank { e.str("uploader") }.ifBlank { null },
            durationSec = e.optDouble("duration", 0.0).toLong(),
            views = e.optLong("view_count", -1).takeIf { it >= 0 },
            thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            platform = Platform.YOUTUBE,
            isShort = "/shorts/" in url,
        )
    }

    private fun bestThumbnail(e: JSONObject): String? {
        e.str("thumbnail").takeIf { it.startsWith("http") }?.let { return it }
        val list = e.optJSONArray("thumbnails") ?: return null
        return (list.length() - 1 downTo 0).firstNotNullOfOrNull { i ->
            list.optJSONObject(i)?.str("url")?.takeIf { it.startsWith("http") }
        }
    }

    private fun JSONObject.formatCount() = optJSONArray("formats")?.length() ?: 0

    /** La foto en su mayor resolución (yt-dlp las lista como miniaturas). */
    private fun bestImage(e: JSONObject, index: Int): ImageItem? {
        val list = e.optJSONArray("thumbnails")
        val candidates = if (list == null) emptyList() else (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        val best = candidates.filter { it.str("url").startsWith("https") }
            .maxByOrNull { it.optInt("width") * it.optInt("height").coerceAtLeast(1) }
        if (best != null) return ImageItem(index, best.str("url"), best.optInt("width"), best.optInt("height"))
        return e.str("thumbnail").takeIf { it.startsWith("https") }?.let { ImageItem(index, it, 0, 0) }
    }

    // ---------------------------------------------------------------- Playlists

    /** Playlists de YouTube que coinciden con la búsqueda. */
    suspend fun searchPlaylists(query: String, limit: Int = 20): List<SearchResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        // sp=EgIQAw== es el filtro "Tipo: playlist" del buscador de YouTube
        return flatEntries("https://www.youtube.com/results?search_query=$q&sp=EgIQAw%3D%3D", playlistEnd = limit)
            .mapNotNull(::playlistResult)
    }

    private fun playlistResult(e: JSONObject): SearchResult? {
        val id = e.str("id")
        if (id.isBlank() || "list=" !in e.str("url")) return null
        return SearchResult(
            id = id,
            url = "https://www.youtube.com/playlist?list=$id",
            title = e.str("title").ifBlank { "Playlist sin título" },
            channel = e.str("channel").ifBlank { e.str("uploader") }.ifBlank { null }
                // En las listas de la cuenta YouTube pone este texto en lugar del autor
                ?.takeUnless { it.equals("View full playlist", true) || it.equals("Ver playlist completa", true) },
            durationSec = 0,
            views = null,
            thumbnail = bestThumbnail(e),
            platform = Platform.YOUTUBE,
            isPlaylist = true,
        )
    }

    // ---------------------------------------------------------------- Canales

    /** Canales de YouTube que coinciden con la búsqueda. */
    suspend fun searchChannels(query: String, limit: Int = 20): List<SearchResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        // sp=EgIQAg== es el filtro "Tipo: canal" del buscador de YouTube
        return flatEntries("https://www.youtube.com/results?search_query=$q&sp=EgIQAg%3D%3D", playlistEnd = limit)
            .mapNotNull(::channelResult)
            .distinctBy { it.url }
    }

    private fun channelResult(e: JSONObject): SearchResult? {
        val channelId = e.str("channel_id").ifBlank { e.str("id") }
        val url = e.str("url").takeIf { u -> "youtube.com/" in u && listOf("/channel/", "/@", "/c/", "/user/").any { it in u } }
            ?: if (channelId.startsWith("UC")) "https://www.youtube.com/channel/$channelId" else return null
        val handle = listOf(e.str("uploader_id"), e.str("channel_handle")).firstOrNull { it.startsWith("@") }
        return SearchResult(
            id = channelId.ifBlank { url },
            url = url,
            title = e.str("channel").ifBlank { e.str("title") }.ifBlank { handle ?: "Canal" },
            channel = handle,
            durationSec = 0,
            views = null,
            thumbnail = channelAvatar(e),
            platform = Platform.YOUTUBE,
            isChannel = true,
            subscribers = e.optLong("channel_follower_count", -1).takeIf { it >= 0 },
        )
    }

    /** Foto del canal. YouTube a veces la da sin "https:" (//yt3…). */
    private fun channelAvatar(e: JSONObject): String? {
        val list = e.optJSONArray("thumbnails") ?: return absolute(e.str("thumbnail"))
        val candidates = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        val avatar = candidates.firstOrNull { it.str("id") == "avatar_uncropped" }
            ?: candidates.filter { it.optInt("width") == it.optInt("height") }.maxByOrNull { it.optInt("width") }
            ?: candidates.lastOrNull()
        return absolute(avatar?.str("url").orEmpty())
    }

    private fun absolute(url: String): String? = when {
        url.startsWith("https://") -> url
        url.startsWith("//") -> "https:$url"
        else -> null
    }

    /**
     * Una página del contenido de un canal. yt-dlp lee YouTube por tramos y se detiene al llegar
     * a [start] + [count]: nunca se descargan los miles de videos de un canal grande de una vez.
     */
    suspend fun channelPage(channelUrl: String, tab: ChannelTab, start: Int, count: Int): ChannelPage {
        require(tab != ChannelTab.HOME) { "Inicio se arma con las otras pestañas" }
        val url = channelUrl.substringBefore('?').trimEnd('/') + "/" + tab.path
        val root = try {
            flatRoot(url, playlistEnd = null, playlistItems = "$start:${start + count - 1}")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val raw = e.message.orEmpty().lowercase()
            throw IllegalStateException(
                when {
                    "does not have" in raw -> "Este canal no tiene ${tab.label.lowercase()}."
                    "sin conexión" in raw || isNetworkError(e) -> NO_CONNECTION
                    else -> "No se pudo cargar el canal. Revisa tu conexión."
                }
            )
        }
        val entries = root.optJSONArray("entries")
        val raw = if (entries == null) emptyList() else (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
        val items = when (tab) {
            ChannelTab.HOME -> emptyList()
            ChannelTab.VIDEOS, ChannelTab.SHORTS -> raw.mapNotNull(::youtubeResult).map {
                // Miniatura mediana (320 px): suficiente para listas y mucho más liviana
                if (tab == ChannelTab.VIDEOS) it.copy(thumbnail = "https://i.ytimg.com/vi/${it.id}/mqdefault.jpg") else it
            }
            ChannelTab.PLAYLISTS, ChannelTab.RELEASES -> raw.mapNotNull(::playlistResult)
        }.distinctBy { it.url }
        val avatarList = root.optJSONArray("thumbnails")
        val avatar = if (avatarList == null) null else (0 until avatarList.length()).mapNotNull { avatarList.optJSONObject(it) }
            .firstOrNull { it.str("id") == "avatar_uncropped" }?.str("url")?.let(::absolute)
        return ChannelPage(
            info = ChannelInfo(
                name = root.str("channel").ifBlank { root.str("uploader") }.ifBlank { root.str("title").substringBeforeLast(" - ") },
                handle = root.str("uploader_id").takeIf { it.startsWith("@") },
                subscribers = root.optLong("channel_follower_count", -1).takeIf { it >= 0 },
                avatar = avatar,
            ),
            items = items,
            // Si llegaron menos de los pedidos, ya no hay más
            endReached = raw.size < count,
        )
    }

    // ---------------------------------------------------------------- Cuenta de YouTube

    /**
     * Una página de una sección de la cuenta (historial, listas…). Es la única petición que usa
     * las cookies de la sesión; yt-dlp las actualiza en el mismo archivo si YouTube las renueva.
     */
    suspend fun accountFeed(feed: AccountFeed, cookies: File, start: Int, count: Int): ChannelPage {
        val root = try {
            flatRoot(feed.url, playlistEnd = null, playlistItems = "$start:${start + count - 1}", cookies = cookies)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val raw = e.message.orEmpty().lowercase()
            throw IllegalStateException(
                when {
                    "sin conexión" in raw || isNetworkError(e) -> NO_CONNECTION
                    "sign in" in raw || "login" in raw || "cookies" in raw || "private" in raw -> SESSION_EXPIRED
                    "does not exist" in raw || "does not have" in raw -> "Esta sección está vacía."
                    else -> "No se pudo cargar: ${cleanError(e)}"
                }
            )
        }
        val entries = root.optJSONArray("entries")
        val raw = if (entries == null) emptyList() else (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
        val items = raw.mapNotNull { e ->
            val url = e.str("url")
            when {
                "list=" in url -> playlistResult(e)
                e.str("id").length == 11 -> youtubeResult(e)
                else -> channelResult(e)
            }
        }.filterNot { it.title.isBlank() || it.title == "[Private video]" || it.title == "[Deleted video]" }
            .distinctBy { it.url }
        return ChannelPage(
            info = ChannelInfo(name = feed.label, handle = null, subscribers = null, avatar = null),
            items = items,
            endReached = raw.size < count,
        )
    }

    const val SESSION_EXPIRED = "Tu sesión de YouTube expiró o no es válida. Vuelve a iniciar sesión."

    /** Videos de una playlist (hasta [limit]). */
    /** @param cookies sesión de YouTube, para playlists privadas de la cuenta (las públicas no la necesitan) */
    suspend fun fetchPlaylist(url: String, limit: Int = 200, cookies: File? = null): PlaylistContent {
        val root = flatRoot(url, limit, cookies = cookies)
        val entries = root.optJSONArray("entries")
        val items = if (entries == null) emptyList() else (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
            .mapNotNull(::youtubeResult)
            // Videos privados o eliminados aparecen sin título
            .filterNot { it.title.isBlank() || it.title == "[Private video]" || it.title == "[Deleted video]" }
            // Una playlist puede tener el mismo video dos veces: las listas necesitan elementos únicos
            .distinctBy { it.url }
        return PlaylistContent(
            title = root.str("title").ifBlank { "Playlist" },
            channel = root.str("channel").ifBlank { root.str("uploader") }.ifBlank { null },
            items = items,
        )
    }

    private suspend fun flatRoot(
        target: String,
        playlistEnd: Int?,
        /** Tramo "inicio:fin" (desde 1), para cargar por páginas */
        playlistItems: String? = null,
        /** Sesión de YouTube: solo para las secciones de la cuenta */
        cookies: File? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        awaitReady()
        val req = newRequest(target).apply {
            cookies?.let { addOption("--cookies", it.absolutePath) }
            addOption("--flat-playlist")
            addOption("--dump-single-json")
            addOption("--no-warnings")
            playlistEnd?.let { addOption("--playlist-end", it.toString()) }
            playlistItems?.let {
                addOption("--playlist-items", it)
                // Procesa la lista a medida que llega en vez de leerla completa
                addOption("--lazy-playlist")
            }
        }
        try {
            JSONObject(ydl.execute(req).out)
        } catch (e: Exception) {
            throw IllegalStateException(if (isNetworkError(e)) NO_CONNECTION else "No se pudo abrir: ${cleanError(e)}")
        }
    }

    // ---------------------------------------------------------------- Errores

    fun cleanError(e: Throwable): String {
        val msg = e.message ?: e.toString()
        val line = msg.lines().lastOrNull { it.contains("ERROR") } ?: msg.lines().firstOrNull() ?: msg
        return line.substringAfter("ERROR:").replace(Regex("""\[[^\]]+]\s*\S+:\s*"""), "").trim().take(220)
    }

    fun friendlyError(url: String, e: Throwable): String {
        val raw = (e.message ?: "").lowercase()
        val p = Platform.fromUrl(url)
        return when {
            ("login" in raw || "cookies" in raw || "rate-limit" in raw || "private" in raw) &&
                (p == Platform.INSTAGRAM || p == Platform.FACEBOOK || p == Platform.TIKTOK) ->
                "${p.label} no deja ver esta publicación sin iniciar sesión. Lumen solo puede descargar contenido público."
            "unsupported url" in raw ->
                "Ese enlace no es de un video. Abre un video, reel o post específico."
            "sign in to confirm" in raw ->
                "YouTube pidió verificación. Actualiza yt-dlp en Ajustes y reintenta."
            isNetworkError(e) -> NO_CONNECTION
            else -> cleanError(e)
        }
    }

    const val NO_CONNECTION = "Sin conexión o el sitio no respondió. Revisa tu internet y reintenta."

    /** Fallos de red (sin internet, DNS, tiempo agotado): yt-dlp los da en inglés y con detalles técnicos. */
    fun isNetworkError(e: Throwable): Boolean {
        val raw = (e.message ?: "").lowercase()
        return listOf(
            "unable to download", "network", "timed out", "no address associated", "name or service not known",
            "temporary failure in name resolution", "errno 7", "connection reset", "connection refused",
            "failed to resolve", "transporterror",
        ).any { it in raw }
    }
}
