package com.lumen.downloader.ui.learn

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.lumen.downloader.library.MediaEntry
import com.lumen.downloader.player.PlaybackState
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.preview.VideoSurface
import com.lumen.downloader.ui.theme.Lumen

/**
 * Aprender inglés con algo descargado: el video arriba y la lección guardada debajo.
 * Todo funciona sin internet.
 */
@Composable
fun StudyScreen(
    vm: MainViewModel,
    learn: LearnViewModel,
    entry: MediaEntry,
    state: PlaybackState,
    player: Player?,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val key = "lib:${entry.id}"
    Column(Modifier.fillMaxSize().background(Lumen.Bg)) {
        Row(
            Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver al reproductor", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("Aprender inglés", style = MaterialTheme.typography.titleSmall, color = Color.White)
                Text(entry.title, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.CloudOff, "Funciona sin internet", tint = Lumen.Mint, modifier = Modifier.padding(end = 12.dp).size(18.dp))
        }
        if (state.isVideo) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val ratio = state.aspectRatio ?: (16f / 9f)
                // Video horizontal a todo el ancho; uno vertical, como mucho un tercio de la pantalla
                val height = (maxWidth / ratio).coerceAtMost(minOf(260.dp, maxWidth * 9f / 16f)) // cuadrados o verticales: alto de uno horizontal
                VideoSurface(player, ratio, Modifier.fillMaxWidth().height(height))
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Thumb(entry.thumbnail, Modifier.size(72.dp), corner = 12.dp)
                Spacer(Modifier.width(12.dp))
                Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        LearnPanel(
            vm = vm, learn = learn, key = key, title = entry.title,
            onOpen = { learn.openOffline(key, entry.id) },
            onRetry = { learn.openOffline(key, entry.id) },
            player = player, mine = true, isPlaying = state.isPlaying,
            onStartPlayback = vm.playerConnection::togglePlay,
            modifier = Modifier.weight(1f),
            clipSource = com.lumen.downloader.learn.Clips.Source.Local(entry.uri, entry.isAudio),
        )
    }
}
