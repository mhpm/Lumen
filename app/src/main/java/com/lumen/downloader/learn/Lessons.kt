package com.lumen.downloader.learn

import android.content.Context
import android.util.Log
import com.lumen.downloader.engine.Engine
import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Una lección: la transcripción en frases con su traducción, y de dónde sale el español.
 * [notice] avisa de algo que el usuario debe saber de la transcripción (por ejemplo, que tiene huecos).
 */
data class Lesson(val lines: List<Line>, val source: String, val notice: String? = null)

/**
 * Arma lecciones (transcripción en inglés + español) y las guarda junto a lo descargado para
 * poder aprender sin internet.
 */
object Lessons {
    private const val TAG = "LumenLearn"

    /**
     * Aviso para los videos cuya pista "original" es un señuelo casi mudo (ver Engine.decoyAudio):
     * YouTube transcribió esa pista, así que la transcripción solo tiene fragmentos.
     */
    fun notice(info: MediaInfo): String? = if (info.audioLanguage == null) null else
        "Este video esconde su audio real en otra pista. YouTube solo transcribió fragmentos, " +
            "por eso faltan frases entre una y otra."

    /** Frases por petición a DeepL. */
    private const val DEEPL_BATCH = 25

    /** Una canción sin subtítulos cuya letra sincronizada no está en LRCLIB. */
    class NoLyricsException : Exception(
        "No se encontró la letra sincronizada de esta canción. Si es muy nueva o poco conocida, puede que aún no esté."
    )

    /** Sin transcripción en inglés no hay lección. */
    class NoTranscriptException : Exception(
        "No se pudo cargar la transcripción. YouTube a veces limita las peticiones: prueba en un momento."
    )

    /**
     * Arma la lección de [info]. [progress] recibe las frases a medida que se traducen y un
     * mensaje de avance (null al terminar); [onMessage], avisos para el usuario.
     */
    suspend fun build(
        context: Context,
        info: MediaInfo,
        progress: suspend (lines: List<Line>, status: String?, source: String) -> Unit = { _, _, _ -> },
        onMessage: suspend (String) -> Unit = {},
    ): Lesson = try {
        buildFrom(context, info, progress, onMessage)
    } catch (e: NoTranscriptException) {
        // Los subtítulos del camino rápido (YouTube directo) pueden no servir: con el análisis
        // completo de yt-dlp se intenta otra vez
        if (!info.direct) throw e
        Log.i(TAG, "transcript from direct info failed, retrying with yt-dlp")
        buildFrom(context, Engine.fetchInfoFull(info.url), progress, onMessage)
    }

    private suspend fun buildFrom(
        context: Context,
        info: MediaInfo,
        progress: suspend (lines: List<Line>, status: String?, source: String) -> Unit,
        onMessage: suspend (String) -> Unit,
    ): Lesson {
        var english = try {
            Transcripts.english(context, info)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "transcript failed", e)
            null
        }
        // Canciones: casi nunca traen subtítulos, se usa la letra sincronizada
        var fromLyrics = false
        if (english.isNullOrEmpty() && info.isMusic) {
            val lyrics = Lyrics.synced(context, info) ?: throw NoLyricsException()
            if (!Lyrics.looksEnglish(lyrics)) throw Lyrics.NotEnglishException()
            english = lyrics
            fromLyrics = true
        }
        if (english.isNullOrEmpty()) throw NoTranscriptException()

        // 1) Español del autor, si lo hay (el mejor: lo escribió una persona)
        val spanish = if (fromLyrics) null else runCatching { Transcripts.spanish(context, info) }.getOrNull()
        var lines = if (spanish.isNullOrEmpty()) english else Transcripts.align(english, spanish)
        val deeplKey = Prefs(context).deeplKey
        val engine = if (deeplKey.isNotBlank()) "deepl" else "mlkit"
        var source = when {
            !spanish.isNullOrEmpty() -> "Subtítulos en español del autor"
            engine == "deepl" -> "Traducido con DeepL"
            else -> "Traducción del teléfono (ML Kit)"
        }
        if (fromLyrics) source = "Letra de LRCLIB · $source"

