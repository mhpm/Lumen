package com.lumen.downloader.learn

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Permiso para oír el audio que suena en el teléfono (como al grabar la pantalla con "audio
 * interno", sin micrófono). Android exige que, mientras dure, haya un servicio en primer plano
 * con su aviso. Se mantiene un rato para no preguntar en cada sincronización, y se suelta al
 * quitar Lumen de recientes, salir de "Ver con Netflix o Prime", tocar "Detener" o tras
 * [IDLE_MS] sin usarlo.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class AudioCaptureService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            release()
            stopSelf()
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Sincronizar con la película", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Lumen puede oír el audio del teléfono")
            .setContentText("Solo escucha cuando tocas sincronizar. No usa el micrófono.")
            .setOngoing(true)
            .addAction(
                0, "Detener",
                PendingIntent.getService(
                    this, 1, Intent(this, AudioCaptureService::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()
        // El servicio debe estar en primer plano ANTES de pedir la proyección
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (resultCode != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("Android no dio el permiso de audio interno")
            projection.registerCallback(object : MediaProjection.Callback() {
                // El usuario la detuvo desde el sistema (o se cerró): ya no hay audio interno
                override fun onStop() {
                    if (_projection.value === projection) _projection.value = null
                    stopSelf()
                }
            }, Handler(Looper.getMainLooper()))
            _projection.value?.stop()
            _projection.value = projection
            markUsed()
            handler.removeCallbacks(idleCheck)
            handler.postDelayed(idleCheck, 60_000)
        } catch (e: Exception) {
            Log.w(TAG, "projection failed", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    // Si pasa un rato sin sincronizar, se suelta el permiso (y el aviso de "compartir pantalla")
    private val handler = Handler(Looper.getMainLooper())
    private val idleCheck = object : Runnable {
        override fun run() {
            if (_projection.value == null) return
            if (SystemClock.elapsedRealtime() - lastUsed > IDLE_MS) {
                Log.i(TAG, "idle: releasing")
                release()
                stopSelf()
            } else {
                handler.postDelayed(this, 60_000)
            }
        }
    }

    /** Al quitar Lumen de las apps recientes se suelta todo. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        release()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    private fun release() {
        handler.removeCallbacks(idleCheck)
        _projection.value?.stop()
        _projection.value = null
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LumenCapture"
        private const val CHANNEL = "audio_capture"
        private const val NOTIFICATION_ID = 4301
        private const val ACTION_STOP = "stop"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "data"

        /** Sin sincronizar durante este tiempo, se suelta el permiso */
        private const val IDLE_MS = 10 * 60_000L
        @Volatile private var lastUsed = 0L

        /** Se acaba de usar (escuchar): cuenta de nuevo el tiempo antes de soltarlo. */
        fun markUsed() {
            lastUsed = SystemClock.elapsedRealtime()
        }

        private val _projection = MutableStateFlow<MediaProjection?>(null)
        /** El permiso activo para oír el audio interno, o null. */
        val projection = _projection.asStateFlow()

        /** Con lo que respondió la ventana de permiso del sistema. */
        fun start(context: Context, resultCode: Int, data: Intent) {
            context.startForegroundService(
                Intent(context, AudioCaptureService::class.java)
                    .putExtra(EXTRA_RESULT_CODE, resultCode)
                    .putExtra(EXTRA_DATA, data)
            )
        }

        fun stop(context: Context) {
            if (_projection.value == null) return
            context.startService(Intent(context, AudioCaptureService::class.java).setAction(ACTION_STOP))
        }
    }
}
