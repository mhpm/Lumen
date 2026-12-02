package com.lumen.downloader.learn

import android.content.Context
import android.util.Log
import com.lumen.downloader.engine.MediaInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Letras sincronizadas de canciones, de LRCLIB (base de datos abierta y gratuita, sin clave).
 * Las canciones de YouTube casi nunca tienen subtítulos: la letra con tiempos los reemplaza.
 */
object Lyrics {
    private const val TAG = "LumenLyrics"
    private const val API = "https://lrclib.net/api"

    /** Si encontró la letra pero no está en inglés, no sirve para aprender inglés. */
    class NotEnglishException : Exception("La letra de esta canción no está en inglés.")

    /** Frases de la letra con sus tiempos, o null si LRCLIB no la tiene sincronizada. */
    suspend fun synced(context: Context, info: MediaInfo): List<Line>? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "learn").apply { mkdirs() }
        val file = File(dir, "${info.id.ifBlank { info.url.hashCode().toString() }.replace(Regex("[^A-Za-z0-9._-]"), "_")}.lrc")
        val lrc = if (file.length() > 0) file.readText() else fetch(info)?.also { file.writeText(it) }
        lrc?.let(::parseLrc)?.takeIf { it.isNotEmpty() }
    }

    private fun fetch(info: MediaInfo): String? {
        val (title, artist) = songOf(info)
        val duration = info.durationSec
        try {
            // 1) Búsqueda exacta: nombre, artista y duración
            if (artist != null) {
                val q = "track_name=${enc(title)}&artist_name=${enc(artist)}" + if (duration > 0) "&duration=$duration" else ""
                get("$API/get?$q")?.let { JSONObject(it) }?.optString("syncedLyrics")?.takeIf { it.isNotBlank() }?.let { return it }
            }
            // 2) Búsqueda libre: la que tenga letra con tiempos y dure casi lo mismo
            val results = get("$API/search?q=${enc(listOfNotNull(artist, title).joinToString(" "))}")?.let { JSONArray(it) } ?: return null
            return (0 until results.length()).mapNotNull { results.optJSONObject(it) }
                .filter { it.optString("syncedLyrics").isNotBlank() && !it.isNull("syncedLyrics") }
                .filter { duration <= 0 || abs(it.optDouble("duration", 0.0) - duration) <= 4 }
                .minByOrNull { abs(it.optDouble("duration", 0.0) - duration) }
                ?.optString("syncedLyrics")
        } catch (e: IOException) {
            Log.w(TAG, "lyrics lookup failed", e)
            return null
        } catch (e: org.json.JSONException) {
            Log.w(TAG, "unexpected lyrics response", e)
            return null
        }
    }

    private fun get(url: String): String? {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            // LRCLIB pide identificar la app
            setRequestProperty("User-Agent", "Lumen (personal app)")
        }
        try {
            return if (connection.responseCode == 200) connection.inputStream.bufferedReader().readText() else null
        } finally {
            connection.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Nombre y artista: de YouTube Music si los hay; si no, del título ("Artista - Canción (Official Video)"). */
    fun songOf(info: MediaInfo): Pair<String, String?> {
        if (info.track != null) return cleanTitle(info.track) to info.artist
        val title = cleanTitle(info.title)
        val dash = title.indexOf(" - ")
        if (dash > 0) return title.substring(dash + 3).trim() to title.substring(0, dash).trim()
        return title to (info.artist ?: info.uploader?.removeSuffix(" - Topic"))
    }

    /** Quita "(Official Video)", "[Lyrics]", "ft. X", "| Ed Sheeran"… del título. */
    fun cleanTitle(title: String): String = title
        .replace(Regex("""\s*[(\[][^)\]]*(official|video|lyric|audio|letra|visualizer|remaster|live|hd|4k)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+(ft\.?|feat\.?)\s+.*$""", RegexOption.IGNORE_CASE), "")
        .substringBefore(" | ")
        .trim()

    /** "[01:02.34] texto" → frases. Cada una dura hasta que empieza la siguiente (máximo 8 s). */
    fun parseLrc(lrc: String): List<Line> {
        val stamp = Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        val raw = lrc.lines().flatMap { row ->
            val stamps = stamp.findAll(row).toList()
            val text = row.replace(stamp, "").trim()
            stamps.map { m ->
                val (min, sec, frac) = m.destructured
                val ms = min.toLong() * 60_000 + sec.toLong() * 1_000 + frac.padEnd(3, '0').take(3).ifEmpty { "0" }.toLong()
                ms to text
            }
        }.sortedBy { it.first }
        val lines = mutableListOf<Line>()
        raw.forEachIndexed { i, (start, text) ->
            if (text.isEmpty()) return@forEachIndexed // líneas vacías: pausas instrumentales
            val next = raw.getOrNull(i + 1)?.first ?: (start + 5_000)
            val end = minOf(next, start + 8_000).coerceAtLeast(start + 500)
            val tokens = text.split(Regex("\\s+"))
            val chars = tokens.sumOf { it.length + 1 }.coerceAtLeast(1)
            var acc = 0
            val words = tokens.map { t -> Word(t, start + (end - start) * acc / chars).also { acc += t.length + 1 } }
            lines += Line(lines.size, start, end, text, words)
        }
        return lines
    }

    private val EN = setOf("the", "you", "i", "and", "to", "my", "me", "it", "is", "in", "your", "a", "of", "on", "we", "be", "that", "don't", "i'm", "love", "for", "with", "all", "what", "just", "can", "this", "so", "but", "know", "oh", "baby")
    private val ES = setOf("que", "de", "el", "la", "y", "tu", "tú", "mi", "en", "me", "te", "no", "lo", "es", "un", "una", "por", "con", "para", "yo", "se", "amor", "si", "como", "más", "pero", "eres", "quiero", "los", "las")

    /** ¿La letra está en inglés? (cuenta palabras muy comunes de cada idioma) */
    fun looksEnglish(lines: List<Line>): Boolean {
        val words = lines.flatMap { l -> l.words.map { Expressions.normalize(it.text) } }
        val en = words.count { it in EN }
        val es = words.count { it in ES && it != "me" && it != "no" }
        return en >= 5 && en > es * 2
    }
}
