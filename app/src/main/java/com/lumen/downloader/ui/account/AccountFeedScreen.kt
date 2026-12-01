package com.lumen.downloader.ui.account

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumen.downloader.engine.AccountFeed
import com.lumen.downloader.engine.Engine
import com.lumen.downloader.ui.AccountFeedView
import com.lumen.downloader.ui.ChannelTabState
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.EmptyState
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.components.LumenCard
import com.lumen.downloader.ui.components.PlatformMark
import com.lumen.downloader.ui.components.SectionTitle
import com.lumen.downloader.ui.preview.ChannelVideoRow
import com.lumen.downloader.ui.screens.ChannelRow
import com.lumen.downloader.ui.screens.PlaylistCard
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Platform
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

val AccountFeed.icon: ImageVector
    get() = when (this) {
        AccountFeed.RECOMMENDED -> Icons.Rounded.AutoAwesome
        AccountFeed.SUBSCRIPTIONS -> Icons.Rounded.Subscriptions
        AccountFeed.HISTORY -> Icons.Rounded.History
        AccountFeed.WATCH_LATER -> Icons.Rounded.WatchLater
        AccountFeed.LIKED -> Icons.Rounded.ThumbUp
        AccountFeed.PLAYLISTS -> Icons.AutoMirrored.Rounded.PlaylistPlay
        AccountFeed.CHANNELS -> Icons.Rounded.AccountCircle
    }

/** Tarjeta de Inicio: invita a conectar la cuenta o da acceso a sus secciones. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YoutubeAccountCard(signedIn: Boolean, onSignIn: () -> Unit, onOpen: (AccountFeed) -> Unit) {
    if (!signedIn) {
        LumenCard(
            Modifier.fillMaxWidth(),
            background = Brush.linearGradient(listOf(Platform.YOUTUBE.color.copy(alpha = 0.2f), Lumen.Surface)),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlatformMark(Platform.YOUTUBE, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Tu YouTube en Lumen", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Inicia sesión para ver tu historial, Ver más tarde, tus Me gusta, tus playlists y tus suscripciones.",
                            color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                GradientButton("Iniciar sesión con YouTube", Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.Login, height = 44.dp, onClick = onSignIn)
            }
        }
        return
    }
    Column {
        SectionTitle("Tu YouTube")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AccountFeed.entries.forEach { feed ->
                Row(
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Lumen.Surface)
                        .clickable(onClickLabel = "Abrir ${feed.label}") { onOpen(feed) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(feed.icon, null, tint = Platform.YOUTUBE.color, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(feed.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Una sección de la cuenta: videos, playlists o canales, cargados por páginas. */
@Composable
fun AccountFeedScreen(vm: MainViewModel, view: AccountFeedView) {
    BackHandler(onBack = vm::closeAccountFeed)
    val state = view.state
    val listState = rememberLazyListState()

    LaunchedEffect(listState, state.endReached, state.error) {
        if (state.endReached || state.error != null) return@LaunchedEffect
        snapshotFlow {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount > 0 && last >= layout.totalItemsCount - 8
        }.distinctUntilChanged().filter { it }.collect { vm.loadMoreAccountFeed() }
    }

    Surface(Modifier.fillMaxSize(), color = Lumen.Bg) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm::closeAccountFeed) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", tint = Lumen.TextHigh) }
                Icon(view.feed.icon, null, tint = Platform.YOUTUBE.color, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(view.feed.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(
                    state.items, key = { it.url },
                    contentType = { if (it.isChannel) "channel" else if (it.isPlaylist) "playlist" else "video" },
                ) { r ->
                    when {
                        r.isChannel -> ChannelRow(r, Modifier) { vm.openChannel(r) }
                        r.isPlaylist -> PlaylistCard(r, Modifier) { vm.openPlaylist(r) }
                        else -> ChannelVideoRow(
                            r,
                            onPreview = { if (r.isShort) vm.openFeed(listOf(r), 0, "Short") else vm.openPreview(r) },
                            onDownload = { vm.downloadOptions(r) },
                        )
                    }
                }
                item(key = "footer", contentType = "footer") { FeedFooter(vm, state) }
            }
        }
    }
}

@Composable
private fun FeedFooter(vm: MainViewModel, state: ChannelTabState) {
    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
        when {
            state.loading -> CircularProgressIndicator(color = Lumen.Violet, modifier = Modifier.size(32.dp))
            state.error == Engine.SESSION_EXPIRED -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.error, color = Lumen.TextMid, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                GradientButton("Iniciar sesión de nuevo", icon = Icons.AutoMirrored.Rounded.Login, height = 44.dp) {
                    vm.closeAccountFeed()
                    vm.openYoutubeLogin()
                }
            }
            state.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.error, color = Lumen.TextMid, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                GhostButton("Reintentar", icon = Icons.Rounded.Refresh, onClick = vm::loadMoreAccountFeed)
            }
            state.endReached && state.items.isEmpty() ->
                EmptyState(Icons.Rounded.History, "No hay nada aquí", "Esta sección de tu cuenta está vacía.")
            state.endReached -> Text("Eso es todo", color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall)
            else -> GhostButton("Ver más", icon = Icons.Rounded.ExpandMore, onClick = vm::loadMoreAccountFeed)
        }
    }
}
