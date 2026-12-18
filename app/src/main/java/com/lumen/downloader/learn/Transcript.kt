package com.lumen.downloader.learn

import android.content.Context
import android.util.Log
import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.engine.SubtitleTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Una palabra con el momento en que se dice (ms desde el inicio del video). */
data class Word(val text: String, val startMs: Long)

/** Una frase de la transcripción, con su traducción cuando ya está lista. */
data class Line(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<Word>,
    val translation: String? = null,
    /** El español hecho por personas (subtítulo en español de OpenSubtitles), si lo hay */
    val human: String? = null,
)

/**
 * Lee la transcripción en inglés de un video de YouTube (formato json3, que trae el tiempo de
 * cada palabra en los subtítulos automáticos) y la ordena en frases.
 */
object Transcripts {
    private const val TAG = "LumenLearn"

    /**
     * Frases completas se traducen mucho mejor que pedazos: se corta por puntuación y solo si una
     * frase pasa de este largo se parte (en una coma, si la hay).
     */
    private const val MAX_WORDS = 30

    /** Un silencio así de largo también termina la frase. */
    private const val PAUSE_MS = 2_000L

    private fun endsSentence(text: String) =
        text.trimEnd('"', '\'', ')', '”', '’').lastOrNull()?.let { it in ".?!…" } ?: false

    /** Se puede aprender inglés con esto: tiene subtítulos en inglés, o es una canción (se busca su letra). */
    fun canLearn(info: MediaInfo): Boolean = englishTrack(info) != null || info.isMusic

    fun englishTrack(info: MediaInfo): SubtitleTrack? =
        info.subtitles.filter { it.lang.startsWith("en") }.minByOrNull { if (it.auto) 1 else 0 }

    /** Subtítulos en español subidos por el autor (mejores que la traducción automática). */
    fun spanishTrack(info: MediaInfo): SubtitleTrack? =
        info.subtitles.firstOrNull { it.lang.startsWith("es") && !it.auto }

    suspend fun english(context: Context, info: MediaInfo): List<Line>? {
        val track = englishTrack(info) ?: return null
        val json = fetch(context, info, track) ?: return null
        return if (track.auto) sentencesFromWords(json) else mergeIntoSentences(linesFromEvents(json))
    }

    /** Frases en español del autor, para emparejar por tiempo con las inglesas. */
    suspend fun spanish(context: Context, info: MediaInfo): List<Line>? {
        val track = spanishTrack(info) ?: return null
        return fetch(context, info, track)?.let(::linesFromEvents)
    }

    /** A cada frase inglesa le toca el texto español que suena durante ella. */
    fun align(english: List<Line>, spanish: List<Line>): List<Line> = english.map { line ->
        val text = spanish.filter { s ->
            val mid = (s.startMs + s.endMs) / 2
            mid >= line.startMs && mid < line.endMs
        }.joinToString(" ") { it.text }
        if (text.isBlank()) line else line.copy(translation = text)
    }

    // ---------------------------------------------------------------- Descarga

