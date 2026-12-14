package com.lumen.downloader.ui

import android.app.Application
import android.net.ConnectivityManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumen.downloader.account.YoutubeAccount
import com.lumen.downloader.edit.AudioTrimmer
import com.lumen.downloader.engine.AccountFeed
import com.lumen.downloader.download.DownloadItem
import com.lumen.downloader.download.Downloads
import com.lumen.downloader.download.ImageSaver
import com.lumen.downloader.engine.DownloadChoice
import com.lumen.downloader.engine.AudioFormat
import com.lumen.downloader.engine.ChannelInfo
import com.lumen.downloader.engine.ChannelTab
import com.lumen.downloader.engine.Engine
import com.lumen.downloader.engine.ImageItem
import com.lumen.downloader.engine.PlaylistContent
import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.engine.StreamInfo
import com.lumen.downloader.engine.SubtitleTrack
import com.lumen.downloader.player.PreviewSubtitle
import com.lumen.downloader.engine.Spotify
import com.lumen.downloader.engine.toSearchResult
import com.lumen.downloader.library.Library
import com.lumen.downloader.library.MediaEntry
import com.lumen.downloader.library.toMediaEntry
import com.lumen.downloader.player.PlayerConnection
import com.lumen.downloader.player.PreviewPlayer
import com.lumen.downloader.util.Links
import com.lumen.downloader.util.youtubeChannel
import com.lumen.downloader.util.youtubePlaylist
import com.lumen.downloader.util.Platform
import com.lumen.downloader.util.Prefs
import com.lumen.downloader.util.RecentQueries
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import com.lumen.downloader.engine.ChannelWeb
import com.lumen.downloader.insights.ChannelAnalysis
import com.lumen.downloader.insights.ChannelInsights
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

sealed interface SheetState {
    data class Loading(val url: String, val previewTitle: String?, val previewThumb: String?) : SheetState
    data class Ready(val info: MediaInfo) : SheetState
    data class Error(val url: String, val message: String) : SheetState
}

enum class SearchMode(val label: String) { VIDEOS("Videos"), MUSIC("Música"), SHORTS("Shorts"), PLAYLISTS("Playlists"), CHANNELS("Canales"), TIKTOK("TikTok") }

/** Una pestaña de un canal: lo cargado hasta ahora y si hay más. */
data class ChannelTabState(
    val items: List<SearchResult> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val endReached: Boolean = false,
)

/** Canal de YouTube abierto. Cada pestaña conserva lo que ya cargó. */
data class ChannelView(
    val source: SearchResult,
    val info: ChannelInfo?,
    val tab: ChannelTab,
    val tabs: Map<ChannelTab, ChannelTabState>,
) {
    val current: ChannelTabState get() = tabs[tab] ?: ChannelTabState()
}

/** Subtítulos de la vista previa [key]: los elegidos (null = desactivados) y si se están cargando. */
data class SubtitleChoice(val key: String, val track: SubtitleTrack?, val loading: Boolean)

/** Sección de la cuenta de YouTube abierta (historial, listas…). */
data class AccountFeedView(val feed: AccountFeed, val state: ChannelTabState)

/** Videos por página al recorrer un canal. */
const val CHANNEL_PAGE_SIZE = 30

/** Videos largos y Shorts que se leen para analizar un canal (los más recientes). */
private const val INSIGHTS_SAMPLE = 60
/** Videos largos cuya página se revisa para ver si llevan anuncios. */
private const val INSIGHTS_AD_CHECKS = 3

/** Análisis del canal abierto. */
sealed interface InsightsState {
    data class Loading(val step: String) : InsightsState
    data class Ready(val data: ChannelAnalysis) : InsightsState
    data class Failed(val message: String) : InsightsState
}

sealed interface SearchState {
    data object Idle : SearchState
    data class Loading(
        val mode: SearchMode,
        val query: String = "",
        val spotify: Spotify.Lookup? = null,
        /** Algo que contar mientras carga (por ejemplo, "Leyendo el enlace de Spotify…") */
        val message: String? = null,
    ) : SearchState
    data class Results(
        val query: String,
        val mode: SearchMode,
        val items: List<SearchResult>,
        /** Si la búsqueda nació de un enlace de Spotify */
        val spotify: Spotify.Lookup? = null,
    ) : SearchState
    data class Error(val mode: SearchMode, val message: String) : SearchState
}

/** Una búsqueda y el estado de cada pestaña para ese mismo texto. */
data class SearchSession(
    val query: String,
    /** Si la búsqueda nació de un enlace de Spotify */
    val spotify: Spotify.Lookup?,
    val states: Map<SearchMode, SearchState>,
)

/** Pestañas que se buscan solas en segundo plano con cada búsqueda. */
private val BACKGROUND_MODES = listOf(SearchMode.VIDEOS, SearchMode.MUSIC, SearchMode.PLAYLISTS, SearchMode.CHANNELS, SearchMode.SHORTS)

/**
 * Los canales para mostrar arriba de los videos (hasta 3): siempre primero el del primer
 * resultado, y luego los que más se parecen a lo buscado. Ignora mayúsculas, tildes y espacios.
 */
