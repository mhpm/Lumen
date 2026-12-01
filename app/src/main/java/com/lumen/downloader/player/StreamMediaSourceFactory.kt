package com.lumen.downloader.player

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import java.io.File
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/** Subtítulos ya descargados para la vista previa. */
data class PreviewSubtitle(val lang: String, val file: File)

/** Datos extra de un video de internet que viajan dentro del MediaItem hasta el servicio. */
internal object StreamExtras {
    const val IS_STREAM = "lumen_stream"
    const val AUDIO_URL = "lumen_audio_url"
    const val HEADERS = "lumen_headers"
    const val SUBTITLE_URI = "lumen_subtitle_uri"
    const val SUBTITLE_LANG = "lumen_subtitle_lang"

    fun create(audioUrl: String?, headers: Map<String, String>, subtitle: PreviewSubtitle? = null) = Bundle().apply {
        putBoolean(IS_STREAM, true)
        audioUrl?.let { putString(AUDIO_URL, it) }
        subtitle?.let {
            putString(SUBTITLE_URI, Uri.fromFile(it.file).toString())
            putString(SUBTITLE_LANG, it.lang)
        }
        putBundle(HEADERS, Bundle().apply { headers.forEach { (k, v) -> putString(k, v) } })
    }
}

/**
 * Los archivos del teléfono se reproducen como siempre. Los videos de internet (vista previa)
 * llevan sus cabeceras y, si YouTube da video y audio por separado, se reproducen juntos.
 */
@OptIn(UnstableApi::class)
internal class StreamMediaSourceFactory(private val context: Context) : MediaSource.Factory {
    private val default = DefaultMediaSourceFactory(context)

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory {
        default.setDrmSessionManagerProvider(provider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory {
        default.setLoadErrorHandlingPolicy(policy)
        return this
    }

    override fun getSupportedTypes(): IntArray = default.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val extras = mediaItem.requestMetadata.extras
        if (extras == null || !extras.getBoolean(StreamExtras.IS_STREAM)) return default.createMediaSource(mediaItem)

        val headers = extras.getBundle(StreamExtras.HEADERS)
        val properties = headers?.keySet()?.associateWith { headers.getString(it).orEmpty() }.orEmpty()
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(properties.filterKeys { !it.equals("User-Agent", true) })
        properties.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { http.setUserAgent(it.value) }

        val factory = ProgressiveMediaSource.Factory(http)
        val subtitleUri = extras.getString(StreamExtras.SUBTITLE_URI)
        val video = if (subtitleUri == null) {
            factory.createMediaSource(mediaItem)
        } else {
            // El archivo de subtítulos ya está descargado en el teléfono. DefaultMediaSourceFactory lo
            // une al video y lo interpreta igual que Media3 hace con cualquier subtítulo externo.
            val subtitle = MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitleUri))
                .setMimeType(MimeTypes.TEXT_VTT)
                .setLanguage(extras.getString(StreamExtras.SUBTITLE_LANG))
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http))
                .createMediaSource(mediaItem.buildUpon().setSubtitleConfigurations(listOf(subtitle)).build())
        }
        val audio = extras.getString(StreamExtras.AUDIO_URL)?.let { factory.createMediaSource(MediaItem.fromUri(it)) }
        return if (audio != null) MergingMediaSource(video, audio) else video
    }
}
