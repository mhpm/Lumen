package com.lumen.downloader.download

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.lumen.downloader.MainActivity
import com.lumen.downloader.engine.AudioFormat
import com.lumen.downloader.engine.DownloadChoice
import com.lumen.downloader.engine.Engine
import com.lumen.downloader.engine.ImageItem
import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.learn.Lessons
import com.lumen.downloader.learn.Transcripts
import com.lumen.downloader.library.Library
import com.lumen.downloader.library.toMediaEntry
import com.lumen.downloader.util.Prefs
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Gestor de descargas: cola, progreso, pausa/reanudar (yt-dlp continúa los .part),
 * historial persistente y guardado en la galería.
 */
object Downloads {
    private const val TAG = "LumenDownloads"
    const val CHANNEL_PROGRESS = "downloads"
    const val CHANNEL_DONE = "downloads_done"

    /** Pedazos que se bajan a la vez de cada archivo. */
    private const val PARALLEL_PIECES = 4

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val jobs = ConcurrentHashMap<String, Job>()
    private val pauseRequested = ConcurrentHashMap.newKeySet<String>()
    private lateinit var permits: Semaphore
    private val storeLock = Any()
    private val speedRegex = Regex("""at\s+([\d.]+\s*[KMG]i?B/s)""")

    private val storeFile get() = File(app.filesDir, "downloads.json")
    private fun tempDir(id: String) = File(app.cacheDir, "dl/$id")

    private val loaded = CompletableDeferred<Unit>()

    /** Espera a que el historial guardado esté en memoria. */
    suspend fun awaitLoaded() = loaded.await()

    fun init(context: Context) {
        app = context.applicationContext
        permits = Semaphore(Prefs(app).maxParallel)
        // El historial se lee en segundo plano: la app abre sin esperar al disco (antes bloqueaba el arranque)
        scope.launch {
            val saved = runCatching {
                val arr = JSONArray(storeFile.readText())
                (0 until arr.length()).map { DownloadItem.fromJson(arr.getJSONObject(it)) }
            }.getOrDefault(emptyList())
                // Lo que estaba en curso cuando se cerró la app queda en pausa
                .map { if (it.status.isActive) it.copy(status = DlStatus.PAUSED) else it }
            // Lo añadido mientras se leía (por ejemplo, un enlace compartido) se conserva arriba
            _items.update { current -> current + saved.filterNot { s -> current.any { it.id == s.id } } }
            loaded.complete(Unit)
        }
    }

    // ---------------------------------------------------------------- API pública

    /** @param learn preparar Aprender inglés al terminar (lo eligió el usuario en la hoja de descarga) */
    fun enqueue(info: MediaInfo, choice: DownloadChoice, learn: Boolean = false): String {
        val id = UUID.randomUUID().toString().take(12)
        analyzed[id] = info
        val item = when (choice) {
            is DownloadChoice.Video -> DownloadItem(
                id = id, url = info.url, title = info.title, thumbnail = info.thumbnail,
                platform = info.platform, isAudio = false, qualityLabel = choice.option.label,
                height = choice.option.height, audioFormat = null, status = DlStatus.QUEUED,
                sizeBytes = choice.option.approxBytes,
                playlistIndex = info.videoIndex,
                learn = learn,
                audioLanguage = info.audioLanguage,
            )
            is DownloadChoice.Audio -> DownloadItem(
                id = id, url = info.url, title = info.title, thumbnail = info.thumbnail,
                platform = info.platform, isAudio = true, qualityLabel = choice.format.label,
                height = null, audioFormat = choice.format.name, status = DlStatus.QUEUED,
                playlistIndex = info.videoIndex,
                learn = learn,
                audioLanguage = info.audioLanguage,
            )
        }
        _items.update { listOf(item) + it }
        persist()
        start(id)
        return id
    }

