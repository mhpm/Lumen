package com.lumen.downloader.learn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Traducción con DeepL (más precisa que la del teléfono). Usa la clave del propio usuario:
 * el plan gratis da 500 000 caracteres al mes. Las claves gratis terminan en ":fx".
 */
object DeepL {
    class AuthException : Exception("La clave de DeepL no es válida")
    class QuotaException : Exception("Se acabaron los caracteres gratis de DeepL de este mes")

    private fun host(key: String) = if (key.endsWith(":fx")) "https://api-free.deepl.com" else "https://api.deepl.com"

    /**
     * Traduce varias frases en una sola petición. [context] (las frases de alrededor) ayuda a
     * elegir bien los pronombres y el sentido, pero no se traduce ni se cobra.
     */
    suspend fun translate(key: String, texts: List<String>, context: String? = null): List<String> =
        withContext(Dispatchers.IO) {
            val body = JSONObject().apply {
                put("text", JSONArray(texts))
                put("source_lang", "EN")
                put("target_lang", "ES")
                // Tuteo: más natural para aprender
                put("formality", "prefer_less")
                if (!context.isNullOrBlank()) put("context", context)
            }
            val json = request(key, "/v2/translate", body.toString())
            val list = json.getJSONArray("translations")
            List(list.length()) { list.getJSONObject(it).optString("text") }
        }

    /** Caracteres usados y límite del mes, para mostrarlos en Ajustes. */
    suspend fun usage(key: String): Pair<Long, Long> = withContext(Dispatchers.IO) {
        val json = request(key, "/v2/usage", null)
        json.optLong("character_count") to json.optLong("character_limit")
    }

    private fun request(key: String, path: String, body: String?): JSONObject {
        val connection = (URL(host(key) + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "DeepL-Auth-Key $key")
            if (body != null) {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray()) }
            when (connection.responseCode) {
                200 -> return JSONObject(connection.inputStream.bufferedReader().readText())
                401, 403 -> throw AuthException()
                456 -> throw QuotaException()
                else -> throw IllegalStateException("DeepL respondió ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }
}
