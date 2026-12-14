package com.lumen.downloader.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.lumen.downloader.engine.YoutubeWeb
import kotlinx.coroutines.delay
import android.content.ClipboardManager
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.SearchMode
import com.lumen.downloader.ui.SearchState
import com.lumen.downloader.ui.TIKTOK_KEYWORD_HINT
import com.lumen.downloader.ui.matchingChannels
import com.lumen.downloader.ui.components.DurationTag
import com.lumen.downloader.ui.components.EmptyState
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.components.Pill
import com.lumen.downloader.ui.components.PlatformMark
import com.lumen.downloader.ui.components.RoundIcon
import com.lumen.downloader.ui.components.Skeleton
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt
import com.lumen.downloader.util.Platform

private val SearchMode.icon: ImageVector
    get() = when (this) {
        SearchMode.VIDEOS -> Icons.Rounded.OndemandVideo
        SearchMode.MUSIC -> Icons.Rounded.Headphones
        SearchMode.SHORTS -> Icons.Rounded.Smartphone
        SearchMode.PLAYLISTS -> Icons.AutoMirrored.Rounded.PlaylistPlay
        SearchMode.CHANNELS -> Icons.Rounded.AccountCircle
        SearchMode.TIKTOK -> Icons.Rounded.MusicNote
    }

private val SearchMode.placeholder: String
    get() = when (this) {
        SearchMode.VIDEOS -> "Buscar videos o música en YouTube"
        SearchMode.MUSIC -> "Buscar canciones (YouTube Music)"
        SearchMode.SHORTS -> "Buscar Shorts de YouTube"
        SearchMode.PLAYLISTS -> "Buscar playlists en YouTube"
        SearchMode.CHANNELS -> "Buscar canales de YouTube"
        SearchMode.TIKTOK -> "Usuario de TikTok, p. ej. @nasa"
    }

