package com.lumen.downloader.ui.status

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumen.downloader.library.Library
import com.lumen.downloader.player.PreviewPlayer
import com.lumen.downloader.status.StatusFolders
import com.lumen.downloader.status.StatusItem
import com.lumen.downloader.status.StatusSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StatusUiState(
    val source: StatusSource = StatusSource.WHATSAPP,
    /** null mientras se comprueba */
    val hasAccess: Boolean? = null,
    val loading: Boolean = false,
    val items: List<StatusItem> = emptyList(),
    val saved: Set<String> = emptySet(),
)

class StatusViewModel(app: Application) : AndroidViewModel(app) {
    /** Reproductor propio para los videos de estados (no toca el de la biblioteca). */
    val player = PreviewPlayer(app)

    private val _state = MutableStateFlow(StatusUiState())
    val state = _state.asStateFlow()

    init {
        // La lista de guardados se lee del disco en segundo plano, no al abrir la pantalla
        viewModelScope.launch {
            val names = withContext(Dispatchers.IO) { StatusFolders.savedNames(getApplication()) }
            _state.update { it.copy(saved = it.saved + names) }
        }
    }

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private var loadJob: Job? = null

    fun selectSource(source: StatusSource) {
        if (source == _state.value.source) return
        _state.update { it.copy(source = source, hasAccess = null, items = emptyList()) }
        load()
    }

    fun load() {
        val source = _state.value.source
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val result = withContext(Dispatchers.IO) {
                val tree = StatusFolders.treeUri(getApplication(), source) ?: return@withContext null
                try {
                    StatusFolders.list(getApplication(), tree)
                } catch (e: Exception) {
                    // Permiso revocado o carpeta movida: hay que volver a concederlo
                    Log.w("LumenStatus", "could not list statuses", e)
                    null
                }
            }
            _state.update { it.copy(loading = false, hasAccess = result != null, items = result.orEmpty()) }
        }
    }

    fun onFolderPicked(uri: Uri?) {
        uri ?: return
        val source = _state.value.source
        if (!StatusFolders.isStatusFolder(uri)) {
            _messages.tryEmit("Esa no es la carpeta de estados. Elige la carpeta .Statuses (${source.folderHint}).")
            return
        }
        try {
            StatusFolders.rememberFolder(getApplication(), source, uri)
        } catch (e: SecurityException) {
            _messages.tryEmit("Android no concedió el acceso. Inténtalo otra vez.")
            return
        }
        load()
    }

    fun save(items: List<StatusItem>) {
        val pending = items.filterNot { it.name in _state.value.saved }
        if (pending.isEmpty()) return
        viewModelScope.launch {
            val ok = pending.filter { StatusFolders.save(getApplication(), it) }
            StatusFolders.markSaved(getApplication(), ok.map { it.name })
            _state.update { s -> s.copy(saved = s.saved + ok.map { it.name }) }
            // Los videos guardados en Movies/Lumen aparecen también en la Biblioteca
            if (ok.any { it.isVideo }) runCatching { Library.sync() }
            _messages.emit(
                when {
                    ok.isEmpty() -> "No se pudo guardar. Puede que el estado ya haya caducado."
                    ok.size < pending.size -> "Se guardaron ${ok.size} de ${pending.size} estados"
                    ok.size > 1 -> "${ok.size} estados guardados en tu galería"
                    ok.single().isVideo -> "Video guardado en tu galería y en la Biblioteca"
                    else -> "Foto guardada en tu galería (Pictures/Lumen/Estados)"
                }
            )
        }
    }

    override fun onCleared() {
        player.release()
    }
}
