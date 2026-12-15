package com.lumen.downloader.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import com.lumen.downloader.download.Downloads
import com.lumen.downloader.util.Platform
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lumen.downloader.learn.Lessons
import com.lumen.downloader.ui.learn.LearnViewModel
import com.lumen.downloader.ui.learn.StudyScreen
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.library.AddToPlaylistDialog
import com.lumen.downloader.ui.library.LibraryViewModel
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.shareMedia

/** Reproductor a pantalla completa. Elige la vista de música o de video según lo que suena. */
@Composable
fun PlayerScreen(vm: MainViewModel, library: LibraryViewModel) {
    val connection = vm.playerConnection
    val state by connection.state.collectAsStateWithLifecycle()
    val player by connection.player.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val media by library.media.collectAsStateWithLifecycle()
    val playlists by library.playlists.collectAsStateWithLifecycle()
    val entry = media?.firstOrNull { it.id == state.mediaId }
    var choosingPlaylist by remember { mutableStateOf(false) }
    val learn: LearnViewModel = viewModel()
    // La lección de inglés se prepara después de la descarga: en videos largos tarda minutos
    val lessonStatus by Downloads.lessonStatus.collectAsStateWithLifecycle()
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    val preparing = entry?.let { lessonStatus[it.id] }
    // Se vuelve a mirar cuando termina de prepararse
    val hasLesson by produceState(false, entry?.id, preparing) { value = entry?.let { Lessons.exists(context, it.id) } ?: false }
    val fromYoutube = entry != null && downloads.any { it.id == entry.id && it.platform == Platform.YOUTUBE }
    var studying by rememberSaveable(entry?.id) { mutableStateOf(false) }
    // Tocaste el birrete mientras se preparaba: se abre sola al terminar
    var waitingLesson by rememberSaveable(entry?.id) { mutableStateOf(false) }
    LaunchedEffect(hasLesson) { if (hasLesson && waitingLesson) studying = true }
    val study: (() -> Unit)? = when {
        hasLesson -> ({ studying = true })
        preparing != null -> ({
            waitingLesson = true
            vm.message("$preparing La lección se abrirá aquí cuando esté lista.")
        })
        fromYoutube -> ({
            waitingLesson = true
            vm.prepareLesson(entry)
        })
        else -> null
    }

    BackHandler(onBack = vm::closePlayer)

    val share: () -> Unit = { entry?.let { shareMedia(context, it) } }
    val toggleFavorite: () -> Unit = { entry?.let { library.toggleFavorite(it.id) } }
    val isFavorite = entry?.isFavorite == true

    if (choosingPlaylist && entry != null) {
        AddToPlaylistDialog(
            playlists.orEmpty(),
            onPick = { library.addToPlaylist(it, listOf(entry)); choosingPlaylist = false },
            onCreate = { library.createPlaylist(it, listOf(entry)); choosingPlaylist = false },
            onDismiss = { choosingPlaylist = false },
        )
    }

    // Surface evita que los toques pasen a la pantalla que queda debajo
    Surface(Modifier.fillMaxSize(), color = Lumen.Bg, contentColor = Color.White) {
        if (studying && entry != null) {
            StudyScreen(vm, learn, entry, state, player, onClose = { studying = false })
        } else if (state.isVideo) {
            VideoPlayer(
                state, player, connection, onCollapse = vm::closePlayer, onShare = share,
                isFavorite = isFavorite, onToggleFavorite = toggleFavorite,
                onStudy = study,
            )
        } else {
            AudioPlayer(
                state, player, connection, onCollapse = vm::closePlayer, onShare = share,
                isFavorite = isFavorite, onToggleFavorite = toggleFavorite,
                onAddToPlaylist = { choosingPlaylist = true },
                onStudy = study,
            )
        }
    }
}
