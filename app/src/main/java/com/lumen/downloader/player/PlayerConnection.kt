package com.lumen.downloader.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.engine.StreamInfo
import com.lumen.downloader.library.MediaEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Foto del reproductor para la interfaz. La posición no va aquí: se consulta mientras se ve. */
data class PlaybackState(
    val mediaId: String? = null,
    val title: String = "",
    val subtitle: String = "",
    val artworkUri: Uri? = null,
    val isVideo: Boolean = false,
    val showPlayButton: Boolean = true,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val hasNext: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    /** ancho / alto del video; null mientras no se conoce */
    val aspectRatio: Float? = null,
    /** Alto real del video que suena (720, 360…); 0 si no se sabe */
    val videoHeight: Int = 0,
    /** Texto del subtítulo que toca mostrar ahora; null si no hay */
    val cues: String? = null,
    val error: String? = null,
) {
    val hasMedia: Boolean get() = mediaId != null
}

/**
 * Conexión de la interfaz con [PlaybackService]. Todos sus métodos se llaman desde el hilo
 * principal, que es lo que exige MediaController.
 */
@OptIn(UnstableApi::class)
class PlayerConnection(context: Context) {
    private val appContext = context.applicationContext

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _player = MutableStateFlow<Player?>(null)
    val player: StateFlow<Player?> = _player.asStateFlow()

