package com.lumen.downloader.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import com.lumen.downloader.engine.ImageItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Descarga fotos (por ejemplo de un post de Instagram) a la galería: Pictures/Lumen. */
object ImageSaver {
    private const val TAG = "LumenImages"
    private const val FOLDER = "Lumen"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

    /** Devuelve cuántas se guardaron. */
    suspend fun save(context: Context, images: List<ImageItem>, title: String): Int = withContext(Dispatchers.IO) {
        val base = title.replace(Regex("""[\\/:*?"<>|\r\n]"""), " ").trim().take(50).ifBlank { "Lumen" }
        images.count { image ->
            try {
                saveOne(context, image, "${base}_${image.index + 1}")
            } catch (e: Exception) {
                Log.w(TAG, "could not save image ${image.index}", e)
                false
            }
        }
    }

    private fun saveOne(context: Context, image: ImageItem, name: String): Boolean {
        val url = URL(image.url)
        if (url.protocol != "https") return false
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (connection.responseCode !in 200..299) return false
            val mime = connection.contentType?.substringBefore(';')?.trim()?.takeIf { it.startsWith("image/") } ?: "image/jpeg"
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
            connection.inputStream.use { write(context, it, "$name.$ext", mime) }
            return true
        } finally {
            connection.disconnect()
        }
    }

    private fun write(context: Context, input: InputStream, fileName: String, mime: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$FOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: throw IllegalStateException("No se pudo crear la imagen")
            try {
                resolver.openOutputStream(uri)?.use { input.copyTo(it) } ?: throw IllegalStateException("No se pudo escribir")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), FOLDER).apply { mkdirs() }
            var target = File(dir, fileName)
            var n = 1
            while (target.exists()) {
                target = File(dir, "${fileName.substringBeforeLast('.')} ($n).${fileName.substringAfterLast('.')}")
                n++
            }
            target.outputStream().use { input.copyTo(it) }
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
        }
    }
}
