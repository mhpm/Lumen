package com.lumen.downloader.learn

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/**
 * Escucha la película por el micrófono y reconoce lo que se dice, con el momento de cada
 * palabra (Vosk, sin internet). Grabar no le quita el audio a Netflix: solo se oye lo que
 * suena por la bocina del teléfono (con audífonos no funciona).
 */
object SpeechSync {
    private const val MODEL_NAME = "vosk-model-small-en-us-0.15"
    private const val MODEL_URL = "https://alphacephei.com/vosk/models/$MODEL_NAME.zip"
    /** Tamaño aproximado, para avisar antes de descargar. */
    const val MODEL_MB = 41
    private const val RATE = 16_000
    private const val TAG = "LumenListen"

    private fun root(context: Context) = File(context.filesDir, "vosk")
    private fun modelDir(context: Context) = File(root(context), MODEL_NAME)
    private fun readyMarker(context: Context) = File(root(context), "$MODEL_NAME.ready")

    fun isModelReady(context: Context) = readyMarker(context).exists()

    /** Descarga y descomprime el modelo de inglés (una sola vez). [progress] va de 0 a 1. */
    suspend fun downloadModel(context: Context, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val root = root(context).apply { mkdirs() }
        val zip = File(context.cacheDir, "$MODEL_NAME.zip")
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        try {
            if (connection.responseCode != 200) throw IllegalStateException("La descarga respondió ${connection.responseCode}")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: (MODEL_MB * 1_000_000L)
            connection.inputStream.use { input ->
                zip.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        progress((done.toFloat() / total * 0.9f).coerceAtMost(0.9f))
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        // Se descomprime aparte y se mueve al final: un modelo a medias nunca queda "listo"
        val tmp = File(root, "tmp").apply { deleteRecursively(); mkdirs() }
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val target = File(tmp, entry.name)
                if (!target.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) continue // zip con rutas raras
                if (entry.isDirectory) target.mkdirs()
                else {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zis.copyTo(it) }
                }
            }
        }
        zip.delete()
        modelDir(context).deleteRecursively()
        if (!File(tmp, MODEL_NAME).renameTo(modelDir(context))) throw IllegalStateException("No se pudo instalar el reconocedor de voz")
        tmp.deleteRecursively()
        readyMarker(context).createNewFile()
        progress(1f)
    }

    @Volatile
    private var model: Model? = null

    private suspend fun model(context: Context): Model = model ?: withContext(Dispatchers.IO) {
        synchronized(this@SpeechSync) {
            model ?: Model(modelDir(context).absolutePath).also { model = it }
        }
    }

    /**
     * Lo escuchado: las palabras con su tiempo desde [startElapsedMs] (reloj
     * SystemClock.elapsedRealtime en que empezó la grabación).
     */
    data class Heard(
        val words: List<HeardWord>,
        val startElapsedMs: Long,
        /** El volumen más alto que entró (0..1): casi 0 = no llegó sonido */
        val peak: Float = 0f,
    )

    /**
     * Las palabras del subtítulo, para que Vosk solo reconozca esas (mucho más preciso: no
     * confunde lo que oye con palabras que la película nunca dice).
     */
    fun vocabulary(lines: List<Line>): List<String> =
        lines.asSequence().flatMap { it.words.asSequence() }
            .map { w -> w.text.lowercase().replace('’', '\'').filter { it.isLetter() || it == '\'' }.trim('\'') }
            .filter { it.isNotEmpty() }
            .distinct().toList()

    /**
     * Graba hasta [maxMs] y reconoce. Cada vez que Vosk cierra una frase se llama a [onHeard];
     * si devuelve true (ya se sabe dónde va la película) se deja de escuchar.
     * [onLevel] recibe el volumen (0..1) para mostrar que sí está oyendo.
     */
    @SuppressLint("MissingPermission") // la pantalla pide el permiso antes de llamar
    suspend fun listen(
        context: Context,
        maxMs: Long,
        /** Con permiso de audio interno se oye lo que suena en el teléfono; sin él, el micrófono */
        projection: MediaProjection? = null,
        /** Palabras que puede reconocer (las del subtítulo); null = cualquiera */
        vocabulary: List<String>? = null,
        onLevel: (Float) -> Unit = {},
        onHeard: (Heard) -> Boolean,
    ): Heard {
        val model = model(context)
        return withContext(Dispatchers.IO) {
            val minBuffer = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val format = AudioFormat.Builder().setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            val recorder = if (projection != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val capture = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                AudioRecord.Builder().setAudioFormat(format).setBufferSizeInBytes(maxOf(minBuffer, RATE * 2))
                    .setAudioPlaybackCaptureConfig(capture).build()
            } else {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, RATE * 2),
                )
            }
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                throw IllegalStateException("No se pudo usar el micrófono")
            }
            val recognizer = (
                if (vocabulary.isNullOrEmpty()) Recognizer(model, RATE.toFloat())
                else Recognizer(model, RATE.toFloat(), JSONArray(vocabulary + "[unk]").toString())
                ).apply { setWords(true) }
            var peak = 0f
            val words = mutableListOf<HeardWord>()
            var startElapsed = -1L
            try {
                recorder.startRecording()
                val buf = ByteArray(RATE / 5 * 2) // 200 ms
                var readBytes = 0L
                while (readBytes < maxMs * RATE / 1000 * 2) {
                    coroutineContext.ensureActive()
                    val n = recorder.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    if (startElapsed < 0) startElapsed = recordingStart(recorder, n)
                    readBytes += n
                    val level = level(buf, n)
                    peak = maxOf(peak, level)
                    onLevel(level)
                    if (recognizer.acceptWaveForm(buf, n)) {
                        words += parse(recognizer.result)
                        Log.i(TAG, "heard: ${words.joinToString(" ") { it.text }}")
                        if (onHeard(Heard(words.toList(), startElapsed, peak))) break
                    }
                }
                words += parse(recognizer.finalResult)
                Log.i(TAG, "final (${if (projection != null) "internal" else "mic"}, peak $peak): ${words.joinToString(" ") { it.text }}")
                Heard(words.toList(), startElapsed, peak).also { onHeard(it) }
            } finally {
                runCatching { recorder.stop() }
                recorder.release()
                recognizer.close()
            }
        }
    }

    /**
     * Momento (elapsedRealtime) del primer sonido grabado. El sistema dice exactamente cuándo
     * se grabó cada muestra; si no lo dice, se estima con lo ya leído.
     */
    private fun recordingStart(recorder: AudioRecord, firstBytes: Int): Long {
        val ts = AudioTimestamp()
        if (recorder.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
            val startNanos = ts.nanoTime - ts.framePosition * 1_000_000_000L / RATE
            // nanoTime (monotónico) y elapsedRealtime difieren solo por el tiempo en suspensión
            val shift = SystemClock.elapsedRealtimeNanos() - System.nanoTime()
            return (startNanos + shift) / 1_000_000
        }
        return SystemClock.elapsedRealtime() - firstBytes / 2 * 1000L / RATE
    }

    private fun level(buf: ByteArray, n: Int): Float {
        var peak = 0
        var i = 0
        while (i + 1 < n) {
            val s = (buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)
            peak = maxOf(peak, kotlin.math.abs(s.toShort().toInt()))
            i += 2
        }
        return (peak / 32768f).coerceIn(0f, 1f)
    }

    /** {"result":[{"word":"hello","start":0.5,"end":0.9,"conf":1.0}],"text":"hello"} */
    private fun parse(json: String): List<HeardWord> {
        val arr = runCatching { JSONObject(json).optJSONArray("result") }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            HeardWord(o.optString("word"), (o.optDouble("start") * 1000).toLong())
        }.filter { it.text != "[unk]" }
    }
}
