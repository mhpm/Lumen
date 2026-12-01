package com.lumen.downloader.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.downloader.library.MediaEntry
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.EmptyState
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.shareMedia

@Composable
fun PlaylistScreen(
    vm: MainViewModel,
    library: LibraryViewModel,
    playlistId: Long,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val playlists by library.playlists.collectAsStateWithLifecycle()
    val allMedia by library.media.collectAsStateWithLifecycle()
    val itemsFlow = remember(playlistId) { library.playlistMedia(playlistId) }
    val items by itemsFlow.collectAsStateWithLifecycle(initialValue = null)
    val playback by vm.playerConnection.state.collectAsStateWithLifecycle()
    val name = playlists?.firstOrNull { it.playlist.id == playlistId }?.playlist?.name.orEmpty()

    var picking by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deletingList by rememberSaveable { mutableStateOf(false) }
    var fileToDelete by remember { mutableStateOf<MediaEntry?>(null) }

    if (picking) {
        val inList = items.orEmpty().mapTo(HashSet()) { it.id }
        MediaPickerDialog(
            candidates = allMedia.orEmpty().filterNot { it.id in inList },
            onConfirm = { library.addToPlaylist(playlistId, name, it); picking = false },
            onDismiss = { picking = false },
        )
    }
    if (renaming) {
        NameDialog(
            "Cambiar nombre", "Guardar", initial = name,
            onConfirm = { library.renamePlaylist(playlistId, it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
    if (deletingList) {
        ConfirmDialog(
            title = "¿Eliminar la lista?",
            message = "Se eliminará «$name». Las canciones y videos no se borran.",
            confirmLabel = "Eliminar lista",
            onConfirm = {
                deletingList = false
                library.deletePlaylist(playlistId)
                onBack()
            },
            onDismiss = { deletingList = false },
        )
    }
    fileToDelete?.let { entry ->
        DeleteFilesDialog(
            listOf(entry),
            onConfirm = { vm.deleteMedia(listOf(entry)); fileToDelete = null },
            onDismiss = { fileToDelete = null },
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BarButton(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", onClick = onBack)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(countLabel(items?.size ?: 0), color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
            }
            BarButton(Icons.Rounded.Add, "Añadir canciones o videos") { picking = true }
            OverflowMenu(
                listOf(
                    MenuAction("Cambiar nombre", Icons.Rounded.Edit) { renaming = true },
                    MenuAction("Eliminar lista", Icons.Rounded.Delete, danger = true) { deletingList = true },
                )
            )
        }

        val list = items ?: return@Column
        if (list.isEmpty()) {
            EmptyState(
                Icons.AutoMirrored.Rounded.QueueMusic, "Esta lista está vacía",
                "Añade canciones o videos de tu biblioteca.",
                Modifier.fillMaxWidth().padding(top = 24.dp),
            )
            GradientButton(
                "Añadir", Modifier.align(Alignment.CenterHorizontally), icon = Icons.Rounded.Add, height = 48.dp,
            ) { picking = true }
            return@Column
        }

        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GradientButton("Reproducir", Modifier.weight(1f), icon = Icons.Rounded.PlayArrow, height = 48.dp) {
                vm.playAll(list, shuffle = false)
            }
            GhostButton("Aleatorio", Modifier.weight(1f), icon = Icons.Rounded.Shuffle) {
                vm.playAll(list, shuffle = true)
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(list, key = { _, entry -> entry.id }, contentType = { _, _ -> "media" }) { index, entry ->
                MediaRow(
                    entry = entry,
                    isCurrent = playback.mediaId == entry.id,
                    selected = null,
                    modifier = Modifier.animateItem(),
                    onClick = { vm.play(entry, list) },
                    onToggleFavorite = { library.toggleFavorite(entry.id) },
                    actions = listOfNotNull(
                        MenuAction("Subir", Icons.Rounded.ArrowUpward) {
                            library.moveInPlaylist(playlistId, entry.id, -1)
                        }.takeIf { index > 0 },
                        MenuAction("Bajar", Icons.Rounded.ArrowDownward) {
                            library.moveInPlaylist(playlistId, entry.id, 1)
                        }.takeIf { index < list.lastIndex },
                        MenuAction("Reproducir a continuación", Icons.AutoMirrored.Rounded.PlaylistPlay) {
                            vm.playNext(entry)
                        },
                        MenuAction("Compartir", Icons.Rounded.Share) { shareMedia(context, entry) },
                        MenuAction("Quitar de esta lista", Icons.Rounded.RemoveCircleOutline) {
                            library.removeFromPlaylist(playlistId, entry.id)
                        },
                        MenuAction("Eliminar del teléfono", Icons.Rounded.Delete, danger = true) {
                            fileToDelete = entry
                        },
                    ),
                )
            }
        }
    }
}