    /** Videos elegidos de un carrusel de Instagram, cada uno en su mejor calidad. */
    fun enqueueCarouselVideos(info: MediaInfo, videos: List<ImageItem>): Int {
        val created = videos.filter { it.isVideo }.map { v ->
            DownloadItem(
                id = UUID.randomUUID().toString().take(12),
                url = info.url, title = "${info.title} (${v.index + 1})", thumbnail = v.url, platform = info.platform,
                isAudio = false, qualityLabel = "Mejor calidad", height = null, audioFormat = null,
                status = DlStatus.QUEUED, playlistIndex = v.index + 1,
            )
        }
        if (created.isEmpty()) return 0
        _items.update { created + it }
        persist()
        created.forEach { start(it.id) }
        return created.size
    }

    /** Varias descargas de una vez, por ejemplo una playlist. Devuelve cuántas se añadieron. */
    /** @param learn por defecto, lo elegido en Ajustes (estas descargas no pasan por la hoja) */
    fun enqueueAll(entries: List<SearchResult>, choice: DownloadChoice, learn: Boolean = Prefs(app).learnOnDownload): Int {
        val created = entries.map { r ->
            DownloadItem(
                id = UUID.randomUUID().toString().take(12),
                url = r.url, title = r.title, thumbnail = r.thumbnail, platform = r.platform,
                isAudio = choice is DownloadChoice.Audio,
                qualityLabel = when (choice) {
                    is DownloadChoice.Audio -> choice.format.label
                    is DownloadChoice.Video -> choice.option.label
                },
                height = (choice as? DownloadChoice.Video)?.option?.height,
                audioFormat = (choice as? DownloadChoice.Audio)?.format?.name,
                status = DlStatus.QUEUED,
                learn = learn,
            )
        }
        if (created.isEmpty()) return 0
        _items.update { created + it }
        persist()
        created.forEach { start(it.id) }
        return created.size
    }

    fun pause(id: String) {
        val item = find(id) ?: return
        if (!item.status.isActive) return
        pauseRequested.add(id)
        if (item.status == DlStatus.QUEUED) jobs[id]?.cancel()
        runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        set(id, persist = true) { it.copy(status = DlStatus.PAUSED, speed = null) }
    }

    fun pauseAll() {
        // Primero las que están en cola, para que ninguna arranque al liberarse un cupo
        _items.value.filter { it.status.isActive }
            .sortedByDescending { it.status == DlStatus.QUEUED }
            .forEach { pause(it.id) }
    }

    fun resume(id: String) {
        val item = find(id) ?: return
        if (item.status == DlStatus.PAUSED || item.status == DlStatus.FAILED) start(id)
    }

    /** Cancela si está en curso y lo quita del historial. No borra el archivo ya guardado. */
    fun remove(id: String) {
        if (find(id) == null) return
        pauseRequested.add(id)
        jobs[id]?.cancel()
        runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        scope.launch { tempDir(id).deleteRecursively() }
        _items.update { list -> list.filterNot { it.id == id } }
        persist()
    }

    /** Los archivos se borraron: se quitan también del historial. */
    fun forgetFiles(uris: Set<String>) {
        if (uris.isEmpty()) return
        _items.update { list -> list.filterNot { it.fileUri in uris } }
        persist()
    }

    fun clearFinished() {
        _items.update { list -> list.filterNot { it.status == DlStatus.DONE } }
        persist()
    }

    fun find(id: String) = _items.value.firstOrNull { it.id == id }

    // ---------------------------------------------------------------- Ejecución

    private fun start(id: String) {
        pauseRequested.remove(id)
        set(id, persist = true) { it.copy(status = DlStatus.QUEUED, error = null, speed = null) }
        startService()
        jobs[id]?.cancel()
        jobs[id] = scope.launch {
            permits.withPermit { performDownload(id) }
        }
    }

