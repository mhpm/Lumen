package com.lumen.downloader.engine

import com.lumen.downloader.util.Platform

/** Información de un video ya analizado por yt-dlp. */
data class MediaInfo(
    val url: String,
    val id: String,
    val title: String,
    val uploader: String?,
    val thumbnail: String?,
    val durationSec: Long,
    val platform: Platform,
    val videoOptions: List<VideoOption>,
    val hasAudio: Boolean,
    val bestAudioBytes: Long?,
    /** Lo que se reproduce en la vista previa; null si el sitio no da un enlace directo. */
    val stream: StreamInfo? = null,
    /** La misma vista previa en calidad estándar (360p), para datos móviles. */
    val lowStream: StreamInfo? = null,
    /** Fotos del post (Instagram). Vacío si no hay. */
    val images: List<ImageItem> = emptyList(),
    /** Subtítulos disponibles para la vista previa (vacío si no tiene). */
    val subtitles: List<SubtitleTrack> = emptyList(),
    /** En un carrusel, la posición (desde 1) del video que se descarga con "Video"; null si no es carrusel. */
    val videoIndex: Int? = null,
    /** Canción: nombre y artista (de YouTube Music); null si no se sabe */
    val track: String? = null,
    val artist: String? = null,
    /** Es música (para buscar su letra al aprender inglés) */
    val isMusic: Boolean = false,
    /** Me gusta (YouTube los da al analizar; null si el autor los oculta) */
    val likes: Long? = null,
    /** Cuándo se publicó (segundos desde 1970); null si no se sabe */
    val publishedAt: Long? = null,
    /**
     * Idioma de la pista de audio que hay que usar en vez de la "original", cuando la original es
     * un señuelo casi en silencio (ver Engine.decoyAudio); null para usar la original.
     */
    val audioLanguage: String? = null,
    /** Página del canal de YouTube que lo subió; null si no es de YouTube */
    val channelUrl: String? = null,
    /** Vino del camino rápido (YouTube directo): la descarga todavía no tiene el análisis de yt-dlp */
    val direct: Boolean = false,
)

/** Un idioma de subtítulos. [url] es un archivo WebVTT. */
data class SubtitleTrack(
    val lang: String,
    val label: String,
    val url: String,
    /** Generados por YouTube (no los subió el autor) */
    val auto: Boolean,
)

data class VideoOption(
    /** null = "mejor disponible" (sitios que no reportan resolución) */
    val height: Int?,
    val fps: Int?,
    val approxBytes: Long?,
) {
    val label: String
        get() = when {
            height == null -> "Mejor calidad"
            height >= 2160 -> "4K"
            height >= 1440 -> "2K"
            else -> "${height}p"
        } + if ((fps ?: 0) > 30) " ${fps}fps" else ""

    val badge: String?
        get() = when {
            height == null -> null
            height >= 2160 -> "Ultra HD"
            height >= 1080 -> "Full HD"
            height >= 720 -> "HD"
            else -> null
        }
}

enum class AudioFormat(val label: String, val ext: String, val kbps: Int?) {
    MP3_320("MP3 · 320 kbps", "mp3", 320),
    MP3_192("MP3 · 192 kbps", "mp3", 192),
    MP3_128("MP3 · 128 kbps", "mp3", 128),
    M4A("M4A · original (rápido)", "m4a", null),
}

/** Lo que el usuario eligió en la hoja de descarga. */
sealed interface DownloadChoice {
    data class Video(val option: VideoOption) : DownloadChoice
    data class Audio(val format: AudioFormat) : DownloadChoice
}

data class SearchResult(
    val id: String,
    val url: String,
    val title: String,
    val channel: String?,
    val durationSec: Long,
    val views: Long?,
    val thumbnail: String?,
    val platform: Platform = Platform.YOUTUBE,
    /** Video corto y vertical (Shorts de YouTube o TikTok). */
    val isShort: Boolean = false,
    /** Lista de reproducción de YouTube (no un video). */
    val isPlaylist: Boolean = false,
    /** Canal de YouTube */
    val isChannel: Boolean = false,
    val subscribers: Long? = null,
    /** Cuándo se publicó (segundos desde 1970, aproximado como en YouTube: "hace 8 días") */
    val publishedAt: Long? = null,
    /** Foto del canal */
    val channelAvatar: String? = null,
    /** Canción: álbum y reproducciones, tal como los da YouTube Music ("9638 M reproducciones") */
    val album: String? = null,
    val plays: String? = null,
    /** Página del canal de YouTube que lo subió (para abrirlo al tocar su foto) */
    val channelUrl: String? = null,
)

/**
 * Enlaces directos para ver un video sin descargarlo. Caducan en unas horas.
 * Si [audioUrl] no es null, video y audio vienen separados y se reproducen juntos.
 */
data class StreamInfo(
    val videoUrl: String,
    val audioUrl: String?,
    val headers: Map<String, String>,
    val width: Int,
    val height: Int,
) {
    val aspect: Float? get() = if (width > 0 && height > 0) width.toFloat() / height else null
}

fun MediaInfo.toSearchResult() = SearchResult(
    id = id.ifBlank { url },
    url = url,
    title = title,
    channel = uploader,
    durationSec = durationSec,
    views = null,
    thumbnail = thumbnail,
    platform = platform,
    isShort = "/shorts/" in url || (stream?.aspect ?: 1f) < 0.9f,
    channelUrl = channelUrl,
)

/** Una foto de un post. [index] es su posición en el carrusel (desde 0). */
/**
 * Un elemento de un post: una foto, o un video si es un carrusel con videos.
 * [index] es su posición en el post (desde 0); [url] es la foto, o la miniatura si es video.
 */
data class ImageItem(
    val index: Int,
    val url: String,
    val width: Int,
    val height: Int,
    val isVideo: Boolean = false,
    val durationSec: Long = 0,
)

/** Contenido de una playlist de YouTube. */
data class PlaylistContent(
    val title: String,
    val channel: String?,
    val items: List<SearchResult>,
)

/**
 * Secciones de un canal de YouTube ([path] es la pestaña en la web). Inicio no se pide a YouTube
 * (yt-dlp solo da enlaces): se arma con lo primero de Videos, Shorts y Playlists.
 */
enum class ChannelTab(val label: String, val path: String) {
    HOME("Inicio", "featured"),
    VIDEOS("Videos", "videos"),
    SHORTS("Shorts", "shorts"),
    PLAYLISTS("Playlists", "playlists"),
    RELEASES("Álbumes", "releases"),
}

/** Secciones de la cuenta de YouTube del usuario (necesitan iniciar sesión). */
enum class AccountFeed(val label: String, val url: String) {
    RECOMMENDED("Para ti", "https://www.youtube.com/feed/recommended"),
    SUBSCRIPTIONS("Suscripciones", "https://www.youtube.com/feed/subscriptions"),
    HISTORY("Historial", "https://www.youtube.com/feed/history"),
    WATCH_LATER("Ver más tarde", "https://www.youtube.com/playlist?list=WL"),
    LIKED("Me gusta", "https://www.youtube.com/playlist?list=LL"),
    PLAYLISTS("Mis playlists", "https://www.youtube.com/feed/playlists"),
    CHANNELS("Mis canales", "https://www.youtube.com/feed/channels"),
}

data class ChannelInfo(
    val name: String,
    val handle: String?,
    val subscribers: Long?,
    val avatar: String?,
)

data class ChannelPage(
    val info: ChannelInfo,
    val items: List<SearchResult>,
    val endReached: Boolean,
)
