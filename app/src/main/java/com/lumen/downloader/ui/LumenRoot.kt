package com.lumen.downloader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lumen.downloader.ui.account.AccountFeedScreen
import com.lumen.downloader.ui.account.YoutubeLoginScreen
import com.lumen.downloader.ui.components.FormatSheet
import com.lumen.downloader.ui.learn.CompanionScreen
import com.lumen.downloader.ui.learn.CompanionViewModel
import com.lumen.downloader.ui.learn.LearnViewModel
import com.lumen.downloader.ui.library.LibraryScreen
import com.lumen.downloader.ui.library.LibraryViewModel
import com.lumen.downloader.ui.library.PlaylistScreen
import com.lumen.downloader.ui.player.MiniPlayer
import com.lumen.downloader.ui.player.PlayerScreen
import com.lumen.downloader.ui.preview.PreviewScreen
import com.lumen.downloader.ui.preview.ShortsFeedScreen
import com.lumen.downloader.ui.preview.YoutubeChannelScreen
import com.lumen.downloader.ui.preview.ChannelInsightsScreen
import com.lumen.downloader.ui.preview.YoutubePlaylistScreen
import com.lumen.downloader.ui.screens.DownloadsScreen
import com.lumen.downloader.ui.screens.HomeScreen
import com.lumen.downloader.ui.screens.SearchScreen
import com.lumen.downloader.ui.screens.SettingsScreen
import com.lumen.downloader.ui.status.StatusScreen
import com.lumen.downloader.ui.theme.Lumen

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Inicio", Icons.Rounded.Home),
    Tab("search", "Buscar", Icons.Rounded.Search),
    Tab("library", "Biblioteca", Icons.Rounded.LibraryMusic),
    Tab("downloads", "Descargas", Icons.Rounded.Download),
    Tab("settings", "Ajustes", Icons.Rounded.Settings),
)

private const val PLAYLIST_ROUTE = "playlist/{id}"

