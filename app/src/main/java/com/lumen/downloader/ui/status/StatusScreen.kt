package com.lumen.downloader.ui.status

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.lumen.downloader.status.StatusItem
import com.lumen.downloader.status.StatusSource
import com.lumen.downloader.status.VideoFrames
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.EmptyState
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.preview.VideoSurface
import com.lumen.downloader.ui.theme.Lumen

private val WhatsAppGreen = Color(0xFF25D366)

private enum class StatusFilter(val label: String) { ALL("Todos"), PHOTOS("Fotos"), VIDEOS("Videos") }

@Composable
fun StatusScreen(vm: MainViewModel, onBack: () -> Unit) {
    val statuses: StatusViewModel = viewModel()
    // Una vez para toda la cuadrícula, no en cada miniatura
    val context = LocalContext.current
    val state by statuses.state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(StatusFilter.ALL) }
    var viewing by rememberSaveable { mutableStateOf<Int?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { statuses.onFolderPicked(it) }

    LaunchedEffect(Unit) { statuses.messages.collect(vm::toastMessage) }
    // Al volver de WhatsApp aparecen los estados recién vistos
    LifecycleResumeEffect(state.source) {
        statuses.load()
        onPauseOrDispose { }
    }

    val shown = state.items.filter {
        when (filter) {
            StatusFilter.ALL -> true
            StatusFilter.PHOTOS -> !it.isVideo
            StatusFilter.VIDEOS -> it.isVideo
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", tint = Lumen.TextHigh) }
                Text("Estados de WhatsApp", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (state.hasAccess == true) {
                    IconButton(onClick = statuses::load) { Icon(Icons.Rounded.Refresh, "Actualizar", tint = Lumen.TextMid) }
                }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusSource.entries.forEach { source ->
                    Chip(source.label, selected = source == state.source) { statuses.selectSource(source) }
                }
            }
            Spacer(Modifier.height(12.dp))

            when {
                state.hasAccess == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = WhatsAppGreen)
                }
                state.hasAccess == false -> AccessCard(state.source) { picker.launch(state.source.initialUri) }
                state.items.isEmpty() -> EmptyState(
                    Icons.Rounded.Visibility, "No hay estados",
                    "Abre ${state.source.label} y mira los estados de tus contactos. Los que veas aparecerán aquí durante 24 horas.",
                    Modifier.fillMaxWidth().padding(top = 24.dp),
                )
                else -> {
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusFilter.entries.forEach { f ->
                            val count = when (f) {
                                StatusFilter.ALL -> state.items.size
                                StatusFilter.PHOTOS -> state.items.count { !it.isVideo }
                                StatusFilter.VIDEOS -> state.items.count { it.isVideo }
                            }
                            Chip("${f.label} · $count", selected = f == filter) { filter = f }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val unsaved = shown.filterNot { it.name in state.saved }
                    Box(Modifier.fillMaxSize()) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(110.dp),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(shown, key = { _, it -> it.uri.toString() }, contentType = { _, it -> if (it.isVideo) "video" else "photo" }) { index, item ->
                                StatusTile(
                                    item, context, saved = item.name in state.saved,
                                    onOpen = { viewing = index },
                                    onSave = { statuses.save(listOf(item)) },
                                )
                            }
                        }
                        if (unsaved.isNotEmpty()) {
                            GradientButton(
                                "Guardar todos (${unsaved.size})",
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
                                icon = Icons.Rounded.Download, height = 52.dp,
                            ) { statuses.save(unsaved) }
                        }
                    }
                }
            }
        }

        viewing?.let { start ->
            if (shown.isEmpty()) {
                viewing = null
            } else {
                StatusViewer(statuses, shown, start.coerceIn(shown.indices), state.saved, onClose = { viewing = null })
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) WhatsAppGreen.copy(alpha = 0.2f) else Lumen.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        color = if (selected) WhatsAppGreen else Lumen.TextMid,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun AccessCard(source: StatusSource, onGrant: () -> Unit) {
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Lumen.Surface).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(WhatsAppGreen.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Forum, null, tint = WhatsAppGreen, modifier = Modifier.size(36.dp)) }
        Spacer(Modifier.height(14.dp))
        Text("Guarda los estados de ${source.label}", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(14.dp))
        Step("1", Icons.Rounded.Visibility, "Abre ${source.label} y mira los estados que quieras guardar.")
        Step("2", Icons.Rounded.Folder, "Toca el botón de abajo. Se abrirá la carpeta .Statuses.")
        Step("3", Icons.Rounded.CheckCircle, "Toca \"Usar esta carpeta\" y luego \"Permitir\".")
        Spacer(Modifier.height(16.dp))
        GradientButton("Dar acceso a los estados", Modifier.fillMaxWidth(), icon = Icons.Rounded.Folder, height = 50.dp, onClick = onGrant)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, tint = Lumen.TextLow, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "Lumen solo podrá leer esa carpeta. Si no se abre sola, búscala en: ${source.folderHint}",
                color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Step(number: String, icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(WhatsAppGreen),
            contentAlignment = Alignment.Center,
        ) { Text(number, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
        Spacer(Modifier.width(10.dp))
        Icon(icon, null, tint = Lumen.TextMid, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StatusTile(item: StatusItem, context: Context, saved: Boolean, onOpen: () -> Unit, onSave: () -> Unit) {
    Box(Modifier.aspectRatio(0.72f).clip(RoundedCornerShape(14.dp)).background(Lumen.Surface).clickable(onClick = onOpen)) {
        StatusPicture(item, ContentScale.Crop, context)
        if (item.isVideo) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
            Icon(
                Icons.Rounded.PlayArrow, "Video", tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(40.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)).padding(6.dp),
            )
        }
        if (saved) {
            Icon(
                Icons.Rounded.CheckCircle, "Guardado", tint = WhatsAppGreen,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
            )
        } else {
            IconButton(onClick = onSave, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(
                    Icons.Rounded.Download, "Guardar", tint = Color.White,
                    modifier = Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)).padding(5.dp),
                )
            }
        }
    }
}