fun matchingChannels(query: String, channels: List<SearchResult>, videos: List<SearchResult> = emptyList()): List<SearchResult> {
    fun norm(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase()
    fun squash(s: String) = norm(s).replace(Regex("[^a-z0-9]"), "")
    val q = squash(query)
    val words = norm(query).split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.distinct()

    // Qué tanto se parece un canal a lo buscado: no hace falta que sea igualito
    fun score(c: SearchResult): Double {
        val name = squash(c.title.removeSuffix(" - Topic"))
        val handle = squash(c.channel.orEmpty())
        if (q.length >= 3 && (name == q || handle == q)) return 3.0
        if (q.length >= 3 && ((name.length >= 3 && (q in name || name in q)) || (handle.length >= 3 && q in handle))) return 2.0
        if (words.isEmpty()) return 0.0
        return words.count { w -> w in name || w in handle }.toDouble() / words.size
    }

    // Siempre primero el canal del primer resultado: es el más relevante de la búsqueda
    val first = videos.firstOrNull()?.takeIf { it.channelUrl != null }?.let { video ->
        val url = video.channelUrl!!
        val id = url.substringAfter("/channel/", "").substringBefore('/').substringBefore('?')
        channels.firstOrNull { (id.isNotEmpty() && it.id == id) || it.url == url }
            ?: SearchResult(
                id = id.ifEmpty { url },
                url = url,
                title = video.channel.orEmpty().ifBlank { "Canal" },
                channel = null,
                durationSec = 0,
                views = null,
                thumbnail = video.channelAvatar,
                platform = video.platform,
                isChannel = true,
            )
    }

    // Luego los que más se parecen (a igual parecido, en el orden de YouTube), hasta 3 en total
    val similar = channels.withIndex()
        .filter { (_, c) -> c.url != first?.url && c.id != first?.id }
        .map { (i, c) -> Triple(i, c, score(c)) }
        .filter { it.third > 0.0 }
        .sortedWith(compareByDescending<Triple<Int, SearchResult, Double>> { it.third }.thenBy { it.first })
        .map { it.second }
    return (listOfNotNull(first) + similar).distinctBy { it.url }.take(3)
}

const val TIKTOK_KEYWORD_HINT =
    "TikTok no permite buscar por palabras sin iniciar sesión. Escribe el nombre de una cuenta, por ejemplo @nasa."

/** Lo que yt-dlp sabe de un video (calidades y enlace de vista previa). */
sealed interface InfoResult {
    data object Loading : InfoResult
    data class Ready(val info: MediaInfo, val fetchedAt: Long = System.currentTimeMillis()) : InfoResult
    data class Failed(val message: String) : InfoResult
}

/** Vista previa abierta: un solo video, o un feed deslizable de Shorts. */
data class PreviewRequest(
    val items: List<SearchResult>,
    val startIndex: Int,
    val feed: Boolean,
    val title: String,
)

/** Playlist de YouTube abierta desde el buscador. */
sealed interface PlaylistView {
    val source: SearchResult

    data class Loading(override val source: SearchResult) : PlaylistView
    data class Ready(override val source: SearchResult, val content: PlaylistContent) : PlaylistView
    data class Failed(override val source: SearchResult, val message: String) : PlaylistView
}

// Los enlaces de vista previa caducan; pasada una hora se vuelven a pedir
private const val STREAM_TTL_MS = 60 * 60 * 1000L

class MainViewModel(app: Application) : AndroidViewModel(app) {

    val engine = Engine.status
    val downloads = Downloads.items

    /** Cuántas descargas están en curso. Solo cambia cuando cambia el número, no con cada avance. */
    val activeDownloads = Downloads.items
        .map { list -> list.count { it.status.isActive } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _sheet = MutableStateFlow<SheetState?>(null)
    val sheet = _sheet.asStateFlow()

    /** Última búsqueda, con el resultado de cada pestaña. */
    private val _session = MutableStateFlow<SearchSession?>(null)
    val searchSession = _session.asStateFlow()

    private val _searchMode = MutableStateFlow(SearchMode.VIDEOS)
    val searchMode = _searchMode.asStateFlow()

    private val modeJobs = mutableMapOf<SearchMode, Job>()
    private val searchLimit = Semaphore(2)
    private val prefetchJobs = mutableListOf<Job>()

    // Se guardan en el teléfono: siguen ahí al volver a abrir Lumen
    private val _recentQueries = MutableStateFlow(Prefs(app).recentQueries)
    val recentQueries = _recentQueries.asStateFlow()

    private fun setRecents(list: List<String>) {
        _recentQueries.value = list
        Prefs(getApplication()).recentQueries = list
    }

    /** Quita una búsqueda del historial. */
    fun removeRecent(query: String) = setRecents(_recentQueries.value.filterNot { it.equals(query, ignoreCase = true) })

    /** Borra todo el historial de búsquedas. */
    fun clearRecents() = setRecents(emptyList())

    /** Enlace detectado en el portapapeles que todavía no se ofreció. */
    private val _clipboard = MutableStateFlow<String?>(null)
    val clipboard = _clipboard.asStateFlow()
    private val dismissedClips = mutableSetOf<String>()

    /** Pide a la interfaz ir a la pestaña Buscar. */
    // Un canal guarda la orden hasta que la pantalla la recibe (por ejemplo, al compartir con la app cerrada)
    private val _openSearch = Channel<Unit>(Channel.CONFLATED)
    val openSearch = _openSearch.receiveAsFlow()

    private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toast = _toast.asSharedFlow()

    private var infoJob: Job? = null
    private var searchJob: Job? = null

    // ------------------------------------------------------------ Analizar enlace

    fun openLink(rawText: String, previewTitle: String? = null, previewThumb: String? = null) {
        val url = Links.extractUrl(rawText) ?: rawText.trim().takeIf { it.startsWith("http") }
        if (url == null) {
            _toast.tryEmit("Eso no parece un enlace válido")
            return
        }
        if (openCollectionLink(url)) return
        if (Spotify.isSpotify(url)) {
            searchFromSpotify(url)
            return
        }
        dismissClipboard(url)
        _sheet.value = SheetState.Loading(url, previewTitle, previewThumb)
        infoJob?.cancel()
        infoJob = viewModelScope.launch {
            _sheet.value = try {
                SheetState.Ready(Engine.fetchInfo(url).also(::prepareDownload))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                SheetState.Error(url, e.message ?: "No se pudo analizar el enlace")
            }
        }
    }

    fun retrySheet() {
        val s = _sheet.value
        if (s is SheetState.Error) openLink(s.url)
    }

    fun closeSheet() {
        infoJob?.cancel()
        _sheet.value = null
    }

    fun download(info: MediaInfo, choice: DownloadChoice, learn: Boolean) {
        Downloads.enqueue(info, choice, learn)
        _sheet.value = null
        _toast.tryEmit(if (choice is DownloadChoice.Audio) "Descargando audio…" else "Descargando video…")
    }

    // ------------------------------------------------------------ Búsqueda

    /**
     * Busca el texto en todas las pestañas a la vez (Videos, Playlists y Shorts) y guarda cada
     * resultado: al cambiar de pestaña ya está listo y no se vuelve a buscar.
     */
    fun search(query: String, mode: SearchMode = _searchMode.value, spotify: Spotify.Lookup? = null) {
        val q = query.trim()
        if (q.isEmpty()) return
        // Un enlace no se busca: se abre directo en la vista previa
        Links.extractUrl(q)?.let {
            when {
                openCollectionLink(it) -> Unit
                Spotify.isSpotify(it) -> searchFromSpotify(it)
                else -> openPreview(linkResult(it))
            }
            return
        }
        _searchMode.value = mode
        val current = _session.value
        if (current != null && current.query == q) {
            // Misma búsqueda: solo se pide lo que falte o haya fallado
            if (current.states[mode] == null || current.states[mode] is SearchState.Error) runSearch(q, mode)
            return
        }
        modeJobs.values.forEach { it.cancel() }
        modeJobs.clear()
        _session.value = SearchSession(q, spotify, emptyMap())
        setRecents(RecentQueries.add(_recentQueries.value, q))
        prefetchJobs.forEach { it.cancel() }
        prefetchJobs.clear()
        // La pestaña visible va sola y sin esperar turno: no compite con las demás por el procesador.
        // Al terminar se preparan sus primeros resultados y se buscan las otras pestañas en segundo plano.
        runSearch(q, mode, onDone = { items ->
            prefetch(items)
            BACKGROUND_MODES.filter { it != mode }.forEach { other ->
                if (_session.value?.query == q && _session.value?.states?.get(other) == null) runSearch(q, other, background = true)
            }
        })
        // Videos muestra arriba el canal de lo que se busca: se busca a la vez (es una consulta corta)
        if (mode == SearchMode.VIDEOS) runSearch(q, SearchMode.CHANNELS)
    }

    fun selectSearchMode(mode: SearchMode) {
        _searchMode.value = mode
        val session = _session.value ?: return
        if (session.query.isNotBlank() && session.states[mode] == null) runSearch(session.query, mode)
    }

    fun retrySearch(mode: SearchMode) {
        val session = _session.value ?: return
        if (session.query.isNotBlank()) runSearch(session.query, mode)
    }

    /**
     * @param background las pestañas que no estás mirando: como mucho dos a la vez, para dejar
     * el procesador libre a lo que sí estás viendo.
     */
    private fun runSearch(
        q: String,
        mode: SearchMode,
        background: Boolean = false,
        onDone: (List<SearchResult>) -> Unit = {},
    ) {
        val target = if (mode == SearchMode.TIKTOK) {
            tiktokHandle(q) ?: run {
                setSearchState(q, mode, SearchState.Error(mode, TIKTOK_KEYWORD_HINT))
                return
            }
        } else {
            q
        }
        modeJobs[mode]?.cancel()
        setSearchState(q, mode, SearchState.Loading(mode, q))
        modeJobs[mode] = viewModelScope.launch {
            val result = try {
                val startedAt = android.os.SystemClock.elapsedRealtime()
                val search: suspend () -> List<SearchResult> = {
                    when (mode) {
                        SearchMode.VIDEOS -> Engine.searchYouTube(target)
                        SearchMode.MUSIC -> Engine.searchMusic(target)
                        SearchMode.SHORTS -> Engine.searchShorts(target)
                        SearchMode.PLAYLISTS -> Engine.searchPlaylists(target)
                        SearchMode.CHANNELS -> Engine.searchChannels(target)
                        SearchMode.TIKTOK -> Engine.tiktokProfile(target)
                    }
                }
                // Cada búsqueda arranca yt-dlp: las de segundo plano esperan turno, la visible no
                val items = (if (background) searchLimit.withPermit { search() } else search()).distinctBy { it.url }
                android.util.Log.d(
                    "LumenSearch",
                    "$mode '$target': ${items.size} resultados en ${android.os.SystemClock.elapsedRealtime() - startedAt} ms" +
                        if (background) " (segundo plano)" else "",
                )
                SearchState.Results(q, mode, items)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("LumenSearch", "$mode search failed for '$target'", e)
                SearchState.Error(mode, e.message ?: "Error en la búsqueda")
            }
            setSearchState(q, mode, result)
            if (result is SearchState.Results) onDone(result.items)
        }
    }

    /** Solo actualiza si la búsqueda sigue siendo la misma (una respuesta tardía no pisa otra nueva). */
    private fun setSearchState(q: String, mode: SearchMode, state: SearchState) {
        _session.update { s -> if (s?.query == q) s.copy(states = s.states + (mode to state)) else s }
    }

    /**
     * Spotify no se puede descargar (DRM): se leen el nombre y el artista y se busca
     * lo mismo en YouTube. Álbumes y playlists se buscan como playlists.
     */
    private fun searchFromSpotify(url: String) {
        dismissClipboard(url)
        infoJob?.cancel()
        _sheet.value = null
        closePreview()
        closePlaylist()
        closeChannel()
        _playerOpen.value = false
        _openSearch.trySend(Unit)
        modeJobs.values.forEach { it.cancel() }
        modeJobs.clear()
        _searchMode.value = SearchMode.VIDEOS
        _session.value = SearchSession(
            "", null,
            mapOf(SearchMode.VIDEOS to SearchState.Loading(SearchMode.VIDEOS, message = "Leyendo el enlace de Spotify…")),
        )
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val lookup = try {
                Spotify.lookup(url)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("LumenSpotify", "lookup failed for $url", e)
                _session.value = SearchSession(
                    "", null,
                    mapOf(
                        SearchMode.VIDEOS to SearchState.Error(
                            SearchMode.VIDEOS,
                            "No se pudo leer el enlace de Spotify. Revisa tu conexión o escribe el nombre de la canción.",
                        )
                    ),
                )
                return@launch
            }
            search(lookup.query, if (lookup.searchesPlaylists) SearchMode.PLAYLISTS else SearchMode.VIDEOS, lookup)
        }
    }


    private fun tiktokHandle(text: String): String? =
        text.trim().removePrefix("@").takeIf { Regex("[A-Za-z0-9._]{2,24}").matches(it) }

    /**
     * Enlaces de una playlist o un canal de YouTube abren su pantalla (no se tratan como un video:
     * yt-dlp tendría que analizar cada video de la lista, algo muy lento). true si lo manejó.
     */
    private fun openCollectionLink(url: String): Boolean {
        val playlist = Links.youtubePlaylist(url)
        val channel = if (playlist == null) Links.youtubeChannel(url) else null
        if (playlist == null && channel == null) return false
        dismissClipboard(url)
        infoJob?.cancel()
        _sheet.value = null
        closePreview()
        _playerOpen.value = false
        if (playlist != null) {
            openPlaylist(
                SearchResult(
                    id = playlist.substringAfter("list="), url = playlist, title = "", channel = null,
                    durationSec = 0, views = null, thumbnail = null, platform = Platform.YOUTUBE, isPlaylist = true,
                )
            )
        } else if (channel != null) {
            openChannel(
                SearchResult(
                    id = channel, url = channel, title = "", channel = null,
                    durationSec = 0, views = null, thumbnail = null, platform = Platform.YOUTUBE, isChannel = true,
                )
            )
        }
        return true
    }

    private fun linkResult(url: String) = SearchResult(
        id = url, url = url, title = "", channel = null, durationSec = 0, views = null,
        thumbnail = null, platform = Platform.fromUrl(url),
    )

    // ------------------------------------------------------------ Playlists y fotos

    private val _playlist = MutableStateFlow<PlaylistView?>(null)
    val playlist = _playlist.asStateFlow()
    private var playlistJob: Job? = null

    /** Playlists vistas en las secciones de la cuenta: pueden ser privadas, se abren con la sesión. */
    private val accountPlaylists = mutableSetOf<String>()

    fun openPlaylist(source: SearchResult) {
        _playlist.value = PlaylistView.Loading(source)
        playlistJob?.cancel()
        playlistJob = viewModelScope.launch {
            val signedIn = YoutubeAccount.signedIn.value
            _playlist.value = try {
                val content = if (signedIn && source.url in accountPlaylists) {
                    Engine.fetchPlaylist(source.url, cookies = YoutubeAccount.cookieFile)
                } else {
                    try {
                        Engine.fetchPlaylist(source.url)
                    } catch (e: Exception) {
                        // Una playlist privada "no existe" para quien no inició sesión: se reintenta con la cuenta
                        val raw = e.message.orEmpty().lowercase()
                        if (e is kotlinx.coroutines.CancellationException || !signedIn ||
                            ("does not exist" !in raw && "private" !in raw)
                        ) throw e
                        Engine.fetchPlaylist(source.url, cookies = YoutubeAccount.cookieFile)
                    }
                }
                PlaylistView.Ready(source, content)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val raw = e.message.orEmpty().lowercase()
                PlaylistView.Failed(
                    source,
                    when {
                        "does not exist" in raw || "private" in raw ->
                            if (signedIn) "Esta playlist es privada de otra cuenta o ya no existe."
                            else "Esta playlist es privada o ya no existe. Si es tuya, inicia sesión con YouTube en Inicio."
                        else -> e.message ?: "No se pudo abrir la playlist"
                    },
                )
            }
        }
    }

    fun closePlaylist() {
        playlistJob?.cancel()
        _playlist.value = null
    }

    // ------------------------------------------------------------ Canales

    private val _channel = MutableStateFlow<ChannelView?>(null)
    val channel = _channel.asStateFlow()
    // Una carga por pestaña: Inicio pide Videos, Shorts y Playlists sin que una cancele a otra
    private val channelJobs = mutableMapOf<ChannelTab, Job>()

    fun openChannel(source: SearchResult) {
        channelJobs.values.forEach { it.cancel() }
        channelJobs.clear()
        closeInsights()
        // Los canales "- Topic" (música) no tienen videos propios: empiezan en Álbumes
        val first = if (source.title.endsWith(" - Topic")) ChannelTab.RELEASES else ChannelTab.HOME
        _channel.value = ChannelView(source, info = null, tab = first, tabs = emptyMap())
        if (first == ChannelTab.HOME) loadChannelHome() else loadChannelTab(first)
    }

    fun selectChannelTab(tab: ChannelTab) {
        val view = _channel.value ?: return
        if (view.tab == tab) return
        // Lo que estaba cargando sigue en segundo plano: al volver a esa pestaña ya está
        _channel.value = view.copy(tab = tab)
        if (tab == ChannelTab.HOME) loadChannelHome() else if (view.tabs[tab] == null) loadChannelTab(tab)
    }

    /**
     * Inicio del canal: primero los videos (lo más importante y trae los datos del canal),
     * después Shorts y Playlists a la vez. Solo se pide lo que no se haya cargado ya.
     */
    private fun loadChannelHome() {
        val view = _channel.value ?: return
        val url = view.source.url
        channelJobs[ChannelTab.HOME]?.cancel()
        channelJobs[ChannelTab.HOME] = viewModelScope.launch {
            if (view.tabs[ChannelTab.VIDEOS] == null) {
                loadChannelTab(ChannelTab.VIDEOS)
                channelJobs[ChannelTab.VIDEOS]?.join()
            }
            if (_channel.value?.source?.url != url) return@launch
            listOf(ChannelTab.SHORTS, ChannelTab.PLAYLISTS).forEach { tab ->
                if (_channel.value?.tabs?.get(tab) == null) loadChannelTab(tab)
            }
        }
    }

    /** Carga la siguiente página de la pestaña visible (si no está cargando ni llegó al final). */
    fun loadMoreChannel() {
        val view = _channel.value ?: return
        if (view.tab == ChannelTab.HOME) loadChannelHome() else loadChannelTab(view.tab)
    }

    /** Reintenta una sección de Inicio que falló. */
    fun retryChannelTab(tab: ChannelTab) = loadChannelTab(tab)

    private fun loadChannelTab(tab: ChannelTab) {
        val view = _channel.value ?: return
        val state = view.tabs[tab] ?: ChannelTabState()
        if (tab == ChannelTab.HOME || state.loading || state.endReached) return
        updateChannelTab(view.source.url, tab) { it.copy(loading = true, error = null) }
        channelJobs[tab] = viewModelScope.launch {
            try {
                val page = Engine.channelPage(view.source.url, tab, start = state.items.size + 1, count = CHANNEL_PAGE_SIZE)
                updateChannelTab(view.source.url, tab, page.info) { current ->
                    val known = current.items.mapTo(HashSet()) { it.url }
                    current.copy(
                        items = current.items + page.items.filterNot { it.url in known },
                        loading = false,
                        endReached = page.endReached,
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("LumenChannel", "page failed for ${view.source.url} $tab", e)
                updateChannelTab(view.source.url, tab) { it.copy(loading = false, error = e.message ?: "No se pudo cargar") }
            }
        }
    }

    /** Solo actualiza si sigue abierto el mismo canal. */
    private fun updateChannelTab(
        url: String,
        tab: ChannelTab,
        info: ChannelInfo? = null,
        change: (ChannelTabState) -> ChannelTabState,
    ) {
        _channel.update { view ->
            if (view?.source?.url != url) view
            else view.copy(
                info = view.info ?: info,
                tabs = view.tabs + (tab to change(view.tabs[tab] ?: ChannelTabState())),
            )
        }
    }

    /**
     * El canal que subió un video (al tocar su foto en los resultados o en la vista previa).
     * Lo que estaba encima (vista previa, playlist) se cierra para que el canal quede a la vista;
     * si ya era ese canal el abierto, solo se vuelve a él.
     */
    fun openVideoChannel(channelUrl: String, name: String?, avatar: String?) {
        closePreview()
        closePlaylist()
        // Tocar el canal desde un video del análisis lleva al canal, no al análisis
        closeInsights()
        if (_channel.value?.source?.url == channelUrl) return
        openChannel(
            SearchResult(
                id = channelUrl, url = channelUrl, title = name.orEmpty(), channel = null,
                durationSec = 0, views = null, thumbnail = avatar, isChannel = true,
            ),
        )
    }

    fun closeChannel() {
        channelJobs.values.forEach { it.cancel() }
        channelJobs.clear()
        closeInsights()
        _channel.value = null
    }

    // ------------------------------------------------------------ Análisis del canal

    private val _insights = MutableStateFlow<InsightsState?>(null)
    val insights = _insights.asStateFlow()
    private var insightsJob: Job? = null
    /** Análisis ya hechos en esta sesión, por canal: volver a abrirlos es inmediato */
    private val insightsCache = mutableMapOf<String, ChannelAnalysis>()

    /** Analiza el canal abierto: datos de "Acerca de", sus últimos videos y si llevan anuncios. */
    fun openInsights() {
        val url = _channel.value?.source?.url ?: return
        insightsCache[url]?.let { _insights.value = InsightsState.Ready(it); return }
        insightsJob?.cancel()
        _insights.value = InsightsState.Loading("Leyendo el canal…")
        insightsJob = viewModelScope.launch {
            suspend fun page(tab: ChannelTab, dates: Boolean): Result<List<SearchResult>> = try {
                Result.success(Engine.channelPage(url, tab, start = 1, count = INSIGHTS_SAMPLE, withDates = dates).items)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("LumenInsights", "page failed for $url $tab", e)
                Result.failure(e)
            }
            val about = async { ChannelWeb.about(url) }
            val videosResult = async { page(ChannelTab.VIDEOS, dates = true) }
            val shortsResult = async { page(ChannelTab.SHORTS, dates = false) }
            // yt-dlp no da las vistas de los Shorts: salen de la pestaña Shorts de YouTube
            val shortsViews = async { ChannelWeb.shortsViews(url) }
            val videos = videosResult.await()
            val shorts = shortsResult.await()
            if (videos.isFailure && shorts.isFailure) {
                about.cancel()
                shortsViews.cancel()
                val raw = videos.exceptionOrNull()?.message.orEmpty()
                _insights.value = InsightsState.Failed(
                    if (raw.startsWith("Este canal no tiene")) "Este canal no tiene videos ni Shorts para analizar."
                    else raw.ifBlank { "No se pudo analizar el canal." }
                )
                return@launch
            }
            val longVideos = videos.getOrNull().orEmpty()
            val viewsById = shortsViews.await()
            val shortVideos = shorts.getOrNull().orEmpty().map { s -> if (s.views != null) s else s.copy(views = viewsById[s.id]) }

            _insights.value = InsightsState.Loading("Revisando anuncios…")
            val now = System.currentTimeMillis() / 1000
            // Los destacados (sus etiquetas son las que más enseñan); si no hay, los más vistos
            // con más de 2 días (a un video recién subido a veces aún no le ponen anuncios)
            val toCheck = ChannelInsights.outliers(longVideos).map { it.video }.take(INSIGHTS_AD_CHECKS)
                .ifEmpty {
                    longVideos.filter { it.views != null && (it.publishedAt ?: 0) < now - 2 * 86_400 }
                        .sortedByDescending { it.views }.take(INSIGHTS_AD_CHECKS)
                }
            val signals = toCheck.map { v -> async { ChannelWeb.videoSignals(v.id) } }.awaitAll().filterNotNull()

            val analysis = ChannelAnalysis.build(about.await(), longVideos, shortVideos, signals, now, adsAttempted = toCheck.size)
            // Si algo falló (sin conexión un momento), no se guarda: al volver a abrirlo se reintenta
            val complete = analysis.about != null && signals.size == toCheck.size && videos.isSuccess && shorts.isSuccess
            if (complete) insightsCache[url] = analysis
            _insights.value = InsightsState.Ready(analysis)
        }
    }

    fun closeInsights() {
        insightsJob?.cancel()
        insightsJob = null
        _insights.value = null
    }

    // ------------------------------------------------------------ Cuenta de YouTube

    val youtubeSignedIn = YoutubeAccount.signedIn

    private val _loginOpen = MutableStateFlow(false)
    val loginOpen = _loginOpen.asStateFlow()

    fun openYoutubeLogin() {
        _loginOpen.value = true
    }

    fun closeYoutubeLogin() {
        _loginOpen.value = false
    }

    /** La página de Google terminó de iniciar sesión: se guarda la sesión y se cierra. */
    fun completeYoutubeLogin() {
        viewModelScope.launch {
            if (YoutubeAccount.saveSession()) {
                _loginOpen.value = false
                _toast.emit("Cuenta de YouTube conectada")
            }
        }
    }

    fun signOutYoutube() {
        closeAccountFeed()
        viewModelScope.launch {
            YoutubeAccount.signOut()
            _toast.emit("Sesión de YouTube cerrada")
        }
    }

    private val _accountFeed = MutableStateFlow<AccountFeedView?>(null)
    val accountFeed = _accountFeed.asStateFlow()
    private var accountJob: Job? = null

    fun openAccountFeed(feed: AccountFeed) {
        accountJob?.cancel()
        _accountFeed.value = AccountFeedView(feed, ChannelTabState())
        loadMoreAccountFeed()
    }

    /** Siguiente página de la sección abierta (por tramos, como los canales). */
    fun loadMoreAccountFeed() {
        val view = _accountFeed.value ?: return
        val state = view.state
        if (state.loading || state.endReached) return
        _accountFeed.value = view.copy(state = state.copy(loading = true, error = null))
        accountJob = viewModelScope.launch {
            val next = try {
                val page = Engine.accountFeed(view.feed, YoutubeAccount.cookieFile, state.items.size + 1, CHANNEL_PAGE_SIZE)
                page.items.filter { it.isPlaylist }.mapTo(accountPlaylists) { it.url }
                val known = state.items.mapTo(HashSet()) { it.url }
                state.copy(items = state.items + page.items.filterNot { it.url in known }, loading = false, endReached = page.endReached)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("LumenAccount", "feed ${view.feed} failed", e)
                state.copy(loading = false, error = e.message ?: "No se pudo cargar")
            }
            _accountFeed.update { if (it?.feed == view.feed) it.copy(state = next) else it }
        }
    }

    fun closeAccountFeed() {
        accountJob?.cancel()
        _accountFeed.value = null
    }

    /** Descarga directa en MP3 (192 kbps), sin pasar por la hoja de calidades. */
    fun downloadMp3(item: SearchResult) {
        Downloads.enqueueAll(listOf(item), DownloadChoice.Audio(AudioFormat.MP3_192))
        _toast.tryEmit("Descargando MP3: ${item.title}")
    }

    fun downloadMany(items: List<SearchResult>, choice: DownloadChoice) {
        val count = Downloads.enqueueAll(items, choice)
        _toast.tryEmit(if (count == 1) "1 descarga en cola" else "$count descargas en cola")
    }

    /** Lo elegido de un post: las fotos se guardan directo y los videos van a Descargas. */
    fun saveImages(info: MediaInfo, selection: List<ImageItem>) {
        if (selection.isEmpty()) return
        _sheet.value = null
        val videos = selection.filter { it.isVideo }
        val images = selection.filterNot { it.isVideo }
        if (videos.isNotEmpty()) {
            val count = Downloads.enqueueCarouselVideos(info, videos)
            if (images.isEmpty()) {
                _toast.tryEmit(if (count == 1) "Descargando el video…" else "Descargando $count videos…")
                return
            }
        }
        if (images.isEmpty()) return
        _toast.tryEmit(
            when {
                videos.isNotEmpty() -> "Guardando ${images.size} foto(s) y descargando ${videos.size} video(s)…"
                images.size == 1 -> "Guardando la foto…"
                else -> "Guardando ${images.size} fotos…"
            }
        )
        viewModelScope.launch {
            val saved = ImageSaver.save(getApplication(), images, info.title)
            _toast.emit(
                when {
                    saved == 0 -> "No se pudieron guardar las fotos. Revisa tu conexión."
                    saved < images.size -> "Se guardaron $saved de ${images.size} fotos en Pictures/Lumen"
                    saved == 1 -> "Foto guardada en Pictures/Lumen"
                    else -> "$saved fotos guardadas en Pictures/Lumen"
                }
            )
        }
    }

    // ------------------------------------------------------------ Vista previa

    val previewPlayer = PreviewPlayer(app)

    private val _infos = MutableStateFlow<Map<String, InfoResult>>(emptyMap())
    val infos = _infos.asStateFlow()

    // yt-dlp es pesado en el teléfono: como mucho dos análisis a la vez
    private val resolveLimit = Semaphore(2)

    private val _preview = MutableStateFlow<PreviewRequest?>(null)
    val preview = _preview.asStateFlow()

    /** Pide a yt-dlp los datos del video (una vez; se reutilizan para descargarlo). */
    fun resolve(url: String) {
        val current = _infos.value[url]
        val fresh = current is InfoResult.Ready && System.currentTimeMillis() - current.fetchedAt < STREAM_TTL_MS
        if (current is InfoResult.Loading || fresh) return
        _infos.update { it + (url to InfoResult.Loading) }
        viewModelScope.launch {
            val result = try {
                resolveLimit.withPermit { InfoResult.Ready(Engine.fetchInfo(url)) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _infos.update { it - url }
                throw e
            } catch (e: Exception) {
                InfoResult.Failed(e.message ?: "No se pudo cargar el video")
            }
            _infos.update { it + (url to result) }
        }
    }

    // Dos análisis anticipados a la vez (con YouTube directo cada uno es medio segundo y unos KB)
    private val prefetchLimit = Semaphore(2)

    /**
     * Prepara en segundo plano los primeros resultados (calidades y enlace de vista previa), para que
     * al tocarlos abran casi al instante. Solo trae datos de texto, no video. Con datos móviles, solo los dos primeros.
     */
    private fun prefetch(items: List<SearchResult>) {
        val connectivity = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        val count = if (connectivity?.isActiveNetworkMetered == true) 2 else 6
        items.asSequence()
            .filter { !it.isPlaylist && !it.isChannel }
            .take(count)
            .forEach { item ->
                if (_infos.value[item.url] != null) return@forEach
                prefetchJobs += viewModelScope.launch {
                    val info = try {
                        prefetchLimit.withPermit {
                            // Si mientras esperaba el usuario ya lo abrió, no se repite
                            // Solo por el camino rápido: si YouTube no lo da así, no se lanza yt-dlp
                            // (pesado) por algo que quizá no se abra
                            if (_infos.value[item.url] != null) null else Engine.fetchInfoFast(item.url)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null // un fallo anticipado no se guarda: al abrirlo se intenta de nuevo
                    } ?: return@launch
                    _infos.update { if (it[item.url] == null) it + (item.url to InfoResult.Ready(info)) else it }
                }
            }
    }

    fun retryResolve(url: String) {
        _infos.update { it - url }
        resolve(url)
    }

    fun openPreview(item: SearchResult) =
        showPreview(PreviewRequest(listOf(item), 0, feed = false, title = "Vista previa"))

    fun openFeed(items: List<SearchResult>, index: Int, title: String) {
        if (items.isEmpty()) return
        showPreview(PreviewRequest(items, index.coerceIn(items.indices), feed = true, title = title))
    }

    private fun showPreview(request: PreviewRequest) {
        // El feed de Shorts usa su propio reproductor: lo demás se pausa para no mezclarse.
        // La vista previa de un video usa el reproductor principal y lo reemplaza al empezar.
        if (request.feed) playerConnection.pause()
        else request.items.getOrNull(request.startIndex)?.let { previewItems[it.url] = it }
        _playerOpen.value = false
        _preview.value = request
    }

    /** Lo que se abrió en vista previa, por su enlace: para volver a ella desde la barra de abajo. */
    private val previewItems = mutableMapOf<String, SearchResult>()

    fun closePreview() {
        previewPlayer.stop()
        _preview.value = null
    }

    /** "Ver antes de descargar" desde la hoja de calidades. */
    fun previewInfo(info: MediaInfo) {
        _infos.update { it + (info.url to InfoResult.Ready(info)) }
        _sheet.value = null
        openPreview(info.toSearchResult())
    }

    /** Abre la hoja de calidades con los datos que ya se tienen (sin volver a analizar). */
    /**
     * Qué versión reproducir sin descargar: con datos móviles (red medida) y el ahorro activado,
     * la estándar (360p); con Wi-Fi, la HD (720p).
     */
    fun streamFor(info: MediaInfo): StreamInfo? {
        val connectivity = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        val metered = connectivity?.isActiveNetworkMetered ?: false
        return if (metered && Prefs(getApplication()).saveMobileData) info.lowStream ?: info.stream else info.stream
    }

    // ------------------------------------------------------------ Subtítulos de la vista previa

    private val _previewSubtitle = MutableStateFlow<SubtitleChoice?>(null)
    val previewSubtitle = _previewSubtitle.asStateFlow()
    private var subtitleJob: Job? = null

    /**
     * Reproduce la vista previa. Si el usuario usa subtítulos (o los eligió para este video),
     * primero se descargan (son unos KB) y el video arranca ya con ellos.
     */
    fun playPreview(key: String, info: MediaInfo, stream: StreamInfo) {
        val current = _previewSubtitle.value?.takeIf { it.key == key }
        val track = if (current != null) current.track else preferredSubtitle(info)
        startPreview(key, info, stream, track)
    }

    /** Elegir subtítulos (o null para quitarlos). Se recuerda para los siguientes videos. */
    fun selectSubtitle(key: String, info: MediaInfo, stream: StreamInfo, track: SubtitleTrack?) {
        Prefs(getApplication()).subtitleLanguage = track?.lang
        startPreview(key, info, stream, track)
    }

    private fun startPreview(key: String, info: MediaInfo, stream: StreamInfo, track: SubtitleTrack?) {
        subtitleJob?.cancel()
        if (track == null) {
            _previewSubtitle.value = SubtitleChoice(key, null, loading = false)
            playerConnection.playStream(key, info, stream, null)
            return
        }
        _previewSubtitle.value = SubtitleChoice(key, track, loading = true)
        subtitleJob = viewModelScope.launch {
            val file = kotlinx.coroutines.withTimeoutOrNull(8_000) { downloadSubtitle(info, track) }
            if (file == null) _toast.emit("No se pudieron cargar los subtítulos")
            _previewSubtitle.value = SubtitleChoice(key, track.takeIf { file != null }, loading = false)
            playerConnection.playStream(key, info, stream, file?.let { PreviewSubtitle(track.lang, it) })
        }
    }

    /** Los del idioma que el usuario eligió la última vez; si no los hay, ninguno. */
    private fun preferredSubtitle(info: MediaInfo): SubtitleTrack? {
        val lang = Prefs(getApplication()).subtitleLanguage ?: return null
        return info.subtitles.firstOrNull { it.lang == lang && !it.auto }
            ?: info.subtitles.firstOrNull { it.lang.substringBefore('-') == lang.substringBefore('-') }
    }

    /** Descarga el archivo de subtítulos (se guarda en caché: la segunda vez es instantáneo). */
    private suspend fun downloadSubtitle(info: MediaInfo, track: SubtitleTrack): java.io.File? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val dir = java.io.File(getApplication<Application>().cacheDir, "subtitles").apply { mkdirs() }
            val name = "${info.id.ifBlank { info.url.hashCode().toString() }}_${track.lang}_${if (track.auto) "a" else "m"}.vtt"
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
            val file = java.io.File(dir, name)
            if (file.length() > 0) return@withContext file
            try {
                val connection = (java.net.URL(track.url).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 7_000
                    readTimeout = 7_000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                try {
                    if (connection.responseCode != 200) return@withContext null
                    val bytes = connection.inputStream.use { it.readBytes() }
                    // Debe ser WebVTT de verdad (YouTube a veces responde con otra cosa)
                    if (!bytes.decodeToString(endIndex = minOf(bytes.size, 16)).trimStart('﻿').startsWith("WEBVTT")) {
                        return@withContext null
                    }
                    val tmp = java.io.File(dir, "$name.tmp")
                    tmp.writeBytes(bytes)
                    if (tmp.renameTo(file)) file else null
                } finally {
                    connection.disconnect()
                }
            } catch (e: java.io.IOException) {
                android.util.Log.w("LumenSubs", "subtitle download failed (${track.lang})", e)
                null
            }
        }

    fun showDownloadOptions(info: MediaInfo) {
        previewPlayer.pause()
        _sheet.value = SheetState.Ready(info)
        prepareDownload(info)
    }

    /** URLs cuyo análisis para descargar ya se está preparando */
    private val preparingDownloads = mutableSetOf<String>()

    /**
     * Al abrir las calidades de algo que llegó por el camino rápido, yt-dlp prepara en segundo plano
     * lo que la descarga necesita: así "Descargar" empieza tan rápido como antes.
     */
    private fun prepareDownload(info: MediaInfo) {
        if (!info.direct || !preparingDownloads.add(info.url)) return
        viewModelScope.launch {
            try {
                Engine.prepareDownload(info.url)
            } finally {
                preparingDownloads.remove(info.url)
            }
        }
    }

    fun downloadOptions(item: SearchResult) {
        val ready = _infos.value[item.url] as? InfoResult.Ready
        if (ready != null) showDownloadOptions(ready.info)
        else openLink(item.url, item.title.ifBlank { null }, item.thumbnail)
    }

    // ------------------------------------------------------------ Portapapeles

    fun onClipboard(text: String?) {
        val url = Links.extractUrl(text) ?: return
        if (!Links.isSupported(url) || url in dismissedClips) return
        val prefs = Prefs(getApplication())
        // Se analiza solo si no hay otra cosa abierta y no es el mismo enlace de la vez anterior
        val busy = _sheet.value != null || _preview.value != null || _playlist.value != null || _playerOpen.value
        if (prefs.autoAnalyzeClipboard && !busy && url != prefs.lastAutoClip) {
            prefs.lastAutoClip = url
            openLink(url)
        } else {
            _clipboard.value = url
        }
    }

    fun dismissClipboard(url: String? = _clipboard.value) {
        url?.let { dismissedClips += it }
        if (_clipboard.value == url) _clipboard.value = null
    }

    // ------------------------------------------------------------ Reproductor

    val playerConnection = PlayerConnection(app)

    private val _playerOpen = MutableStateFlow(false)
    /** true = reproductor a pantalla completa (si hay algo cargado). */
    val playerOpen = _playerOpen.asStateFlow()

    fun play(entry: MediaEntry, queue: List<MediaEntry>) {
        playerConnection.play(entry, queue)
        _playerOpen.value = true
    }

    fun playAll(queue: List<MediaEntry>, shuffle: Boolean) {
        if (queue.isEmpty()) return
        playerConnection.playAll(queue, shuffle)
        _playerOpen.value = true
    }

    fun playNext(entry: MediaEntry) {
        playerConnection.playNext(entry)
        _toast.tryEmit("Sonará a continuación")
    }

    fun addToQueue(entries: List<MediaEntry>) {
        playerConnection.addToQueue(entries)
        _toast.tryEmit("Añadido a la cola")
    }

    /** Desde el historial de descargas: busca el archivo en la biblioteca y lo reproduce. */
    fun playDownload(item: DownloadItem) {
        val uri = item.fileUri ?: return
        viewModelScope.launch {
            if (Library.findByUri(uri) == null) Library.sync()
            val all = Library.allMedia()
            val entry = all.firstOrNull { it.uri == uri }
            if (entry == null) {
                _toast.emit("El archivo ya no está en el teléfono")
            } else {
                play(entry, all.filter { it.isAudio == entry.isAudio })
            }
        }
    }

    fun deleteDownload(item: DownloadItem) {
        viewModelScope.launch {
            val entry = item.fileUri?.let { Library.findByUri(it) } ?: item.toMediaEntry() ?: return@launch
            deleteMedia(listOf(entry))
        }
    }

    fun openPlayer() {
        // Si lo que suena es una vista previa (un video de internet sin descargar), se vuelve a
        // ella, con sus calidades, Aprender inglés, etc., no al reproductor de la biblioteca
        val url = playerConnection.streamingKey()
        val item = url?.let { previewItems[it] ?: (_infos.value[it] as? InfoResult.Ready)?.info?.toSearchResult() }
        if (item != null) {
            openPreview(item)
            return
        }
        _playerOpen.value = true
    }

    /** Minimiza: lo que suena (música o video) sigue, y se controla desde la barra de abajo. */
    fun closePlayer() {
        _playerOpen.value = false
    }

    fun stopPlayback() {
        playerConnection.stop()
        _playerOpen.value = false
    }

    /** Borra del teléfono. La interfaz ya pidió confirmación. */
    /** Arma la lección de inglés de algo ya descargado (necesita internet esta vez). */
    fun prepareLesson(entry: MediaEntry) {
        _toast.tryEmit("Preparando la lección de «${entry.title}»…")
        viewModelScope.launch { _toast.emit(Downloads.prepareLessonNow(entry.id)) }
    }

    /** Muestra un aviso (de otras pantallas, como Aprender inglés). */
    fun message(text: String) {
        _toast.tryEmit(text)
    }

    /** Guarda un recorte de la canción como un archivo nuevo (el original no se toca). */
    fun trimAudio(entry: MediaEntry, startMs: Long, endMs: Long, fade: Boolean) {
        _toast.tryEmit("Recortando «${entry.title}»…")
        viewModelScope.launch {
            try {
                AudioTrimmer.trim(getApplication(), entry, startMs, endMs, fade)
                _toast.emit("Recorte guardado en Music/Lumen")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("LumenTrim", "trim failed", e)
                _toast.emit(e.message ?: "No se pudo recortar")
            }
        }
    }

    fun deleteMedia(entries: List<MediaEntry>) {
        viewModelScope.launch {
            val deleted = Library.deleteFiles(entries)
            deleted.forEach { playerConnection.removeFromQueue(it.id) }
            val failed = entries.size - deleted.size
            _toast.emit(
                when {
                    failed > 0 -> "No se pudieron eliminar . Prueba desde la app Archivos."
                    deleted.size == 1 -> "Archivo eliminado"
                    else -> " archivos eliminados"
                }
            )
        }
    }

    override fun onCleared() {
        previewPlayer.release()
        // Solo suelta la conexión: si hay música sonando, el servicio continúa
        playerConnection.release()
    }

    // ------------------------------------------------------------ Motor

    fun toastMessage(text: String) {
        _toast.tryEmit(text)
    }

    fun updateEngine() {
        viewModelScope.launch { _toast.emit(Engine.update()) }
    }
}