private val ideas = listOf(
    "Música en tendencia", "Lo-fi para estudiar", "Recetas fáciles", "Fútbol",
    "Comedia", "Gaming", "Tecnología", "Viajes",
)
private val tiktokIdeas = listOf("@nasa", "@natgeo", "@duolingo", "@espn", "@nba")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: MainViewModel) {
    val session by vm.searchSession.collectAsStateWithLifecycle()
    val mode by vm.searchMode.collectAsStateWithLifecycle()
    val recents by vm.recentQueries.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(session?.query.orEmpty()) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    // Sugerencias mientras escribes, como en YouTube (TikTok busca cuentas: ahí no aplican)
    val suggesting = focused && query.isNotBlank() && mode != SearchMode.TIKTOK && !query.trim().startsWith("http")
    LaunchedEffect(query, suggesting) {
        if (!suggesting) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(150) // espera a que dejes de teclear un instante
        suggestions = YoutubeWeb.suggestions(query)
    }
    // Al tocar el buscador vacío: tus últimas búsquedas (las de TikTok son cuentas, con @)
    val modeRecents = recents.filter { (mode == SearchMode.TIKTOK) == it.startsWith("@") }
    val showingRecents = focused && query.isBlank() && modeRecents.isNotEmpty()
    // Atrás con las sugerencias abiertas: las cierra y vuelve a lo que había
    BackHandler(enabled = suggesting || showingRecents) { focusManager.clearFocus() }

    fun submit(q: String = query) {
        query = q
        focusManager.clearFocus()
        vm.search(q, mode)
    }

    // Cambiar de pestaña no vuelve a buscar: muestra lo que ya se encontró
    fun changeMode(newMode: SearchMode) = vm.selectSearchMode(newMode)

    LaunchedEffect(Unit) { if (session == null) runCatching { focus.requestFocus() } }
    // Búsquedas iniciadas desde fuera (enlace de Spotify): la barra muestra lo buscado
    LaunchedEffect(session?.query) { session?.query?.takeIf { it.isNotBlank() }?.let { query = it } }

    Column(Modifier.fillMaxSize()) {
        // Barra de búsqueda
        Row(
            Modifier
                .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Lumen.Surface)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = Lumen.TextMid)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(mode.placeholder, color = Lumen.TextLow, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Lumen.TextHigh, fontSize = 15.sp),
                    cursorBrush = SolidColor(Lumen.Violet),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused },
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { query = "" }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Close, "Borrar", tint = Lumen.TextMid, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Pestañas: cada una busca un tipo de contenido con el mismo texto
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            SearchMode.entries.forEach { m ->
                val selected = m == mode
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Tab) { changeMode(m) }
                        .semantics { this.selected = selected }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(m.icon, null, tint = if (selected) Lumen.TextHigh else Lumen.TextLow, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            m.label,
                            color = if (selected) Lumen.TextHigh else Lumen.TextLow,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.width(28.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .then(if (selected) Modifier.background(Lumen.Accent) else Modifier)
                    )
                }
            }
        }

        val s = session?.states?.get(mode)
        val spotify = session?.spotify
        val pending = (s as? SearchState.Loading)?.message
        if (spotify != null || pending != null) SpotifyBanner(spotify, pending)

        when {
            showingRecents -> SuggestionList(
                query = "",
                recents = modeRecents,
                suggestions = emptyList(),
                onPick = { submit(it) },
                onRemove = vm::removeRecent,
                onClearAll = vm::clearRecents,
            )
            suggesting -> SuggestionList(
                query = query,
                recents = recents.filter { it.contains(query.trim(), ignoreCase = true) && !it.startsWith("@") }.take(3),
                suggestions = suggestions,
                onPick = { submit(it) },
                onRemove = vm::removeRecent,
            )
            s == null || s is SearchState.Idle -> IdleContent(
                mode = mode,
                recents = modeRecents.take(8),
                onPick = { submit(it) },
                onPaste = {
                    context.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)
                        ?.text?.toString()?.takeIf { it.isNotBlank() }?.let { submit(it) }
                },
            )
            s is SearchState.Loading -> if (mode != SearchMode.SHORTS && mode != SearchMode.TIKTOK) ListSkeleton() else GridSkeleton()
            s is SearchState.Error && s.message == TIKTOK_KEYWORD_HINT -> Column(Modifier.padding(horizontal = 16.dp)) {
                InfoCard(s.message)
                Spacer(Modifier.height(16.dp))
                Label("Prueba con estas cuentas")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tiktokIdeas.forEach { Chip(it, null) { submit(it) } }
                }
            }
            s is SearchState.Error -> Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyState(Icons.Rounded.ErrorOutline, "Algo salió mal", s.message)
                GradientButton("Reintentar", height = 46.dp) { vm.retrySearch(mode) }
            }
            s is SearchState.Results && s.items.isEmpty() ->
                EmptyState(Icons.Rounded.Search, "Sin resultados", "Prueba con otras palabras.", Modifier.fillMaxWidth())
            s is SearchState.Results && mode == SearchMode.VIDEOS -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // Primero el canal de lo que buscas, como en YouTube, para ir directo a él
                val channels = (session?.states?.get(SearchMode.CHANNELS) as? SearchState.Results)?.items.orEmpty()
                // El del primer resultado, destacado; debajo, hasta dos más que se parecen
                val tops = matchingChannels(s.query, channels, s.items)
                tops.firstOrNull()?.let { top ->
                    item(key = "top_channel", contentType = "top_channel") {
                        Column(Modifier.animateItem()) {
                            TopChannelCard(top, Modifier) { vm.openChannel(top) }
                            tops.drop(1).forEach { other ->
                                Spacer(Modifier.height(4.dp))
                                ChannelRow(other, Modifier) { vm.openChannel(other) }
                            }
                        }
                    }
                }
                items(s.items, key = { it.url }, contentType = { "video" }) { r ->
                    VideoCard(
                        r, Modifier.animateItem(),
                        onPreview = { if (r.isShort) vm.openFeed(listOf(r), 0, "Short") else vm.openPreview(r) },
                        onDownload = { vm.downloadOptions(r) },
                        onChannel = r.channelUrl?.let { url -> { vm.openVideoChannel(url, r.channel, r.channelAvatar) } },
                    )
                }
            }
            s is SearchState.Results && mode == SearchMode.MUSIC -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "music_header", contentType = "header") {
                    Text(
                        "Canciones de YouTube Music · toca para escuchar, ⬇ para bajar en MP3",
                        color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                items(s.items, key = { it.url }, contentType = { "song" }) { r ->
                    SongRow(
                        r, Modifier.animateItem(),
                        onPlay = { vm.openPreview(r) },
                        onMp3 = { vm.downloadMp3(r) },
                        onMore = { vm.downloadOptions(r) },
                    )
                }
            }
            s is SearchState.Results && mode == SearchMode.CHANNELS -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(s.items, key = { it.url }, contentType = { "channel" }) { r ->
                    ChannelRow(r, Modifier.animateItem()) { vm.openChannel(r) }
                }
            }
            s is SearchState.Results && mode == SearchMode.PLAYLISTS -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(s.items, key = { it.url }, contentType = { "playlist" }) { r ->
                    PlaylistCard(r, Modifier.animateItem()) { vm.openPlaylist(r) }
                }
            }
            s is SearchState.Results -> {
                val title =if (mode == SearchMode.TIKTOK) "TikTok · ${s.query}" else "Shorts · ${s.query}"
                ShortsGrid(s.items, onOpen = { vm.openFeed(s.items, it, title) })
            }
        }
    }
}

