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
import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.library.Library
import com.lumen.downloader.library.toMediaEntry
import com.lumen.downloader.util.Prefs
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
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

    fun enqueue(info: MediaInfo, choice: DownloadChoice): String {
        val id = UUID.randomUUID().toString().take(12)
        val item = when (choice) {
            is DownloadChoice.Video -> DownloadItem(
                id = id, url = info.url, title = info.title, thumbnail = info.thumbnail,
                platform = info.platform, isAudio = false, qualityLabel = choice.option.label,
                height = choice.option.height, audioFormat = null, status = DlStatus.QUEUED,
                sizeBytes = choice.option.approxBytes,
            )
            is DownloadChoice.Audio -> DownloadItem(
                id = id, url = info.url, title = info.title, thumbnail = info.thumbnail,
                platform = info.platform, isAudio = true, qualityLabel = choice.format.label,
                height = null, audioFormat = choice.format.name, status = DlStatus.QUEUED,
            )
        }
        _items.update { listOf(item) + it }
        persist()
        start(id)
        return id
    }

    /** Varias descargas de una vez, por ejemplo una playlist. Devuelve cuántas se añadieron. */
    fun enqueueAll(entries: List<SearchResult>, choice: DownloadChoice): Int {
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

    private suspend fun performDownload(id: String) {
        val item = find(id) ?: return
        val dir = tempDir(id).apply { mkdirs() }
        set(id) { it.copy(status = DlStatus.DOWNLOADING, stage = null) }

        val request = Engine.newRequest(item.url).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("--no-warnings")
            addOption("-o", "${dir.absolutePath}/%(title).80B.%(ext)s")

            if (item.isAudio) {
                val fmt = runCatching { AudioFormat.valueOf(item.audioFormat ?: "") }
                    .getOrDefault(AudioFormat.MP3_192)
                addOption("-f", if (fmt == AudioFormat.M4A) "ba[ext=m4a]/ba/b" else "ba/b")
                addOption("-x")
                addOption("--audio-format", fmt.ext)
                fmt.kbps?.let { addOption("--audio-quality", "${it}K") }
                addOption("--embed-metadata")
            } else {
                addOption("-f", "bv*+ba/b")
                // Mejor calidad hasta la altura elegida, prefiriendo MP4/M4A (se reproduce en todo)
                addOption("-S", item.height?.let { "res:$it,ext:mp4:m4a" } ?: "ext:mp4:m4a")
                addOption("--merge-output-format", "mp4")
            }
        }

        var part = 0
        // yt-dlp informa muchas veces por segundo: se publica como mucho cada 250 ms (menos trabajo de pantalla)
        var lastProgressAt = 0L
        try {
            YoutubeDL.getInstance().execute(request, id) { progress, eta, line ->
                when {
                    line.startsWith("[download] Destination") -> part++
                    line.startsWith("[Merger]") ->
                        set(id) { it.copy(status = DlStatus.PROCESSING, stage = "Uniendo audio y video…", speed = null) }
                    line.startsWith("[ExtractAudio]") ->
                        set(id) { it.copy(status = DlStatus.PROCESSING, stage = "Convirtiendo audio…", speed = null) }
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
