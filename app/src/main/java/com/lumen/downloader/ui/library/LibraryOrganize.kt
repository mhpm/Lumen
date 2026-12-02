package com.lumen.downloader.ui.library

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.lumen.downloader.library.FolderSummary
import com.lumen.downloader.library.MediaEntry
import com.lumen.downloader.library.Tag
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.theme.Lumen
import kotlinx.coroutines.delay

/** Color de una etiqueta para la interfaz. */
val Tag.uiColor: Color get() = Color(color.toInt())

/** Etiqueta pequeña con su color. */
@Composable
fun TagChip(tag: Tag, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(tag.uiColor.copy(alpha = 0.18f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(tag.uiColor))
        Spacer(Modifier.width(4.dp))
        Text(tag.name, color = Lumen.TextHigh, fontSize = 11.sp, maxLines = 1)
    }
}

/** Elegir la carpeta (o ninguna) de uno o varios archivos. */
@Composable
fun FolderPickerDialog(
    folders: List<FolderSummary>,
    current: Long?,
    onPick: (FolderSummary?) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) {
        NameDialog("Nueva carpeta", "Crear y mover", onConfirm = onCreate, onDismiss = onDismiss)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Lumen.Surface,
        title = { Text("Mover a carpeta") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                PickRow(Icons.Rounded.Add, "Nueva carpeta", Lumen.Violet, selected = false) { creating = true }
                if (current != null) PickRow(Icons.Rounded.FolderOff, "Sin carpeta", Lumen.TextMid, selected = false) { onPick(null) }
                folders.forEach { f ->
                    PickRow(Icons.Rounded.Folder, "${f.folder.name} · ${f.itemCount}", Lumen.Violet, selected = f.folder.id == current) {
                        onPick(f)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Lumen.TextMid) } },
    )
}

@Composable
private fun PickRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint)
        Spacer(Modifier.width(12.dp))
        Text(label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected) Icon(Icons.Rounded.Check, "Actual", tint = Lumen.Violet)
    }
}

/**
 * Poner o quitar etiquetas. Con varios archivos, una etiqueta aparece marcada si TODOS la
 * tienen; al tocarla se aplica (o se quita) a todos.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsDialog(
    entries: List<MediaEntry>,
    tags: List<Tag>,
    tagsByMedia: Map<String, List<Tag>>,
    onToggle: (Tag, Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onDelete: (Tag) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Lumen.Surface,
        title = { Text(if (entries.size == 1) "Etiquetas" else "Etiquetas de ${entries.size} archivos") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (tags.isEmpty()) {
                    Text(
                        "Crea etiquetas como «Gym», «Para dormir» o «Fiesta» y filtra tu biblioteca con ellas.",
                        color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                tags.forEach { tag ->
                    val all = entries.all { e -> tagsByMedia[e.id].orEmpty().any { it.id == tag.id } }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onToggle(tag, !all) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = all, onCheckedChange = { onToggle(tag, it) },
                            colors = CheckboxDefaults.colors(checkedColor = tag.uiColor),
                        )
                        TagChip(tag)
                        Spacer(Modifier.weight(1f))
                        if (editing) {
                            IconButton(onClick = { onDelete(tag) }) { Icon(Icons.Rounded.Close, "Borrar etiqueta ${tag.name}", tint = Lumen.Danger) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it.take(24) }, singleLine = true,
                        placeholder = { Text("Nueva etiqueta") }, modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            if (newName.isNotBlank()) {
                                onCreate(newName)
                                newName = ""
                            }
                        },
                        enabled = newName.isNotBlank(),
                    ) { Icon(Icons.Rounded.Add, "Crear etiqueta", tint = Lumen.Violet) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo", color = Lumen.Violet) } },
        dismissButton = {
            if (tags.isNotEmpty()) {
                TextButton(onClick = { editing = !editing }) { Text(if (editing) "Terminar" else "Borrar etiquetas", color = Lumen.TextMid) }
            }
        },
    )
}

/** Filtro por etiqueta encima de la lista. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagFilterRow(tags: List<Tag>, selected: Long?, onSelect: (Long?) -> Unit) {
    FlowRow(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterPill("Todas", Lumen.Violet, selected == null) { onSelect(null) }
        tags.forEach { tag -> FilterPill(tag.name, tag.uiColor, selected == tag.id) { onSelect(if (selected == tag.id) null else tag.id) } }
    }
}

@Composable
private fun FilterPill(text: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) color.copy(alpha = 0.85f) else color.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        color = if (selected) Color.White else Lumen.TextHigh,
        style = MaterialTheme.typography.labelMedium,
    )
}

private fun clock(ms: Long): String {
    val total = ms / 100 // décimas
    val tenths = total % 10
    val sec = (total / 10) % 60
    val min = total / 600
    return "%d:%02d.%d".format(min, sec, tenths)
}

/**
 * Elegir el tramo de una canción y guardarlo como archivo nuevo. Se puede escuchar el tramo
 * antes de guardar. El original no se modifica.
 */