    private fun buildRequest(item: DownloadItem, dir: File, embedCover: Boolean, info: File?) = Engine.newRequest(item.url).apply {
        // Ya analizado al elegir la calidad: yt-dlp no lo vuelve a pedir a YouTube y empieza al instante
        if (info != null) addOption("--load-info-json", info.absolutePath)
        // Varios pedazos a la vez: más rápido, sobre todo con datos móviles y en sitios que
        // entregan el video en muchos fragmentos pequeños (Facebook, Instagram, X…)
        addOption("--concurrent-fragments", PARALLEL_PIECES.toString())
        if (item.playlistIndex != null) {
            // Un elemento concreto de un carrusel (Instagram): solo ese, no el post entero
            addOption("--playlist-items", item.playlistIndex.toString())
        } else {
            addOption("--no-playlist")
        }
        addOption("--no-mtime")
        addOption("--no-warnings")
        addOption("-o", "${dir.absolutePath}/%(title).80B.%(ext)s")

        if (item.isAudio) {
            val fmt = runCatching { AudioFormat.valueOf(item.audioFormat ?: "") }
                .getOrDefault(AudioFormat.MP3_192)
            // Si la pista "original" es un señuelo casi mudo, se baja la que tiene la canción completa
            val lang = item.audioLanguage?.let { "[language=$it]" }.orEmpty()
            addOption(
                "-f",
                when {
                    lang.isEmpty() -> if (fmt == AudioFormat.M4A) "ba[ext=m4a]/ba/b" else "ba/b"
                    fmt == AudioFormat.M4A -> "ba[ext=m4a]$lang/ba$lang/ba[ext=m4a]/ba/b"
                    else -> "ba$lang/ba/b"
                },
            )
            addOption("-x")
            addOption("--audio-format", fmt.ext)
            fmt.kbps?.let { addOption("--audio-quality", "${it}K") }
            addOption("--embed-metadata")
            if (embedCover) {
                // Portada dentro del archivo: se ve en cualquier app de música. Se recorta cuadrada
                // desde el centro (las miniaturas de YouTube son 16:9 con la carátula en medio).
                addOption("--embed-thumbnail")
                addOption("--convert-thumbnails", "jpg")
                addOption(
                    "--ppa",
                    "ThumbnailsConvertor+FFmpeg_o:-c:v mjpeg -qmin 1 -qscale:v 2 " +
                        "-vf crop=\"'if(gt(ih,iw),iw,ih)':'if(gt(iw,ih),ih,iw)'\"",
                )
            }
        } else {
            val lang = item.audioLanguage?.let { "[language=$it]" }.orEmpty()
            addOption("-f", if (lang.isEmpty()) "bv*+ba/b" else "bv*+ba$lang/bv*+ba/b")
            // Mejor calidad hasta la altura elegida, prefiriendo MP4/M4A (se reproduce en todo)
            addOption("-S", item.height?.let { "res:$it,ext:mp4:m4a" } ?: "ext:mp4:m4a")
            addOption("--merge-output-format", "mp4")
        }
    }

