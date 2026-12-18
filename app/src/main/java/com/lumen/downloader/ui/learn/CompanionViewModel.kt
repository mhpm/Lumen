package com.lumen.downloader.ui.learn

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumen.downloader.learn.CompanionClock
import com.lumen.downloader.learn.Lesson
import com.lumen.downloader.learn.Lessons
import com.lumen.downloader.learn.Line
import com.lumen.downloader.learn.Lyrics
import com.lumen.downloader.learn.Movie
import com.lumen.downloader.learn.Movies
import com.lumen.downloader.learn.OpenSubtitles
import com.lumen.downloader.learn.SubtitleResult
import com.lumen.downloader.learn.Srt
import com.lumen.downloader.learn.AutoSync
import com.lumen.downloader.learn.Explainer
import com.lumen.downloader.learn.Explanation
import com.lumen.downloader.learn.Bilingual
import com.lumen.downloader.learn.WatchApp
import com.lumen.downloader.learn.PlayerLink
import com.lumen.downloader.learn.AudioCaptureService
import com.lumen.downloader.learn.SpeechSync
import com.lumen.downloader.learn.SyncMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Búsqueda de subtítulos en OpenSubtitles. */
data class SubtitleSearch(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<com.lumen.downloader.learn.SubtitleResult> = emptyList(),
    val error: String? = null,
    /** Se buscó y no hubo resultados */
    val empty: Boolean = false,
    /** fileId que se está descargando */
    val downloading: Long? = null,
)

/** "Escuchar y sincronizar": en qué paso va. */
sealed interface ListenState {
    data object Idle : ListenState
    /** Falta descargar el reconocedor de voz (se pregunta antes) */
    data object NeedsModel : ListenState
    data class Downloading(val progress: Float) : ListenState
    /** Escuchando: volumen que entra (0..1) y cuántas palabras se reconocieron */
    data class Listening(val level: Float, val words: Int) : ListenState
}

/** "Explícame la frase": cargando (sin resultado ni error), la explicación o qué falló. */
data class ExplainState(val line: Line, val result: Explanation? = null, val error: String? = null) {
    val loading get() = result == null && error == null
}

/** La película abierta en el acompañante, con sus frases y cómo va la traducción. */
data class OpenMovie(
    val movie: Movie,
    val lines: List<Line>,
    /** Mensaje mientras se traduce; null cuando terminó */
    val translating: String?,
    val source: String,
)

/**
 * Ver Netflix (u otra app) con Lumen al lado: subtítulos importados, traducidos y sincronizados
 * con un reloj propio que pones a andar junto con la película.
 */
class CompanionViewModel(app: Application) : AndroidViewModel(app) {

    private val _movies = MutableStateFlow<List<Movie>>(emptyList())
    val movies = _movies.asStateFlow()

    private val _open = MutableStateFlow<OpenMovie?>(null)
    val open = _open.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing = _importing.asStateFlow()

    val clock = CompanionClock(SystemClock::elapsedRealtime)
    private val _playing = MutableStateFlow(false)
    val playing = _playing.asStateFlow()

    private val prefs = com.lumen.downloader.util.Prefs(app)

    /** Si ya están la clave y la cuenta de OpenSubtitles. */
    private val _connected = MutableStateFlow(hasOpenSubtitles())
    val connected = _connected.asStateFlow()

    private val _search = MutableStateFlow(SubtitleSearch())
    val search = _search.asStateFlow()
    private var searchJob: Job? = null

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private var translateJob: Job? = null

    private val _listen = MutableStateFlow<ListenState>(ListenState.Idle)
    val listen = _listen.asStateFlow()
    private var listenJob: Job? = null

    /** Para guardar aunque la pantalla ya se haya cerrado. */
    private val background = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    init {
        refresh()
    }

    private fun refresh() {
        viewModelScope.launch { _movies.value = Movies.list(getApplication()) }
    }

