package com.lumen.downloader.library

import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import androidx.room3.Update
import com.lumen.downloader.util.Platform
import kotlinx.coroutines.flow.Flow

/** Un archivo de la biblioteca (música o video guardado en el teléfono). */
@Entity(tableName = "media", indices = [Index(value = ["uri"], unique = true)])
data class MediaEntry(
    @PrimaryKey val id: String,
    val uri: String,
    val title: String,
    val isAudio: Boolean,
    val platform: Platform,
    val qualityLabel: String,
    val thumbnail: String?,
    val mime: String?,
    val sizeBytes: Long,
    val durationMs: Long,
    val addedAt: Long,
    val isFavorite: Boolean = false,
) {
    val details: String
        get() = listOf(platform.takeIf { it != Platform.OTHER }?.label.orEmpty(), qualityLabel)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifEmpty { if (isAudio) "Audio" else "Video" }
}

@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Relación lista ↔ archivo. Se borra sola si se elimina la lista o el archivo. */
@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "mediaId"],
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class, parentColumns = ["id"], childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MediaEntry::class, parentColumns = ["id"], childColumns = ["mediaId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("mediaId")],
)
data class PlaylistItem(
    val playlistId: Long,
    val mediaId: String,
    val position: Int,
)

data class PlaylistSummary(
    @Embedded val playlist: Playlist,
    val itemCount: Int,
    val cover: String?,
)

@Dao
interface LibraryDao {
    // ------------------------------------------------------------ Archivos

    @Query("SELECT * FROM media ORDER BY addedAt DESC")
    fun observeMedia(): Flow<List<MediaEntry>>

    @Query("SELECT * FROM media ORDER BY addedAt DESC")
    suspend fun allMedia(): List<MediaEntry>

    @Query("SELECT * FROM media WHERE uri = :uri LIMIT 1")
    suspend fun findByUri(uri: String): MediaEntry?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMedia(entry: MediaEntry)

    @Update
    suspend fun updateMedia(entry: MediaEntry)

    @Query("UPDATE media SET isFavorite = NOT isFavorite WHERE id = :id")
    suspend fun toggleFavorite(id: String)

    @Query("UPDATE media SET isFavorite = :favorite WHERE id IN (:ids)")
    suspend fun setFavorite(ids: List<String>, favorite: Boolean)

    @Query("DELETE FROM media WHERE id IN (:ids)")
    suspend fun deleteMedia(ids: List<String>)

    // ------------------------------------------------------------ Listas

    @Query(
        """
        SELECT p.*,
            (SELECT COUNT(*) FROM playlist_items i WHERE i.playlistId = p.id) AS itemCount,
            (SELECT m.thumbnail FROM playlist_items i JOIN media m ON m.id = i.mediaId
                WHERE i.playlistId = p.id AND m.thumbnail IS NOT NULL
                ORDER BY i.position LIMIT 1) AS cover
        FROM playlists p ORDER BY p.createdAt DESC
        """
    )
    fun observePlaylists(): Flow<List<PlaylistSummary>>

    @Query(
        """
        SELECT m.* FROM media m JOIN playlist_items i ON i.mediaId = m.id
        WHERE i.playlistId = :playlistId ORDER BY i.position
        """
    )
    fun observePlaylistMedia(playlistId: Long): Flow<List<MediaEntry>>

    @Insert
    suspend fun insertPlaylist(playlist: Playlist): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY position")
    suspend fun itemsOf(playlistId: Long): List<PlaylistItem>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItem(item: PlaylistItem)

    @Update
    suspend fun updateItem(item: PlaylistItem)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND mediaId = :mediaId")
    suspend fun removeItem(playlistId: Long, mediaId: String)

    /** Agrega al final, sin repetir. Devuelve cuántos se agregaron. */
    @Transaction
    suspend fun addToPlaylist(playlistId: Long, mediaIds: List<String>): Int {
        val current = itemsOf(playlistId)
        val existing = current.mapTo(HashSet()) { it.mediaId }
        var position = (current.maxOfOrNull { it.position } ?: -1) + 1
        val fresh = mediaIds.distinct().filterNot { it in existing }
        fresh.forEach { insertItem(PlaylistItem(playlistId, it, position++)) }
        return fresh.size
    }

    /** Sube (-1) o baja (+1) un elemento dentro de la lista. */
    @Transaction
    suspend fun moveInPlaylist(playlistId: Long, mediaId: String, offset: Int) {
        val items = itemsOf(playlistId).toMutableList()
        val from = items.indexOfFirst { it.mediaId == mediaId }
        val to = from + offset
        if (from < 0 || to !in items.indices) return
        items.add(to, items.removeAt(from))
        // Renumera todo para que no queden huecos ni posiciones repetidas
        items.forEachIndexed { index, item -> updateItem(item.copy(position = index)) }
    }
}

// Al cambiar las tablas: subir la versión y añadir una migración (nunca borrar los datos)
@Database(entities = [MediaEntry::class, Playlist::class, PlaylistItem::class], version = 1)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
}
