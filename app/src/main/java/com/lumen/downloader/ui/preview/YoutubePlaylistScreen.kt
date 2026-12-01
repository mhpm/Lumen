package com.lumen.downloader.ui.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumen.downloader.engine.AudioFormat
import com.lumen.downloader.engine.DownloadChoice
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.engine.VideoOption
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.PlaylistView
import com.lumen.downloader.ui.components.DurationTag
import com.lumen.downloader.ui.components.EmptyState
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.components.PlatformMark
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt

/** Opciones para descargar varios videos de una vez. */
private data class BatchOption(val label: String, val detail: String, val icon: ImageVector, val choice: DownloadChoice)

private val batchOptions = listOf(
    BatchOption("Audio MP3 · 192 kbps", "Recomendado para música", Icons.Rounded.MusicNote, DownloadChoice.Audio(AudioFormat.MP3_192)),
    BatchOption("Audio MP3 · 320 kbps", "Máxima calidad de audio", Icons.Rounded.MusicNote, DownloadChoice.Audio(AudioFormat.MP3_320)),
    BatchOption("Video 720p", "Buena calidad", Icons.Rounded.Movie, DownloadChoice.Video(VideoOption(720, null, null))),
    BatchOption("Video 360p", "Ahorra espacio y datos", Icons.Rounded.Movie, DownloadChoice.Video(VideoOption(360, null, null))),
    BatchOption("Video · mejor calidad", "Puede ocupar mucho", Icons.Rounded.Movie, DownloadChoice.Video(VideoOption(null, null, null))),
)

@Composable
fun YoutubePlaylistScreen(vm: MainViewModel, view: PlaylistView) {
    BackHandler(onBack = vm::closePlaylist)
    val source = view.source

    Surface(Modifier.fillMaxSize(), color = Lumen.Bg) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm::closePlaylist) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", tint = Lumen.TextHigh) }
                PlatformMark(source.platform, size = 22.dp)
                Spacer(Modifier.width(8.dp))
                Text("Playlist", style = MaterialTheme.typography.titleSmall)
            }
            when (view) {
                is PlaylistView.Loading -> {
                    Header(source.thumbnail, source.title.ifBlank { "Cargando playlist…" }, source.channel, null)
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Lumen.Violet)
                    }
                }
                is PlaylistView.Failed -> Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(Icons.Rounded.ErrorOutline, "No se pudo abrir", view.message)
                    GradientButton("Reintentar", icon = Icons.Rounded.Refresh, height = 46.dp) { vm.openPlaylist(source) }
                }
                is PlaylistView.Ready -> ReadyPlaylist(vm, view)
            }
        }
    }
}

@Composable
private fun ReadyPlaylist(vm: MainViewModel, view: PlaylistView.Ready) {
    val content = view.content
    val items = content.items
    var selected by remember(items) { mutableStateOf(items.map { it.url }.toSet()) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val chosen = items.filter { it.url in selected }

    if (choosing) {
        BatchDialog(
            count = chosen.size,
            onPick = { choice ->
                choosing = false
                vm.downloadMany(chosen, choice)
            },
            onDismiss = { choosing = false },
        )
    }

    if (items.isEmpty()) {
        Header(view.source.thumbnail, content.title, content.channel, 0)
        EmptyState(Icons.AutoMirrored.Rounded.PlaylistPlay, "Playlist vacía", "No tiene videos públicos.", Modifier.fillMaxWidth())
        return
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(bottom = 110.dp)) {
            item { Header(view.source.thumbnail ?: items.first().thumbnail, content.title, content.channel, items.size) }
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("Ver en secuencia", Modifier.weight(1f), icon = Icons.Rounded.Swipe) {
                        vm.openFeed(items, 0, content.title)
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${selected.size} de ${items.size} seleccionados",
                        color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        selected = if (selected.size == items.size) emptySet() else items.map { it.url }.toSet()
                    }) {
                        Text(if (selected.size == items.size) "Ninguno" else "Todos", color = Lumen.Violet)
                    }
                }
            }
            items(items, key = { it.url }, contentType = { "video" }) { item ->
                val checked = item.url in selected
                PlaylistRow(
                    item = item,
                    checked = checked,
                    onToggle = { selected = if (checked) selected - item.url else selected + item.url },
                    onOpen = { vm.openPreview(item) },
                )
            }
        }
        // Botón fijo abajo, siempre a mano
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Lumen.Bg, Lumen.Bg)))
                .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            GradientButton(
                if (chosen.isEmpty()) "Elige qué descargar" else "Descargar ${chosen.size} ${if (chosen.size == 1) "video" else "videos"}",
                Modifier.fillMaxWidth(), icon = Icons.Rounded.Download, height = 54.dp, enabled = chosen.isNotEmpty(),
            ) { choosing = true }
        }
    }
}

@Composable
private fun Header(thumbnail: String?, title: String, channel: String?, count: Int?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Thumb(thumbnail, Modifier.fillMaxWidth().aspectRatio(16f / 9f), corner = 20.dp) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
            Row(
                Modifier.align(Alignment.BottomEnd).padding(12.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, tint = Color.White, modifier = Modifier.size(18.dp))
                if (count != null) {
                    Spacer(Modifier.width(4.dp))
                    Text("$count", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val meta = listOfNotNull(channel, count?.let { if (it == 1) "1 video" else "$it videos" })
        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = Lumen.TextMid, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PlaylistRow(item: SearchResult, checked: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Ver antes de descargar", onClick = onOpen)
            .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Thumb(item.thumbnail, Modifier.size(width = 112.dp, height = 63.dp), corner = 10.dp) {
            DurationTag(Fmt.duration(item.durationSec))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            item.channel?.let {
                Text(it, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun BatchDialog(count: Int, onPick: (DownloadChoice) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Lumen.Surface,
        title = { Text(if (count == 1) "Descargar 1 video como…" else "Descargar $count videos como…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                batchOptions.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(option.choice) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(option.icon, null, tint = Lumen.Violet)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(option.label, style = MaterialTheme.typography.titleSmall)
                            Text(option.detail, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