    /** Importa un .srt o .vtt elegido en el teléfono y lo abre. */
    fun import(uri: Uri) {
        viewModelScope.launch {
            _importing.value = true
            try {
                val context = getApplication<Application>()
                val (name, bytes) = withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Subtítulo.srt"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        // Un subtítulo pesa unos cientos de KB: algo mucho mayor no es un subtítulo
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(64 * 1024)
                        while (out.size() <= MAX_BYTES) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    } ?: ByteArray(0)
                    name to bytes
                }
                if (bytes.size > MAX_BYTES) {
                    _messages.emit("El archivo es demasiado grande para ser un subtítulo")
                    return@launch
                }
                val lines = withContext(Dispatchers.Default) { Srt.parse(Srt.decode(bytes)) }
                if (lines.isEmpty()) {
                    _messages.emit("No se encontraron subtítulos en «$name». Elige un archivo .srt o .vtt.")
                    return@launch
                }
                if (!Lyrics.looksEnglish(lines)) _messages.emit("Ojo: este subtítulo no parece estar en inglés")
                val movie = Movies.add(context, Movies.titleFrom(name), lines)
                refresh()
                openMovie(movie)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "import failed", e)
                _messages.emit("No se pudo leer el archivo")
            } finally {
                _importing.value = false
            }
        }
    }

    private fun hasOpenSubtitles() =
        prefs.openSubtitlesKey.isNotBlank() && prefs.openSubtitlesUser.isNotBlank() && prefs.openSubtitlesPassword.isNotBlank()

    fun openSubtitlesAccount() = Triple(prefs.openSubtitlesKey, prefs.openSubtitlesUser, prefs.openSubtitlesPassword)

    /** Guarda la clave y la cuenta y comprueba que sirvan iniciando sesión. */
    fun connectOpenSubtitles(key: String, user: String, password: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val error = try {
                val session = OpenSubtitles.login(key.trim(), user.trim(), password)
                prefs.openSubtitlesKey = key
                prefs.openSubtitlesUser = user
                prefs.openSubtitlesPassword = password
                prefs.openSubtitlesToken = session.token
                prefs.openSubtitlesHost = session.host
                _connected.value = true
                null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "OpenSubtitles login failed", e)
                e.message ?: "No se pudo conectar con OpenSubtitles"
            }
            onDone(error)
        }
    }

    fun disconnectOpenSubtitles() {
        prefs.openSubtitlesKey = ""
        prefs.openSubtitlesUser = ""
        prefs.openSubtitlesPassword = ""
        prefs.openSubtitlesToken = null
        prefs.openSubtitlesHost = ""
        _connected.value = false
        _search.value = SubtitleSearch()
    }

    fun searchSubtitles(query: String) {
        if (query.isBlank()) return
        searchJob?.cancel()
        _search.value = SubtitleSearch(query = query, loading = true)
        searchJob = viewModelScope.launch {
            _search.value = try {
                val results = OpenSubtitles.search(prefs.openSubtitlesKey, query)
                SubtitleSearch(query = query, results = results, empty = results.isEmpty())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "subtitle search failed", e)
                SubtitleSearch(query = query, error = e.message ?: "No se pudo buscar. Revisa tu conexión.")
            }
        }
    }

    /** Descarga el subtítulo elegido, lo guarda como película y la abre (y la traduce). */
    fun downloadSubtitle(result: SubtitleResult) {
        if (_search.value.downloading != null) return
        _search.update { it.copy(downloading = result.fileId) }
        viewModelScope.launch {
            try {
                val download = withSession { session -> OpenSubtitles.download(prefs.openSubtitlesKey, session, result.fileId) }
                val lines = withContext(Dispatchers.Default) { Srt.parse(Srt.decode(download.bytes)) }
                if (lines.isEmpty()) {
                    _messages.emit("Ese archivo no trae subtítulos legibles. Prueba con otro de la lista.")
                    return@launch
                }
                val episode = if (result.season != null && result.episode != null) " S%02dE%02d".format(result.season, result.episode) else ""
                val movie = Movies.add(
                    getApplication(), result.title.ifBlank { Movies.titleFrom(result.release) } + episode, lines,
                    imdbId = result.imdbId, release = result.release,
                )
                download.remaining?.let { _messages.emit("Descargado · te quedan $it descargas hoy en OpenSubtitles") }
                _search.value = SubtitleSearch()
                refresh()
                openMovie(movie)
                // El español hecho por personas, si lo hay, se agrega solo
                launch {
                    _open.first { it?.movie?.id == movie.id }
                    addSpanish(quiet = true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "subtitle download failed", e)
                _messages.emit(e.message ?: "No se pudo descargar el subtítulo")
            } finally {
                _search.update { it.copy(downloading = null) }
            }
        }
    }

    /** Usa la sesión guardada; si caducó, inicia sesión otra vez y reintenta una vez. */
    private suspend fun <T> withSession(block: suspend (OpenSubtitles.Session) -> T): T {
        suspend fun fresh() = OpenSubtitles.login(prefs.openSubtitlesKey, prefs.openSubtitlesUser, prefs.openSubtitlesPassword)
            .also {
                prefs.openSubtitlesToken = it.token
                prefs.openSubtitlesHost = it.host
            }
        val saved = prefs.openSubtitlesToken?.let { OpenSubtitles.Session(it, prefs.openSubtitlesHost) }
        return try {
            block(saved ?: fresh())
        } catch (e: OpenSubtitles.AuthException) {
            if (saved == null) throw e
            block(fresh())
        }
    }

    fun openMovie(movie: Movie) {
        translateJob?.cancel()
        clock.pause()
        clock.seekTo(movie.positionMs)
        _playing.value = false
        translateJob = viewModelScope.launch {
            val context = getApplication<Application>()
            val lesson = Lessons.load(context, Movies.lessonId(movie))
            if (lesson == null) {
                _messages.emit("No se encontró el subtítulo guardado")
                return@launch
            }
            human = movie.id to lesson.lines.map { it.human }
            _open.value = OpenMovie(movie, lesson.lines, null, lesson.source)
            relink()
            if (lesson.lines.any { it.translation == null }) translate(movie, lesson.lines)
        }
    }

    /** El español de OpenSubtitles de la película abierta, por frase (se mezcla en cada cambio). */
    private var human: Pair<String, List<String?>>? = null

    private fun List<Line>.withHuman(movieId: String): List<Line> {
        val h = human?.takeIf { it.first == movieId }?.second ?: return this
        return mapIndexed { i, l -> h.getOrNull(i)?.takeIf { l.human == null }?.let { l.copy(human = it) } ?: l }
    }

    /** Traduce lo que falte (DeepL si hay clave, si no el teléfono) y lo guarda. */
    private suspend fun translate(movie: Movie, start: List<Line>, forceEngine: String? = null) {
        val context = getApplication<Application>()
        val engine = forceEngine ?: if (prefs.deeplKey.isNotBlank()) "deepl" else "mlkit"
        val source = if (engine == "deepl") "Traducido con DeepL" else "Traducción del teléfono (ML Kit)"
        _open.update { it?.copy(translating = "Preparando el traductor…") }
        val (lines, finalSource) = Lessons.translate(
            context, Movies.lessonId(movie), start, source, engine,
            progress = { lines, status, src ->
                _open.update { if (it?.movie?.id == movie.id) it.copy(lines = lines.withHuman(movie.id), translating = status, source = src) else it }
            },
            onMessage = { _messages.emit(it) },
        )
        val done = lines.withHuman(movie.id)
        Lessons.save(context, Movies.lessonId(movie), Lesson(done, finalSource))
        _open.update { if (it?.movie?.id == movie.id) it.copy(lines = done, translating = null, source = finalSource) else it }
    }

    /** Si ya hay clave de DeepL (para ofrecer rehacer con DeepL lo traducido por el teléfono). */
    val canUseDeepl get() = prefs.deeplKey.isNotBlank()

    fun retranslateWithDeepl() {
        val open = _open.value ?: return
        if (prefs.deeplKey.isBlank()) {
            viewModelScope.launch { _messages.emit("Primero pega tu clave de DeepL en Ajustes de Lumen") }
            return
        }
        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            translate(open.movie, open.lines.map { it.copy(translation = null) }, forceEngine = "deepl")
        }
    }

    // ---------------------------------------------------------------- Explícame la frase (Claude)

    private val _explain = MutableStateFlow<ExplainState?>(null)
    val explain = _explain.asStateFlow()
    private var explainJob: Job? = null

    /**
     * Explica [line] palabra por palabra con Claude (solo cuando el usuario lo pide: gasta de su
     * saldo). La película se pausa para leer con calma. Lo ya explicado sale gratis del teléfono.
     */
    fun explain(line: Line) {
        val open = _open.value ?: return
        if (clock.playing) togglePlay()
        explainJob?.cancel()
        _explain.value = ExplainState(line)
        explainJob = viewModelScope.launch {
            val context = getApplication<Application>()
            val cached = Explainer.cached(context, line.text)
            if (cached != null) {
                _explain.value = ExplainState(line, cached)
                return@launch
            }
            val key = prefs.claudeKey
            if (key.isBlank()) {
                _explain.value = ExplainState(
                    line, error = "Para que Claude te explique frases, pega tu clave en Ajustes de Lumen → \"Claude (explicar frases)\".",
                )
                return@launch
            }
            val lines = open.lines
            _explain.value = try {
                ExplainState(
                    line,
                    Explainer.explain(
                        context, key, line.text,
                        before = lines.getOrNull(line.index - 1)?.text, after = lines.getOrNull(line.index + 1)?.text,
                        title = open.movie.title,
                    ),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Explainer.ExplainException) {
                ExplainState(line, error = e.message)
            } catch (e: Exception) {
                Log.w(TAG, "explain failed", e)
                ExplainState(line, error = "No se pudo explicar la frase. Intenta otra vez.")
            }
        }
    }

    fun closeExplain() {
        explainJob?.cancel()
        _explain.value = null
    }

    private var spanishJob: Job? = null
    private val _findingSpanish = MutableStateFlow(false)
    val findingSpanish = _findingSpanish.asStateFlow()

    /**
     * Busca el subtítulo en español (hecho por personas) del mismo título en OpenSubtitles, lo
     * empareja por tiempo con el inglés y lo guarda. Gasta una descarga del día.
     */
    fun addSpanish(quiet: Boolean = false) {
        val open = _open.value ?: return
        if (!connected.value || spanishJob?.isActive == true) return
        val movie = open.movie
        spanishJob = viewModelScope.launch {
            _findingSpanish.value = true
            try {
                val results = OpenSubtitles.searchSpanish(prefs.openSubtitlesKey, movie.imdbId, movie.title, movie.release)
                if (results.isEmpty()) {
                    if (!quiet) _messages.emit("OpenSubtitles no tiene esta película en español hecha por personas")
                    return@launch
                }
                // Si el primero no coincide en tiempos se prueba uno más (cada uno gasta una descarga)
                for (result in results.take(2)) {
                    val download = withSession { session -> OpenSubtitles.download(prefs.openSubtitlesKey, session, result.fileId) }
                    val spanish = withContext(Dispatchers.Default) { Srt.parse(Srt.decode(download.bytes)) }
                    val english = _open.value?.takeIf { it.movie.id == movie.id }?.lines ?: return@launch
                    val aligned = withContext(Dispatchers.Default) { Bilingual.align(english, spanish) }
                    if (aligned.isEmpty()) continue
                    human = movie.id to aligned
                    _open.update { if (it?.movie?.id == movie.id) it.copy(lines = it.lines.withHuman(movie.id)) else it }
                    _open.value?.takeIf { it.movie.id == movie.id }?.let { o ->
                        Lessons.save(getApplication(), Movies.lessonId(movie), Lesson(o.lines, o.source))
                    }
                    val count = aligned.count { it != null }
                    _messages.emit("Español de OpenSubtitles agregado ($count frases)" + (download.remaining?.let { " · te quedan $it descargas hoy" } ?: ""))
                    return@launch
                }
                if (!quiet) _messages.emit("El español que hay en OpenSubtitles no coincide con esta versión de la película")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "spanish failed", e)
                if (!quiet) _messages.emit(e.message ?: "No se pudo bajar el español")
            } finally {
                _findingSpanish.value = false
            }
        }
    }

    fun close() {
        closeExplain()
        BubbleService.stop(getApplication())
        link.stop()
        cancelListen()
        // El permiso de audio interno se conserva: Android lo pide otra vez en cada inicio
        saveProgress()
        // Lo ya traducido se guarda aunque falte el resto: la próxima vez sigue desde ahí
        _open.value?.takeIf { it.translating != null }?.let { partial ->
            background.launch {
                Lessons.save(getApplication(), Movies.lessonId(partial.movie), Lesson(partial.lines, partial.source))
            }
        }
        translateJob?.cancel()
        clock.pause()
        _playing.value = false
        _open.value = null
        refresh()
    }

    fun delete(movie: Movie) {
        viewModelScope.launch {
            Movies.delete(getApplication(), movie)
            refresh()
        }
    }

    fun togglePlay() {
        if (clock.playing) clock.pause() else clock.play()
        _playing.value = clock.playing
        // Enlazado: la película en Prime/Netflix también se pausa o sigue
        if (clock.playing) link.play() else link.pause()
        if (!clock.playing) saveProgress()
    }

    /** Enlace con el play/pausa de la app donde ves la película. */
    private val link = PlayerLink(app) { playing, position, lag ->
        if (_open.value == null) return@PlayerLink
        when {
            position != null -> {
                // La app dice en qué minuto va: Lumen queda exacto
                clock.seekTo(position + if (playing) lag else 0)
                if (playing) clock.play() else clock.pause()
            }
            playing && !clock.playing -> {
                clock.play()
                clock.seekTo(clock.positionMs + lag)
            }
            !playing && clock.playing -> {
                clock.pause()
                clock.seekTo(clock.positionMs - lag)
            }
        }
        if (_playing.value != clock.playing) {
            _playing.value = clock.playing
            if (!clock.playing) saveProgress()
        }
    }
    /** Si Lumen está siguiendo el play/pausa de Prime o Netflix. */
    val linked = link.linked

    /** Vuelve a buscar la app de la película (al abrirla, al cambiar de app o al volver de Ajustes). */
    fun relink() {
        val movie = _open.value?.movie ?: return link.stop()
        link.start(WatchApp.of(movie.app).pkg)
    }

    fun seekTo(ms: Long) = clock.seekTo(ms)

    fun nudge(deltaMs: Long) = clock.nudge(deltaMs)

    /** "Esta frase se dijo justo ahora": el reloj salta a su inicio y sigue andando. */
    fun syncTo(line: Line) {
        clock.seekTo(line.startMs)
        if (!clock.playing) {
            clock.play()
            _playing.value = true
        }
    }

    /** Escucha la película por el micrófono y pone el reloj donde va. */
    fun listenAndSync() {
        if (listenJob?.isActive == true) return
        if (!SpeechSync.isModelReady(getApplication())) {
            _listen.value = ListenState.NeedsModel
            return
        }
        listenJob = viewModelScope.launch { runListen() }
    }

    /** El usuario dio permiso de audio interno: se activa y se escucha en cuanto esté listo. */
    fun listenWithInternalAudio(resultCode: Int, data: android.content.Intent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return listenAndSync()
        AudioCaptureService.start(getApplication(), resultCode, data)
        viewModelScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(3_000) { AudioCaptureService.projection.first { it != null } }
            listenAndSync()
        }
    }

    /** El usuario aceptó descargar el reconocedor: se descarga y se escucha enseguida. */
    fun downloadModelAndListen() {
        listenJob?.cancel()
        listenJob = viewModelScope.launch {
            _listen.value = ListenState.Downloading(0f)
            try {
                SpeechSync.downloadModel(getApplication()) { p -> _listen.value = ListenState.Downloading(p) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _listen.value = ListenState.Idle
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "model download failed", e)
                _listen.value = ListenState.Idle
                _messages.emit("No se pudo descargar el reconocedor de voz. Revisa tu conexión.")
                return@launch
            }
            runListen()
        }
    }

    fun cancelListen() {
        listenJob?.cancel()
        _listen.value = ListenState.Idle
    }

    private suspend fun runListen(useInternal: Boolean = true) {
        val lines = _open.value?.lines ?: return
        _listen.value = ListenState.Listening(0f, 0)
        var match: SyncMatch? = null
        val projection = if (useInternal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) AudioCaptureService.projection.value else null
        var retryWithMic = false
        if (projection != null) AudioCaptureService.markUsed()
        try {
            val heard = SpeechSync.listen(
                getApplication(), maxMs = LISTEN_MAX_MS,
                projection = projection,
                vocabulary = vocabulary(lines),
                onLevel = { level -> _listen.update { if (it is ListenState.Listening) it.copy(level = level) else it } },
                onHeard = { h ->
                    _listen.update { if (it is ListenState.Listening) it.copy(words = h.words.size) else it }
                    match = AutoSync.find(h.words, lines)
                    match != null
                },
            )
            val m = match
            if (m == null && projection != null && heard.peak < SILENCE) {
                // Llegó silencio total: la app que suena no deja que la graben
                val app = WatchApp.of(_open.value?.movie?.app ?: "")
                prefs.internalAudioBlockedApps = prefs.internalAudioBlockedApps + app.pkg
                stopInternalAudio()
                _messages.emit("${app.label} protege su audio y no deja que otra app lo oiga. Escuchando con el micrófono…")
                retryWithMic = true
            } else if (m == null) {
                _messages.emit(
                    if (heard.words.isEmpty()) "No escuché diálogo. ${if (projection == null) "Sube el volumen (sin audífonos) y prueba" else "Prueba"} en una parte donde hablen."
                    else "Escuché ${heard.words.size} palabras, pero no las encontré en este subtítulo. Prueba en otra parte con diálogo, o revisa que sea el subtítulo correcto."
                )
            } else {
                // Lo que pasó desde que empezó la grabación también cuenta
                clock.seekTo(m.offsetMs + (SystemClock.elapsedRealtime() - heard.startElapsedMs))
                if (!clock.playing) clock.play()
                _playing.value = true
                saveProgress()
                _messages.emit("Sincronizado con la película ✓")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "listen failed", e)
            _messages.emit(e.message ?: "No se pudo escuchar")
        } finally {
            _listen.value = ListenState.Idle
            if (projection != null) AudioCaptureService.markUsed()
        }
        if (retryWithMic) runListen(useInternal = false)
    }

    /** Si ya se vio que la app de la película no deja oír su audio (no se vuelve a pedir el permiso). */
    fun internalBlocked(app: WatchApp) = app.pkg in prefs.internalAudioBlockedApps

    /** Con qué app ves esta película (se recuerda para la próxima). */
    fun setApp(app: WatchApp) {
        val movie = _open.value?.movie ?: return
        if (movie.app == app.id) return
        _open.update { it?.copy(movie = it.movie.copy(app = app.id)) }
        _movies.update { list -> list.map { if (it.id == movie.id) it.copy(app = app.id) else it } }
        background.launch { Movies.setApp(getApplication(), movie.id, app) }
        link.stop()
        relink()
    }

    private var vocabularyCache: Pair<List<Line>, List<String>>? = null
    private fun vocabulary(lines: List<Line>): List<String> =
        vocabularyCache?.takeIf { it.first === lines }?.second
            ?: SpeechSync.vocabulary(lines).also { vocabularyCache = lines to it }

    fun stopInternalAudio() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) AudioCaptureService.stop(getApplication())
    }

    fun saveProgress() {
        val movie = _open.value?.movie ?: return
        val pos = clock.positionMs
        // Fuera de viewModelScope: también se guarda al cerrar la pantalla
        background.launch { Movies.savePosition(getApplication(), movie.id, pos) }
    }

    override fun onCleared() {
        BubbleService.stop(getApplication())
        if (BubbleService.host.value === this) BubbleService.host.value = null
        link.stop()
        // Se salió de "Ver con Netflix o Prime": ya no hace falta el audio interno
        stopInternalAudio()
        saveProgress()
    }

    private companion object {
        const val TAG = "LumenCompanion"
        const val MAX_BYTES = 5 * 1024 * 1024
        /** Lo más que se escucha: casi siempre basta con unos segundos de diálogo */
        const val LISTEN_MAX_MS = 25_000L
        /** Volumen máximo por debajo del cual se considera que no llegó nada */
        const val SILENCE = 0.003f
    }
}
