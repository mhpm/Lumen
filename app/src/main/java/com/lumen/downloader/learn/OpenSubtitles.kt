package com.lumen.downloader.learn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Un subtítulo encontrado en OpenSubtitles. */
data class SubtitleResult(
    val fileId: Long,
    val release: String,
    val title: String,
    val year: Int?,
    val season: Int?,
    val episode: Int?,
    val downloads: Int,
    /** Incluye descripciones de sonido para sordos ("[door slams]"): Lumen las quita igual */
    val hearingImpaired: Boolean,
    /** IMDb de la película o episodio: sirve para buscar el mismo título en español */
    val imdbId: Long? = null,
)

/** Lo que el usuario escribió, separado en título y episodio ("The Office S02E01"). */
data class SubtitleQuery(val text: String, val season: Int?, val episode: Int?)

/**
 * Busca y descarga subtítulos en inglés de OpenSubtitles.com. Necesita la clave de API del
 * usuario (gratis) y, para descargar, su cuenta: la cuota de descargas diarias es por cuenta.
 */
object OpenSubtitles {
    class AuthException(message: String) : Exception(message)
    class QuotaException(message: String) : Exception(message)

    private const val DEFAULT_HOST = "api.opensubtitles.com"
    // OpenSubtitles pide identificar la app con "Nombre vVersión"
    private const val USER_AGENT = "Lumen v0.23"

