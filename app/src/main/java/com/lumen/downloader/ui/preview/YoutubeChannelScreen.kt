package com.lumen.downloader.ui.preview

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.ui.graphics.Color
import com.lumen.downloader.ui.components.Skeleton
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumen.downloader.engine.ChannelTab
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.ui.ChannelTabState
import com.lumen.downloader.ui.ChannelView
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.DurationTag
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.RoundIcon
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.screens.ChannelAvatar
import com.lumen.downloader.ui.screens.PlaylistCard
import com.lumen.downloader.ui.screens.ShortTile
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/** Cuántos elementos antes del final se pide la siguiente página (se carga antes de llegar). */
private const val PREFETCH_DISTANCE = 8

@Composable
fun YoutubeChannelScreen(vm: MainViewModel, view: ChannelView) {
    BackHandler(onBack = vm::closeChannel)
    val info = view.info
    val name = info?.name?.ifBlank { null } ?: view.source.title.ifBlank { "Canal" }

    Surface(Modifier.fillMaxSize(), color = Lumen.Bg) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm::closeChannel) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", tint = Lumen.TextHigh) }
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                GhostButton("Analizar", icon = Icons.Rounded.Insights, onClick = vm::openInsights)
                Spacer(Modifier.width(8.dp))
            }

            // Encabezado del canal
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ChannelAvatar(info?.avatar ?: view.source.thumbnail, name, 68.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(
                        info?.handle ?: view.source.channel,
                        Fmt.subscribers(info?.subscribers ?: view.source.subscribers).ifBlank { null },
                    )
                    if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                }
            }

            // Pestañas del canal
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                ChannelTab.entries.forEach { tab ->
                    val selected = tab == view.tab
                    Column(
                        Modifier.clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Tab) { vm.selectChannelTab(tab) }
                            .semantics { this.selected = selected }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            tab.label, color = if (selected) Lumen.TextHigh else Lumen.TextLow,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier.width(28.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                                .then(if (selected) Modifier.background(Lumen.Accent) else Modifier)
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))

            // Cada pestaña tiene su propio desplazamiento: al volver, sigue donde estaba
            key(view.tab) {
                val state = view.current
                when (view.tab) {
                    ChannelTab.HOME -> HomeTab(vm, view, name)
                    ChannelTab.SHORTS -> ShortsTab(vm, state, view.source.title)
                    ChannelTab.VIDEOS -> VideosTab(vm, state)
                    ChannelTab.PLAYLISTS, ChannelTab.RELEASES -> PlaylistsTab(vm, state)
                }
            }
        }
    }
}

/** Pide la siguiente página cuando el usuario se acerca al final de la lista. */
@Composable
private fun InfiniteScroll(listState: LazyListState, state: ChannelTabState, onLoadMore: () -> Unit) {
    LaunchedEffect(listState, state.endReached, state.error) {
        if (state.endReached || state.error != null) return@LaunchedEffect
        snapshotFlow {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount > 0 && last >= layout.totalItemsCount - PREFETCH_DISTANCE
        }.distinctUntilChanged().filter { it }.collect { onLoadMore() }
    }
}

@Composable
private fun InfiniteScroll(gridState: LazyGridState, state: ChannelTabState, onLoadMore: () -> Unit) {
    LaunchedEffect(gridState, state.endReached, state.error) {
        if (state.endReached || state.error != null) return@LaunchedEffect
        snapshotFlow {
            val layout = gridState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount > 0 && last >= layout.totalItemsCount - PREFETCH_DISTANCE
        }.distinctUntilChanged().filter { it }.collect { onLoadMore() }
    }
}

@Composable
private fun VideosTab(vm: MainViewModel, state: ChannelTabState) {
    val listState = rememberLazyListState()
    InfiniteScroll(listState, state, vm::loadMoreChannel)
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(state.items, key = { it.url }, contentType = { "video" }) { r ->
            ChannelVideoRow(r, onPreview = { vm.openPreview(r) }, onDownload = { vm.downloadOptions(r) })
        }
        item(key = "footer", contentType = "footer") { Footer(state, vm::loadMoreChannel) }
    }
}

