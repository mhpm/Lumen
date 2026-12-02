package com.lumen.downloader.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.downloader.library.MediaEntry
import com.lumen.downloader.library.PlaylistSummary
import com.lumen.downloader.library.FolderSummary
import com.lumen.downloader.library.Tag
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.EmptyState
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.openWithOtherApp
import com.lumen.downloader.util.shareMedia
import java.text.Collator

private enum class Section(val label: String) {
    MUSIC("Música"), VIDEOS("Videos"), FAVORITES("Favoritos"), FOLDERS("Carpetas"), PLAYLISTS("Listas")
}

private enum class SortOrder(val label: String) {
    RECENT("Más recientes"), NAME("Nombre (A–Z)"), DURATION("Duración"), SIZE("Tamaño")
}

private fun List<MediaEntry>.sortedBy(order: SortOrder): List<MediaEntry> = when (order) {
    SortOrder.RECENT -> sortedByDescending { it.addedAt }
    SortOrder.NAME -> {
        // Collator ordena bien las tildes y la ñ
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        sortedWith { a, b -> collator.compare(a.title, b.title) }
    }
    SortOrder.DURATION -> sortedByDescending { it.durationMs }
    SortOrder.SIZE -> sortedByDescending { it.sizeBytes }
}

@Composable
fun LibraryScreen(
    vm: MainViewModel,
    library: LibraryViewModel,
    onOpenPlaylist: (Long) -> Unit,
) {
    val media by library.media.collectAsStateWithLifecycle()
    val playlists by library.playlists.collectAsStateWithLifecycle()
    val folders by library.folders.collectAsStateWithLifecycle()
    val tags by library.tags.collectAsStateWithLifecycle()
    val tagsByMedia by library.tagsByMedia.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(Section.MUSIC) }
    val organize = Organize(folders.orEmpty(), tags, tagsByMedia)

    // Al volver a la pantalla se detecta lo que se haya borrado o agregado fuera de Lumen
    LifecycleResumeEffect(Unit) {
        library.refresh()
        onPauseOrDispose { }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Biblioteca", style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 12.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Section.entries.forEach { s ->
                val selected = s == section
                Text(
                    s.label,
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .then(if (selected) Modifier.background(Lumen.Accent) else Modifier.background(Lumen.Surface))
                        .clickable { section = s }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    color = if (selected) Color.White else Lumen.TextMid,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        val all = media
        if (all == null) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Lumen.Violet)
            }
        } else if (section == Section.PLAYLISTS) {
            PlaylistsSection(library, vm, playlists.orEmpty(), onOpenPlaylist)
        } else if (section == Section.FOLDERS) {
            FoldersSection(vm, library, all, playlists.orEmpty(), organize)
        } else {
            val items = when (section) {
                Section.MUSIC -> all.filter { it.isAudio }
                Section.VIDEOS -> all.filter { !it.isAudio }
                else -> all.filter { it.isFavorite }
            }
            // Cada sección conserva su propia búsqueda y selección
            androidx.compose.runtime.key(section) {
                MediaSection(vm, library, section, items, playlists.orEmpty(), organize)
            }
        }
    }
}

/** Carpetas y etiquetas que necesitan las listas de la biblioteca. */
private data class Organize(
    val folders: List<FolderSummary>,
    val tags: List<Tag>,
    val tagsByMedia: Map<String, List<Tag>>,
)