    private suspend fun performDownload(id: String) {
        val item = find(id) ?: return
        val dir = tempDir(id).apply { mkdirs() }
        set(id) { it.copy(status = DlStatus.DOWNLOADING, stage = null) }

        var part = 0
        // yt-dlp informa muchas veces por segundo: se publica como mucho cada 250 ms (menos trabajo de pantalla)
        var lastProgressAt = 0L
        try {
            val callback: (Float, Long, String) -> Unit = { progress, eta, line ->
                when {
                    line.startsWith("[download] Destination") -> part++
                    line.startsWith("[Merger]") ->
                        set(id) { it.copy(status = DlStatus.PROCESSING, stage = "Uniendo audio y video…", speed = null) }
                    line.startsWith("[ExtractAudio]") ->
                        set(id) { it.copy(status = DlStatus.PROCESSING, stage = "Convirtiendo audio…", speed = null) }
                    line.startsWith("[EmbedThumbnail]") ->
                        set(id) { it.copy(status = DlStatus.PROCESSING, stage = "Añadiendo la portada…", speed = null) }
                }
                val now = android.os.SystemClock.elapsedRealtime()
                if (progress >= 0 && line.startsWith("[download]") && "%" in line &&
                    (progress >= 100f || now - lastProgressAt >= 250)
                ) {
                    lastProgressAt = now
                    val speed = speedRegex.find(line)?.groupValues?.get(1)?.replace(" ", "")
                    val stage = when {
                        item.isAudio -> null
                        part >= 2 -> "Audio"
                        part == 1 -> "Video"
                        else -> null
                    }
                    set(id) {
                        it.copy(
                            status = DlStatus.DOWNLOADING,
                            progress = (progress / 100f).coerceIn(0f, 1f),
                            etaSec = eta, speed = speed ?: it.speed, stage = stage,
                        )
                    }
                }
            }

            var info = if (item.playlistIndex == null) Engine.savedInfo(item.url) else null
            var embedCover = item.isAudio
            while (true) {
                try {
                    YoutubeDL.getInstance().execute(buildRequest(item, dir, embedCover, info), id, callback)
                    break
                } catch (e: YoutubeDLException) {
                    if (pauseRequested.contains(id)) throw e
                    val raw = e.message.orEmpty()
                    when {
                        // Los enlaces del análisis guardado pudieron caducar: se analiza de nuevo
                        info != null -> {
                            Log.w(TAG, "saved analysis failed for $id, analyzing again", e)
                            Engine.forgetInfo(item.url)
                            info = null
                        }
                        // Si solo falló poner la portada, el audio se baja igual sin ella (mejor que no tenerlo)
                        embedCover && ("thumbnail" in raw.lowercase() || "EmbedThumbnail" in raw) -> {
                            Log.w(TAG, "cover embedding failed for $id, retrying without cover", e)
                            embedCover = false
                        }
                        else -> throw e
                    }
                    dir.listFiles()?.forEach { it.deleteRecursively() }
                    part = 0
                }
            }

            val output = dir.listFiles()
                ?.filter { f ->
                    f.isFile && !f.name.endsWith(".part") && !f.name.endsWith(".ytdl") &&
                        !f.name.contains(".temp") && !f.name.endsWith(".webp") && !f.name.endsWith(".jpg")
                }
                ?.maxByOrNull { it.length() }
                ?: throw IllegalStateException("yt-dlp terminó pero no generó archivo")

            set(id) { it.copy(status = DlStatus.PROCESSING, stage = "Guardando en la galería…", speed = null) }
            val saved = MediaSaver.save(app, output, item.isAudio)
            dir.deleteRecursively()
            set(id, persist = true) {
                it.copy(
                    status = DlStatus.DONE, progress = 1f, stage = null, speed = null,
                    fileUri = saved.uri.toString(), mime = saved.mime, sizeBytes = saved.size,
                )
            }
            // Si esto fallara, la próxima sincronización de la biblioteca lo recoge
            find(id)?.toMediaEntry()?.let { entry ->
                runCatching { Library.add(entry) }
                    .onFailure { Log.w(TAG, "could not add to library", it) }
            }
            notifyDone(find(id))
            if (item.learn && item.platform == com.lumen.downloader.util.Platform.YOUTUBE) prepareLesson(id, item)
        } catch (e: Exception) {
            if (pauseRequested.remove(id)) {
                // Pausa o eliminación pedida por el usuario: no es un error
                if (find(id) != null) set(id, persist = true) { it.copy(status = DlStatus.PAUSED, speed = null) }
            } else if (e is CancellationException) {
                throw e
            } else {
                Log.w(TAG, "download $id failed", e)
                set(id, persist = true) {
                    it.copy(status = DlStatus.FAILED, error = Engine.friendlyError(item.url, e), speed = null)
                }
            }
        } finally {
            currentCoroutineContext()[Job]?.let { jobs.remove(id, it) }
        }
    }

    // ---------------------------------------------------------------- Aprender inglés sin internet

    /** Lo que ya se analizó al elegir la calidad: evita volver a pedírselo a yt-dlp. */
    private val analyzed = java.util.concurrent.ConcurrentHashMap<String, MediaInfo>()

    private val _lessonStatus = MutableStateFlow<Map<String, String>>(emptyMap())
    /**
     * Lecciones que se están preparando: id de la descarga → cómo va ("Traduciendo… 40 de 900").
     * Las de videos largos tardan minutos: el reproductor lo muestra en vez de no ofrecer nada.
     */
    val lessonStatus: StateFlow<Map<String, String>> = _lessonStatus.asStateFlow()

