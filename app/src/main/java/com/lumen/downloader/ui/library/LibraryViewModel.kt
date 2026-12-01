package com.lumen.downloader.ui.library

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lumen.downloader.library.Library
import com.lumen.downloader.library.MediaEntry
import com.lumen.downloader.library.PlaylistSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Datos de la biblioteca, favoritos y listas. La reproducción vive en MainViewModel. */
class LibraryViewModel : ViewModel() {

    /** null mientras se lee la base de datos. */
    val media: StateFlow<List<MediaEntry>?> = Library.observeMedia()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val playlists: StateFlow<List<PlaylistSummary>?> = Library.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    fun playlistMedia(playlistId: Long): Flow<List<MediaEntry>> =
        Library.observePlaylistMedia(playlistId)

    /** Detecta archivos nuevos o borrados desde otras apps. */
    fun refresh() = launchSafely { Library.sync() }

    fun toggleFavorite(id: String) = launchSafely { Library.toggleFavorite(id) }

    fun setFavorite(entries: List<MediaEntry>, favorite: Boolean) = launchSafely {
        Library.setFavorite(entries.map { it.id }, favorite)
        _messages.emit(if (favorite) "Añadido a favoritos" else "Quitado de favoritos")
    }

    fun createPlaylist(name: String, entries: List<MediaEntry> = emptyList()) = launchSafely {
        val id = Library.createPlaylist(name.trim())
        if (entries.isNotEmpty()) Library.addToPlaylist(id, entries.map { it.id })
        _messages.emit("Lista «${name.trim()}» creada")
    }

    fun renamePlaylist(id: Long, name: String) = launchSafely { Library.renamePlaylist(id, name.trim()) }

    fun deletePlaylist(id: Long) = launchSafely {
        Library.deletePlaylist(id)
        _messages.emit("Lista eliminada. Tus archivos siguen en la biblioteca.")
    }

    fun addToPlaylist(playlist: PlaylistSummary, entries: List<MediaEntry>) =
        addToPlaylist(playlist.playlist.id, playlist.playlist.name, entries)

    fun addToPlaylist(playlistId: Long, name: String, entries: List<MediaEntry>) = launchSafely {
        val added = Library.addToPlaylist(playlistId, entries.map { it.id })
        _messages.emit(
            when (added) {
                0 -> "Ya estaba en «$name»"
                1 -> "Añadido a «$name»"
                else -> "$added añadidos a «$name»"
            }
        )
    }

    fun removeFromPlaylist(playlistId: Long, mediaId: String) = launchSafely {
        Library.removeFromPlaylist(playlistId, mediaId)
    }

    fun moveInPlaylist(playlistId: Long, mediaId: String, offset: Int) = launchSafely {
        Library.moveInPlaylist(playlistId, mediaId, offset)
    }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("LumenLibrary", "library operation failed", e)
                _messages.emit("No se pudo completar la acción")
            }
        }
    }
}
