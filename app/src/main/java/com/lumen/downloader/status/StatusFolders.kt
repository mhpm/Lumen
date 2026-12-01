package com.lumen.downloader.status

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
private const val TAG = "LumenStatus"

/** Dónde guarda WhatsApp los estados que ya viste (carpeta oculta .Statuses). */
enum class StatusSource(val label: String, private val modernPath: String, private val legacyPath: String) {
    WHATSAPP(
        "WhatsApp",
        "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
        "WhatsApp/Media/.Statuses",
    ),
    BUSINESS(
        "WhatsApp Business",
        "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
        "WhatsApp Business/Media/.Statuses",
    );

    /** Desde Android 11 WhatsApp usa Android/media; antes, la raíz del almacenamiento. */
    val folderHint: String get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) modernPath else legacyPath

    /** Abre el selector de carpetas directamente en la carpeta de estados. */
    val initialUri: Uri get() = DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, "primary:$folderHint")
}

data class StatusItem(
    val name: String,
    val uri: Uri,
    val isVideo: Boolean,
    val mime: String,
    val modified: Long,
    val size: Long,
)

/**
 * Acceso a los estados mediante el selector de carpetas de Android: el usuario concede acceso
 * SOLO a la carpeta .Statuses, una vez. Lumen nunca escribe ni borra en ella.
 */
object StatusFolders {
    private const val MAX_SAVED_REMEMBERED = 1000

    private fun prefs(context: Context) = context.getSharedPreferences("lumen_statuses", Context.MODE_PRIVATE)

    /** La carpeta concedida, si el permiso sigue vigente. */
    fun treeUri(context: Context, source: StatusSource): Uri? {
        val stored = prefs(context).getString("tree_${source.name}", null)?.let(Uri::parse) ?: return null
        val granted = context.contentResolver.persistedUriPermissions.any { it.uri == stored && it.isReadPermission }
        return stored.takeIf { granted }
    }

    fun isStatusFolder(uri: Uri): Boolean =
        runCatching { DocumentsContract.getTreeDocumentId(uri).trimEnd('/').endsWith(".Statuses") }.getOrDefault(false)

    /** Guarda el permiso para no tener que pedirlo otra vez. */
    fun rememberFolder(context: Context, source: StatusSource, uri: Uri) {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        prefs(context).edit().putString("tree_${source.name}", uri.toString()).apply()
    }

    /** Estados disponibles, del más reciente al más antiguo. */
    fun list(context: Context, tree: Uri): List<StatusItem> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val items = context.contentResolver.query(children, projection, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (name.startsWith(".")) continue // .nomedia y archivos temporales
                    val mime = c.getString(2).orEmpty().ifEmpty { mimeFromName(name) }
                    val isVideo = mime.startsWith("video/")
                    if (!isVideo && !mime.startsWith("image/")) continue
                    add(
                        StatusItem(
                            name = name,
                            uri = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)),
                            isVideo = isVideo,
                            mime = mime,
                            modified = c.getLong(3),
                            size = c.getLong(4),
                        )
                    )
                }
            }
        }.orEmpty()
        return items.sortedByDescending { it.modified }
    }

    private fun mimeFromName(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4", "3gp", "mkv" -> "video/mp4"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> ""
    }

    fun savedNames(context: Context): Set<String> =
        prefs(context).getStringSet("saved", emptySet())?.toSet().orEmpty()

    fun markSaved(context: Context, names: Collection<String>) {
        if (names.isEmpty()) return
        // Los estados duran 24 h: basta con recordar los últimos
        val all = (savedNames(context) + names).toList().takeLast(MAX_SAVED_REMEMBERED)
        prefs(context).edit().putStringSet("saved", HashSet(all)).apply()
    }

    /** Copia el estado a la galería: fotos en Pictures/Lumen/Estados, videos en Movies/Lumen/Estados. */
    suspend fun save(context: Context, item: StatusItem): Boolean = withContext(Dispatchers.IO) {
        try {
            val dir = if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            val fileName = "Estado_${item.name}"
            val input = context.contentResolver.openInputStream(item.uri) ?: return@withContext false
            input.use { source ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val collection =
                        if (item.isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, item.mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/Lumen/Estados")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val target = resolver.insert(collection, values) ?: return@withContext false
                    try {
                        resolver.openOutputStream(target)?.use { source.copyTo(it) } ?: error("sin salida")
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        resolver.update(target, values, null, null)
                    } catch (e: Exception) {
                        resolver.delete(target, null, null)
                        throw e
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val folder = File(Environment.getExternalStoragePublicDirectory(dir), "Lumen/Estados").apply { mkdirs() }
                    val file = File(folder, fileName)
                    file.outputStream().use { source.copyTo(it) }
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(item.mime), null)
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "could not save ${item.name}", e)
            false
        }
    }
}

/** Miniaturas de los videos de estados, en memoria. */
object VideoFrames {
    private val cache = LruCache<String, Bitmap>(60)

    suspend fun load(context: Context, uri: Uri): Bitmap? {
        cache.get(uri.toString())?.let { return it }
        return withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 640)
                } else {
                    retriever.getFrameAtTime(500_000)
                }
                frame?.also { cache.put(uri.toString(), it) }
            } catch (e: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
}
