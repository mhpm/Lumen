package com.lumen.downloader.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.media3.common.Player
import com.lumen.downloader.player.PlaybackState
import com.lumen.downloader.player.PlayerConnection
import com.lumen.downloader.ui.components.RoundIcon
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.theme.Lumen

@Composable
fun AudioPlayer(
    state: PlaybackState,
    player: Player?,
    connection: PlayerConnection,
    onCollapse: () -> Unit,
    onShare: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    /** Abre Aprender inglés (solo si este audio tiene la lección guardada) */
    onStudy: (() -> Unit)? = null,
) {
    val progress = rememberProgress(player, state.mediaId)

    BoxWithConstraints(Modifier.fillMaxSize().background(Lumen.Bg).safeDrawingPadding()) {
        // La portada se encoge en pantallas bajas (o en horizontal) para que quepan los controles
        val artSize = min(maxWidth - 56.dp, maxHeight * 0.40f)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Minimizar", tint = Lumen.TextHigh)
                }
                Text(
                    "Reproduciendo", color = Lumen.TextMid, style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                )
                if (onStudy != null) {
                    IconButton(onClick = onStudy) { Icon(Icons.Rounded.School, "Aprender inglés", tint = Lumen.Violet) }
                }
                IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, "Compartir", tint = Lumen.TextHigh) }
            }

            Spacer(Modifier.height(16.dp))
            Thumb(state.artworkUri?.toString(), Modifier.size(artSize), corner = 28.dp) {
                if (state.artworkUri == null) {
                    Box(Modifier.fillMaxSize().background(Lumen.AccentSoft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Lumen.Violet, modifier = Modifier.size(72.dp))
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                state.title, style = MaterialTheme.typography.headlineSmall, color = Lumen.TextHigh,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(state.subtitle, style = MaterialTheme.typography.bodyMedium, color = Lumen.TextMid)
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (isFavorite) "Quitar de favoritos" else "Añadir a favoritos",
                        tint = if (isFavorite) Lumen.Pink else Lumen.TextMid,
                    )
                }
                IconButton(onClick = onAddToPlaylist) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Añadir a una lista", tint = Lumen.TextMid)
                }
            }

            state.error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = Lumen.Danger, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }

            Spacer(Modifier.height(10.dp))
            SeekBar(progress, onSeek = connection::seekTo, modifier = Modifier.widthIn(max = 480.dp))

            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = connection::toggleShuffle) {
                    Icon(
                        Icons.Rounded.Shuffle,
                        if (state.shuffle) "Desactivar aleatorio" else "Activar aleatorio",
                        tint = if (state.shuffle) Lumen.Violet else Lumen.TextLow,
                    )
                }
                IconButton(onClick = connection::previous, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Anterior", tint = Lumen.TextHigh, modifier = Modifier.size(36.dp))
                }
                RoundIcon(
                    if (state.showPlayButton) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    if (state.showPlayButton) "Reproducir" else "Pausar",
                    size = 76.dp, gradient = true, onClick = connection::togglePlay,
                )
                IconButton(onClick = connection::next, enabled = state.hasNext, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Rounded.SkipNext, "Siguiente",
                        tint = if (state.hasNext) Lumen.TextHigh else Lumen.TextLow,
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = connection::cycleRepeatMode) {
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        when (state.repeatMode) {
                            Player.REPEAT_MODE_ONE -> "Repitiendo esta pista"
                            Player.REPEAT_MODE_ALL -> "Repitiendo toda la lista"
                            else -> "Sin repetir"
                        },
                        tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) Lumen.TextLow else Lumen.Violet,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
