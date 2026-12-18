package com.lumen.downloader.ui.learn

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.lumen.downloader.MainActivity
import com.lumen.downloader.ui.theme.LumenTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Modo burbuja: la frase de la película flota encima de Prime o Netflix en pantalla completa.
 * Es una ventana de Lumen sobre las demás apps (permiso "Mostrar sobre otras apps") que se puede
 * arrastrar y encoger. Lee todo de la película abierta en [CompanionViewModel] (ver [host]).
 */
class BubbleService : Service(), LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    private var view: ComposeView? = null
    private lateinit var params: WindowManager.LayoutParams
    private val windows by lazy { getSystemService(WindowManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        savedState.performAttach()
        savedState.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Siempre primero en primer plano: Android lo exige tras startForegroundService
        goForeground()
        if (host.value == null || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (view == null) show()
        _running.value = true
        return START_NOT_STICKY
    }

    /**
     * Con aviso fijo para que Android no la cierre; con permiso de micrófono también deja
     * sincronizar escuchando mientras Lumen está detrás de la película.
     */
    private fun goForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Burbuja de subtítulos", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 2, Intent(this, BubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Subtítulos flotando sobre tu película")
            .setContentText("Toca \"Cerrar\" para quitar la burbuja.")
            .setOngoing(true)
            .addAction(0, "Cerrar", stop)
            .build()
        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mic) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else 0
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type) }
            .onFailure { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0) }
    }

    private fun show() {
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Sin tomar el teclado ni los toques de fuera: la película se sigue tocando normal
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = (resources.displayMetrics.heightPixels * 0.08f).toInt()
        }
        val compose = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@BubbleService)
            setViewTreeSavedStateRegistryOwner(this@BubbleService)
            setViewTreeViewModelStoreOwner(this@BubbleService)
            setContent {
                LumenTheme {
                    val companion = host.value
                    val learn = learnHost.value
                    if (companion != null && learn != null) {
                        Bubble(
                            companion = companion,
                            learn = learn,
                            screenWidth = resources.displayMetrics.widthPixels,
                            onDrag = ::moveBy,
                            onOpenLumen = ::openLumen,
                            onClose = { stop(this@BubbleService) },
                        )
                    }
                }
            }
        }
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        windows.addView(compose, params)
        view = compose
    }

    private fun moveBy(dx: Float, dy: Float) {
        val v = view ?: return
        val metrics = resources.displayMetrics
        params.x = (params.x + dx.toInt()).coerceIn(0, (metrics.widthPixels - v.width).coerceAtLeast(0))
        params.y = (params.y + dy.toInt()).coerceIn(0, (metrics.heightPixels - v.height).coerceAtLeast(0))
        windows.updateViewLayout(v, params)
    }

    /** Volver a Lumen: la burbuja se quita (ahí ya se ve todo). */
    private fun openLumen() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
        stop(this)
    }

    override fun onDestroy() {
        view?.let { runCatching { windows.removeView(it) } }
        view = null
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        store.clear()
        _running.value = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "bubble"
        private const val NOTIFICATION_ID = 4302
        private const val ACTION_STOP = "stop"

        /** La película abierta que muestra la burbuja (la pone el ViewModel y la quita al cerrarse). */
        internal val host = MutableStateFlow<CompanionViewModel?>(null)
        /** Para traducir y guardar palabras desde la burbuja */
        internal val learnHost = MutableStateFlow<LearnViewModel?>(null)

        private val _running = MutableStateFlow(false)
        val running = _running.asStateFlow()

        fun canShow(context: Context) = Settings.canDrawOverlays(context)

        fun start(context: Context, companion: CompanionViewModel, learn: LearnViewModel) {
            host.value = companion
            learnHost.value = learn
            ContextCompat.startForegroundService(context, Intent(context, BubbleService::class.java))
        }

        fun stop(context: Context) {
            if (!_running.value) return
            context.startService(Intent(context, BubbleService::class.java).setAction(ACTION_STOP))
        }
    }
}
