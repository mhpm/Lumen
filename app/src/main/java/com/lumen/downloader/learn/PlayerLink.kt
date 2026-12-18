package com.lumen.downloader.learn

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android solo deja ver qué reproducen otras apps a quien tiene "acceso a notificaciones".
 * Este servicio no hace nada más: existe para que el usuario pueda dar ese permiso a Lumen.
 */
class MediaListenerService : NotificationListenerService()

/**
 * Enlace con la app donde ves la película (Prime Video, Netflix…) por su control de
 * reproducción, el mismo que usan la notificación y los audífonos Bluetooth:
 * - cuando la pausas o le das play allá, [onState] avisa para que Lumen haga lo mismo;
 * - [play] / [pause] la controlan desde Lumen.
 * Prime no dice en qué minuto va (solo si está en play); si una app sí lo dice llega en positionMs.
 */
class PlayerLink(
    private val context: Context,
    /** playing, posición en ms (null si la app no la da) y hace cuánto pasó (ms) */
    private val onState: (playing: Boolean, positionMs: Long?, lagMs: Long) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, MediaListenerService::class.java)
    private var pkg: String? = null
    private var controllers: List<Pair<MediaController, MediaController.Callback>> = emptyList()
    private var active: MediaController? = null
    private var lastPlaying: Boolean? = null

    private val _linked = MutableStateFlow(false)
    /** Si se encontró la app y se está siguiendo su play/pausa. */
    val linked = _linked.asStateFlow()

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list.orEmpty()) }

    fun start(packageName: String) {
        if (pkg == packageName) return
        stop()
        if (!hasAccess(context)) return
        pkg = packageName
        runCatching {
            manager.addOnActiveSessionsChangedListener(sessionsChanged, component, main)
            attach(manager.getActiveSessions(component))
        }.onFailure { Log.w(TAG, "link failed", it) }
    }

    fun stop() {
        runCatching { manager.removeOnActiveSessionsChangedListener(sessionsChanged) }
        detach()
        pkg = null
        lastPlaying = null
    }

    fun play() = active?.transportControls?.play()
    fun pause() = active?.transportControls?.pause()

    private fun detach() {
        controllers.forEach { (c, cb) -> c.unregisterCallback(cb) }
        controllers = emptyList()
        active = null
        _linked.value = false
    }

    private fun attach(sessions: List<MediaController>) {
        detach()
        val target = pkg ?: return
        // Una app puede tener varias sesiones (Prime tiene tres): se escuchan todas y manda la que reproduce
        controllers = sessions.filter { it.packageName == target }.map { c ->
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = handle(c, state)
                override fun onSessionDestroyed() = Unit
            }
            c.registerCallback(cb, main)
            c to cb
        }
        active = controllers.map { it.first }.firstOrNull { it.playbackState?.state.isMediaState() }
            ?: controllers.firstOrNull()?.first
        _linked.value = active != null
        Log.i(TAG, "linked to $target: ${controllers.size} sessions")
    }

    private fun handle(controller: MediaController, state: PlaybackState?) {
        val s = state?.state ?: return
        if (!s.isMediaState()) return
        active = controller
        _linked.value = true
        val playing = s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_FAST_FORWARDING || s == PlaybackState.STATE_REWINDING
        val position = state.position.takeIf { it >= 0 }
        // Si solo es el aviso periódico de "sigo en play" y la app no da posición, no hay nada que hacer
        if (playing == lastPlaying && position == null) return
        lastPlaying = playing
        val lag = (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceIn(0, 2_000)
        onState(playing, position, lag)
    }

    private fun Int?.isMediaState() = this == PlaybackState.STATE_PLAYING || this == PlaybackState.STATE_PAUSED ||
        this == PlaybackState.STATE_BUFFERING || this == PlaybackState.STATE_STOPPED ||
        this == PlaybackState.STATE_FAST_FORWARDING || this == PlaybackState.STATE_REWINDING

    companion object {
        private const val TAG = "LumenLink"

        fun hasAccess(context: Context) =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }
}
