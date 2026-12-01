package com.lumen.downloader.library

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.lumen.downloader.download.DlStatus
import com.lumen.downloader.download.DownloadItem
import com.lumen.downloader.download.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Única puerta a la biblioteca. Es independiente del historial de descargas: limpiar el
 * historial no quita nada de aquí. Todo es seguro de llamar desde el hilo principal.
 */
object Library {
    // Límite de parámetros de SQLite en Android 11 o menor
    private const val SQL_CHUNK = 900

    private lateinit var app: Context
    private lateinit var dao: LibraryDao

    /** Evita que una sincronización y una descarga que termina se pisen. */
    private val mutex = Mutex()

    fun init(context: Context) {
        app = context.applicationContext
        dao = Room.databaseBuilder<LibraryDatabase>(app, "library.db")
            .setDriver(AndroidSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
            .dao()
    }

    // ---------------------------------------------------------------- Archivos

    fun observeMedia(): Flow<List<MediaEntry>> = dao.observeMedia()

    suspend fun allMedia(): List<MediaEntry> = dao.allMedia()

    suspend fun findByUri(uri: String): MediaEntry? = dao.findByUri(uri)

    /** Agrega o actualiza por URI, conservando favorito y listas. */
    suspend fun add(entry: MediaEntry) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val duration = entry.durationMs.takeIf { it > 0 } ?: MediaFiles.durationMs(app, entry.uri)
            val old = dao.findByUri(entry.uri)
            if (old == null) {
                dao.insertMedia(entry.copy(durationMs = duration))
            } else {
                dao.updateMedia(
                    entry.copy(
                        id = old.id, isFavorite = old.isFavorite, addedAt = old.addedAt,
                        durationMs = duration,
                    )
                )
            }
        }
    }

    /**
     * Pone la biblioteca al día:
     *  1. importa las descargas completadas que falten (con su portada y calidad),
     *  2. agrega lo que haya en las carpetas de Lumen y no esté registrado,
     *  3. quita lo que se haya borrado desde otra app.
     */
    suspend fun sync() = withContext(Dispatchers.IO) {
        Downloads.awaitLoaded()
        mutex.withLock {
            val known = dao.allMedia().associateBy { it.uri }.toMutableMap()

            Downloads.items.value
                .filter { it.status == DlStatus.DONE }
                .forEach { item ->
                    val entry = item.toMediaEntry() ?: return@forEach
                    if (entry.uri !in known && MediaFiles.exists(app, entry.uri)) {
                        val complete = entry.copy(durationMs = MediaFiles.durationMs(app, entry.uri))
                        dao.insertMedia(complete)
                        known[complete.uri] = complete
                    }
                }

            val onDisk = MediaFiles.scan(app)
            onDisk.forEach { found ->
                val current = known[found.uri]
                if (current == null) {
                    dao.insertMedia(found)
                } else if (current.durationMs <= 0 && found.durationMs > 0) {
                    dao.updateMedia(current.copy(durationMs = found.durationMs))
                }
            }

            val onDiskUris = onDisk.mapTo(HashSet()) { it.uri }
            val gone = known.values
                .filter { it.uri !in onDiskUris && !MediaFiles.exists(app, it.uri) }
                .map { it.id }
            gone.chunked(SQL_CHUNK).forEach { dao.deleteMedia(it) }
        }
    }

    /**
     * Borra los archivos del teléfono y sus registros (biblioteca, listas e historial).
     * Devuelve los que SÍ se pudieron borrar.
     */
    suspend fun deleteFiles(entries: List<MediaEntry>): List<MediaEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val deleted = entries.filter { MediaFiles.delete(app, it.uri) }
            deleted.map { it.id }.chunked(SQL_CHUNK).forEach { dao.deleteMedia(it) }
            Downloads.forgetFiles(deleted.mapTo(HashSet()) { it.uri })
            deleted
        }
    }

    suspend fun toggleFavorite(id: String) = dao.toggleFavorite(id)

    suspend fun setFavorite(ids: List<String>, favorite: Boolean) {
        ids.chunked(SQL_CHUNK).forEach { dao.setFavorite(it, favorite) }
    }

    // ---------------------------------------------------------------- Listas

    fun observePlaylists(): Flow<List<PlaylistSummary>> = dao.observePlaylists()

    fun observePlaylistMedia(playlistId: Long): Flow<List<MediaEntry>> =
        dao.observePlaylistMedia(playlistId)

    suspend fun createPlaylist(name: String): Long = dao.insertPlaylist(Playlist(name = name))

    suspend fun renamePlaylist(id: Long, name: String) = dao.renamePlaylist(id, name)

    suspend fun deletePlaylist(id: Long) = dao.deletePlaylist(id)

    suspend fun addToPlaylist(playlistId: Long, mediaIds: List<String>): Int =
        dao.addToPlaylist(playlistId, mediaIds)

    suspend fun removeFromPlaylist(playlistId: Long, mediaId: String) =
        dao.removeItem(playlistId, mediaId)

    suspend fun moveInPlaylist(playlistId: Long, mediaId: String, offset: Int) =
        dao.moveInPlaylist(playlistId, mediaId, offset)
}

fun DownloadItem.toMediaEntry(): MediaEntry? {
    val uri = fileUri ?: return null
    return MediaEntry(
        id = id,
        uri = uri,
        title = title,
        isAudio = isAudio,
        platform = platform,
        qualityLabel = qualityLabel,
        thumbnail = thumbnail,
        mime = mime,
        sizeBytes = sizeBytes ?: 0L,
        durationMs = 0L,
        addedAt = createdAt,
    )
}
