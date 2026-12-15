package com.lumen.downloader.engine

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.lumen.downloader.account.YoutubeAccount
import com.lumen.downloader.util.Platform
import com.lumen.downloader.util.Prefs
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
        // El camino rápido a YouTube recuerda su identificador de visitante entre sesiones
        YoutubeDirect.visitorData = Prefs(appContext).visitorData
        YoutubeDirect.onVisitorData = { Prefs(appContext).visitorData = it }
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

    /** Espera a que yt-dlp y FFmpeg estén listos (la primera vez se descomprimen). */
    suspend fun ready() = awaitReady()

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

    suspend fun fetchInfo(url: String): MediaInfo = fetchInfoFast(url) ?: fetchInfoFull(url)

    /**
     * Camino rápido: YouTube directo (medio segundo), sin esperar a que yt-dlp esté listo. null si
     * no es un video de YouTube o YouTube no lo da por aquí. No se guarda para la descarga (no es un
     * análisis de yt-dlp): ver [prepareDownload].
     */
    suspend fun fetchInfoFast(url: String): MediaInfo? {
        val id = YoutubeDirect.videoId(url) ?: return null
        val startedAt = SystemClock.elapsedRealtime()
        val json = YoutubeDirect.player(id) ?: return null
        val info = withContext(Dispatchers.Default) {
            runCatching { parseInfo(url, json).copy(direct = true) }
                .onFailure { Log.w(TAG, "direct info unreadable for $url", it) }.getOrNull()
        } ?: return null
        Log.d(SPEED, "info direct ${SystemClock.elapsedRealtime() - startedAt} ms")
        return info
    }

    /**
     * Deja listo el análisis de yt-dlp que usa la descarga ("Descargar" empieza sin esperarlo).
     * Para lo que llegó por el camino rápido; si ya hay uno reciente, no hace nada.
     */
    suspend fun prepareDownload(url: String) {
        if (savedInfo(url) != null) return
        runCatching { fetchInfoFull(url) }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            Log.w(TAG, "could not prepare download for $url", it)
        }
    }

    /**
     * El análisis completo de yt-dlp (más lento). Para lo que el camino rápido no sirve, como los
     * subtítulos de Aprender inglés, y para dejar lista la descarga.
     */
    suspend fun fetchInfoFull(url: String): MediaInfo = withContext(Dispatchers.IO) {
        val startedAt = SystemClock.elapsedRealtime()
        awaitReady()
        val req = newRequest(url).apply {
            addOption("--dump-single-json")
            addOption("--no-playlist")
            // Un post de Instagram solo con fotos no tiene video: sin esto yt-dlp lo daría por error
            if (Platform.fromUrl(url) == Platform.INSTAGRAM) addOption("--ignore-no-formats-error")
            addOption("--no-warnings")
        }
        val out = try {
            ydl.execute(req).out
        } catch (e: Exception) {
            throw IllegalStateException(friendlyError(url, e))
        }
        val json = JSONObject(out)
        Log.d(TAG, "análisis de $url: ${SystemClock.elapsedRealtime() - startedAt} ms")
        Log.d(SPEED, "info ytdlp ${SystemClock.elapsedRealtime() - startedAt} ms")
        // Se guarda para que "Descargar" no tenga que volver a analizar (ahorra varios segundos)
        if (Platform.fromUrl(url) == Platform.YOUTUBE && !json.has("entries")) {
            runCatching { saveInfo(url, out) }.onFailure { Log.w(TAG, "could not keep analysis", it) }
        }
        parseInfo(url, json)
    }

    // ---------------------------------------------------------------- Análisis guardado

    /**
     * Los enlaces de descarga de YouTube duran unas 6 horas: el análisis se reutiliza solo durante
     * la mitad, con margen. Si aun así ya no sirve, la descarga lo vuelve a pedir (ver Downloads).
     */
    private const val INFO_MAX_AGE_MS = 3 * 3600 * 1000L

    private fun infoDir() = File(appContext.cacheDir, "info")

    private fun infoFile(url: String): File {
        val hash = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(infoDir(), "$hash.json")
    }

    private fun saveInfo(url: String, json: String) {
        val dir = infoDir().apply { mkdirs() }
        // Limpieza de paso: lo viejo ya no sirve
        val oldest = System.currentTimeMillis() - INFO_MAX_AGE_MS
        dir.listFiles()?.filter { it.lastModified() < oldest }?.forEach { it.delete() }
        val target = infoFile(url)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(json)
        tmp.renameTo(target)
    }

    /** El análisis reciente de [url] para pasárselo a yt-dlp con --load-info-json; null si no hay. */
    fun savedInfo(url: String): File? =
        infoFile(url).takeIf { it.length() > 0 && System.currentTimeMillis() - it.lastModified() < INFO_MAX_AGE_MS }

    fun forgetInfo(url: String) {
        infoFile(url).delete()
    }

    internal fun parseInfo(url: String, root: JSONObject): MediaInfo {
        // Carruseles (Instagram): el primer elemento con video es el que se descarga con "Video"
        val entryArray = root.optJSONArray("entries")
        val entries = if (entryArray == null) emptyList() else (0 until entryArray.length()).mapNotNull { entryArray.optJSONObject(it) }
        val firstVideo = entries.indexOfFirst { it.formatCount() > 0 }
        val json = entries.getOrNull(firstVideo) ?: root
        // Todo el contenido del post: fotos y, en un carrusel, también sus videos (cada uno se puede elegir)
        val images = if (entries.size > 1) {
            entries.mapIndexedNotNull { index, e -> if (e.formatCount() == 0) bestImage(e, index) else carouselVideo(e, index) }
        } else {
            entries.ifEmpty { listOf(root) }.mapIndexedNotNull { index, e -> if (e.formatCount() == 0) bestImage(e, index) else null }
        }

        val formats = json.optJSONArray("formats") ?: JSONArray()
        val duration = json.optDouble("duration", 0.0)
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
                // Facebook, Instagram y otros no dan el tamaño: se calcula con la tasa de bits y la duración
                ?: f.optDouble("tbr", 0.0).takeIf { it > 0 && duration > 0 }?.let { (it * 1000 / 8 * duration).toLong() }
            // La calidad (720p, 1080p…) es el lado corto: un video vertical de 720x1280 es 720p, no 1280p.
            // yt-dlp elige la resolución igual (-S res usa el lado corto), así se baja lo que se eligió.
            val width = f.optInt("width", 0)
            val height = f.optInt("height", 0).let { h -> if (width in 1 until h) width else h }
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

        val audioLanguage = decoyAudio((0 until formats.length()).mapNotNull { formats.optJSONObject(it) })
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
            stream = pickStream(json, PREVIEW_MAX_HEIGHT, audioLanguage),
            lowStream = pickStream(json, DATA_SAVER_MAX_HEIGHT, audioLanguage),
            images = images,
            subtitles = parseSubtitles(json),
            videoIndex = if (entries.size > 1 && firstVideo >= 0) firstVideo + 1 else null,
            track = json.str("track").ifBlank { null },
            artist = json.str("artist").ifBlank { json.str("creator") }.ifBlank { null }?.substringBefore(","),
            isMusic = json.str("track").isNotBlank() ||
                (0 until (json.optJSONArray("categories")?.length() ?: 0)).any { json.optJSONArray("categories")?.optString(it) == "Music" },
            audioLanguage = audioLanguage,
            channelUrl = if (Platform.fromUrl(url) == Platform.YOUTUBE) channelLink(json) else null,
            likes = json.optLong("like_count", -1).takeIf { it >= 0 },
            publishedAt = json.optLong("timestamp", 0).takeIf { it > 0 } ?: uploadDate(json.str("upload_date")),
        )
    }

    /**
     * Algunos canales suben música con una pista "original" casi muda (suena unos segundos y calla
     * otros tantos) y esconden la canción completa en las pistas "dobladas", para que YouTube no
     * detecte los derechos de autor. Eso se nota en el audio Opus, que pesa según lo que suena: la
     * original pesa mucho menos que las demás. En ese caso devuelve el idioma de la pista a usar
     * (inglés si existe); si la original es normal, null.
     */
    internal fun decoyAudio(formats: List<JSONObject>): String? {
        val opus = formats.filter { it.str("vcodec") == "none" && it.str("acodec") == "opus" && it.str("language").isNotEmpty() }
        val original = opus.filter { it.optInt("language_preference", 0) > 0 || "original" in it.str("format_note").lowercase() }
        if (original.isEmpty()) return null
        val originalLang = original.first().str("language")
        val dubs = opus.filter { it.str("language") != originalLang }
        if (dubs.isEmpty()) return null
        // Misma calidad (mismo formato base, p. ej. 251) en la original y en los doblajes
        val decoy = original.any { o ->
            val base = o.str("format_id").substringBefore('-')
            val others = dubs.filter { it.str("format_id").substringBefore('-') == base }.map { it.optDouble("abr", 0.0) }.sorted()
            val median = others.getOrNull(others.size / 2) ?: return@any false
            median > 0 && o.optDouble("abr", 0.0) < median * 0.6
        }
        if (!decoy) return null
        val langs = dubs.map { it.str("language") }.distinct()
        return langs.firstOrNull { it == "en" } ?: langs.firstOrNull { it.startsWith("en") }
            ?: langs.firstOrNull { it.substringBefore('-') == java.util.Locale.getDefault().language } ?: langs.first()
    }

    /** "20261123" → segundos desde 1970 (mediodía UTC, la hora no se sabe). */
    private fun uploadDate(s: String): Long? {
        if (s.length != 8 || !s.all(Char::isDigit)) return null
        return runCatching {
            java.time.LocalDate.of(s.take(4).toInt(), s.substring(4, 6).toInt(), s.takeLast(2).toInt())
                .atTime(12, 0).toEpochSecond(java.time.ZoneOffset.UTC)
        }.getOrNull()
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
    private fun pickStream(json: JSONObject, maxHeight: Int, audioLanguage: String? = null): StreamInfo? {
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
        val originalLanguage = json.str("language").substringBefore('-')
        val audioOnly = direct.filter { it.str("vcodec") == "none" && it.str("acodec").let { a -> a.isNotEmpty() && a != "none" } }
            .maxWithOrNull(
                compareBy<JSONObject>(
                    // La original es un señuelo casi mudo: la canción está en otra pista
                    { audioLanguage != null && it.str("language") == audioLanguage },
                    // Con doblajes, YouTube da una pista por idioma: primero la original (yt-dlp le da preferencia 10)
                    { it.optInt("language_preference", 0) },
                    { "original" in it.str("format_note").lowercase() },
                    // Los doblajes automáticos solo traen la voz: entre frases no se oye nada
                    { "dubbed" !in it.str("format_note").lowercase() },
                    // Si YouTube no marca cuál es la original, la del idioma del video
                    { originalLanguage.isNotEmpty() && it.str("language").substringBefore('-') == originalLanguage },
                    { it.str("ext") == "m4a" },
                    { it.optDouble("abr", 0.0) },
                )
            )

        // Video y audio separados solo si así se ve mejor que el archivo combinado
        val split = videoOnly != null && audioOnly != null &&
            (muxed == null || videoOnly.optInt("height") > muxed.optInt("height") || audioLanguage != null)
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

    /** Etiqueta del registro de tiempos (adb logcat -s LumenSpeed). */
    private const val SPEED = "LumenSpeed"

    suspend fun searchYouTube(query: String, limit: Int = 25): List<SearchResult> {
        val startedAt = SystemClock.elapsedRealtime()
        YoutubeDirect.search(query, shorts = false)?.let {
            Log.d(SPEED, "search videos direct ${SystemClock.elapsedRealtime() - startedAt} ms")
            return it
        }
        return searchYouTubeSlow(query, limit).also {
            Log.d(SPEED, "search videos ytdlp ${SystemClock.elapsedRealtime() - startedAt} ms")
        }
    }

    private suspend fun searchYouTubeSlow(query: String, limit: Int): List<SearchResult> = coroutineScope {
        // La foto de cada canal no viene en lo que da yt-dlp: se pide aparte, al mismo tiempo
        val avatars = async { YoutubeWeb.channelAvatars(query) }
        val results = flatEntries("ytsearch$limit:$query").mapNotNull(::youtubeResult)
        val byVideo = avatars.await()
        results.map { r -> byVideo[r.id]?.let { r.copy(channelAvatar = it) } ?: r }
    }

    /**
     * Solo canciones, como en YouTube Music: pistas oficiales de audio, no videoclips.
     * El buscador rápido de YouTube Music solo da el título (el artista aparece al abrirla).
     */
    suspend fun searchMusic(query: String, limit: Int = 30): List<SearchResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        // Sección "songs" del buscador de YouTube Music
        return coroutineScope {
            // Artista, álbum y reproducciones no vienen en lo que da yt-dlp: se piden aparte, al mismo tiempo
            val details = async { YoutubeWeb.songDetails(query) }
            val results = flatEntries("https://music.youtube.com/search?q=$q&sp=EgWKAQIIAWoKEAoQAxAEEAkQBQ%3D%3D", playlistEnd = limit)
                .mapNotNull(::youtubeResult)
            val byVideo = details.await()
            results.map { r ->
                val song = byVideo[r.id]
                r.copy(channel = song?.artist, album = song?.album, plays = song?.plays, isShort = false, publishedAt = null)
            }
        }
    }

    /** Videos cortos. Los que YouTube marca como Short aparecen primero. */
    suspend fun searchShorts(query: String, limit: Int = 40): List<SearchResult> {
        val startedAt = SystemClock.elapsedRealtime()
        YoutubeDirect.search(query, shorts = true)?.let {
            Log.d(SPEED, "search shorts direct ${SystemClock.elapsedRealtime() - startedAt} ms")
            return it
        }
        return searchShortsSlow(query, limit).also {
            Log.d(SPEED, "search shorts ytdlp ${SystemClock.elapsedRealtime() - startedAt} ms")
        }
    }

    private suspend fun searchShortsSlow(query: String, limit: Int): List<SearchResult> =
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

    /** Copia temporal de la sesión de YouTube para una búsqueda en YouTube, o null sin sesión. */
    private fun sessionCopy(target: String): File? {
        val youtube = target.startsWith("ytsearch") || "youtube.com/" in target
        if (!youtube || !YoutubeAccount.signedIn.value) return null
        return runCatching {
            val dir = File(appContext.cacheDir, "search_session").apply { mkdirs() }
            YoutubeAccount.cookieFile.copyTo(File.createTempFile("s", ".txt", dir), overwrite = true)
        }.getOrNull()
    }

    private suspend fun flatEntries(target: String, playlistEnd: Int? = null): List<JSONObject> =
        withContext(Dispatchers.IO) {
            awaitReady()
            fun request(cookies: File?) = newRequest(target).apply {
                cookies?.let { addOption("--cookies", it.absolutePath) }
                // Fecha aproximada de cada video ("hace 8 días"), que YouTube da en los resultados
                if (target.startsWith("ytsearch") || "youtube.com/" in target) {
                    addOption("--extractor-args", "youtubetab:approximate_date")
                }
                addOption("--flat-playlist")
                addOption("--dump-single-json")
                addOption("--no-warnings")
                playlistEnd?.let { addOption("--playlist-end", it.toString()) }
            }
            // Con la sesión de YouTube los resultados salen personalizados como en la app (historial,
            // idiomas que ves, suscripciones) sin limitarlos a un idioma. Se usa una copia de las
            // cookies: varias búsquedas corren a la vez y yt-dlp reescribe el archivo al terminar.
            val session = sessionCopy(target)
            val json = try {
                try {
                    JSONObject(ydl.execute(request(session)).out)
                } catch (e: Exception) {
                    if (session == null || isNetworkError(e)) throw e
                    // Sesión vencida o rechazada: la búsqueda funciona igual sin ella
                    Log.w(TAG, "search with session failed, retrying without it", e)
                    JSONObject(ydl.execute(request(null)).out)
                }
            } catch (e: Exception) {
                throw IllegalStateException(if (isNetworkError(e)) NO_CONNECTION else "La búsqueda falló: ${cleanError(e)}")
            } finally {
                session?.delete()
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
            publishedAt = e.optLong("timestamp", 0).takeIf { it > 0 },
            channelUrl = channelLink(e),
        )
    }

    /** Página del canal de YouTube de un video, con su id (UC…) que no cambia aunque cambie el @nombre. */
    internal fun channelLink(e: JSONObject): String? {
        val id = e.str("channel_id")
        if (id.startsWith("UC")) return "https://www.youtube.com/channel/$id"
        return listOf(e.str("channel_url"), e.str("uploader_url"))
            .firstOrNull { u -> "youtube.com/" in u && listOf("/channel/", "/@", "/c/", "/user/").any { it in u } }
    }

    private fun bestThumbnail(e: JSONObject): String? {
        e.str("thumbnail").takeIf { it.startsWith("http") }?.let { return it }
        val list = e.optJSONArray("thumbnails") ?: return null
        return (list.length() - 1 downTo 0).firstNotNullOfOrNull { i ->
            list.optJSONObject(i)?.str("url")?.takeIf { it.startsWith("http") }
        }
    }

    /** Un video dentro de un carrusel: se muestra con su miniatura. */
    private fun carouselVideo(e: JSONObject, index: Int): ImageItem? {
        val thumb = bestThumbnail(e) ?: return null
        return ImageItem(
            index = index, url = thumb, width = e.optInt("width"), height = e.optInt("height"),
            isVideo = true, durationSec = e.optDouble("duration", 0.0).toLong(),
        )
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
    suspend fun channelPage(
        channelUrl: String,
        tab: ChannelTab,
        start: Int,
        count: Int,
        /** Fecha aproximada de cada video ("hace 3 semanas"): la usa el análisis del canal */
        withDates: Boolean = false,
    ): ChannelPage {
        require(tab != ChannelTab.HOME) { "Inicio se arma con las otras pestañas" }
        val url = channelUrl.substringBefore('?').trimEnd('/') + "/" + tab.path
        val root = try {
            flatRoot(url, playlistEnd = null, playlistItems = "$start:${start + count - 1}", approximateDate = withDates)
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
    /** Canciones de un Mix que se muestran (YouTube los alarga sin fin mientras escuchas). */
    private const val MIX_SIZE = 50

    /**
     * Los Mix (listas "RD…" que YouTube arma solo) responden "This playlist type is unviewable" al
     * abrirlos como playlist, pero se pueden leer desde el video con el que empiezan:
     * watch?v=<video>&list=RD<video>. Devuelve ese enlace, o null si [url] no es un Mix.
     * Las listas "RDCLAK…" son álbumes de YouTube Music y sí se abren como playlist.
     */
    internal fun mixWatchUrl(url: String): String? {
        val query = url.substringAfter('?', "").substringBefore('#')
        val params = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val list = params["list"]?.takeIf { it.startsWith("RD") && !it.startsWith("RDCLAK") } ?: return null
        val video = params["v"]?.takeIf { it.length == 11 }
            ?: list.takeLast(11).takeIf { list.length >= 13 && Regex("[A-Za-z0-9_-]{11}").matches(it) }
            ?: return null
        return "https://www.youtube.com/watch?v=$video&list=$list"
    }

    suspend fun fetchPlaylist(url: String, limit: Int = 200, cookies: File? = null): PlaylistContent {
        // Los Mix de YouTube no se abren como playlist; desde su primer video sí (y son casi infinitos)
        val mix = mixWatchUrl(url)
        val root = flatRoot(mix ?: url, if (mix != null) minOf(limit, MIX_SIZE) else limit, cookies = cookies)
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
        approximateDate: Boolean = false,
    ): JSONObject = withContext(Dispatchers.IO) {
        awaitReady()
        val req = newRequest(target).apply {
            cookies?.let { addOption("--cookies", it.absolutePath) }
            if (approximateDate) addOption("--extractor-args", "youtubetab:approximate_date")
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