    private fun setLessonStatus(id: String, text: String?) =
        _lessonStatus.update { if (text == null) it - id else it + (id to text) }

    /** Lecciones de a una: una playlist de 50 canciones no lanza 50 análisis a la vez. */
    private val lessonLimit = kotlinx.coroutines.sync.Semaphore(1)

    /**
     * Para algo descargado antes de que existiera esta función: arma su lección ahora (con internet).
     * Devuelve un mensaje para el usuario.
     */
    suspend fun prepareLessonNow(mediaId: String): String {
        val item = find(mediaId) ?: return "No se encontró el enlace original de este archivo."
        if (item.platform != com.lumen.downloader.util.Platform.YOUTUBE) return "Solo funciona con videos de YouTube."
        _lessonStatus.value[mediaId]?.let { return "La lección ya se está preparando: $it" }
        setLessonStatus(mediaId, "Preparando la lección…")
        return try {
            val info = Engine.fetchInfo(item.url)
            if (!Transcripts.canLearn(info)) return "Este video no tiene subtítulos en inglés."
            val lesson = Lessons.build(app, info, progress = { _, status, _ -> status?.let { setLessonStatus(mediaId, it) } })
            Lessons.save(app, mediaId, lesson)
            "Lección lista: ábrelo y toca el birrete 🎓 para aprender inglés"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "No se pudo preparar la lección"
        } finally {
            setLessonStatus(mediaId, null)
        }
    }

    /**
     * Guarda la transcripción en inglés (o la letra, si es una canción) y su traducción junto al
     * archivo descargado, para usar Aprender inglés sin internet. Si no hay, no hace nada.
     */
    private fun prepareLesson(id: String, item: DownloadItem) {
        val known = analyzed.remove(id)
        setLessonStatus(id, "Preparando la lección…")
        scope.launch {
            lessonLimit.withPermit {
                val progress: suspend (List<com.lumen.downloader.learn.Line>, String?, String) -> Unit =
                    { _, status, _ -> status?.let { setLessonStatus(id, it) } }
                try {
                    var info = known ?: Engine.fetchInfo(item.url)
                    if (!Transcripts.canLearn(info)) return@withPermit
                    val lesson = try {
                        Lessons.build(app, info, progress)
                    } catch (e: Lessons.NoTranscriptException) {
                        // Los enlaces de subtítulos caducan: con un análisis nuevo se intenta otra vez
                        if (known == null) throw e
                        info = Engine.fetchInfoFull(item.url)
                        Lessons.build(app, info, progress)
                    }
                    Lessons.save(app, id, lesson)
                    Log.i(TAG, "lesson saved for $id (${lesson.lines.size} lines)")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.i(TAG, "no lesson for $id: ${e.message}")
                } finally {
                    setLessonStatus(id, null)
                }
            }
        }
    }

    // ---------------------------------------------------------------- Helpers

    private fun set(id: String, persist: Boolean = false, f: (DownloadItem) -> DownloadItem) {
        _items.update { list -> list.map { if (it.id == id) f(it) else it } }
        if (persist) persist()
    }

    private fun persist() {
        scope.launch {
            // Nunca se escribe antes de leer: se perdería el historial guardado
            loaded.await()
            synchronized(storeLock) {
                // Se toma la lista más reciente aquí dentro: una escritura vieja no pisa a una nueva
                val snapshot = _items.value
                val arr = JSONArray()
                snapshot.forEach { arr.put(it.toJson()) }
                val tmp = File(storeFile.path + ".tmp")
                tmp.writeText(arr.toString())
                tmp.renameTo(storeFile)
            }
        }
    }

    private fun startService() {
        try {
            ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
        } catch (e: Exception) {
            Log.w(TAG, "could not start foreground service", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun notifyDone(item: DownloadItem?) {
        item ?: return
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            app, item.id.hashCode(),
            Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(app, CHANNEL_DONE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(if (item.isAudio) "Audio listo" else "Video listo")
            .setContentText(item.title)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(app).notify(item.id.hashCode(), n)
    }
}
