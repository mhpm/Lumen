package com.lumen.downloader.learn

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Película o episodio cuyo subtítulo en inglés importaste para verlo con Netflix (u otra app) al lado.
 * [positionMs] es dónde ibas, para seguir otro día.
 */
data class Movie(
    val id: String,
    val title: String,
    val lineCount: Int,
    val addedAt: Long,
    val positionMs: Long = 0,
    /** Con qué app la ves (ver [WatchApp]) */
    val app: String = WatchApp.NETFLIX.id,
    /** De OpenSubtitles: para buscar el mismo título en español */
    val imdbId: Long? = null,
    val release: String? = null,
)

/** Apps donde ves la película, para abrirlas al lado de Lumen. */
enum class WatchApp(val id: String, val label: String, val pkg: String) {
    NETFLIX("netflix", "Netflix", "com.netflix.mediaclient"),
    PRIME("prime", "Prime Video", "com.amazon.avod.thirdpartyclient");

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: NETFLIX
    }
}

/** Subtítulos importados: la lista y cada lección (frases + traducción) guardadas en el teléfono. */
object Movies {
    private fun index(context: Context) = File(context.filesDir, "movies/index.json")

    /** Las frases se guardan como cualquier lección, con este identificador. */
    fun lessonId(movie: Movie) = "movie_${movie.id}"

    /** "The.Office.S02E01.720p.WEB.srt" → "The Office S02E01". */
    fun titleFrom(fileName: String): String {
        val base = fileName.substringBeforeLast('.').replace(Regex("[._]+"), " ")
        val cut = Regex("""\b(19|20)\d{2}\b|\b(480|720|1080|2160)p\b|\b(web|webrip|bluray|brrip|hdtv|x26[45])\b""", RegexOption.IGNORE_CASE)
            .find(base)?.range?.first
        val episode = Regex("""\bS\d{1,2}E\d{1,2}\b""", RegexOption.IGNORE_CASE).find(base)
        val title = when {
            episode != null -> base.substring(0, episode.range.last + 1)
            cut != null && cut > 0 -> base.substring(0, cut)
            else -> base
        }
        return title.replace(Regex("\\s+"), " ").trim().ifEmpty { "Subtítulo" }
    }

    suspend fun list(context: Context): List<Movie> = withContext(Dispatchers.IO) {
        runCatching {
            val arr = JSONArray(index(context).readText())
            List(arr.length()) { i ->
                arr.getJSONObject(i).run {
                    Movie(getString("id"), getString("title"), optInt("lines"), optLong("added"), optLong("pos"), optString("app", WatchApp.NETFLIX.id),
                        optLong("imdb").takeIf { it > 0 }, optString("release").takeIf { it.isNotBlank() })
                }
            }
        }.getOrDefault(emptyList()).sortedByDescending { it.addedAt }
    }

    private suspend fun write(context: Context, movies: List<Movie>) = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        movies.forEach { m ->
            arr.put(JSONObject().put("id", m.id).put("title", m.title).put("lines", m.lineCount).put("added", m.addedAt).put("pos", m.positionMs).put("app", m.app)
                .put("imdb", m.imdbId ?: 0).put("release", m.release ?: ""))
        }
        val target = index(context).apply { parentFile?.mkdirs() }
        val tmp = File(target.path + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    /** Guarda un subtítulo nuevo (aún sin traducir). */
    suspend fun add(context: Context, title: String, lines: List<Line>, imdbId: Long? = null, release: String? = null): Movie {
        val movie = Movie(
            System.currentTimeMillis().toString(36), title, lines.size, System.currentTimeMillis(),
            imdbId = imdbId, release = release,
        )
        Lessons.save(context, lessonId(movie), Lesson(lines, "Sin traducir todavía"))
        write(context, list(context) + movie)
        return movie
    }

    suspend fun savePosition(context: Context, id: String, positionMs: Long) {
        write(context, list(context).map { if (it.id == id) it.copy(positionMs = positionMs) else it })
    }

    suspend fun setApp(context: Context, id: String, app: WatchApp) {
        write(context, list(context).map { if (it.id == id) it.copy(app = app.id) else it })
    }

    suspend fun delete(context: Context, movie: Movie) {
        write(context, list(context).filterNot { it.id == movie.id })
        Lessons.delete(context, lessonId(movie))
    }
}

/**
 * Reloj de la película que corre por su cuenta, a la par de Netflix: Lumen no puede leer el
 * tiempo de otra app, así que lo pones a andar cuando empieza y lo ajustas si se desfasa.
 * [now] da milisegundos de un reloj que no salta (SystemClock.elapsedRealtime en el teléfono).
 */
class CompanionClock(private val now: () -> Long, startMs: Long = 0) {
    private var anchorPos = startMs
    private var anchorAt = now()
    var playing = false
        private set

    val positionMs: Long get() = if (playing) anchorPos + (now() - anchorAt) else anchorPos

    fun play() {
        if (playing) return
        anchorAt = now()
        playing = true
    }

    fun pause() {
        if (!playing) return
        anchorPos = positionMs
        playing = false
    }

    fun seekTo(ms: Long) {
        anchorPos = ms.coerceAtLeast(0)
        anchorAt = now()
    }

    /** Adelanta (+) o atrasa (−) los subtítulos. */
    fun nudge(deltaMs: Long) = seekTo(positionMs + deltaMs)
}
