package com.lumen.downloader.ui.learn

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.learn.DeepL
import com.lumen.downloader.learn.Lessons
import com.lumen.downloader.learn.EnEsTranslator
import com.lumen.downloader.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import com.lumen.downloader.learn.Line
import com.lumen.downloader.learn.Transcripts
import com.lumen.downloader.library.Library
import com.lumen.downloader.learn.Clips
import com.lumen.downloader.learn.Review
import com.lumen.downloader.library.SavedWord
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface LearnState {
    data class Loading(val message: String) : LearnState
    data class Ready(
        val lines: List<Line>,
        /** Mensaje mientras se traduce o se descarga el traductor; null cuando terminó */
        val translating: String? = null,
        /** De dónde sale el español */
        val source: String,
        /** Algo que conviene saber de la transcripción (por ejemplo, que tiene huecos) */
        val notice: String? = null,
    ) : LearnState
    data class Failed(val message: String) : LearnState
}

/** Transcripción bilingüe de la vista previa abierta y tus palabras guardadas. */
class LearnViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow<Pair<String, LearnState>?>(null)
    val state = _state.asStateFlow()
    private var job: Job? = null

    val words: StateFlow<List<SavedWord>> = Library.observeWords()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    /** Prepara la transcripción del video [key] (una vez; se conserva mientras siga abierto). */
    fun open(key: String, info: MediaInfo) {
        val current = _state.value
        if (current?.first == key && current.second !is LearnState.Failed) return
        job?.cancel()
        _state.value = key to LearnState.Loading("Preparando la transcripción…")
        job = viewModelScope.launch {
            try {
                val lesson = Lessons.build(
                    getApplication(), info,
                    progress = { lines, status, source -> set(key, LearnState.Ready(lines, status, source, Lessons.notice(info))) },
                    onMessage = { _messages.emit(it) },
                )
                set(key, LearnState.Ready(lesson.lines, null, lesson.source, lesson.notice))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                set(key, LearnState.Failed(e.message ?: "No se pudo preparar la transcripción"))
            }
        }
    }

    /** Lección guardada con una descarga: funciona sin internet. */
    fun openOffline(key: String, mediaId: String) {
        val current = _state.value
        if (current?.first == key && current.second is LearnState.Ready) return
        job?.cancel()
        _state.value = key to LearnState.Loading("Abriendo la lección…")
        job = viewModelScope.launch {
            val lesson = Lessons.load(getApplication(), mediaId)
            set(
                key,
                if (lesson == null) LearnState.Failed("No hay transcripción guardada para este archivo.")
                else LearnState.Ready(lesson.lines, null, lesson.source, lesson.notice),
            )
        }
    }

    fun retry(key: String, info: MediaInfo) {
        _state.update { if (it?.first == key) null else it }
        open(key, info)
    }

    private fun set(key: String, state: LearnState) {
        _state.update { if (it == null || it.first == key) key to state else it }
    }

    /**
     * Traducción de la palabra que tocaste. Con DeepL se le da la frase como contexto, así
     * elige el sentido que tiene AHÍ ("bank" del río o del dinero).
     */
    suspend fun translateWord(word: String, sentence: String): String? {
        val deeplKey = Prefs(getApplication()).deeplKey
        if (deeplKey.isNotBlank()) {
            try {
                return DeepL.translate(deeplKey, listOf(word), context = sentence).firstOrNull()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("LumenLearn", "DeepL word failed", e)
            }
        }
        return try {
            EnEsTranslator.ensureModel()
            EnEsTranslator.translate(word)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** Traducción literal de una palabra, sin contexto (para comparar con una expresión). */
    suspend fun translateLiteral(word: String): String? = try {
        EnEsTranslator.ensureModel()
        EnEsTranslator.translate(word)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * Guarda la palabra y, si se sabe de dónde ([clip]), recorta aparte el pedazo del video donde
     * sale (de [startMs] a [endMs]) para su tarjeta de repaso.
     */
    fun saveWord(word: SavedWord, clip: Clips.Source? = null, startMs: Long = 0, endMs: Long = 0) {
        viewModelScope.launch {
            runCatching { Library.saveWord(word) }
                .onSuccess { id ->
                    if (clip != null && endMs > startMs) Clips.cut(getApplication(), id, clip, startMs, endMs)
                    _messages.emit("«${word.word}» guardada en Mis palabras")
                }
                .onFailure { _messages.emit("No se pudo guardar la palabra") }
        }
    }

    fun deleteWord(id: Long) {
        viewModelScope.launch {
            runCatching { Library.deleteWord(id) }
            Clips.delete(getApplication(), id)
        }
    }

    /** Respuesta en el repaso: programa cuándo vuelve la palabra. */
    fun grade(word: SavedWord, knew: Boolean) {
        val (box, dueAt) = Review.next(word, knew)
        viewModelScope.launch { runCatching { Library.scheduleWord(word.id, box, dueAt) } }
    }
}