@Composable
private fun PlaylistsTab(vm: MainViewModel, state: ChannelTabState) {
    val listState = rememberLazyListState()
    InfiniteScroll(listState, state, vm::loadMoreChannel)
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(state.items, key = { it.url }, contentType = { "playlist" }) { r ->
            PlaylistCard(r, Modifier) { vm.openPlaylist(r) }
        }
        item(key = "footer", contentType = "footer") { Footer(state, vm::loadMoreChannel) }
    }
}

@Composable
private fun ShortsTab(vm: MainViewModel, state: ChannelTabState, channelName: String) {
    val gridState = rememberLazyGridState()
    InfiniteScroll(gridState, state, vm::loadMoreChannel)
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(110.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(state.items.size, key = { state.items[it].url }, contentType = { "short" }) { index ->
            ShortTile(state.items[index]) { vm.openFeed(state.items, index, "Shorts · $channelName") }
        }
        item(key = "footer", span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
            Footer(state, vm::loadMoreChannel)
        }
    }
}

/** Videos que se muestran en Inicio debajo del más reciente (el resto, en la pestaña Videos). */
private const val HOME_VIDEOS = 5

/**
 * Inicio del canal: el video más reciente en grande, unos cuantos videos más y filas
 * de Shorts y Playlists. Cada sección aparece cuando llega, sin esperar a las demás.
 */
@Composable
private fun HomeTab(vm: MainViewModel, view: ChannelView, channelName: String) {
    val videos = view.tabs[ChannelTab.VIDEOS] ?: ChannelTabState(loading = true)
    val shorts = view.tabs[ChannelTab.SHORTS]
    val playlists = view.tabs[ChannelTab.PLAYLISTS]
    val latest = videos.items.firstOrNull()

    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            latest != null -> item(key = "hero", contentType = "hero") {
                HeroVideo(latest, onPreview = { vm.openPreview(latest) }, onDownload = { vm.downloadOptions(latest) })
            }
            videos.loading -> item(key = "hero_loading", contentType = "hero_loading") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Skeleton(Modifier.fillMaxWidth().aspectRatio(16f / 9f), RoundedCornerShape(18.dp))
                    Spacer(Modifier.height(10.dp))
                    Skeleton(Modifier.fillMaxWidth(0.8f).height(14.dp))
                }
            }
            videos.error != null -> item(key = "videos_error", contentType = "footer") {
                Footer(videos) { vm.retryChannelTab(ChannelTab.VIDEOS) }
            }
        }

        val more = videos.items.drop(1).take(HOME_VIDEOS)
        if (more.isNotEmpty()) {
            item(key = "videos_title", contentType = "section") {
                HomeSection("Videos", onAll = { vm.selectChannelTab(ChannelTab.VIDEOS) })
            }
            items(more, key = { "v_" + it.url }, contentType = { "video" }) { r ->
                Box(Modifier.padding(horizontal = 16.dp)) {
                    ChannelVideoRow(r, onPreview = { vm.openPreview(r) }, onDownload = { vm.downloadOptions(r) })
                }
            }
        }

        homeRow(
            key = "shorts", title = "Shorts", state = shorts,
            onAll = { vm.selectChannelTab(ChannelTab.SHORTS) },
            onRetry = { vm.retryChannelTab(ChannelTab.SHORTS) },
        ) { list ->
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list.size, key = { list[it].url }, contentType = { "short" }) { index ->
                    Box(Modifier.width(118.dp)) {
                        ShortTile(list[index]) { vm.openFeed(list, index, "Shorts · $channelName") }
                    }
                }
            }
        }

        homeRow(
            key = "playlists", title = "Playlists", state = playlists,
            onAll = { vm.selectChannelTab(ChannelTab.PLAYLISTS) },
            onRetry = { vm.retryChannelTab(ChannelTab.PLAYLISTS) },
        ) { list ->
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(list, key = { it.url }, contentType = { "playlist" }) { r ->
                    PlaylistTile(r) { vm.openPlaylist(r) }
                }
            }
        }
    }
}