        val (translated, finalSource) = translate(
            context, info.id.ifBlank { info.url.hashCode().toString() }, lines, source, engine, progress, onMessage,
        )
        return Lesson(translated, finalSource, notice(info))
    }

    /**
     * Traduce al español las frases que aún no lo tienen: primero la caché, luego DeepL (si hay
     * clave, [engine] = "deepl") y lo que falte con el traductor del teléfono. [cacheId] identifica
     * de qué video o película son, para no volver a traducir lo mismo. Devuelve las frases y de
     * dónde salió el español.
     */
    suspend fun translate(
        context: Context,
        cacheId: String,
        initial: List<Line>,
        initialSource: String,
        engine: String = if (Prefs(context).deeplKey.isNotBlank()) "deepl" else "mlkit",
        progress: suspend (lines: List<Line>, status: String?, source: String) -> Unit = { _, _, _ -> },
        onMessage: suspend (String) -> Unit = {},
    ): Pair<List<Line>, String> {
        var lines = initial
        var source = initialSource
        val deeplKey = Prefs(context).deeplKey
        // 2) Lo ya traducido antes sale de la caché: instantáneo y sin gastar la cuota de DeepL
        val cache = withContext(Dispatchers.IO) { TranslationCache(File(context.cacheDir, "learn"), cacheId, engine) }
        lines = lines.map { l -> if (l.translation == null) cache[l.text]?.let { l.copy(translation = it) } ?: l else l }
        val missing = lines.count { it.translation == null }
        if (missing == 0) return lines to source
        progress(lines, "Preparando el traductor…", source)

        var done = 0
        suspend fun apply(translated: Map<Int, String>) {
            lines = lines.map { l -> translated[l.index]?.let { l.copy(translation = it) } ?: l }
            lines.forEach { l -> if (l.index in translated) cache[l.text] = translated.getValue(l.index) }
            done += translated.size
            progress(lines, "Traduciendo… $done de $missing", source)
        }

        // 3a) DeepL, con las frases de alrededor como contexto
        if (engine == "deepl") {
            try {
                lines.filter { it.translation == null }.chunked(DEEPL_BATCH).forEach { batch ->
                    val first = batch.first().index
                    val last = batch.last().index
                    val around = (lines.subList((first - 3).coerceAtLeast(0), first) +
                        lines.subList((last + 1).coerceAtMost(lines.size), (last + 4).coerceAtMost(lines.size)))
                        .joinToString(" ") { it.text }
                    val out = DeepL.translate(deeplKey, batch.map { it.text }, around)
                    apply(batch.zip(out).associate { (l, t) -> l.index to t })
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "DeepL failed", e)
                onMessage("${e.message ?: "DeepL no respondió"}. Se usa el traductor del teléfono.")
                source = "Traducción del teléfono (ML Kit)"
            }
        }

        // 3b) Lo que falte, con el traductor del teléfono
        if (lines.any { it.translation == null }) {
            try {
                if (!EnEsTranslator.isModelReady()) {
                    progress(lines, "Descargando el traductor (una sola vez, unos 30 MB)…", source)
                }
                EnEsTranslator.ensureModel()
                lines.filter { it.translation == null }.chunked(8).forEach { batch ->
                    val translated = batch.mapNotNull { l ->
                        runCatching { EnEsTranslator.translate(l.text) }.getOrNull()?.let { l.index to it }
                    }
                    apply(translated.toMap())
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "translation failed", e)
                source = "No se pudo traducir: revisa tu conexión para descargar el traductor"
            }
        }
        withContext(Dispatchers.IO) { cache.save() }
        return lines to source
    }

    // ---------------------------------------------------------------- Guardadas (sin internet)

    private fun file(context: Context, mediaId: String) =
        File(context.filesDir, "lessons/${mediaId.replace(Regex("[^A-Za-z0-9._-]"), "_")}.json")

    suspend fun exists(context: Context, mediaId: String): Boolean =
        withContext(Dispatchers.IO) { file(context, mediaId).length() > 0 }

    suspend fun save(context: Context, mediaId: String, lesson: Lesson) = withContext(Dispatchers.IO) {
        val json = JSONObject().apply {
            put("source", lesson.source)
            lesson.notice?.let { put("notice", it) }
            put("lines", JSONArray().apply {
                lesson.lines.forEach { l ->
                    put(JSONObject().apply {
                        put("s", l.startMs); put("e", l.endMs); put("t", l.text)
                        l.translation?.let { put("tr", it) }
                        l.human?.let { put("hu", it) }
                        put("w", JSONArray().apply { l.words.forEach { w -> put(JSONArray().put(w.text).put(w.startMs)) } })
                    })
                }
            })
        }
        val target = file(context, mediaId).apply { parentFile?.mkdirs() }
        val tmp = File(target.path + ".tmp")
        tmp.writeText(json.toString())
        tmp.renameTo(target)
    }

    suspend fun load(context: Context, mediaId: String): Lesson? = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject(file(context, mediaId).readText())
            val arr = json.getJSONArray("lines")
            val lines = List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val w = o.getJSONArray("w")
                Line(
                    index = i, startMs = o.getLong("s"), endMs = o.getLong("e"), text = o.getString("t"),
                    words = List(w.length()) { j -> w.getJSONArray(j).let { Word(it.getString(0), it.getLong(1)) } },
                    translation = o.optString("tr").takeIf { o.has("tr") },
                    human = o.optString("hu").takeIf { o.has("hu") },
                )
            }
            Lesson(lines, json.optString("source"), json.optString("notice").takeIf { json.has("notice") })
        }.getOrNull()
    }

    suspend fun delete(context: Context, mediaId: String) = withContext(Dispatchers.IO) {
        file(context, mediaId).delete()
    }
}

/** Traducciones ya hechas de un video (texto en inglés → español), guardadas en el teléfono. */
private class TranslationCache(dir: File, id: String, engine: String) {
    private val file = File(dir.apply { mkdirs() }, "${id.replace(Regex("[^A-Za-z0-9._-]"), "_")}_tr_$engine.json")
    private val map: MutableMap<String, String> = runCatching {
        val json = JSONObject(file.readText())
        json.keys().asSequence().associateWith { json.getString(it) }.toMutableMap()
    }.getOrDefault(mutableMapOf())

    operator fun get(text: String) = map[text]
    operator fun set(text: String, value: String) {
        map[text] = value
    }

    fun save() {
        runCatching { file.writeText(JSONObject(map as Map<*, *>).toString()) }
    }
}
