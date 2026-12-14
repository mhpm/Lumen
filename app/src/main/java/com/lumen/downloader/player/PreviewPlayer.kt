package com.lumen.downloader.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.lumen.downloader.engine.StreamInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PreviewPlaybackState(
    val isPlaying: Boolean = false,
    val showPlayButton: Boolean = true,
    val isBuffering: Boolean = false,
    /** ancho / alto del video; null mientras no se conoce */
    val aspect: Float? = null,
    val muted: Boolean = false,
    val error: String? = null,
)

/**
 * Reproduce videos de internet ANTES de descargarlos. Es independiente del reproductor de la
 * biblioteca: no vive en segundo plano ni aparece en la notificación. Usar desde el hilo principal.
 */
@OptIn(UnstableApi::class)
class PreviewPlayer(context: Context) {
    private val appContext = context.applicationContext
    private var exo: ExoPlayer? = null
    private var currentKey: String? = null

    private val _player = MutableStateFlow<Player?>(null)
    val player: StateFlow<Player?> = _player.asStateFlow()

    private val _state = MutableStateFlow(PreviewPlaybackState())
    val state: StateFlow<PreviewPlaybackState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    private fun ensure(): ExoPlayer = exo ?: ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
            // Empieza a reproducir con 1 s en el búfer (por defecto 2.5 s): arranca antes
        .setLoadControl(
            DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 1_000, 2_000)
            .build()
        )
        .build()
        .also {
            it.addListener(listener)
            it.volume = if (_state.value.muted) 0f else 1f
            exo = it
            _player.value = it
        }

    /** @param key identifica el video; si ya está cargado, solo continúa. */
    fun play(key: String, stream: StreamInfo, loop: Boolean) {
        val p = ensure()
        p.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (key == currentKey && p.playerError == null) {
            if (Util.shouldShowPlayButton(p)) Util.handlePlayButtonAction(p)
            return
        }
        currentKey = key
        p.setMediaSource(stream.toMediaSource())
        p.prepare()
        p.play()
    }

    /** Reproduce un archivo del teléfono (por ejemplo, un estado de WhatsApp). */
    fun playLocal(key: String, uri: Uri, loop: Boolean) {
        val p = ensure()
        p.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (key == currentKey && p.playerError == null) {
            if (Util.shouldShowPlayButton(p)) Util.handlePlayButtonAction(p)
            return
        }
        currentKey = key
        p.setMediaItem(MediaItem.fromUri(uri))
        p.prepare()
        p.play()
    }

    fun togglePlay() {
        exo?.let { Util.handlePlayPauseButtonAction(it) }
    }

    fun pause() {
        exo?.pause()
    }

    fun seekTo(positionMs: Long) {
        exo?.seekTo(positionMs)
    }

    fun seekBack() {
        exo?.seekBack()
    }

    fun seekForward() {
        exo?.seekForward()
    }

    fun setMuted(muted: Boolean) {
        exo?.volume = if (muted) 0f else 1f
        _state.value = _state.value.copy(muted = muted)
    }

    /** Detiene y suelta el video actual (deja de usar datos). */
    fun stop() {
        currentKey = null
        exo?.run {
            stop()
            clearMediaItems()
        }
    }

    fun release() {
        exo?.run {
            removeListener(listener)
            release()
        }
        exo = null
        currentKey = null
        _player.value = null
    }

    private fun StreamInfo.toMediaSource(): MediaSource {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) })
        headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { http.setUserAgent(it.value) }
        val factory = ProgressiveMediaSource.Factory(http)
        val video = factory.createMediaSource(MediaItem.fromUri(videoUrl))
        return audioUrl?.let { MergingMediaSource(video, factory.createMediaSource(MediaItem.fromUri(it))) } ?: video
    }

    private fun publish(p: Player) {
        val size = p.videoSize
        _state.value = _state.value.copy(
            isPlaying = p.isPlaying,
            showPlayButton = Util.shouldShowPlayButton(p),
            isBuffering = p.playbackState == Player.STATE_BUFFERING,
            aspect = if (size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else null,
            error = p.playerError?.let(::errorMessage),
        )
    }

    private fun errorMessage(e: PlaybackException): String {
        val status = (e.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return when {
            status == 403 || status == 401 -> "El sitio no permitió la vista previa. Puedes descargarlo igualmente."
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Sin conexión. Revisa tu internet."
            else -> "No se pudo reproducir la vista previa. Puedes descargarlo igualmente."
        }
    }
}
