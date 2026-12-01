package com.lumen.downloader.download

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.lumen.downloader.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Mantiene vivas las descargas con la pantalla apagada y muestra el progreso. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val notifId = 4201
    private var collecting = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground(build("Preparando descargas…", null, 0, true))
        if (!collecting) {
            collecting = true
            scope.launch {
                var lastUpdate = 0L
                Downloads.items.collectLatest { list ->
                    val active = list.filter { it.status.isActive }
                    if (active.isEmpty()) {
                        ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@collectLatest
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastUpdate < 700) return@collectLatest // no saturar notificaciones
                    lastUpdate = now
                    val first = active.first()
                    val title = if (active.size == 1) first.title else "Descargando ${active.size} archivos"
                    val text = buildString {
                        append(first.stage ?: if (first.status == DlStatus.QUEUED) "En cola" else "Descargando")
                        first.speed?.let { append(" · $it") }
                    }
                    val indeterminate = first.status != DlStatus.DOWNLOADING
                    runCatching {
                        NotificationManagerCompat.from(this@DownloadService)
                            .notify(notifId, build(title, text, (first.progress * 100).toInt(), indeterminate))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun goForeground(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, notifId, n, type)
    }

    private fun build(title: String, text: String?, progress: Int, indeterminate: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, Downloads.CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, progress, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .build()
    }

    // Android 15+ limita los servicios dataSync a 6 h por día. Al agotarse hay que
    // detener el servicio enseguida o el sistema cierra la app con un error.
    override fun onTimeout(startId: Int, fgsType: Int) {
        Downloads.pauseAll()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
