package com.lumen.downloader

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import com.lumen.downloader.ui.LumenRoot
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.ui.theme.LumenTheme
import androidx.compose.ui.graphics.toArgb

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
        const val EXTRA_OPEN_PLAYER = "open_player"
    }

    private val vm: MainViewModel by viewModels()

    /** Cambia cada vez que llega una notificación pidiendo abrir "Descargas". */
    private val openDownloadsSignal = mutableStateOf(0)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Lumen.Bg.toArgb()),
        )
        requestPermissionsIfNeeded()
        handleIntent(intent)

        setContent {
            LumenTheme {
                LumenRoot(vm = vm, openDownloadsSignal = openDownloadsSignal.value)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!text.isNullOrBlank()) vm.openLink(text)
            intent.action = null // evita re-procesar al rotar
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) {
            openDownloadsSignal.value++
            intent.removeExtra(EXTRA_OPEN_DOWNLOADS)
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) {
            vm.openPlayer() // se tocó la notificación de reproducción
            intent.removeExtra(EXTRA_OPEN_PLAYER)
        }
    }

    // Android 10+ solo deja leer el portapapeles cuando la ventana tiene foco
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        // Solo el texto: coerceToText abriría el archivo si lo copiado es una imagen o documento,
        // leyendo disco u otra app en el hilo principal cada vez que Lumen recupera el foco
        val text = runCatching { cm.primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
        vm.onClipboard(text)
    }

    private fun requestPermissionsIfNeeded() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT <= 28) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (perms.isNotEmpty()) permissionLauncher.launch(perms.toTypedArray())
    }
}