/**
 * Una fila horizontal de Inicio. Mientras carga muestra un esqueleto; si el canal no tiene
 * esa sección, no se muestra nada.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.homeRow(
    key: String,
    title: String,
    state: ChannelTabState?,
    onAll: () -> Unit,
    onRetry: () -> Unit,
    content: @Composable (List<SearchResult>) -> Unit,
) {
    when {
        state == null || (state.loading && state.items.isEmpty()) -> item(key = "${key}_loading", contentType = "row_loading") {
            Column {
                HomeSection(title, onAll = null)
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { Skeleton(Modifier.size(width = 118.dp, height = 120.dp), RoundedCornerShape(16.dp)) }
                }
            }
        }
        state.items.isNotEmpty() -> item(key = key, contentType = "row") {
            Column {
                HomeSection(title, onAll = onAll)
                content(state.items)
            }
        }
        // "Este canal no tiene…" o vacía: la sección simplemente no existe
        state.error != null && !state.error.startsWith("Este canal no tiene") -> item(key = "${key}_error", contentType = "row_error") {
            Column {
                HomeSection(title, onAll = null)
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(state.error, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    GhostButton("Reintentar", icon = Icons.Rounded.Refresh, onClick = onRetry)
                }
            }
        }
    }
}

@Composable
private fun HomeSection(title: String, onAll: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (onAll != null) {
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Ver todo: $title", onClick = onAll)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Ver todo", color = Lumen.TextMid, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Lumen.TextMid, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** El video más reciente del canal, en grande. */
@Composable
private fun HeroVideo(r: SearchResult, onPreview: () -> Unit, onDownload: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp))
            .clickable(onClickLabel = "Ver antes de descargar", onClick = onPreview),
    ) {
        // Miniatura grande (la de la lista es mediana, se vería borrosa a todo el ancho)
        Thumb("https://i.ytimg.com/vi/${r.id}/hqdefault.jpg", Modifier.fillMaxWidth().aspectRatio(16f / 9f), corner = 18.dp) {
            Icon(
                Icons.Rounded.PlayArrow, null, tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(54.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f)).padding(10.dp),
            )
            DurationTag(Fmt.duration(r.durationSec))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("Lo más reciente", color = Lumen.Violet, style = MaterialTheme.typography.labelMedium)
                Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Fmt.views(r.views).takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.width(10.dp))
            RoundIcon(Icons.Rounded.Download, "Descargar", gradient = true, size = 42.dp, onClick = onDownload)
        }
    }
}

/** Playlist compacta para la fila horizontal de Inicio. */
@Composable
private fun PlaylistTile(r: SearchResult, onOpen: () -> Unit) {
    Column(Modifier.width(200.dp).clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Abrir playlist", onClick = onOpen)) {
        Thumb(r.thumbnail, Modifier.fillMaxWidth().aspectRatio(16f / 9f), corner = 14.dp) {
            Box(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(56.dp).background(Color.Black.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(r.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ChannelVideoRow(r: SearchResult, onPreview: () -> Unit, onDownload: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Ver antes de descargar", onClick = onPreview),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(r.thumbnail, Modifier.size(width = 144.dp, height = 81.dp), corner = 12.dp) {
            DurationTag(Fmt.duration(r.durationSec))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Fmt.views(r.views).takeIf { it.isNotBlank() }?.let {
                Text(it, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
            }
        }
        RoundIcon(Icons.Rounded.Download, "Descargar", size = 40.dp, onClick = onDownload)
    }
}

/** Pie de la lista: cargando, error con reintento, "Ver más" o fin. */
@Composable
private fun Footer(state: ChannelTabState, onLoadMore: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
        when {
            state.loading -> CircularProgressIndicator(color = Lumen.Violet, modifier = Modifier.size(32.dp))
            state.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.error, color = Lumen.TextMid, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                if (state.items.isEmpty() && state.error.startsWith("Este canal no tiene")) return@Column
                Spacer(Modifier.height(10.dp))
                GhostButton("Reintentar", icon = Icons.Rounded.Refresh, onClick = onLoadMore)
            }
            state.endReached -> Text(
                if (state.items.isEmpty()) "No hay nada aquí" else "Eso es todo",
                color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
            )
            // Normalmente se carga solo al acercarse al final; el botón es por si acaso
            else -> GhostButton("Ver más", icon = Icons.Rounded.ExpandMore, onClick = onLoadMore)
        }
    }
}
