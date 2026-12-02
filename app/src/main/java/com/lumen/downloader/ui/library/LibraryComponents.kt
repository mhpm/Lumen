package com.lumen.downloader.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumen.downloader.library.MediaEntry
import com.lumen.downloader.library.PlaylistSummary
import com.lumen.downloader.ui.components.DurationTag
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt

/** Opción de un menú de tres puntos. */
data class MenuAction(
    val label: String,
    val icon: ImageVector,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun OverflowMenu(actions: List<MenuAction>, contentDescription: String = "Más opciones") {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.MoreVert, contentDescription, tint = Lumen.TextMid)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Lumen.SurfaceHigh) {
            actions.forEach { action ->
                val color = if (action.danger) Lumen.Danger else Lumen.TextHigh
                DropdownMenuItem(
                    text = { Text(action.label, color = color) },
                    leadingIcon = { Icon(action.icon, null, tint = color) },
                    onClick = {
                        open = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

/**
 * Fila de la biblioteca. Mantener pulsado inicia la selección múltiple.
 * @param selected null = no se está seleccionando
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaRow(
    entry: MediaEntry,
    isCurrent: Boolean,
    selected: Boolean?,
    actions: List<MenuAction>,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    /** Etiquetas del archivo (se muestran hasta 3) */
    tags: List<com.lumen.downloader.library.Tag> = emptyList(),
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected == true) Lumen.SurfaceHigh else Lumen.Surface)
            .then(if (selected == true) Modifier.border(1.dp, Lumen.Violet, shape) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Seleccionar")
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaThumb(entry, Modifier.size(width = 88.dp, height = 56.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.title, style = MaterialTheme.typography.titleSmall,
                color = if (isCurrent) Lumen.Violet else Lumen.TextHigh,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                listOf(if (isCurrent) "En el reproductor" else "", entry.details, Fmt.bytes(entry.sizeBytes))
                    .filter { it.isNotBlank() }.joinToString(" · "),
                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { tags.take(3).forEach { TagChip(it) } }
            }
        }
        if (selected != null) {
            Checkbox(checked = selected, onCheckedChange = { onClick() })
        } else {
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(40.dp)) {
                Icon(
                    if (entry.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (entry.isFavorite) "Quitar de favoritos" else "Añadir a favoritos",
                    tint = if (entry.isFavorite) Lumen.Pink else Lumen.TextLow,
                    modifier = Modifier.size(22.dp),
                )
            }
            OverflowMenu(actions)
        }
    }
}

@Composable
fun MediaThumb(entry: MediaEntry, modifier: Modifier = Modifier) {
    Thumb(entry.thumbnail, modifier, corner = 12.dp) {
        if (entry.thumbnail == null) {
            Box(Modifier.fillMaxSize().background(Lumen.AccentSoft), contentAlignment = Alignment.Center) {
                Icon(
                    if (entry.isAudio) Icons.Rounded.MusicNote else Icons.Rounded.Movie, null,
                    tint = Lumen.Violet,
                )
            }
        }
        DurationTag(Fmt.duration(entry.durationMs / 1000))
    }
}

@Composable
fun NameDialog(
    title: String,
    confirmLabel: String,
    initial: String = "",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Lumen.Surface,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                label = { Text("Nombre de la lista") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Lumen.Surface,
        title = { Text(title) },
        text = { Text(message, color = Lumen.TextMid) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = Lumen.Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Confirmación antes de borrar archivos reales: no se puede deshacer. */
@Composable
fun DeleteFilesDialog(entries: List<MediaEntry>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val what = entries.singleOrNull()?.let { "«${it.title}»" } ?: "${entries.size} archivos"
    ConfirmDialog(
        title = "¿Eliminar del teléfono?",
        message = "Se eliminará $what de forma permanente, también de tus favoritos y listas. " +
            "No se puede deshacer.",
        confirmLabel = "Eliminar",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/** Elegir a qué lista añadir, o crear una nueva. */
@Composable
fun AddToPlaylistDialog(
    playlists: List<PlaylistSummary>,
    onPick: (PlaylistSummary) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) {
        NameDialog("Nueva lista", "Crear", onConfirm = onCreate, onDismiss = onDismiss)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Lumen.Surface,
        title = { Text("Añadir a una lista") },
        text = {
            LazyColumn(Modifier.heightIn(max = 340.dp)) {
                item {
                    PickerRow(onClick = { creating = true }) {
                        Icon(Icons.Rounded.Add, null, tint = Lumen.Violet)
                        Spacer(Modifier.width(12.dp))
                        Text("Nueva lista", color = Lumen.Violet, style = MaterialTheme.typography.titleSmall)
                    }
                }
                items(playlists, key = { it.playlist.id }, contentType = { "playlist" }) { summary ->
                    PickerRow(onClick = { onPick(summary) }) {
                        Column {
                            Text(summary.playlist.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                countLabel(summary.itemCount),
                                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Marcar varios archivos de la biblioteca para añadirlos a una lista. */
@Composable
fun MediaPickerDialog(
    candidates: List<MediaEntry>,
    onConfirm: (List<MediaEntry>) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    val shown = candidates.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Lumen.Surface,
        title = { Text("Añadir canciones o videos") },
        text = {
            Column {
                if (candidates.isEmpty()) {
                    Text("Todo lo de tu biblioteca ya está en esta lista.", color = Lumen.TextMid)
                } else {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        label = { Text("Buscar") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(shown, key = { it.id }, contentType = { "media" }) { entry ->
                            val checked = entry.id in picked
                            val toggle = { picked = if (checked) picked - entry.id else picked + entry.id }
                            PickerRow(onClick = toggle) {
                                Checkbox(checked = checked, onCheckedChange = { toggle() })
                                Icon(
                                    if (entry.isAudio) Icons.Rounded.MusicNote else Icons.Rounded.Movie,
                                    if (entry.isAudio) "Audio" else "Video",
                                    tint = Lumen.TextMid, modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    entry.title, style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(candidates.filter { it.id in picked }) },
                enabled = picked.isNotEmpty(),
            ) { Text(if (picked.isEmpty()) "Añadir" else "Añadir (${picked.size})") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun PickerRow(onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

fun countLabel(count: Int): String = if (count == 1) "1 elemento" else "$count elementos"

/** Botón redondo pequeño con fondo, para las barras superiores. */
@Composable
fun BarButton(icon: ImageVector, description: String, tint: Color = Lumen.TextHigh, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.clip(CircleShape).size(44.dp)) {
        Icon(icon, description, tint = tint)
    }
}
