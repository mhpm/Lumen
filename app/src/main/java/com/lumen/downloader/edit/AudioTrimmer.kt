package com.lumen.downloader.edit

import android.content.Context
import android.net.Uri
import android.util.Log
import com.lumen.downloader.download.MediaSaver
import com.lumen.downloader.engine.Engine
import com.lumen.downloader.library.Library
import com.lumen.downloader.library.MediaEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Recorta canciones con el FFmpeg que ya trae Lumen (el mismo que usa yt-dlp).
 * Sin fundido copia el audio tal cual: es instantáneo y no pierde calidad. Con fundido hay que
 * volver a codificar. La portada y los datos (título, artista) se conservan.
 */
object AudioTrimmer {
    private const val TAG = "LumenTrim"

    /** Formatos que se recortan sin convertir; el resto se guarda como M4A. */
    private val KEEP = setOf("mp3", "m4a", "aac")

    /** Duración de cada fundido, en segundos (o menos si el recorte es muy corto). */
    private const val FADE_SEC = 2.0

    /** Devuelve el recorte ya guardado en Music/Lumen y añadido a la biblioteca. */
    suspend fun trim(context: Context, entry: MediaEntry, startMs: Long, endMs: Long, fade: Boolean): MediaEntry =
        withContext(Dispatchers.IO) {
            require(endMs > startMs) { "El final debe ir después del inicio" }
            Engine.ready()
            val work = File(context.cacheDir, "trim/${UUID.randomUUID()}").apply { mkdirs() }
            try {
                val inExt = extensionOf(context, entry).ifBlank { "mp3" }
                val input = File(work, "in.$inExt")
                context.contentResolver.openInputStream(Uri.parse(entry.uri))?.use { src ->
                    input.outputStream().use { src.copyTo(it, 1 shl 16) }
                } ?: throw IllegalStateException("No se pudo leer el archivo")

                val outExt = if (inExt in KEEP) inExt else "m4a"
                val reencode = fade || outExt != inExt
                val name = "${entry.title} (recorte)".replace(Regex("""[\\/:*?"<>|\r\n]"""), " ").trim().take(80)
                val output = File(work, "$name.$outExt")
                val durationSec = (endMs - startMs) / 1000.0

                val args = buildList {
                    addAll(listOf("-y", "-hide_banner", "-v", "error"))
                    addAll(listOf("-ss", seconds(startMs), "-i", input.absolutePath, "-t", seconds(endMs - startMs)))
                    // Audio y, si la tiene, la portada
                    addAll(listOf("-map", "0:a", "-map", "0:v?", "-c:v", "copy"))
                    if (reencode) {
                        if (fade) {
                            val f = minOf(FADE_SEC, durationSec / 4)
                            add("-af")
                            add("afade=t=in:st=0:d=${fmt(f)},afade=t=out:st=${fmt(durationSec - f)}:d=${fmt(f)}")
                        }
                        if (outExt == "mp3") addAll(listOf("-c:a", "libmp3lame", "-b:a", "192k"))
                        else addAll(listOf("-c:a", "aac", "-b:a", "192k"))
                    } else {
                        addAll(listOf("-c:a", "copy"))
                    }
                    if (outExt == "mp3") addAll(listOf("-id3v2_version", "3"))
                    else addAll(listOf("-disposition:v:0", "attached_pic"))
                    add(output.absolutePath)
                }
                FFmpeg.run(context, args)
                coroutineContext.ensureActive()
                if (!output.exists() || output.length() == 0L) throw IllegalStateException("FFmpeg no generó el recorte")

                val saved = MediaSaver.save(context, output, isAudio = true)
                val trimmed = MediaEntry(
                    id = UUID.randomUUID().toString().take(12),
                    uri = saved.uri.toString(),
                    title = "${entry.title} (recorte)",
                    isAudio = true,
                    platform = entry.platform,
                    qualityLabel = if (reencode) "${outExt.uppercase()} 192 kbps" else entry.qualityLabel,
                    thumbnail = entry.thumbnail,
                    mime = saved.mime,
                    sizeBytes = saved.size,
                    durationMs = endMs - startMs,
                    addedAt = System.currentTimeMillis(),
                    folderId = entry.folderId,
                )
                Library.add(trimmed)
                trimmed
            } finally {
                work.deleteRecursively()
            }
        }

    private fun extensionOf(context: Context, entry: MediaEntry): String {
        val fromMime = entry.mime?.let { android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        val fromName = context.contentResolver.query(Uri.parse(entry.uri), arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0)?.substringAfterLast('.', "") else null }
        return (fromName?.takeIf { it.length in 2..4 } ?: fromMime ?: "").lowercase(Locale.ROOT)
    }

    private fun seconds(ms: Long) = fmt(ms / 1000.0)

    private fun fmt(value: Double) = String.format(Locale.ROOT, "%.3f", value)
}

/** Ejecuta el FFmpeg incluido en youtubedl-android, con sus bibliotecas. */
internal object FFmpeg {
    suspend fun run(context: Context, args: List<String>) = withContext(Dispatchers.IO) {
        val binary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val process = ProcessBuilder(listOf(binary.absolutePath) + args)
            .redirectErrorStream(true)
            .apply {
                environment()["LD_LIBRARY_PATH"] =
                    "${File(packages, "python/usr/lib").absolutePath}:${File(packages, "ffmpeg/usr/lib").absolutePath}"
            }
            .start()
        try {
            val log = process.inputStream.bufferedReader().readText()
            val code = process.waitFor()
            if (code != 0) {
                Log.w("LumenTrim", "ffmpeg exit $code: $log")
                throw IllegalStateException("No se pudo recortar (FFmpeg $code)")
            }
        } finally {
            if (process.isAlive) process.destroy()
        }
    }
}