/** Explica que los resultados salen de un enlace de Spotify. */
@Composable
private fun SpotifyBanner(lookup: com.lumen.downloader.engine.Spotify.Lookup?, pending: String?) {
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Platform.SPOTIFY.color.copy(alpha = 0.14f)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (lookup?.image != null) {
            Thumb(lookup.image, Modifier.size(48.dp), corner = 8.dp)
        } else {
            PlatformMark(Platform.SPOTIFY, size = 40.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Desde Spotify", color = Platform.SPOTIFY.color, style = MaterialTheme.typography.labelMedium)
            Text(
                lookup?.description ?: pending.orEmpty(),
                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (lookup != null) {
                Text(
                    "Spotify no permite descargar su música. Estos son los resultados equivalentes en YouTube.",
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Inicio del buscador

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdleContent(mode: SearchMode, recents: List<String>, onPick: (String) -> Unit, onPaste: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        if (mode == SearchMode.TIKTOK) {
            InfoCard(
                "TikTok no deja buscar por palabras sin iniciar sesión, así que Lumen muestra los videos " +
                    "públicos de una cuenta. Escribe el usuario, con o sin @.",
            )
            Spacer(Modifier.height(16.dp))
        }

        if (recents.isNotEmpty()) {
            Label("Recientes")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                recents.forEach { Chip(it, Icons.Rounded.History) { onPick(it) } }
            }
            Spacer(Modifier.height(20.dp))
        }

        Label(if (mode == SearchMode.TIKTOK) "Prueba con estas cuentas" else "Ideas para explorar")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (if (mode == SearchMode.TIKTOK) tiktokIdeas else ideas).forEach { Chip(it, null) { onPick(it) } }
        }

        Spacer(Modifier.height(24.dp))
        // Atajo: pegar un enlace de cualquier red para verlo antes de descargarlo
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Lumen.AccentSoft).padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf(Platform.YOUTUBE, Platform.TIKTOK, Platform.INSTAGRAM, Platform.FACEBOOK, Platform.SPOTIFY).forEach {
                    PlatformMark(it, size = 26.dp)
                    Spacer(Modifier.width(6.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("¿Tienes un enlace?", style = MaterialTheme.typography.titleSmall)
            Text(
                "Pégalo en el buscador y lo verás antes de decidir si lo descargas. " +
                    "Funciona con YouTube, TikTok, Instagram y Facebook (contenido público). Con Spotify, Lumen busca la misma canción en YouTube.",
                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            GhostButton("Pegar enlace y ver", Modifier.fillMaxWidth(), icon = Icons.Rounded.ContentPaste, onClick = onPaste)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = Lumen.TextMid, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 10.dp))
}

@Composable
private fun Chip(text: String, icon: ImageVector?, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Lumen.Surface).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Lumen.TextLow, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun InfoCard(text: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Platform.TIKTOK.color.copy(alpha = 0.1f)).padding(14.dp),
    ) {
        Icon(Icons.Rounded.Info, null, tint = Platform.TIKTOK.color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
    }
}

// ---------------------------------------------------------------- Sugerencias

/** Tus búsquedas que coinciden (con reloj) y las sugerencias de YouTube, con lo escrito resaltado. */
@Composable
private fun SuggestionList(
    query: String,
    recents: List<String>,
    suggestions: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: (() -> Unit)? = null,
) {
    val typed = query.trim()
    val rows = recents.map { it to true } +
        suggestions.filterNot { sug -> recents.any { it.equals(sug, ignoreCase = true) } }.map { it to false }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        if (onClearAll != null) item(key = "recents-header", contentType = "header") {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Búsquedas recientes", Modifier.weight(1f), color = Lumen.TextMid, style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = onClearAll) { Text("Borrar todo", color = Lumen.TextMid) }
            }
        }
        items(rows, key = { it.first.lowercase() + it.second }, contentType = { "suggestion" }) { (text, recent) ->
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Buscar") { onPick(text) }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (recent) Icons.Rounded.History else Icons.Rounded.Search, null,
                    tint = Lumen.TextLow, modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(18.dp))
                Text(
                    highlightTyped(text, typed), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (recent) {
                    IconButton(onClick = { onRemove(text) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, "Quitar del historial", tint = Lumen.TextLow, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/** Lo que ya escribiste, en color: se ve de un vistazo qué completa cada sugerencia. */
private fun highlightTyped(text: String, typed: String): AnnotatedString = buildAnnotatedString {
    val at = text.indexOf(typed, ignoreCase = true)
    if (typed.isEmpty() || at < 0) {
        withStyle(SpanStyle(color = Lumen.TextHigh)) { append(text) }
        return@buildAnnotatedString
    }
    withStyle(SpanStyle(color = Lumen.TextHigh)) { append(text.substring(0, at)) }
    withStyle(SpanStyle(color = Lumen.Amber)) { append(text.substring(at, at + typed.length)) }
    withStyle(SpanStyle(color = Lumen.TextHigh)) { append(text.substring(at + typed.length)) }
}

// ---------------------------------------------------------------- Resultados

@Composable
private fun VideoCard(
    r: SearchResult,
    modifier: Modifier,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
    onChannel: (() -> Unit)?,
) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).clickable(onClickLabel = "Ver antes de descargar", onClick = onPreview)) {
        Thumb(r.thumbnail, Modifier.fillMaxWidth().aspectRatio(16f / 9f), corner = 18.dp) {
            PlatformMark(r.platform, Modifier.align(Alignment.TopStart).padding(10.dp))
            if (r.isShort) Pill("SHORT", Modifier.align(Alignment.TopEnd).padding(10.dp), color = Color.White, bg = Lumen.Pink)
            Icon(
                Icons.Rounded.PlayArrow, null, tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(54.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f)).padding(10.dp),
            )
            DurationTag(Fmt.duration(r.durationSec))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            if (r.channel != null) {
                ChannelAvatar(
                    r.channelAvatar, r.channel, 36.dp,
                    onClick = onChannel, onClickLabel = "Ver el canal ${r.channel}",
                )
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(
                    listOfNotNull(r.channel, Fmt.views(r.views).ifBlank { null }, Fmt.ago(r.publishedAt).ifBlank { null })
                        .joinToString(" · "),
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            RoundIcon(Icons.Rounded.Download, "Descargar", gradient = true, size = 42.dp, onClick = onDownload)
        }
    }
}

/** Playlist: miniatura con un panel lateral que indica que es una lista, como en YouTube. */
@Composable
internal fun PlaylistCard(r: SearchResult, modifier: Modifier, onOpen: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClickLabel = "Abrir playlist", onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(r.thumbnail, Modifier.width(168.dp).aspectRatio(16f / 9f), corner = 14.dp) {
            Box(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(64.dp)
                    .background(Color.Black.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
            PlatformMark(r.platform, Modifier.align(Alignment.TopStart).padding(8.dp), size = 20.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(
                r.channel ?: "Playlist de YouTube", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Pill("Playlist", color = Lumen.Violet, bg = Lumen.Violet.copy(alpha = 0.15f))
        }
    }
}

@Composable
private fun ShortsGrid(items: List<SearchResult>, onOpen: (Int) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${items.size} videos", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                GradientButton("Ver deslizando", icon = Icons.Rounded.Swipe, height = 40.dp) { onOpen(0) }
            }
        }
        items(items.size, key = { items[it].url }, contentType = { "short" }) { index ->
            ShortTile(items[index]) { onOpen(index) }
        }
    }
}

@Composable
internal fun ShortTile(r: SearchResult, onClick: () -> Unit) {
    Box(Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)) {
        Thumb(r.thumbnail, Modifier.fillMaxSize(), corner = 16.dp)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))
            )
        )
        PlatformMark(r.platform, Modifier.align(Alignment.TopStart).padding(8.dp), size = 22.dp)
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            Text(
                r.title, color = Color.White, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(Fmt.views(r.views).ifBlank { null }, Fmt.duration(r.durationSec).ifBlank { null })
            if (meta.isNotEmpty()) {
                Text(meta.joinToString(" · "), color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ListSkeleton() {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items(4, contentType = { "skeleton" }) {
            Column {
                Skeleton(Modifier.fillMaxWidth().aspectRatio(16f / 9f), RoundedCornerShape(18.dp))
                Spacer(Modifier.height(10.dp))
                Skeleton(Modifier.fillMaxWidth(0.85f).height(14.dp))
                Spacer(Modifier.height(6.dp))
                Skeleton(Modifier.fillMaxWidth(0.5f).height(12.dp))
            }
        }
    }
}

@Composable
private fun GridSkeleton() {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(6, contentType = { "skeleton" }) { Skeleton(Modifier.aspectRatio(9f / 16f), RoundedCornerShape(16.dp)) }
    }
}

/** El canal que coincide con la búsqueda, destacado arriba de los videos. */
@Composable
private fun TopChannelCard(r: SearchResult, modifier: Modifier, onOpen: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.horizontalGradient(listOf(Lumen.Violet.copy(alpha = 0.22f), Lumen.Surface)))
            .clickable(onClickLabel = "Abrir canal", onClick = onOpen)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelAvatar(r.thumbnail, r.title, 64.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Canal", color = Lumen.Violet, style = MaterialTheme.typography.labelMedium)
            Text(r.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(r.channel, Fmt.subscribers(r.subscribers).ifBlank { null })
            if (meta.isNotEmpty()) {
                Text(
                    meta.joinToString(" · "), color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        GradientButton("Ver canal", height = 38.dp, onClick = onOpen)
    }
}

/** Canal en los resultados: foto redonda, nombre, @usuario y suscriptores. */
@Composable
internal fun ChannelRow(r: SearchResult, modifier: Modifier, onOpen: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Abrir canal", onClick = onOpen)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelAvatar(r.thumbnail, r.title, 56.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(r.channel, Fmt.subscribers(r.subscribers).ifBlank { null })
            if (meta.isNotEmpty()) {
                Text(meta.joinToString(" · "), color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Lumen.TextLow)
    }
}

/** Foto del canal, o su inicial si no tiene. */
@Composable
internal fun ChannelAvatar(
    url: String?,
    name: String,
    size: androidx.compose.ui.unit.Dp,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Lumen.Violet.copy(alpha = 0.3f))
            .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase(), color = Color.White,
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        )
        if (url != null) Thumb(url, Modifier.fillMaxSize(), corner = size / 2)
    }
}

/** Canción: portada cuadrada, título y botones para bajar en MP3 o elegir otro formato. */
@Composable
private fun SongRow(r: SearchResult, modifier: Modifier, onPlay: () -> Unit, onMp3: () -> Unit, onMore: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Escuchar", onClick = onPlay)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // La miniatura de YouTube es 4:3; recortada al centro queda la portada del álbum
        Thumb(r.thumbnail, Modifier.size(56.dp), corner = 10.dp) {
            Icon(
                Icons.Rounded.PlayArrow, null, tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(26.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)).padding(3.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlatformMark(r.platform, size = 14.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    listOfNotNull(r.channel ?: "Canción", r.album, Fmt.duration(r.durationSec).ifBlank { null })
                        .joinToString(" · "),
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            r.plays?.let {
                Text(it, color = Lumen.TextLow, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        IconButton(onClick = onMp3) {
            Icon(Icons.Rounded.Download, "Descargar MP3", tint = Lumen.Violet)
        }
        IconButton(onClick = onMore) {
            Icon(Icons.Rounded.MoreVert, "Más formatos", tint = Lumen.TextMid)
        }
    }
}
