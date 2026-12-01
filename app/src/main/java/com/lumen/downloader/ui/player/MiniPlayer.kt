package com.lumen.downloader.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.lumen.downloader.player.PlaybackState
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.theme.Lumen

/** Barra sobre la navegación para controlar lo que suena sin salir de la pantalla actual. */
@Composable
fun MiniPlayer(
    state: PlaybackState,
    player: Player?,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val progress = rememberProgressState(player, state.mediaId)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Lumen.SurfaceHigh)
            .clickable(onClickLabel = "Abrir reproductor", onClick = onOpen)
    ) {
        // Línea de avance (más liviana que un indicador de progreso)
        ProgressLine(progress, Modifier.fillMaxWidth().height(2.dp), Lumen.Stroke)
        Row(
            Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumb(state.artworkUri?.toString(), Modifier.size(44.dp), corner = 10.dp) {
                if (state.artworkUri == null) {
                    Icon(
                        if (state.isVideo) Icons.Rounded.Movie else Icons.Rounded.MusicNote,
                        null, tint = Lumen.Violet, modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(state.title, style = MaterialTheme.typography.titleSmall, color = Lumen.TextHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    state.error ?: state.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.error != null) Lumen.Danger else Lumen.TextMid,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onPlayPause) {
                Icon(
                    if (state.showPlayButton) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    if (state.showPlayButton) "Reproducir" else "Pausar",
                    tint = Lumen.TextHigh,
                )
            }
            IconButton(onClick = onNext, enabled = state.hasNext) {
                Icon(Icons.Rounded.SkipNext, "Siguiente", tint = if (state.hasNext) Lumen.TextHigh else Lumen.TextLow)
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, "Cerrar reproductor", tint = Lumen.TextMid)
            }
        }
    }
}
