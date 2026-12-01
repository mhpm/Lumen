package com.lumen.downloader.ui.player

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer

/** Video en ventana flotante (picture-in-picture). */
class PipController(
    val isSupported: Boolean,
    val isInPip: Boolean,
    val enter: () -> Unit,
)

/** @param autoEnter si al salir al inicio del teléfono el video debe pasar a ventana flotante */
@Composable
fun rememberPipController(aspectRatio: Float?, autoEnter: Boolean): PipController {
    val activity = LocalActivity.current as ComponentActivity
    val supported = remember(activity) {
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    var inPip by remember { mutableStateOf(activity.isInPictureInPictureMode) }

    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }

    fun params(auto: Boolean): PictureInPictureParams {
        // Android solo acepta proporciones entre 1:2.39 y 2.39:1
        val ratio = (aspectRatio ?: (16f / 9f)).coerceIn(0.42f, 2.38f)
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
            .apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(auto) }
            .build()
    }

    // Algunos fabricantes o ajustes del usuario bloquean la ventana flotante: nunca debe cerrar la app
    val enter: () -> Unit = {
        if (supported) runCatching { activity.enterPictureInPictureMode(params(autoEnter)) }
    }

    if (supported) {
        SideEffect { runCatching { activity.setPictureInPictureParams(params(autoEnter)) } }
    }

    // Android 8–11 no tiene entrada automática: se hace al pulsar Inicio
    val currentAutoEnter by rememberUpdatedState(autoEnter)
    val currentEnter by rememberUpdatedState(enter)
    DisposableEffect(activity) {
        val onLeave = Runnable {
            if (Build.VERSION.SDK_INT < 31 && currentAutoEnter) currentEnter()
        }
        activity.addOnUserLeaveHintListener(onLeave)
        onDispose {
            activity.removeOnUserLeaveHintListener(onLeave)
            if (supported && Build.VERSION.SDK_INT >= 31) {
                runCatching { activity.setPictureInPictureParams(params(false)) }
            }
        }
    }

    return PipController(supported, inPip, enter)
}