private fun NavHostController.goTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun LumenRoot(vm: MainViewModel, openDownloadsSignal: Int) {
    val library: LibraryViewModel = viewModel()
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    // Solo el número de descargas activas: la lista completa cambia varias veces por segundo
    val activeCount by vm.activeDownloads.collectAsStateWithLifecycle()
    val sheet by vm.sheet.collectAsStateWithLifecycle()
    val engine by vm.engine.collectAsStateWithLifecycle()
    val playback by vm.playerConnection.state.collectAsStateWithLifecycle()
    val player by vm.playerConnection.player.collectAsStateWithLifecycle()
    val playerOpen by vm.playerOpen.collectAsStateWithLifecycle()
    val playerVisible = playerOpen && playback.hasMedia
    val preview by vm.preview.collectAsStateWithLifecycle()
    // Algo cubre toda la pantalla (reproductor o vista previa)
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val channel by vm.channel.collectAsStateWithLifecycle()
    val insights by vm.insights.collectAsStateWithLifecycle()
    val accountFeed by vm.accountFeed.collectAsStateWithLifecycle()
    val loginOpen by vm.loginOpen.collectAsStateWithLifecycle()
    val overlayVisible = playerVisible || preview != null || playlist != null || channel != null || accountFeed != null || loginOpen
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) { vm.toast.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) { library.messages.collect { snackbar.showSnackbar(it) } }
    // Un enlace de Spotify se convierte en búsqueda: se muestra la pestaña Buscar
    LaunchedEffect(Unit) { vm.openSearch.collect { nav.goTab("search") } }
    LaunchedEffect(openDownloadsSignal) {
        if (openDownloadsSignal > 0) {
            vm.closePlayer()
            nav.goTab("downloads")
        }
    }
    LaunchedEffect(playerVisible) { if (playerVisible) focusManager.clearFocus() }

    val snackbarContent: @Composable (Modifier) -> Unit = { modifier ->
        SnackbarHost(snackbar, modifier) {
            Snackbar(it, containerColor = Lumen.SurfaceHigh, contentColor = Lumen.TextHigh)
        }
    }

    Box {
        Scaffold(
            // Con el reproductor abierto, el lector de pantalla ignora lo que queda debajo
            modifier = if (overlayVisible) Modifier.clearAndSetSemantics { } else Modifier,
            containerColor = Lumen.Bg,
            snackbarHost = { if (!overlayVisible) snackbarContent(Modifier) },
            bottomBar = {
                if (route == PLAYLIST_ROUTE || tabs.any { it.route == route }) Column {
                    if (playback.hasMedia) {
                        MiniPlayer(
                            state = playback,
                            player = player,
                            onOpen = vm::openPlayer,
                            onPlayPause = vm.playerConnection::togglePlay,
                            onNext = vm.playerConnection::next,
                            onClose = vm::stopPlayback,
                        )
                    }
                    NavigationBar(containerColor = Lumen.Surface, tonalElevation = 0.dp) {
                        // Margen a los lados: los iconos quedan más hacia el centro
                        Spacer(Modifier.width(16.dp))
                        tabs.forEach { tab ->
                            val inPlaylist = tab.route == "library" && route == PLAYLIST_ROUTE
                            NavigationBarItem(
                                selected = route == tab.route || inPlaylist,
                                onClick = {
                                    // Dentro de una lista, "Biblioteca" regresa a la biblioteca
                                    if (inPlaylist) nav.popBackStack() else nav.goTab(tab.route)
                                },
                                icon = {
                                    if (tab.route == "downloads" && activeCount > 0) {
                                        BadgedBox(badge = { Badge(containerColor = Lumen.Pink) { Text("$activeCount") } }) {
                                            Icon(tab.icon, tab.label)
                                        }
                                    } else {
                                        Icon(tab.icon, tab.label)
                                    }
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color.White,
                                    selectedTextColor = Lumen.TextHigh,
                                    indicatorColor = Lumen.Violet,
                                    unselectedIconColor = Lumen.TextLow,
                                    unselectedTextColor = Lumen.TextLow,
                                ),
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                    }
                }
            },
        ) { pad ->
            NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad)) {
                composable("home") {
                    HomeScreen(
                        vm = vm,
                        library = library,
                        onOpenSearch = { nav.goTab("search") },
                        onOpenLibrary = { nav.goTab("library") },
                        onOpenStatuses = { nav.navigate("statuses") },
                        onOpenCompanion = { nav.navigate("companion") },
                    )
                }
                composable("statuses") { StatusScreen(vm, onBack = { nav.popBackStack() }) }
                composable("companion") {
                    CompanionScreen(
                        learn = viewModel<LearnViewModel>(),
                        companion = viewModel<CompanionViewModel>(),
                        onBack = { nav.popBackStack() },
                        onMessage = vm::message,
                    )
                }
                composable("search") { SearchScreen(vm) }
                composable("library") {
                    LibraryScreen(vm, library, onOpenPlaylist = { nav.navigate("playlist/$it") })
                }
                composable(
                    PLAYLIST_ROUTE,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) { entry ->
                    PlaylistScreen(
                        vm = vm,
                        library = library,
                        playlistId = entry.arguments?.getLong("id") ?: 0L,
                        onBack = { nav.popBackStack() },
                    )
                }
                composable("downloads") { DownloadsScreen(vm) }
                composable("settings") { SettingsScreen(vm) }
            }
        }

        AnimatedVisibility(
            visible = playerVisible,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            PlayerScreen(vm, library)
        }

        // Sección de tu cuenta (historial, listas…): lo que abras desde ahí se abre encima
        accountFeed?.let { AccountFeedScreen(vm, it) }

        // Canal de YouTube (sus playlists y vistas previas se abren encima)
        channel?.let { YoutubeChannelScreen(vm, it) }

        // Análisis del canal abierto (sus videos se abren encima)
        channel?.let { ch ->
            insights?.let { ChannelInsightsScreen(vm, it, ch.info?.name?.ifBlank { null } ?: ch.source.title) }
        }

        // Playlist de YouTube abierta desde el buscador (la vista previa se abre encima)
        playlist?.let { YoutubePlaylistScreen(vm, it) }

        // Vista previa de internet (antes de descargar): un video o el feed de Shorts
        preview?.let { request ->
            key(request) {
                if (request.feed) ShortsFeedScreen(vm, request)
                else PreviewScreen(vm, request.items[request.startIndex])
            }
        }

        // Inicio de sesión de YouTube (página oficial de Google)
        if (loginOpen) YoutubeLoginScreen(vm)

        // Los avisos también se ven encima del reproductor y la vista previa
        if (overlayVisible) snackbarContent(Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    sheet?.let { s ->
        FormatSheet(
            state = s,
            engine = engine,
            onDismiss = vm::closeSheet,
            onRetry = vm::retrySheet,
            onDownload = vm::download,
            onPreview = vm::previewInfo,
            onSaveImages = vm::saveImages,
        )
    }
}
