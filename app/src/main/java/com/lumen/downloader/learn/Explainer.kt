package com.lumen.downloader.learn

import android.content.Context
import android.util.Log
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Una palabra (o grupo que va junto, como "is buying") y lo que significa en esa frase. */
data class Gloss(val english: String, val meaning: String, val kind: String, val base: String)

/** La explicación de una frase: palabra por palabra, la traducción natural y notas de uso. */
data class Explanation(val natural: String, val words: List<Gloss>, val notes: List<String>)

/**
 * "Explícame la frase": le pide a Claude Haiku 5.5 (esfuerzo bajo, lo más barato) que explique
 * una frase de la película palabra por palabra, para aprender a usarlas y no solo entenderlas.
 * Usa la clave del usuario; solo se llama cuando toca el botón. Cada frase explicada se guarda
 * en el teléfono para no volver a pagar por ella.
 */
object Explainer {
    private const val TAG = "LumenExplain"
    private const val MODEL = "claude-haiku-5-5"

    class ExplainException(message: String) : Exception(message)

    private val SYSTEM = """
        Eres un profesor de inglés para una persona de México que aprende viendo películas.
        Te dan una frase en inglés de una película (con la anterior y la siguiente como contexto)
        y la explicas para que aprenda a USAR cada palabra, no solo a entenderla.
        - "natural": la traducción natural al español de México, como la diría una persona.
        - "words": la frase en orden, palabra por palabra. Junta en un solo elemento lo que va
          unido (verbos compuestos como "is buying", phrasal verbs como "figure out", expresiones
          como "the Salvation Army"). Para cada uno: "english" tal como aparece, "meaning" lo que
          significa EN ESTA FRASE, "kind" el tipo en español y corto (verbo en presente continuo,
          sustantivo, pronombre, preposición, phrasal verb, expresión…), y "base" la forma de
          diccionario si es distinta (to buy), si no una cadena vacía. Sin signos de puntuación.
        - "notes": de 1 a 3 notas muy cortas sobre lo que más le sirve aprender de esta frase
          (gramática, modismo, otro significado común de una palabra, cómo usarla en otra frase).
          Escribe un ejemplo propio, breve, en inglés con su traducción, en alguna de ellas.
        Todo en español claro y breve. No repitas la frase completa en las notas.
    """.trimIndent()

    private fun obj(vararg props: Pair<String, Any>, required: List<String>) = mapOf(
        "type" to "object",
        "properties" to mapOf(*props),
        "required" to required,
        "additionalProperties" to false,
    )

    private val schema: JsonOutputFormat.Schema by lazy {
        val str = mapOf("type" to "string")
        val gloss = obj(
            "english" to str, "meaning" to str, "kind" to str, "base" to str,
            required = listOf("english", "meaning", "kind", "base"),
        )
        val root = obj(
            "natural" to str,
            "words" to mapOf("type" to "array", "items" to gloss),
            "notes" to mapOf("type" to "array", "items" to str),
            required = listOf("natural", "words", "notes"),
        )
        JsonOutputFormat.Schema.builder().apply {
            root.forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) }
        }.build()
    }

    private var client: Pair<String, AnthropicClient>? = null
    private fun client(apiKey: String): AnthropicClient =
        client?.takeIf { it.first == apiKey }?.second
            ?: AnthropicOkHttpClient.builder().apiKey(apiKey).build().also { client = apiKey to it }

    private fun cacheFile(context: Context, sentence: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(sentence.trim().lowercase().toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(context.filesDir, "explain/$hash.json")
    }

    /** Ya explicada antes (gratis, sin internet). */
    suspend fun cached(context: Context, sentence: String): Explanation? = withContext(Dispatchers.IO) {
        runCatching { parse(cacheFile(context, sentence).readText()) }.getOrNull()
    }

    suspend fun explain(
        context: Context,
        apiKey: String,
        sentence: String,
        before: String?,
        after: String?,
        title: String,
    ): Explanation = withContext(Dispatchers.IO) {
        cached(context, sentence)?.let { return@withContext it }
        val prompt = buildString {
            appendLine("Película: $title")
            before?.let { appendLine("Frase anterior: $it") }
            appendLine("FRASE A EXPLICAR: $sentence")
            after?.let { appendLine("Frase siguiente: $it") }
        }
        val params = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(4000L)
            .system(SYSTEM)
            // Esfuerzo bajo: para explicar una frase basta, y responde rápido y barato
            .outputConfig(
                OutputConfig.builder()
                    .effort(OutputConfig.Effort.LOW)
                    .format(JsonOutputFormat.builder().schema(schema).build())
                    .build()
            )
            .addUserMessage(prompt)
            .build()
        val message = try {
            client(apiKey).messages().create(params)
        } catch (e: UnauthorizedException) {
            throw ExplainException("La clave de Claude no es válida. Revísala en Ajustes de Lumen.")
        } catch (e: PermissionDeniedException) {
            throw ExplainException("Tu clave de Claude no tiene permiso para usar este modelo.")
        } catch (e: RateLimitException) {
            throw ExplainException("Claude está ocupado o llegaste a tu límite. Intenta en un momento.")
        } catch (e: AnthropicServiceException) {
            Log.w(TAG, "claude error ${e.statusCode()}", e)
            throw ExplainException(
                if (e.statusCode() == 402) "Tu cuenta de Claude no tiene saldo. Recárgala en platform.claude.com."
                else "Claude no pudo responder (error ${e.statusCode()}). Intenta otra vez."
            )
        } catch (e: AnthropicIoException) {
            throw ExplainException("Sin conexión con Claude. Revisa tu internet.")
        }
        when (message.stopReason().orElse(null)) {
            StopReason.REFUSAL -> throw ExplainException("Claude no quiso explicar esta frase.")
            StopReason.MAX_TOKENS -> throw ExplainException("La explicación salió demasiado larga. Intenta otra vez.")
            else -> Unit
        }
        val text = message.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
        val explanation = runCatching { parse(text) }.getOrElse {
            Log.w(TAG, "bad json: $text", it)
            throw ExplainException("Claude respondió algo que Lumen no entendió. Intenta otra vez.")
        }
        cacheFile(context, sentence).apply { parentFile?.mkdirs() }.writeText(text)
        explanation
    }

    /** Comprueba la clave sin gastar: consultar un modelo no cobra. */
    suspend fun check(apiKey: String) = withContext(Dispatchers.IO) {
        try {
            client(apiKey).models().retrieve(MODEL)
        } catch (e: UnauthorizedException) {
            throw ExplainException("La clave no es válida")
        } catch (e: AnthropicServiceException) {
            throw ExplainException("Claude respondió con error ${e.statusCode()}")
        } catch (e: AnthropicIoException) {
            throw ExplainException("Sin conexión para comprobar la clave")
        }
        Unit
    }

    fun parse(json: String): Explanation {
        val o = JSONObject(json)
        val words = o.getJSONArray("words").let { arr ->
            List(arr.length()) { i ->
                arr.getJSONObject(i).run { Gloss(getString("english"), getString("meaning"), optString("kind"), optString("base")) }
            }
        }
        val notes = o.optJSONArray("notes")?.let { arr -> List(arr.length()) { arr.getString(it) } }.orEmpty()
        return Explanation(o.getString("natural"), words, notes)
    }
}
