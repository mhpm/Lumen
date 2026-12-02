package com.lumen.downloader.learn

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.lumen.downloader.edit.FFmpeg
import com.lumen.downloader.engine.Engine
import com.lumen.downloader.engine.StreamInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * El pedacito del video donde salió cada palabra guardada. Se recorta al guardarla y se queda en
 * la app aparte, así la tarjeta de repaso sigue teniendo su video aunque borres la descarga.
 * Se guarda pequeño (480p, unos segundos): cada clip pesa alrededor de 1 MB.
 */
object Clips {
    private const val TAG = "LumenClips"

    /** Margen antes y después de la frase, para que no empiece ni acabe cortada. */
    private const val PAD_MS = 400L

    /** Una frase muy larga se corta a este máximo. */
    private const val MAX_MS = 15_000L

    /** Copiar un archivo entero solo para recortarlo vale la pena hasta este tamaño. */
    private const val MAX_COPY_BYTES = 400L * 1024 * 1024

    /** De dónde se recorta. */
    sealed interface Source {
        /** La vista previa que se está viendo (enlaces directos de YouTube, caducan en unas horas). */
        data class Stream(val stream: StreamInfo) : Source

        /** Un archivo descargado en el teléfono. */
        data class Local(val uri: String, val isAudio: Boolean) : Source
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** De uno en uno: recortar usa el procesador y no debe estorbar la reproducción. */
    private val limit = Semaphore(1)

    private fun dir(context: Context) = File(context.filesDir, "clips").apply { mkdirs() }

    /** El clip de la palabra [wordId], o null si no tiene (guardada antes, o el recorte falló). */
    fun file(context: Context, wordId: Long): File? =
        listOf("mp4", "m4a").map { File(dir(context), "$wordId.$it") }.firstOrNull { it.length() > 0 }

    fun delete(context: Context, wordId: Long) {
        listOf("mp4", "m4a").forEach { File(dir(context), "$wordId.$it").delete() }
    }

    /** Recorta en segundo plano; si sales de la pantalla, sigue hasta terminar. */
    fun cut(context: Context, wordId: Long, source: Source, startMs: Long, endMs: Long) {
        val app = context.applicationContext
        scope.launch {
            limit.withPermit {
                runCatching { cutNow(app, wordId, source, startMs, endMs) }
                    .onFailure { Log.w(TAG, "clip $wordId failed", it) }
            }
        }
    }

    private suspend fun cutNow(context: Context, wordId: Long, source: Source, startMs: Long, endMs: Long) {
        Engine.ready()
        val start = (startMs - PAD_MS).coerceAtLeast(0)
        val duration = (endMs + PAD_MS - start).coerceIn(1_000, MAX_MS)
        val audioOnly = source is Source.Local && source.isAudio
        val target = File(dir(context), "$wordId.${if (audioOnly) "m4a" else "mp4"}")
        val tmp = File(target.path + ".part.${target.extension}")
        val work = File(context.cacheDir, "clip_$wordId").apply { mkdirs() }
        try {
            val args = mutableListOf("-y", "-hide_banner", "-v", "error")
            when (source) {
                is Source.Stream -> {
                    val stream = source.stream
                    val urls = listOfNotNull(stream.videoUrl, stream.audioUrl)
                    // Solo los fragmentos de la frase (rápido); si el formato no lo permite, el enlace entero
                    val parts = urls.mapIndexed { i, url ->
                        File(work, "in$i.mp4").takeIf { Fragments.fetch(url, stream.headers, start, start + duration, it) }
                    }
                    if (parts.all { it != null }) {
                        // Los fragmentos conservan sus tiempos reales: se corta por tiempo absoluto
                        args += "-copyts"
                        parts.forEach { args += listOf("-i", it!!.absolutePath) }
                        args += listOf("-ss", sec(start), "-to", sec(start + duration), "-avoid_negative_ts", "make_zero")
                    } else {
                        val headers = stream.headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
                        urls.forEach { url ->
                            if (headers.isNotEmpty()) args += listOf("-headers", headers)
                            args += listOf("-ss", sec(start), "-i", url)
                        }
                        args += listOf("-t", sec(duration))
                    }
                    args += listOf("-map", "0:v:0", "-map", if (stream.audioUrl != null) "1:a:0" else "0:a:0?")
                }
                is Source.Local -> {
                    args += listOf("-ss", sec(start), "-i", localPath(context, source.uri, work), "-t", sec(duration))
                    args += if (audioOnly) listOf("-vn", "-map", "0:a:0") else listOf("-map", "0:v:0", "-map", "0:a:0?")
                }
            }
            if (!audioOnly) {
                // Lado corto a 480 como máximo (sirve igual para videos verticales)
                args += listOf(
                    "-vf", "scale='if(gt(iw,ih),-2,min(480,iw))':'if(gt(iw,ih),min(480,ih),-2)'",
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "28", "-pix_fmt", "yuv420p",
                    "-movflags", "+faststart",
                )
            }
            args += listOf("-c:a", "aac", "-b:a", "96k", tmp.absolutePath)
            FFmpeg.run(context, args)
            check(tmp.length() > 0) { "empty clip" }
            tmp.renameTo(target)
        } finally {
            tmp.delete()
            work.deleteRecursively()
        }
    }

    /**
     * FFmpeg corre aparte y no puede abrir un content://. Los archivos que guardó Lumen se pueden
     * leer por su ruta; si no (Android 10), se copia a la caché.
     */
    private suspend fun localPath(context: Context, uri: String, work: File): String = withContext(Dispatchers.IO) {
        val parsed = Uri.parse(uri)
        if (parsed.scheme == "file") return@withContext parsed.path.orEmpty()
        val path = runCatching {
            context.contentResolver.query(parsed, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        if (path != null && File(path).canRead()) return@withContext path
        val size = runCatching {
            context.contentResolver.openFileDescriptor(parsed, "r")?.use { it.statSize }
        }.getOrNull() ?: -1
        check(size in 1..MAX_COPY_BYTES) { "file too big to copy for a clip" }
        val copy = File(work, "in")
        context.contentResolver.openInputStream(parsed)?.use { src -> copy.outputStream().use { src.copyTo(it, 1 shl 16) } }
            ?: throw IllegalStateException("cannot read $uri")
        copy.absolutePath
    }

    private fun sec(ms: Long) = String.format(Locale.US, "%.3f", ms / 1000.0)
}
