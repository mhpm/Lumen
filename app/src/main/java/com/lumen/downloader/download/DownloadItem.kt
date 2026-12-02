package com.lumen.downloader.download

import com.lumen.downloader.util.Platform
import org.json.JSONObject

enum class DlStatus { QUEUED, DOWNLOADING, PROCESSING, PAUSED, DONE, FAILED;
    val isActive get() = this == QUEUED || this == DOWNLOADING || this == PROCESSING
}

data class DownloadItem(
    val id: String,
    val url: String,
    val title: String,
    val thumbnail: String?,
    val platform: Platform,
    val isAudio: Boolean,
    val qualityLabel: String,
    val height: Int?,
    val audioFormat: String?, // nombre de AudioFormat
    val status: DlStatus,
    val progress: Float = 0f, // 0..1
    val stage: String? = null, // "Video", "Audio", "Convirtiendo a MP3…"
    val speed: String? = null,
    val etaSec: Long = 0,
    val sizeBytes: Long? = null,
    val fileUri: String? = null,
    val mime: String? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Posición (desde 1) dentro de un carrusel de Instagram; null si es una publicación normal */
    val playlistIndex: Int? = null,
    /** Preparar Aprender inglés al terminar (transcripción o letra + traducción) */
    val learn: Boolean = false,
    /** Pista de audio a bajar en vez de la "original", cuando esa es un señuelo casi mudo */
    val audioLanguage: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("url", url); put("title", title); put("thumbnail", thumbnail)
        put("platform", platform.name); put("isAudio", isAudio); put("qualityLabel", qualityLabel)
        put("height", height ?: -1); put("audioFormat", audioFormat); put("status", status.name)
        put("progress", progress.toDouble()); put("sizeBytes", sizeBytes ?: -1)
        put("fileUri", fileUri); put("mime", mime); put("error", error); put("createdAt", createdAt)
        put("playlistIndex", playlistIndex ?: -1)
        put("learn", learn)
        audioLanguage?.let { put("audioLanguage", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = DownloadItem(
            id = o.getString("id"),
            url = o.getString("url"),
            title = o.optString("title"),
            thumbnail = o.optString("thumbnail").takeIf { it.isNotBlank() && it != "null" },
            platform = runCatching { Platform.valueOf(o.optString("platform")) }.getOrDefault(Platform.OTHER),
            isAudio = o.optBoolean("isAudio"),
            qualityLabel = o.optString("qualityLabel"),
            height = o.optInt("height", -1).takeIf { it > 0 },
            audioFormat = o.optString("audioFormat").takeIf { it.isNotBlank() && it != "null" },
            status = runCatching { DlStatus.valueOf(o.optString("status")) }.getOrDefault(DlStatus.FAILED),
            progress = o.optDouble("progress", 0.0).toFloat(),
            sizeBytes = o.optLong("sizeBytes", -1).takeIf { it > 0 },
            fileUri = o.optString("fileUri").takeIf { it.isNotBlank() && it != "null" },
            mime = o.optString("mime").takeIf { it.isNotBlank() && it != "null" },
            error = o.optString("error").takeIf { it.isNotBlank() && it != "null" },
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            playlistIndex = o.optInt("playlistIndex", -1).takeIf { it > 0 },
            learn = o.optBoolean("learn", false),
            audioLanguage = o.optString("audioLanguage").takeIf { it.isNotBlank() && it != "null" },
        )
    }
}