@Composable
private fun MediaSection(
    vm: MainViewModel,
    library: LibraryViewModel,
    section: Section,
    items: List<MediaEntry>,
    playlists: List<PlaylistSummary>,
    organize: Organize,
    /** Dentro de una carpeta: su id (para "Sacar de la carpeta") */
    folderId: Long? = null,
) {
    val context = LocalContext.current
    val playback by vm.playerConnection.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(SortOrder.RECENT) }
    var tagFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var toDelete by remember { mutableStateOf<List<MediaEntry>?>(null) }
    var toPlaylist by remember { mutableStateOf<List<MediaEntry>?>(null) }
    var toFolder by remember { mutableStateOf<List<MediaEntry>?>(null) }
    var toTag by remember { mutableStateOf<List<MediaEntry>?>(null) }
    var toTrim by remember { mutableStateOf<MediaEntry?>(null) }

    // Solo las etiquetas que tiene algo de esta sección
    val sectionTags = remember(items, organize) {
        val used = items.flatMapTo(HashSet()) { e -> organize.tagsByMedia[e.id].orEmpty().map { it.id } }
        organize.tags.filter { it.id in used }
    }
    val activeTag = tagFilter?.takeIf { id -> sectionTags.any { it.id == id } }
    val shown = remember(items, query, order, activeTag, organize.tagsByMedia) {
        items.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
            .filter { e -> activeTag == null || organize.tagsByMedia[e.id].orEmpty().any { it.id == activeTag } }
            .sortedBy(order)
    }

    toFolder?.let { entries ->
        FolderPickerDialog(
            organize.folders,
            current = entries.map { it.folderId }.distinct().singleOrNull(),
            onPick = {
                library.moveToFolder(entries, it)
                selection = emptySet()
                toFolder = null
            },
            onCreate = {
                library.createFolder(it, entries)
                selection = emptySet()
                toFolder = null
            },
            onDismiss = { toFolder = null },
        )
    }
    toTag?.let { entries ->
        TagsDialog(
            entries, organize.tags, organize.tagsByMedia,
            onToggle = { tag, on -> library.setTag(tag, entries, on) },
            onCreate = { library.createTag(it, entries) },
            onDelete = { library.deleteTag(it) },
            onDismiss = {
                selection = emptySet()
                toTag = null
            },
        )
    }
    toTrim?.let { entry ->
        TrimDialog(
            entry,
            onPausePlayer = vm.playerConnection::pause,
            onTrim = { start, end, fade ->
                vm.trimAudio(entry, start, end, fade)
                toTrim = null
            },
            onDismiss = { toTrim = null },
        )
    }
    // Solo cuenta lo que sigue visible: nunca se actúa sobre algo que no se ve
    val selected = shown.filter { it.id in selection }
    val selecting = selected.isNotEmpty()

    BackHandler(enabled = selecting) { selection = emptySet() }

    toDelete?.let { entries ->
        DeleteFilesDialog(
            entries,
            onConfirm = {
                vm.deleteMedia(entries)
                selection = emptySet()
                toDelete = null
            },
            onDismiss = { toDelete = null },
        )
    }
    toPlaylist?.let { entries ->
        AddToPlaylistDialog(
            playlists,
            onPick = {
                library.addToPlaylist(it, entries)
                selection = emptySet()
                toPlaylist = null
            },
            onCreate = {
                library.createPlaylist(it, entries)
                selection = emptySet()
                toPlaylist = null
            },
            onDismiss = { toPlaylist = null },
        )
    }

    if (items.isEmpty()) {
        val (icon, title, subtitle) = when (section) {
            Section.MUSIC -> Triple(Icons.Rounded.MusicNote, "Aún no tienes música", "Descarga el audio de un video y aparecerá aquí.")
            Section.VIDEOS -> Triple(Icons.Rounded.Movie, "Aún no tienes videos", "Los videos que descargues aparecerán aquí.")
            Section.FOLDERS -> Triple(
                Icons.Rounded.Folder, "Carpeta vacía",
                "En Música o Videos, abre el menú ⋮ de una canción y elige «Mover a carpeta».",
            )
            else -> Triple(Icons.Rounded.FavoriteBorder, "Sin favoritos todavía", "Toca el corazón en cualquier canción o video.")
        }
        EmptyState(icon, title, subtitle, Modifier.fillMaxWidth().padding(top = 32.dp))
        return
    }

    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            SelectionBar(
                count = selected.size,
                allFavorite = selected.all { it.isFavorite },
                onClose = { selection = emptySet() },
                onSelectAll = { selection = shown.mapTo(HashSet()) { it.id } },
                onFavorite = {
                    library.setFavorite(selected, favorite = !selected.all { it.isFavorite })
                    selection = emptySet()
                },
                onAddToPlaylist = { toPlaylist = selected },
                onMoveToFolder = { toFolder = selected },
                onTag = { toTag = selected },
                onDelete = { toDelete = selected },
            )
        } else {
            SearchAndSort(query, { query = it }, order, { order = it })
            if (sectionTags.isNotEmpty()) TagFilterRow(sectionTags, activeTag) { tagFilter = it }
            if (shown.isNotEmpty()) {
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GradientButton("Reproducir todo", Modifier.weight(1f), icon = Icons.Rounded.PlayArrow, height = 48.dp) {
                        vm.playAll(shown, shuffle = false)
                    }
                    GhostButton("Aleatorio", Modifier.weight(1f), icon = Icons.Rounded.Shuffle) {
                        vm.playAll(shown, shuffle = true)
                    }
                }
            }
        }

        Text(
            countLabel(shown.size) + if (selecting) "" else " · mantén pulsado para seleccionar",
            color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )

        if (shown.isEmpty()) {
            EmptyState(Icons.Rounded.Search, "Sin resultados", "Prueba con otras palabras.", Modifier.fillMaxWidth())
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(shown, key = { it.id }, contentType = { "media" }) { entry ->
                val toggleSelection = {
                    selection = if (entry.id in selection) selection - entry.id else selection + entry.id
                }
                MediaRow(
                    entry = entry,
                    isCurrent = playback.mediaId == entry.id,
                    selected = if (selecting) entry.id in selection else null,
                    modifier = Modifier.animateItem(),
                    onClick = { if (selecting) toggleSelection() else vm.play(entry, shown) },
                    onLongClick = toggleSelection,
                    onToggleFavorite = { library.toggleFavorite(entry.id) },
                    tags = organize.tagsByMedia[entry.id].orEmpty(),
                    actions = listOfNotNull(
                        MenuAction("Reproducir a continuación", Icons.AutoMirrored.Rounded.PlaylistPlay) { vm.playNext(entry) },
                        MenuAction("Añadir a la cola", Icons.AutoMirrored.Rounded.QueueMusic) { vm.addToQueue(listOf(entry)) },
                        MenuAction("Añadir a una lista", Icons.AutoMirrored.Rounded.PlaylistAdd) { toPlaylist = listOf(entry) },
                        MenuAction("Mover a carpeta", Icons.Rounded.DriveFileMove) { toFolder = listOf(entry) },
                        MenuAction("Sacar de la carpeta", Icons.Rounded.FolderOff) {
                            library.moveToFolder(listOf(entry), null)
                        }.takeIf { folderId != null },
                        MenuAction("Etiquetas", Icons.AutoMirrored.Rounded.Label) { toTag = listOf(entry) },
                        MenuAction("Recortar", Icons.Rounded.ContentCut) { toTrim = entry }.takeIf { entry.isAudio },
                        MenuAction("Preparar para aprender inglés", Icons.Rounded.School) { vm.prepareLesson(entry) }
                            .takeIf { entry.platform == com.lumen.downloader.util.Platform.YOUTUBE },
                        MenuAction("Seleccionar", Icons.Rounded.Checklist) { toggleSelection() },
                        MenuAction("Compartir", Icons.Rounded.Share) { shareMedia(context, entry) },
                        MenuAction("Abrir con otra app", Icons.AutoMirrored.Rounded.OpenInNew) { openWithOtherApp(context, entry) },
                        MenuAction("Eliminar del teléfono", Icons.Rounded.Delete, danger = true) { toDelete = listOf(entry) },
                    ),
                )
            }
        }
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    allFavorite: Boolean,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onMoveToFolder: () -> Unit,
    onTag: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))
            .background(Lumen.SurfaceHigh).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(Icons.Rounded.Close, "Cancelar selección", onClick = onClose)
        Text("$count", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        BarButton(Icons.Rounded.SelectAll, "Seleccionar todo", onClick = onSelectAll)
        BarButton(
            if (allFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (allFavorite) "Quitar de favoritos" else "Añadir a favoritos",
            tint = Lumen.Pink, onClick = onFavorite,
        )
        BarButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "Añadir a una lista", onClick = onAddToPlaylist)
        OverflowMenu(
            listOf(
                MenuAction("Mover a carpeta", Icons.Rounded.DriveFileMove, onClick = onMoveToFolder),
                MenuAction("Etiquetas", Icons.AutoMirrored.Rounded.Label, onClick = onTag),
                MenuAction("Eliminar del teléfono", Icons.Rounded.Delete, danger = true, onClick = onDelete),
            )
        )
    }
}

