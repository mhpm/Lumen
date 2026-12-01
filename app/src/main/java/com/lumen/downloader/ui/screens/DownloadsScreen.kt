package com.lumen.downloader.ui.screens

import android.content.ClipData
import android.content.Context
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.downloader.download.DlStatus
import com.lumen.downloader.download.DownloadItem
import com.lumen.downloader.download.Downloads
import com.lumen.downloader.library.toMediaEntry
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.library.DeleteFilesDialog
import com.lumen.downloader.ui.components.EmptyState
import com.lumen.downloader.ui.components.PlatformBadge
import com.lumen.downloader.ui.components.RoundIcon
import com.lumen.downloader.ui.components.SectionTitle
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt
import com.lumen.downloader.util.openWithOtherApp
import com.lumen.downloader.util.shareMedia

private enum class Filter(val label: String) { ALL("Todo"), VIDEO("Video"), AUDIO("Audio") }

@Composable
fun DownloadsScreen(vm: MainViewModel) {
    val all by vm.downloads.collectAsStateWithLifecycle()
    // Una vez para toda la lista, no en cada fila
    val context = LocalContext.current
    val playback by vm.playerConnection.state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    val list = remember(all, filter) {
        when (filter) {
            Filter.ALL -> all
            Filter.VIDEO -> all.filter { !it.isAudio }
            Filter.AUDIO -> all.filter { it.isAudio }
        }
    }
    val active = list.filter { it.status != DlStatus.DONE }
    val done = list.filter { it.status == DlStatus.DONE }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Text("Descargas", style = MaterialTheme.typography.headlineSmall)
            Text("Progreso e historial. Tus archivos están en Biblioteca.", color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Filter.entries.forEach { f ->
                    val sel = f == filter
                    Text(
                        f.label,
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .then(if (sel) Modifier.background(Lumen.Accent) else Modifier.background(Lumen.Surface))
                            .clickable { filter = f }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        color = if (sel) Color.White else Lumen.TextMid,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        if (list.isEmpty()) {
            EmptyState(
                Icons.Rounded.Download, "Aún no hay descargas",
                "Pega un enlace, busca en YouTube o comparte un video desde otra app.",
                Modifier.fillMaxWidth().padding(top = 40.dp),
            )
            return@Column
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (active.isNotEmpty()) {
                item(key = "h_active") { SectionTitle("En curso", Modifier.padding(start = 4.dp)) }
                items(active, key = { it.id }, contentType = { "download" }) { DownloadRow(vm, context, it, it.id == playback.mediaId, Modifier.animateItem()) }
            }
            if (done.isNotEmpty()) {
                item(key = "h_done") {
                    SectionTitle("Completadas", Modifier.padding(start = 4.dp)) {
                        Text(
                            "Limpiar historial", color = Lumen.TextMid, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Downloads.clearFinished() }.padding(6.dp),
                        )
                    }
                }
                items(done, key = { it.id }, contentType = { "download" }) { DownloadRow(vm, context, it, it.id == playback.mediaId, Modifier.animateItem()) }
            }
        }
    }
}

@Composable
private fun DownloadRow(vm: MainViewModel, context: Context, item: DownloadItem, isCurrent: Boolean, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val entry = item.toMediaEntry()

    if (confirmDelete && entry != null) {
        DeleteFilesDialog(
            listOf(entry),
            onConfirm = { confirmDelete = false; vm.deleteDownload(item) },
            onDismiss = { confirmDelete = false },
        )
    }

    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Lumen.Surface)
            .clickable(enabled = item.status == DlStatus.DONE, onClickLabel = "Reproducir") { vm.playDownload(item) }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(item.thumbnail, Modifier.size(width = 104.dp, height = 60.dp), corner = 12.dp) {
            Icon(
                if (item.isAudio) Icons.Rounded.MusicNote else Icons.Rounded.Movie, null, tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).size(20.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(3.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlatformBadge(item.platform)
                Spacer(Modifier.width(6.dp))
                Text(
                    listOf(item.qualityLabel, Fmt.bytes(item.sizeBytes)).filter { it.isNotBlank() }.joinToString(" · "),
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            StatusLine(item, isCurrent)
        }
        Spacer(Modifier.width(6.dp))

        when (item.status) {
            DlStatus.DOWNLOADING, DlStatus.QUEUED -> RoundIcon(Icons.Rounded.Pause, "Pausar", size = 38.dp) { Downloads.pause(item.id) }
            DlStatus.PAUSED -> RoundIcon(Icons.Rounded.PlayArrow, "Reanudar", size = 38.dp, gradient = true) { Downloads.resume(item.id) }
            DlStatus.FAILED -> RoundIcon(Icons.Rounded.Refresh, "Reintentar", size = 38.dp, gradient = true) { Downloads.resume(item.id) }
            DlStatus.PROCESSING -> Unit
            DlStatus.DONE -> Unit
        }

        Box {
            Icon(
                Icons.Rounded.MoreVert, "Más", tint = Lumen.TextMid,
                modifier = Modifier.size(34.dp).clip(CircleShape).clickable { menu = true }.padding(6.dp),
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Lumen.SurfaceHigh) {
                if (item.status == DlStatus.DONE && entry != null) {
                    MenuItem("Reproducir", Icons.Rounded.PlayArrow) { menu = false; vm.playDownload(item) }
                    MenuItem("Abrir con otra app", Icons.AutoMirrored.Rounded.OpenInNew) { menu = false; openWithOtherApp(context, entry) }
                    MenuItem("Compartir", Icons.Rounded.Share) { menu = false; shareMedia(context, entry) }
                }
                MenuItem("Copiar enlace", Icons.Rounded.ContentCopy) {
                    menu = false
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("url", item.url))
                }
                if (item.status == DlStatus.DONE) {
                    MenuItem("Quitar del historial", Icons.Rounded.RemoveCircleOutline) { menu = false; Downloads.remove(item.id) }
                    MenuItem("Eliminar del teléfono", Icons.Rounded.Delete, Lumen.Danger) { menu = false; confirmDelete = true }
                } else {
                    MenuItem("Cancelar", Icons.Rounded.Close, Lumen.Danger) { menu = false; Downloads.remove(item.id) }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(item: DownloadItem, isCurrent: Boolean) {
    when (item.status) {
        DlStatus.DOWNLOADING, DlStatus.PROCESSING, DlStatus.QUEUED -> {
            Spacer(Modifier.height(8.dp))
            if (item.status == DlStatus.DOWNLOADING) {
                LinearProgressIndicator(
                    progress = { item.progress },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    color = Lumen.Violet, trackColor = Lumen.SurfaceHigh, drawStopIndicator = {},
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    color = Lumen.Pink, trackColor = Lumen.SurfaceHigh,
                )
            }
            Spacer(Modifier.height(4.dp))
            val text = when (item.status) {
                DlStatus.QUEUED -> "En cola…"
                DlStatus.PROCESSING -> item.stage ?: "Procesando…"
                else -> listOfNotNull(
                    "${(item.progress * 100).toInt()}%",
                    item.stage,
                    item.speed,
                    Fmt.eta(item.etaSec).ifBlank { null },
                ).joinToString(" · ")
            }
            Text(text, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        DlStatus.PAUSED -> StatusChip("En pausa · ${(item.progress * 100).toInt()}%", Lumen.Amber, Icons.Rounded.Pause)
        DlStatus.FAILED -> StatusChip(item.error ?: "Falló la descarga", Lumen.Danger, Icons.Rounded.ErrorOutline)
        DlStatus.DONE -> if (isCurrent) {
            StatusChip("En el reproductor", Lumen.Violet, Icons.Rounded.PlayArrow)
        } else {
            StatusChip("Listo · toca para reproducir", Lumen.Mint, Icons.Rounded.CheckCircle)
        }
    }
}

@Composable
private fun StatusChip(text: String, color: Color, icon: ImageVector) {
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, color = color, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, color: Color = Lumen.TextHigh, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, color = color) },
        leadingIcon = { Icon(icon, null, tint = color) },
        onClick = onClick,
    )
}
