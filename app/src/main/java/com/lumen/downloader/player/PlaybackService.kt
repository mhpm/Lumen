package com.lumen.downloader.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.lumen.downloader.MainActivity

/**
 * Dueño del reproductor. Al vivir en un servicio, la música sigue con la app cerrada o la
 * pantalla apagada. Media3 crea solo la notificación y los controles de la pantalla de bloqueo,
 * auriculares y Bluetooth.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            // Se pausa con llamadas u otras apps de audio, y al desconectar los auriculares
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            // NETWORK: mantiene el wifi activo con la pantalla apagada (videos de internet)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setMediaSourceFactory(StreamMediaSourceFactory(this))
            // Empieza a reproducir con 1 s en el búfer (por defecto 2.5 s): arranca antes
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 50_000, 1_000, 2_000)
                    .build()
            )
            .setSeekBackIncrementMs(SEEK_STEP_MS)
            .setSeekForwardIncrementMs(SEEK_STEP_MS)
            .build()

        // El requestCode propio evita pisar los PendingIntent de las notificaciones de descarga
        val openPlayer = PendingIntent.getActivity(
            this, REQUEST_OPEN_PLAYER,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openPlayer)
            .setCallback(Callback(packageName))
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private class Callback(private val ownPackage: String) : MediaSession.Callback {
        // La URI puede perderse al pasar del controlador a la sesión: se recupera de requestMetadata.
        // Archivos locales (content:// o file://) siempre; videos de internet (https) solo si los
        // pide la propia app Lumen, nunca otra app conectada a la sesión.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            val playable = mediaItems.mapNotNull { item ->
                val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
                val local = uri?.scheme == "content" || uri?.scheme == "file"
                val ownStream = uri?.scheme == "https" && controller.packageName == ownPackage &&
                    item.requestMetadata.extras?.getBoolean(StreamExtras.IS_STREAM) == true
                if (local || ownStream) {
                    item.buildUpon().setUri(uri).build()
                } else {
                    null
                }
            }
            return Futures.immediateFuture(playable)
        }
    }

    private companion object {
        const val REQUEST_OPEN_PLAYER = 7301
        const val SEEK_STEP_MS = 10_000L
    }
}