@Composable
private fun SearchAndSort(
    query: String,
    onQuery: (String) -> Unit,
    order: SortOrder,
    onOrder: (SortOrder) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(14.dp)).background(Lumen.Surface)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = Lumen.TextLow, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text("Buscar en tu biblioteca", color = Lumen.TextLow, style = MaterialTheme.typography.bodyMedium)
                }
                BasicTextField(
                    value = query, onValueChange = onQuery, singleLine = true,
                    textStyle = TextStyle(color = Lumen.TextHigh, fontSize = 14.sp),
                    cursorBrush = SolidColor(Lumen.Violet),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, "Borrar búsqueda", tint = Lumen.TextMid, modifier = Modifier.size(18.dp))
                }
            }
        }
        Box {
            BarButton(Icons.AutoMirrored.Rounded.Sort, "Ordenar") { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Lumen.SurfaceHigh) {
                SortOrder.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label, color = if (option == order) Lumen.Violet else Lumen.TextHigh) },
                        trailingIcon = { if (option == order) Icon(Icons.Rounded.Check, "Seleccionado", tint = Lumen.Violet) },
                        onClick = {
                            menu = false
                            onOrder(option)
                        },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Listas

@Composable
private fun PlaylistsSection(
    library: LibraryViewModel,
    vm: MainViewModel,
    playlists: List<PlaylistSummary>,
    onOpen: (Long) -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<PlaylistSummary?>(null) }
    var deleting by remember { mutableStateOf<PlaylistSummary?>(null) }

    if (creating) {
        NameDialog(
            "Nueva lista", "Crear",
            onConfirm = { library.createPlaylist(it); creating = false },
            onDismiss = { creating = false },
        )
    }
    renaming?.let { summary ->
        NameDialog(
            "Cambiar nombre", "Guardar", initial = summary.playlist.name,
            onConfirm = { library.renamePlaylist(summary.playlist.id, it); renaming = null },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { summary ->
        ConfirmDialog(
            title = "¿Eliminar la lista?",
            message = "Se eliminará «${summary.playlist.name}». Las canciones y videos no se borran.",
            confirmLabel = "Eliminar lista",
            onConfirm = { library.deletePlaylist(summary.playlist.id); deleting = null },
            onDismiss = { deleting = null },
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            GradientButton("Nueva lista", Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, height = 48.dp) {
                creating = true
            }
        }
        if (playlists.isEmpty()) {
            item {
                EmptyState(
                    Icons.Rounded.LibraryMusic, "Crea tu primera lista",
                    "Agrupa canciones y videos para reproducirlos en el orden que quieras.",
                    Modifier.fillMaxWidth(),
                )
            }
        }
        items(playlists, key = { it.playlist.id }, contentType = { "playlist" }) { summary ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Lumen.Surface)
                    .clickable { onOpen(summary.playlist.id) }
                    .padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Thumb(summary.cover, Modifier.size(56.dp), corner = 12.dp) {
                    if (summary.cover == null) {
                        Box(Modifier.fillMaxSize().background(Lumen.AccentSoft), contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = Lumen.Violet)
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(summary.playlist.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(countLabel(summary.itemCount), color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                }
                OverflowMenu(
                    listOf(
                        MenuAction("Cambiar nombre", Icons.Rounded.Edit) { renaming = summary },
                        MenuAction("Eliminar lista", Icons.Rounded.Delete, danger = true) { deleting = summary },
                    )
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Carpetas

@Composable
private fun FoldersSection(
    vm: MainViewModel,
    library: LibraryViewModel,
    all: List<MediaEntry>,
    playlists: List<PlaylistSummary>,
    organize: Organize,
) {
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<FolderSummary?>(null) }
    var deleting by remember { mutableStateOf<FolderSummary?>(null) }
    val open = organize.folders.firstOrNull { it.folder.id == openId }

    if (creating) {
        NameDialog("Nueva carpeta", "Crear", onConfirm = { library.createFolder(it); creating = false }, onDismiss = { creating = false })
    }
    renaming?.let { f ->
        NameDialog(
            "Cambiar nombre", "Guardar", initial = f.folder.name,
            onConfirm = { library.renameFolder(f.folder.id, it); renaming = null },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { f ->
        ConfirmDialog(
            title = "¿Eliminar la carpeta?",
            message = "Se eliminará «${f.folder.name}». Las canciones y videos no se borran: quedan sin carpeta.",
            confirmLabel = "Eliminar carpeta",
            onConfirm = {
                library.deleteFolder(f.folder.id)
                if (openId == f.folder.id) openId = null
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }

    // Dentro de una carpeta: su contenido (música y videos) con las mismas acciones de siempre
    if (open != null) {
        BackHandler { openId = null }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BarButton(Icons.AutoMirrored.Rounded.ArrowBack, "Volver a carpetas") { openId = null }
                Icon(Icons.Rounded.Folder, null, tint = Lumen.Violet, modifier = Modifier.padding(horizontal = 6.dp))
                Text(
                    open.folder.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                OverflowMenu(
                    listOf(
                        MenuAction("Cambiar nombre", Icons.Rounded.Edit) { renaming = open },
                        MenuAction("Eliminar carpeta", Icons.Rounded.Delete, danger = true) { deleting = open },
                    )
                )
            }
            androidx.compose.runtime.key(open.folder.id) {
                MediaSection(
                    vm, library, Section.FOLDERS, all.filter { it.folderId == open.folder.id }, playlists, organize,
                    folderId = open.folder.id,
                )
            }
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "new", contentType = "new") {
            GhostButton("Nueva carpeta", Modifier.fillMaxWidth(), icon = Icons.Rounded.CreateNewFolder) { creating = true }
        }
        if (organize.folders.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                EmptyState(
                    Icons.Rounded.Folder, "Sin carpetas todavía",
                    "Agrupa tu música y tus videos como quieras: «Gym», «Viaje», «Alabanza»…",
                    Modifier.fillMaxWidth(),
                )
            }
        }
        items(organize.folders, key = { it.folder.id }, contentType = { "folder" }) { f ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Lumen.Surface)
                    .clickable { openId = f.folder.id }.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 2.dp)
                    .animateItem(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(width = 88.dp, height = 56.dp).clip(RoundedCornerShape(12.dp)).background(Lumen.AccentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    if (f.cover != null) Thumb(f.cover, Modifier.fillMaxSize(), corner = 12.dp)
                    Icon(
                        Icons.Rounded.Folder, null, tint = Color.White,
                        modifier = Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).padding(5.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.folder.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(countLabel(f.itemCount), color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                }
                OverflowMenu(
                    listOf(
                        MenuAction("Cambiar nombre", Icons.Rounded.Edit) { renaming = f },
                        MenuAction("Eliminar carpeta", Icons.Rounded.Delete, danger = true) { deleting = f },
                    )
                )
            }
        }
    }
}