@Composable
fun TrimDialog(entry: MediaEntry, onPausePlayer: () -> Unit, onTrim: (Long, Long, Boolean) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val total = entry.durationMs.coerceAtLeast(1_000L)
    var range by remember { mutableStateOf(0f..total.toFloat()) }
    var fade by rememberSaveable { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    // Reproductor solo para escuchar el tramo; se libera al cerrar
    val preview = remember {
        ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(Uri.parse(entry.uri))); prepare() }
    }
    DisposableEffect(preview) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        preview.addListener(listener)
        onDispose {
            preview.removeListener(listener)
            preview.release()
        }
    }
    // Avance y parada al final del tramo
    LaunchedEffect(playing) {
        while (playing) {
            position = preview.currentPosition
            if (position >= range.endInclusive.toLong()) {
                preview.pause()
            }
            delay(100)
        }
    }
    val start = range.start.toLong()
    val end = range.endInclusive.toLong()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Lumen.Surface,
        title = { Text("Recortar") },
        text = {
            Column {
                Text(entry.title, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(14.dp))
                RangeSlider(
                    value = range,
                    onValueChange = {
                        // Al menos un segundo de recorte
                        if (it.endInclusive - it.start >= 1_000f) range = it
                    },
                    valueRange = 0f..total.toFloat(),
                    colors = SliderDefaults.colors(activeTrackColor = Lumen.Violet, thumbColor = Lumen.Violet),
                )
                Column {
                    TimeStepper("Inicio", start, onMinus = { nudge(-500, true, range, total) { range = it } }, onPlus = { nudge(500, true, range, total) { range = it } })
                    TimeStepper("Final", end, onMinus = { nudge(-500, false, range, total) { range = it } }, onPlus = { nudge(500, false, range, total) { range = it } })
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Duración: ${clock(end - start)}" + if (playing) " · sonando ${clock(position)}" else "",
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                GhostButton(
                    if (playing) "Pausar" else "Escuchar el tramo", Modifier.fillMaxWidth(),
                    icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                ) {
                    if (playing) {
                        preview.pause()
                    } else {
                        onPausePlayer()
                        preview.seekTo(start)
                        preview.play()
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Fundido al inicio y al final", style = MaterialTheme.typography.bodyMedium)
                        Text("Ideal para tonos de llamada", color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = fade, onCheckedChange = { fade = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = Lumen.Violet, checkedThumbColor = Color.White),
                    )
                }
            }
        },
        confirmButton = {
            GradientButton("Guardar recorte", height = 44.dp) {
                preview.pause()
                onTrim(start, end, fade)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Lumen.TextMid) } },
    )
}

private fun nudge(deltaMs: Long, moveStart: Boolean, range: ClosedFloatingPointRange<Float>, total: Long, set: (ClosedFloatingPointRange<Float>) -> Unit) {
    val start = range.start
    val end = range.endInclusive
    if (moveStart) {
        val s = (start + deltaMs).coerceIn(0f, end - 1_000f)
        set(s..end)
    } else {
        val e = (end + deltaMs).coerceIn(start + 1_000f, total.toFloat())
        set(start..e)
    }
}

@Composable
private fun TimeStepper(label: String, ms: Long, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Lumen.TextLow, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(52.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onMinus) { Text("−½s", color = Lumen.TextMid) }
            Text(clock(ms), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = onPlus) { Text("+½s", color = Lumen.TextMid) }
        }
    }
}