    private var future: ListenableFuture<MediaController>? = null
    private var pendingAction: ((Player) -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    init {
        connect()
    }

    private fun connect() {
        if (future != null) return
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val pending = MediaController.Builder(appContext, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) = release()
            })
            .buildAsync()
        future = pending
        pending.addListener({
            if (future !== pending || pending.isCancelled) return@addListener
            val controller = try {
                pending.get()
            } catch (e: Exception) {
                Log.w(TAG, "could not connect to the playback service", e)
                future = null
                return@addListener
            }
            controller.addListener(listener)
            _player.value = controller
            publish(controller)
            pendingAction?.invoke(controller)
            pendingAction = null
        }, ContextCompat.getMainExecutor(appContext))
    }

    /** Ejecuta ahora, o en cuanto termine de conectar. */
    private fun withPlayer(action: (Player) -> Unit) {
        val current = _player.value
        if (current != null) {
            action(current)
        } else {
            pendingAction = action
            connect()
        }
    }

    fun release() {
        _player.value?.removeListener(listener)
        _player.value = null
        _state.value = PlaybackState()
        pendingAction = null
        future?.let { MediaController.releaseFuture(it) }
        future = null
    }

    // ---------------------------------------------------------------- Cola

    /** Reproduce [entry] usando [queue] (lo que se ve en pantalla) como cola. */
    fun play(entry: MediaEntry, queue: List<MediaEntry>) {
        val index = queue.indexOfFirst { it.id == entry.id }
        if (index < 0) return
        withPlayer { p ->
            val sameItem = p.currentMediaItem?.mediaId == entry.id && p.playerError == null
            if (sameItem && p.queueIds() == queue.map { it.id }) {
                // Ya está cargado: continúa donde iba en vez de empezar de nuevo
                if (Util.shouldShowPlayButton(p)) Util.handlePlayButtonAction(p)
            } else {
                // Mismo archivo desde otra lista: cambia la cola sin perder la posición
                val position = if (sameItem) p.currentPosition else 0L
                start(p, queue, index, position, shuffle = p.shuffleModeEnabled)
            }
        }
    }

    fun playAll(queue: List<MediaEntry>, shuffle: Boolean) {
        if (queue.isEmpty()) return
        val index = if (shuffle) queue.indices.random() else 0
        withPlayer { start(it, queue, index, 0L, shuffle) }
    }

    private fun start(p: Player, queue: List<MediaEntry>, index: Int, positionMs: Long, shuffle: Boolean) {
        p.shuffleModeEnabled = shuffle
        p.setPlaybackSpeed(1f)
        p.setMediaItems(queue.map { it.toMediaItem() }, index, positionMs)
        p.prepare()
        p.play()
    }

    /**
     * Reproduce un video de internet (vista previa) en el servicio: sigue con la pantalla bloqueada,
     * al navegar por la app y desde la notificación. [key] identifica el video.
     */
    /** Subtítulos con los que se cargó la vista previa actual (por id de la vista previa). */
    private var loadedSubtitle: Pair<String, PreviewSubtitle?>? = null

    /**
     * @param subtitle subtítulos a mostrar (null = sin subtítulos). Si el mismo video ya suena con otros
     *   subtítulos, se vuelve a cargar con los nuevos desde donde iba.
     */
    fun playStream(key: String, info: MediaInfo, stream: StreamInfo, subtitle: PreviewSubtitle? = null) {
        val id = streamId(key)
        withPlayer { p ->
            val same = p.currentMediaItem?.mediaId == id
            val sameSubtitle = loadedSubtitle?.first == id && loadedSubtitle?.second == subtitle
            val resumeAt = if (same) p.currentPosition else 0L
            if (same && p.playerError == null && sameSubtitle) {
                if (Util.shouldShowPlayButton(p)) Util.handlePlayButtonAction(p)
                return@withPlayer
            }
            val uri = Uri.parse(stream.videoUrl)
            val metadata = MediaMetadata.Builder()
                .setTitle(info.title)
                .setArtist(listOfNotNull(info.uploader, info.platform.label).joinToString(" · "))
                .setArtworkUri(info.thumbnail?.let(Uri::parse))
                .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                .build()
            val item = MediaItem.Builder()
                .setMediaId(id)
                .setUri(uri)
                .setRequestMetadata(
                    MediaItem.RequestMetadata.Builder()
                        .setMediaUri(uri)
                        .setExtras(StreamExtras.create(stream.audioUrl, stream.headers, subtitle))
                        .build()
                )
                .setMediaMetadata(metadata)
                .build()
            p.shuffleModeEnabled = false
            p.repeatMode = Player.REPEAT_MODE_OFF
            p.setPlaybackSpeed(1f)
            loadedSubtitle = id to subtitle
            p.setMediaItem(item, resumeAt)
            p.prepare()
            p.play()
        }
    }

    /** true si lo que suena es la vista previa de [key]. */
    fun isStreaming(key: String) = _state.value.mediaId == streamId(key)

    /** El enlace de la vista previa que suena ahora (sin descargar); null si es de la biblioteca. */
    fun streamingKey(): String? = _state.value.mediaId?.takeIf { it.startsWith("stream:") }?.removePrefix("stream:")

    /** Coloca [entry] justo después de lo que suena. */
    fun playNext(entry: MediaEntry) {
        withPlayer { p ->
            if (p.currentMediaItem == null) {
                start(p, listOf(entry), 0, 0L, shuffle = false)
            } else if (p.currentMediaItem?.mediaId != entry.id) {
                removeFromQueue(entry.id)
                p.addMediaItem(p.currentMediaItemIndex + 1, entry.toMediaItem())
            }
        }
    }

    fun addToQueue(entries: List<MediaEntry>) {
        if (entries.isEmpty()) return
        withPlayer { p ->
            if (p.currentMediaItem == null) {
                start(p, entries, 0, 0L, shuffle = false)
            } else {
                val queued = p.queueIds().toHashSet()
                p.addMediaItems(entries.filterNot { it.id in queued }.map { it.toMediaItem() })
            }
        }
    }

    /** Se usa al borrar el archivo del teléfono. */
    fun removeFromQueue(id: String) {
        val p = _player.value ?: return
        for (i in p.mediaItemCount - 1 downTo 0) {
            if (p.getMediaItemAt(i).mediaId == id) p.removeMediaItem(i)
        }
    }

    private fun Player.queueIds() = List(mediaItemCount) { getMediaItemAt(it).mediaId }

    // ---------------------------------------------------------------- Controles

    fun togglePlay() {
        _player.value?.let { Util.handlePlayPauseButtonAction(it) }
    }

    fun pause() {
        _player.value?.pause()
    }

    /** Si ya pasaron unos segundos reinicia la pista; si no, va a la anterior. */
    fun previous() {
        _player.value?.seekToPrevious()
    }

    fun next() {
        _player.value?.seekToNext()
    }

    fun seekBack() {
        _player.value?.seekBack()
    }

    fun seekForward() {
        _player.value?.seekForward()
    }

    fun seekTo(positionMs: Long) {
        _player.value?.seekTo(positionMs)
    }

    fun toggleShuffle() {
        _player.value?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    /** No repetir → repetir todo → repetir una. */
    fun cycleRepeatMode() {
        val p = _player.value ?: return
        p.repeatMode = when (p.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setSpeed(speed: Float) {
        _player.value?.setPlaybackSpeed(speed)
    }

    /** Detiene y vacía la cola; también quita la notificación. */
    fun stop() {
        _player.value?.run {
            stop()
            clearMediaItems()
        }
    }

    // ---------------------------------------------------------------- Estado

    private fun publish(p: Player) {
        val item = p.currentMediaItem
        val meta = p.mediaMetadata
        val size = p.videoSize
        _state.value = PlaybackState(
            mediaId = item?.mediaId,
            title = meta.title?.toString().orEmpty(),
            subtitle = meta.artist?.toString().orEmpty(),
            artworkUri = meta.artworkUri,
            isVideo = item?.mediaMetadata?.mediaType == MediaMetadata.MEDIA_TYPE_VIDEO,
            showPlayButton = Util.shouldShowPlayButton(p),
            isPlaying = p.isPlaying,
            isBuffering = p.playbackState == Player.STATE_BUFFERING,
            hasNext = p.hasNextMediaItem(),
            shuffle = p.shuffleModeEnabled,
            repeatMode = p.repeatMode,
            speed = p.playbackParameters.speed,
            aspectRatio = if (size.width > 0 && size.height > 0) {
                size.width * size.pixelWidthHeightRatio / size.height
            } else {
                null
            },
            videoHeight = minOf(size.width, size.height).takeIf { size.width > 0 } ?: 0,
            cues = if (p.isCommandAvailable(Player.COMMAND_GET_TEXT)) {
                p.currentCues.cues.mapNotNull { it.text?.toString()?.trim() }.filter { it.isNotEmpty() }
                    .joinToString("\n").ifEmpty { null }
            } else {
                null
            },
            error = p.playerError?.let(::errorMessage),
        )
    }

    private fun errorMessage(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            "El sitio no permitió reproducirlo. Puedes descargarlo igualmente."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> "Sin conexión. Revisa tu internet."
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        -> "No se encontró el archivo. Puede que se haya borrado o movido."
        else -> "Este teléfono no pudo reproducir el archivo. Prueba abrirlo con otra app."
    }

    private fun MediaEntry.toMediaItem(): MediaItem {
        val fileUri = Uri.parse(uri)
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(details)
            .setArtworkUri(thumbnail?.let(Uri::parse))
            .setMediaType(
                if (isAudio) MediaMetadata.MEDIA_TYPE_MUSIC else MediaMetadata.MEDIA_TYPE_VIDEO
            )
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(fileUri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(fileUri).build())
            .setMediaMetadata(metadata)
            .build()
    }

    private companion object {
        fun streamId(key: String) = "stream:$key"
        const val TAG = "LumenPlayer"
    }
}