/** Foto, o el primer cuadro si es video. */
@Composable
private fun StatusPicture(item: StatusItem, scale: ContentScale, context: Context) {
    if (!item.isVideo) {
        AsyncImage(model = item.uri.toString(), contentDescription = null, contentScale = scale, modifier = Modifier.fillMaxSize())
        return
    }
    val frame by produceState<android.graphics.Bitmap?>(null, item.uri) { value = VideoFrames.load(context, item.uri) }
    frame?.let { Image(it.asImageBitmap(), null, contentScale = scale, modifier = Modifier.fillMaxSize()) }
}

@Composable
private fun StatusViewer(
    statuses: StatusViewModel,
    items: List<StatusItem>,
    start: Int,
    saved: Set<String>,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val pager = rememberPagerState(initialPage = start) { items.size }
    val player by statuses.player.player.collectAsStateWithLifecycle()
    val playback by statuses.player.state.collectAsStateWithLifecycle()
    val current = items.getOrNull(pager.settledPage)

    LaunchedEffect(current?.uri) {
        if (current?.isVideo == true) statuses.player.playLocal(current.uri.toString(), current.uri, loop = true)
        else statuses.player.stop()
    }
    DisposableEffect(Unit) { onDispose { statuses.player.stop() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { statuses.player.pause() }
    BackHandler(onBack = onClose)

    Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
        Box(Modifier.fillMaxSize()) {
            HorizontalPager(pager, key = { items[it].uri.toString() }, modifier = Modifier.fillMaxSize()) { page ->
                val item = items[page]
                val isCurrent = page == pager.settledPage
                Box(
                    Modifier.fillMaxSize().pointerInput(isCurrent, item.isVideo) {
                        detectTapGestures(onTap = { if (isCurrent && item.isVideo) statuses.player.togglePlay() })
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    StatusPicture(item, ContentScale.Fit, context)
                    if (item.isVideo && isCurrent) {
                        VideoSurface(player, playback.aspect, Modifier.fillMaxSize()) { StatusPicture(item, ContentScale.Fit, context) }
                        if (playback.showPlayButton) {
                            Icon(
                                Icons.Rounded.PlayArrow, "Reproducir", tint = Color.White,
                                modifier = Modifier.size(80.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)).padding(12.dp),
                            )
                        }
                    }
                }
            }

            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Cerrar", tint = Color.White) }
                Text("${pager.settledPage + 1} / ${items.size}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            }

            current?.let { item ->
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                        .safeDrawingPadding().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (item.name in saved) {
                        GhostButton("Guardado", Modifier.weight(1f), icon = Icons.Rounded.CheckCircle) {}
                    } else {
                        GradientButton("Guardar", Modifier.weight(1f), icon = Icons.Rounded.Download, height = 48.dp) {
                            statuses.save(listOf(item))
                        }
                    }
                    GhostButton("Compartir", Modifier.weight(1f), icon = Icons.Rounded.Share) { share(context, item) }
                }
            }
        }
    }
}

private fun share(context: Context, item: StatusItem) {
    val intent = Intent(Intent.ACTION_SEND)
        .setType(item.mime)
        .putExtra(Intent.EXTRA_STREAM, item.uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Compartir estado").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
