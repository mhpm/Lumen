package com.lumen.downloader.library

import androidx.room3.AutoMigration
import androidx.room3.ColumnInfo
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
    /** Carpeta de la biblioteca (null = sin carpeta). Un archivo está en una sola carpeta. */
    val folderId: Long? = null,
) {
    val details: String
        get() = listOf(platform.takeIf { it != Platform.OTHER }?.label.orEmpty(), qualityLabel)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifEmpty { if (isAudio) "Audio" else "Video" }
}

/** Carpeta para ordenar la biblioteca. Borrarla no borra sus archivos. */
@Entity(tableName = "folders")
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

data class FolderSummary(
    @Embedded val folder: Folder,
    val itemCount: Int,
    val cover: String?,
)

/** Etiqueta con color (un archivo puede tener varias). */
@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class Tag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Color ARGB */
    val color: Long,
)

@Entity(
    tableName = "media_tags",
    primaryKeys = ["mediaId", "tagId"],
    foreignKeys = [
        ForeignKey(entity = MediaEntry::class, parentColumns = ["id"], childColumns = ["mediaId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tagId")],
)
data class MediaTag(val mediaId: String, val tagId: Long)

/** Palabra guardada al aprender inglés, con la frase donde apareció. */
@Entity(tableName = "saved_words")
data class SavedWord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val word: String,
    val translation: String,
    val sentence: String,
    val sentenceTranslation: String?,
    val videoUrl: String,
    val videoTitle: String,
    val timeMs: Long,
    val createdAt: Long = System.currentTimeMillis(),
    /** Repaso (tarjetas): en qué caja va (0 = nueva o fallada; sube cada vez que la sabes) */
    @ColumnInfo(defaultValue = "0") val box: Int = 0,
    /** Cuándo toca repasarla (milisegundos); 0 = ya */
    @ColumnInfo(defaultValue = "0") val dueAt: Long = 0,
)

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

    // ------------------------------------------------------------ Carpetas

    @Query(
        """
        SELECT f.*,
            (SELECT COUNT(*) FROM media m WHERE m.folderId = f.id) AS itemCount,
            (SELECT m.thumbnail FROM media m WHERE m.folderId = f.id AND m.thumbnail IS NOT NULL
                ORDER BY m.addedAt DESC LIMIT 1) AS cover
        FROM folders f ORDER BY f.name COLLATE NOCASE
        """
    )
    fun observeFolders(): Flow<List<FolderSummary>>

    @Insert
    suspend fun insertFolder(folder: Folder): Long

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun renameFolder(id: Long, name: String)

    @Query("UPDATE media SET folderId = NULL WHERE folderId = :id")
    suspend fun emptyFolder(id: Long)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun removeFolder(id: Long)

    /** Borra la carpeta; sus archivos quedan sin carpeta. */
    @Transaction
    suspend fun deleteFolder(id: Long) {
        emptyFolder(id)
        removeFolder(id)
    }

    @Query("UPDATE media SET folderId = :folderId WHERE id IN (:ids)")
    suspend fun moveToFolder(ids: List<String>, folderId: Long?)

    // ------------------------------------------------------------ Etiquetas

    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE")
    fun observeTags(): Flow<List<Tag>>

    @Query("SELECT * FROM media_tags")
    fun observeMediaTags(): Flow<List<MediaTag>>

    @Query("SELECT COUNT(*) FROM tags")
    suspend fun tagCount(): Int

    @Insert
    suspend fun insertTag(tag: Tag): Long

    @Query("UPDATE tags SET name = :name WHERE id = :id")
    suspend fun renameTag(id: Long, name: String)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun deleteTag(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMediaTags(items: List<MediaTag>)

    @Query("DELETE FROM media_tags WHERE tagId = :tagId AND mediaId IN (:ids)")
    suspend fun removeMediaTags(tagId: Long, ids: List<String>)

    // ------------------------------------------------------------ Mis palabras

    @Query("SELECT * FROM saved_words ORDER BY createdAt DESC")
    fun observeWords(): Flow<List<SavedWord>>

    @Insert
    suspend fun insertWord(word: SavedWord): Long

    @Query("DELETE FROM saved_words WHERE id = :id")
    suspend fun deleteWord(id: Long)

    @Query("UPDATE saved_words SET box = :box, dueAt = :dueAt WHERE id = :id")
    suspend fun scheduleWord(id: Long, box: Int, dueAt: Long)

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
@Database(
    entities = [MediaEntry::class, Playlist::class, PlaylistItem::class, Folder::class, Tag::class, MediaTag::class, SavedWord::class],
    version = 4,
    // 1 → 2: carpetas y etiquetas (tablas nuevas y la columna folderId). Room la genera sola.
    // 2 → 3: palabras guardadas al aprender inglés (tabla nueva).
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
}