    private val EPISODE = Regex("""\bS(\d{1,2})\s*E(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val EPISODE_X = Regex("""\b(\d{1,2})x(\d{1,3})\b""", RegexOption.IGNORE_CASE)

    fun parseQuery(raw: String): SubtitleQuery {
        val m = EPISODE.find(raw) ?: EPISODE_X.find(raw)
        val text = (if (m != null) raw.removeRange(m.range) else raw).replace(Regex("\\s+"), " ").trim()
        return SubtitleQuery(text, m?.groupValues?.get(1)?.toInt(), m?.groupValues?.get(2)?.toInt())
    }

    fun parseResults(json: JSONObject): List<SubtitleResult> {
        val data = json.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val attrs = data.optJSONObject(i)?.optJSONObject("attributes") ?: return@mapNotNull null
            val file = attrs.optJSONArray("files")?.optJSONObject(0) ?: return@mapNotNull null
            val feature = attrs.optJSONObject("feature_details") ?: JSONObject()
            fun optInt(o: JSONObject, k: String) = if (o.has(k) && !o.isNull(k)) o.optInt(k).takeIf { it > 0 } else null
            val title = feature.optString("parent_title").takeIf { it.isNotBlank() && it != "null" }
                ?: feature.optString("title").takeIf { it.isNotBlank() && it != "null" }
                ?: feature.optString("movie_name")
            SubtitleResult(
                fileId = file.optLong("file_id").takeIf { it > 0 } ?: return@mapNotNull null,
                release = attrs.optString("release").ifBlank { file.optString("file_name") },
                title = title,
                year = optInt(feature, "year"),
                season = optInt(feature, "season_number"),
                episode = optInt(feature, "episode_number"),
                downloads = attrs.optInt("download_count"),
                hearingImpaired = attrs.optBoolean("hearing_impaired"),
                imdbId = feature.optLong("imdb_id").takeIf { it > 0 },
            )
        }
    }

    /** Subtítulos en inglés para [query], los más descargados primero (suelen ser los mejores). */
    suspend fun search(apiKey: String, query: String): List<SubtitleResult> = withContext(Dispatchers.IO) {
        val q = parseQuery(query)
        val params = buildList {
            add("languages" to "en")
            add("query" to q.text.lowercase())
            q.season?.let { add("season_number" to it.toString()) }
            q.episode?.let { add("episode_number" to it.toString()) }
        }.sortedBy { it.first } // en orden alfabético y en minúsculas: así no redirige y responde de caché
            .joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8").replace("+", "%20") }
        // Se ordena aquí: OpenSubtitles pide no ordenar en su servidor (es lento y evita su caché)
        parseResults(request("GET", "/subtitles?$params", apiKey, null, null)).sortedByDescending { it.downloads }
    }

    /**
     * Subtítulos en español hechos por personas (sin los traducidos por máquina) del mismo título:
     * por su IMDb si se sabe, si no por nombre. El mejor primero: el de la misma versión
     * ([release]) que el inglés, porque así coinciden los tiempos; luego los más descargados.
     */
    suspend fun searchSpanish(apiKey: String, imdbId: Long?, query: String, release: String?): List<SubtitleResult> =
        withContext(Dispatchers.IO) {
            val q = parseQuery(query)
            val params = buildList {
                add("ai_translated" to "exclude")
                add("languages" to "es")
                add("machine_translated" to "exclude")
                if (imdbId != null) {
                    add("imdb_id" to imdbId.toString())
                } else {
                    add("query" to q.text.lowercase())
                    q.season?.let { add("season_number" to it.toString()) }
                    q.episode?.let { add("episode_number" to it.toString()) }
                }
            }.sortedBy { it.first }
                .joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8").replace("+", "%20") }
            rankSpanish(parseResults(request("GET", "/subtitles?$params", apiKey, null, null)), release)
        }

    /** La misma versión que el inglés primero (tiempos iguales), luego los más descargados. */
    fun rankSpanish(results: List<SubtitleResult>, release: String?): List<SubtitleResult> {
        fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
        val wanted = release?.let(::norm)?.takeIf { it.isNotEmpty() }
        return results.sortedWith(
            compareByDescending<SubtitleResult> { wanted != null && norm(it.release) == wanted }.thenByDescending { it.downloads }
        )
    }

    /** Sesión iniciada: el token y el servidor que le toca a la cuenta (las VIP usan otro). */
    data class Session(val token: String, val host: String)

    /** Inicia sesión para poder descargar. */
    suspend fun login(apiKey: String, username: String, password: String): Session = withContext(Dispatchers.IO) {
        val body = JSONObject().put("username", username).put("password", password).toString()
        val json = request("POST", "/login", apiKey, null, body)
        val token = json.optString("token").ifBlank { throw AuthException("OpenSubtitles no devolvió la sesión") }
        Session(token, json.optString("base_url").takeIf { it.endsWith("opensubtitles.com") } ?: DEFAULT_HOST)
    }

    /** Resultado de una descarga: el archivo y cuántas descargas quedan hoy. */
    class Download(val bytes: ByteArray, val remaining: Int?)

    suspend fun download(apiKey: String, session: Session, fileId: Long): Download = withContext(Dispatchers.IO) {
        val json = request("POST", "/download", apiKey, session.token, JSONObject().put("file_id", fileId).toString(), session.host)
        val link = json.optString("link").ifBlank { throw IllegalStateException(json.optString("message", "Sin enlace de descarga")) }
        val connection = (URL(link).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (connection.responseCode != 200) throw IllegalStateException("La descarga respondió ${connection.responseCode}")
            Download(connection.inputStream.use { it.readBytes() }, if (json.has("remaining")) json.optInt("remaining") else null)
        } finally {
            connection.disconnect()
        }
    }

    private fun request(method: String, path: String, apiKey: String, token: String?, body: String?, host: String = DEFAULT_HOST): JSONObject {
        val connection = (URL("https://$host/api/v1$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("Api-Key", apiKey)
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            val message = json.optString("message").ifBlank { json.optJSONArray("errors")?.optString(0).orEmpty() }
            return when (code) {
                in 200..299 -> json
                401 -> throw AuthException(if (path == "/login") "Usuario o contraseña de OpenSubtitles incorrectos" else "La sesión o la clave de OpenSubtitles no es válida")
                403 -> throw AuthException("La clave de API de OpenSubtitles no es válida")
                406, 429 -> throw QuotaException(message.ifBlank { "Se acabaron las descargas de hoy en OpenSubtitles" })
                else -> throw IllegalStateException("OpenSubtitles respondió $code${if (message.isNotBlank()) ": $message" else ""}")
            }
        } finally {
            connection.disconnect()
        }
    }
}