    private suspend fun fetch(context: Context, info: MediaInfo, track: SubtitleTrack): JSONObject? =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "learn").apply { mkdirs() }
            val name = "${info.id.ifBlank { info.url.hashCode().toString() }}_${track.lang}_${if (track.auto) "a" else "m"}.json3"
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
            val file = File(dir, name)
            // En caché: YouTube limita cuántas transcripciones se piden seguidas
            if (file.length() > 0) return@withContext runCatching { JSONObject(file.readText()) }.getOrNull()
            try {
                val connection = (URL(json3Url(track.url)).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                try {
                    if (connection.responseCode != 200) {
                        Log.w(TAG, "transcript HTTP ${connection.responseCode}")
                        return@withContext null
                    }
                    val text = connection.inputStream.bufferedReader().readText()
                    val json = JSONObject(text)
                    file.writeText(text)
                    json
                } finally {
                    connection.disconnect()
                }
            } catch (e: IOException) {
                Log.w(TAG, "transcript download failed", e)
                null
            } catch (e: org.json.JSONException) {
                Log.w(TAG, "transcript is not json3", e)
                null
            }
        }

    /** La misma URL de subtítulos, pidiendo el formato json3. */
    private fun json3Url(url: String): String =
        if (Regex("[?&]fmt=").containsMatchIn(url)) url.replace(Regex("([?&])fmt=[^&]*"), "$1fmt=json3")
        else "$url&fmt=json3"

    // ---------------------------------------------------------------- Interpretación

    /**
     * Subtítulos del autor: cada evento ya es una línea. No traen el tiempo de cada palabra, así
     * que se reparte la duración según el largo de cada una (suficiente para seguir la lectura).
     */
    private fun linesFromEvents(json: JSONObject): List<Line> {
        val events = json.optJSONArray("events") ?: return emptyList()
        val lines = mutableListOf<Line>()
        for (i in 0 until events.length()) {
            val e = events.optJSONObject(i) ?: continue
            val segs = e.optJSONArray("segs") ?: continue
            val text = (0 until segs.length()).joinToString("") { segs.optJSONObject(it)?.optString("utf8").orEmpty() }
                .replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
            if (text.isEmpty()) continue
            val start = e.optLong("tStartMs")
            val end = start + e.optLong("dDurationMs").coerceAtLeast(300)
            val tokens = text.split(' ')
            val totalChars = tokens.sumOf { it.length + 1 }.coerceAtLeast(1)
            var acc = 0
            val words = tokens.map { t ->
                val w = Word(t, start + (end - start) * acc / totalChars)
                acc += t.length + 1
                w
            }
            lines += Line(lines.size, start, end, text, words)
        }
        return lines
    }

    /**
     * Los subtítulos del autor suelen partir una frase en varias líneas ("I've got some" /
     * "questions for you."). Se unen las que siguen la misma frase, para leerla y traducirla entera.
     */
    private fun mergeIntoSentences(raw: List<Line>): List<Line> {
        val merged = mutableListOf<Line>()
        var acc: Line? = null
        for (line in raw) {
            val a = acc
            acc = if (a != null && !endsSentence(a.text) && line.startMs - a.endMs < 1_200 && a.words.size + line.words.size <= MAX_WORDS) {
                a.copy(endMs = line.endMs, text = a.text + " " + line.text, words = a.words + line.words)
            } else {
                a?.let(merged::add)
                line
            }
        }
        acc?.let(merged::add)
        return merged.mapIndexed { i, l -> l.copy(index = i) }
    }

    /**
     * Subtítulos automáticos: vienen palabra por palabra en ventanas que se superponen. Se juntan
     * todas las palabras y se arman frases por puntuación, pausas largas o largo máximo.
     */
    private fun sentencesFromWords(json: JSONObject): List<Line> {
        val events = json.optJSONArray("events") ?: return emptyList()
        val words = mutableListOf<Pair<Word, Long>>() // palabra y fin aproximado del evento
        for (i in 0 until events.length()) {
            val e = events.optJSONObject(i) ?: continue
            if (e.optInt("aAppend") == 1) continue
            val segs = e.optJSONArray("segs") ?: continue
            val start = e.optLong("tStartMs")
            val end = start + e.optLong("dDurationMs")
            for (s in 0 until segs.length()) {
                val seg = segs.optJSONObject(s) ?: continue
                val text = seg.optString("utf8").replace('\n', ' ').trim()
                // Sin "[Music]", "[Applause]"…: no son palabras y confunden al traductor
                if (text.isEmpty() || (text.startsWith("[") && text.endsWith("]"))) continue
                words += Word(text, start + seg.optLong("tOffsetMs")) to end
            }
        }
        words.sortBy { it.first.startMs }

        val lines = mutableListOf<Line>()
        var current = mutableListOf<Word>()
        fun close(endMs: Long) {
            if (current.isEmpty()) return
            val text = current.joinToString(" ") { it.text }
            lines += Line(lines.size, current.first().startMs, endMs.coerceAtLeast(current.last().startMs + 300), text, current)
            current = mutableListOf()
        }
        words.forEachIndexed { i, (word, eventEnd) ->
            current += word
            val next = words.getOrNull(i + 1)?.first
            val sentenceEnd = endsSentence(word.text)
            val pause = next != null && next.startMs - word.startMs > PAUSE_MS
            if (next != null && !sentenceEnd && !pause && current.size >= MAX_WORDS) {
                // Muy larga y sin punto: se parte en la última coma (o aquí, si no hay ninguna)
                val comma = current.indexOfLast { it.text.endsWith(',') }.takeIf { it in 6 until current.lastIndex }
                if (comma != null) {
                    val rest = current.subList(comma + 1, current.size).toList()
                    current = current.subList(0, comma + 1).toMutableList()
                    close(rest.first().startMs)
                    current = rest.toMutableList()
                } else {
                    close(next.startMs)
                }
                return@forEachIndexed
            }
            if (next == null || sentenceEnd || pause) {
                // La frase dura hasta que empieza la siguiente palabra (sin pasarse de una pausa larga)
                val end = when {
                    next == null -> eventEnd
                    pause -> minOf(word.startMs + 1_000, next.startMs)
                    else -> next.startMs
                }
                close(end)
            }
        }
        return lines
    }
}
