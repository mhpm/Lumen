package com.lumen.downloader.library

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.lumen.downloader.util.Platform
import java.io.File

/** Acceso a los archivos reales del teléfono (carpetas Movies/Lumen y Music/Lumen). */
internal object MediaFiles {
    private const val TAG = "LumenFiles"

    /**
     * false solo si es SEGURO que el archivo ya no existe. Ante cualquier duda (sin permiso,
     * error del sistema) responde true, para no perder favoritos ni listas por equivocación.
     */
    fun exists(context: Context, uri: String): Boolean = try {
        val parsed = Uri.parse(uri)
        if (parsed.scheme == "file") {
            File(requireNotNull(parsed.path)).exists()
        } else {
            context.contentResolver.query(parsed, arrayOf(MediaStore.MediaColumns._ID), null, null, null)
                ?.use { it.count > 0 } ?: true
        }
    } catch (e: Exception) {
        Log.w(TAG, "could not check $uri", e)
        true
    }

    /** Borra el archivo del teléfono. true si ya no existe. */
    fun delete(context: Context, uri: String): Boolean = try {
        val parsed = Uri.parse(uri)
        if (parsed.scheme == "file") {
            val file = File(requireNotNull(parsed.path))
            !file.exists() || file.delete()
        } else {
            context.contentResolver.delete(parsed, null, null) > 0 || !exists(context, uri)
        }
    } catch (e: Exception) {
        // Por ejemplo, un archivo que ya no pertenece a la app tras reinstalarla
        Log.w(TAG, "could not delete $uri", e)
        false
    }

    fun durationMs(context: Context, uri: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uri))
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Lo que hay hoy en las carpetas de Lumen, según el índice multimedia de Android. */
    fun scan(context: Context): List<MediaEntry> =
        scanCollection(context, audio = true) + scanCollection(context, audio = false)

    @Suppress("DEPRECATION") // DATA solo se usa en Android 9 o menor
    private fun scanCollection(context: Context, audio: Boolean): List<MediaEntry> {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val volume = if (modern) MediaStore.VOLUME_EXTERNAL_PRIMARY else "external"
        val collection =
            if (audio) MediaStore.Audio.Media.getContentUri(volume)
            else MediaStore.Video.Media.getContentUri(volume)
        val folder = (if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/Lumen/"

        val selection: String
        val args: Array<String>
        if (modern) {
            selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
            args = arrayOf("$folder%")
        } else {
            selection = "${MediaStore.MediaColumns.DATA} LIKE ?"
            args = arrayOf("%/$folder%")
        }

        // "duration" existe en las tablas de audio y video de todas las versiones
        val durationColumn = "duration"
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            durationColumn,
        )

        return try {
            context.contentResolver.query(collection, projection, selection, args, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val mediaStoreId = c.getLong(0)
                        add(
                            MediaEntry(
                                id = "ms-${if (audio) "a" else "v"}-$mediaStoreId",
                                uri = ContentUris.withAppendedId(collection, mediaStoreId).toString(),
                                title = c.getString(1)?.substringBeforeLast('.') ?: "Sin título",
                                isAudio = audio,
                                platform = Platform.OTHER,
                                qualityLabel = "",
                                thumbnail = null,
                                mime = c.getString(2),
                                sizeBytes = c.getLong(3),
                                durationMs = c.getLong(5),
                                addedAt = c.getLong(4) * 1000,
                            )
                        )
                    }
                }
            }.orEmpty()
        } catch (e: Exception) {
            Log.w(TAG, "scan failed", e)
            emptyList()
        }
    }
}
