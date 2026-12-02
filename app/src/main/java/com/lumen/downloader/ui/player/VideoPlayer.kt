package com.lumen.downloader.ui.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.state.rememberPresentationState
import com.lumen.downloader.player.PlaybackState
import com.lumen.downloader.player.PlayerConnection
import com.lumen.downloader.ui.theme.Lumen
import kotlinx.coroutines.delay

private val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private const val CONTROLS_TIMEOUT_MS = 3500L

private fun speedLabel(speed: Float) = "${speed.toString().removeSuffix(".0")}x"

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    state: PlaybackState,
    player: Player?,
    connection: PlayerConnection,
    onCollapse: () -> Unit,
    onShare: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    /** Abre Aprender inglés (solo si este video tiene la lección guardada) */
    onStudy: (() -> Unit)? = null,
) {
    val pip = rememberPipController(state.aspectRatio, autoEnter = state.isPlaying)
    val presentation = rememberPresentationState(player)
    var controlsVisible by remember { mutableStateOf(true) }
    var scrubbing by remember { mutableStateOf(false) }
    var speedMenu by remember { mutableStateOf(false) }
    // Cada toque en un control reinicia la cuenta para ocultarlos
    var interaction by remember { mutableIntStateOf(0) }

    LaunchedEffect(controlsVisible, state.showPlayButton, scrubbing, speedMenu, interaction) {
        if (controlsVisible && !state.showPlayButton && !scrubbing && !speedMenu) {
            delay(CONTROLS_TIMEOUT_MS)
            controlsVisible = false
        }
    }

    KeepScreenOn(state.isPlaying)
    ImmersiveMode(enabled = !pip.isInPip)
    // Al bloquear el teléfono o salir de la app, el audio del video sigue sonando (como la música)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val ratio = state.aspectRatio ?: (16f / 9f)
            val wideContainer = maxWidth / maxHeight > ratio
            PlayerSurface(
                player = player,
                modifier = Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = wideContainer),
            )
            // Tapa el cuadro anterior hasta que llega el primero del video actual
            if (presentation.coverSurface) Box(Modifier.fillMaxSize().background(Color.Black))
        }

        if (pip.isInPip) return@Box

        // Un toque muestra u oculta controles; doble toque a un lado salta 10 segundos
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { offset ->
                        if (offset.x < size.width / 2) connection.seekBack() else connection.seekForward()
                    },
                )
            }
        )

        if (state.isBuffering) {
            CircularProgressIndicator(color = Lumen.Violet, modifier = Modifier.align(Alignment.Center))
        }

        state.error?.let {
            Text(
                it, color = Color.White, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.Center).padding(32.dp)
                    .background(Color.Black.copy(alpha = 0.8f)).padding(16.dp),
            )
        }

        AnimatedVisibility(
            visible = controlsVisible || state.error != null,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            VideoControls(
                state = state,
                player = player,
                connection = connection,
                pip = pip,
                speedMenu = speedMenu,
                onSpeedMenu = { speedMenu = it },
                onScrubbing = { scrubbing = it },
                onInteraction = { interaction++ },
                onCollapse = onCollapse,
                onShare = onShare,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite,
                onStudy = onStudy,
            )
        }
    }
}

@Composable
private fun VideoControls(
    state: PlaybackState,
    player: Player?,
    connection: PlayerConnection,
    pip: PipController,
    speedMenu: Boolean,
    onSpeedMenu: (Boolean) -> Unit,
    onScrubbing: (Boolean) -> Unit,
    onInteraction: () -> Unit,
    onCollapse: () -> Unit,
    onShare: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onStudy: (() -> Unit)?,
) {
    val progress = rememberProgress(player, state.mediaId)
    val activity = LocalActivity.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun act(action: () -> Unit) {
        action()
        onInteraction()
    }

    // El velo no consume toques: los gestos de la capa inferior siguen funcionando
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).safeDrawingPadding()) {
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(Icons.Rounded.KeyboardArrowDown, "Minimizar", onClick = onCollapse)
            Text(
                state.title, color = Color.White, style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            ControlButton(
                if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (isFavorite) "Quitar de favoritos" else "Añadir a favoritos",
            ) { act(onToggleFavorite) }
            if (onStudy != null) ControlButton(Icons.Rounded.School, "Aprender inglés", onClick = onStudy)
            ControlButton(Icons.Rounded.Share, "Compartir", onClick = onShare)
            if (pip.isSupported) {
                ControlButton(Icons.Rounded.PictureInPictureAlt, "Ventana flotante", onClick = pip.enter)
            }
            ControlButton(Icons.Rounded.ScreenRotation, "Girar pantalla") {
                act {
                    activity?.requestedOrientation =
                        if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }
        }

        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(Icons.Rounded.SkipPrevious, "Anterior") { act(connection::previous) }
            ControlButton(Icons.Rounded.Replay10, "Retroceder 10 segundos", size = 36) { act(connection::seekBack) }
            ControlButton(
                if (state.showPlayButton) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                if (state.showPlayButton) "Reproducir" else "Pausar",
                size = 56,
            ) { act(connection::togglePlay) }
            ControlButton(Icons.Rounded.Forward10, "Adelantar 10 segundos", size = 36) { act(connection::seekForward) }
            ControlButton(Icons.Rounded.SkipNext, "Siguiente", enabled = state.hasNext) { act(connection::next) }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box {
                    TextButton(onClick = { onSpeedMenu(true) }) {
                        Text("Velocidad ${speedLabel(state.speed)}", color = Color.White)
                    }
                    DropdownMenu(
                        expanded = speedMenu,
                        onDismissRequest = { onSpeedMenu(false) },
                        containerColor = Lumen.SurfaceHigh,
                    ) {
                        speeds.forEach { speed ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        speedLabel(speed),
                                        color = if (speed == state.speed) Lumen.Violet else Lumen.TextHigh,
                                    )
                                },
                                onClick = {
                                    onSpeedMenu(false)
                                    act { connection.setSpeed(speed) }
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
            }
            SeekBar(
                progress,
                onSeek = { act { connection.seekTo(it) } },
                timeColor = Color.White,
                onScrubbingChange = onScrubbing,
            )
        }
    }
}

@Composable
private fun ControlButton(
    icon: ImageVector,
    description: String,
    size: Int = 28,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(maxOf(48, size + 12).dp)) {
        Icon(
            icon, description,
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
            modifier = Modifier.size(size.dp),
        )
    }
}

@Composable
internal fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

/** Oculta las barras del sistema y, al salir, restaura barras y orientación. */
@Composable
internal fun ImmersiveMode(enabled: Boolean) {
    val activity = LocalActivity.current ?: return
    val view = LocalView.current
    DisposableEffect(activity, view, enabled) {
        val insets = WindowCompat.getInsetsController(activity.window, view)
        if (enabled) {
            insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insets.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { insets.show(WindowInsetsCompat.Type.systemBars()) }
    }
    DisposableEffect(activity) {
        onDispose { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}
