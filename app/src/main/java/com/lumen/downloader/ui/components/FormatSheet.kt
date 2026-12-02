package com.lumen.downloader.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumen.downloader.engine.AudioFormat
import com.lumen.downloader.engine.DownloadChoice
import com.lumen.downloader.engine.EngineStatus
import com.lumen.downloader.engine.ImageItem
import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.ui.SheetState
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt
import com.lumen.downloader.util.Platform

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormatSheet(
    state: SheetState,
    engine: EngineStatus = EngineStatus.Ready(null),
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    /** El último valor: si se prepara Aprender inglés */
    onDownload: (MediaInfo, DownloadChoice, Boolean) -> Unit,
    onPreview: (MediaInfo) -> Unit = {},
    onSaveImages: (MediaInfo, List<ImageItem>) -> Unit = { _, _ -> },
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Lumen.Surface,
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(40.dp, 4.dp).clip(CircleShape).background(Lumen.Stroke))
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            AnimatedContent(targetState = state, contentKey = { it::class }, label = "sheet") { s ->
                when (s) {
                    is SheetState.Loading -> LoadingContent(s, engine)
                    is SheetState.Error -> ErrorContent(s, onRetry, onDismiss)
                    is SheetState.Ready -> ReadyContent(s.info, onDownload, onPreview, onSaveImages)
                }
            }
        }
    }
}

@Composable
private fun LoadingContent(s: SheetState.Loading, engine: EngineStatus) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (s.previewThumb != null) {
                Thumb(s.previewThumb, Modifier.size(112.dp, 63.dp))
            } else {
                Skeleton(Modifier.size(112.dp, 63.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                if (s.previewTitle != null) {
                    Text(s.previewTitle, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else {
                    Skeleton(Modifier.fillMaxWidth().height(14.dp))
                    Spacer(Modifier.height(8.dp))
                    Skeleton(Modifier.fillMaxWidth(0.6f).height(12.dp))
                }
                Spacer(Modifier.height(6.dp))
                PlatformBadge(Platform.fromUrl(s.url))
            }
        }
        Spacer(Modifier.height(22.dp))
        Text(
            when (engine) {
                is EngineStatus.Updating -> "Actualizando el motor de descarga (una vez al día). Enseguida sigue…"
                EngineStatus.Starting -> "Preparando el motor de descarga…"
                else -> "Analizando calidades disponibles…"
            },
            color = Lumen.TextMid, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            Modifier.fillMaxWidth().clip(CircleShape),
            color = Lumen.Violet, trackColor = Lumen.SurfaceHigh,
        )
        Spacer(Modifier.height(18.dp))
        repeat(3) {
            Skeleton(Modifier.fillMaxWidth().height(54.dp), RoundedCornerShape(16.dp))
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ErrorContent(s: SheetState.Error, onRetry: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(Lumen.Danger.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.ErrorOutline, null, tint = Lumen.Danger, modifier = Modifier.size(32.dp)) }
        Spacer(Modifier.height(14.dp))
        Text("No se pudo leer el enlace", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(s.message, color = Lumen.TextMid, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        Text(s.url, color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cerrar", Modifier.weight(1f), onClick = onClose)
            GradientButton("Reintentar", Modifier.weight(1f), icon = Icons.Rounded.Refresh, height = 48.dp, onClick = onRetry)
        }
    }
}

@Composable
private fun ReadyContent(
    info: MediaInfo,
    onDownload: (MediaInfo, DownloadChoice, Boolean) -> Unit,
    onPreview: (MediaInfo) -> Unit,
    onSaveImages: (MediaInfo, List<ImageItem>) -> Unit,
) {
    val canVideo = info.videoOptions.isNotEmpty()
    // Un post solo con fotos, o un carrusel, abre directo la selección de su contenido
    var photos by remember { mutableStateOf(info.images.isNotEmpty() && (!canVideo || info.images.size > 1)) }
    if (photos) {
        PhotosContent(info, onSaveImages, onBack = if (canVideo) ({ photos = false }) else null)
        return
    }
    var audioMode by remember { mutableStateOf(!canVideo) }
    var videoSel by remember { mutableStateOf(info.videoOptions.firstOrNull { (it.height ?: 0) <= 1080 } ?: info.videoOptions.firstOrNull()) }
    var audioSel by remember { mutableStateOf(AudioFormat.MP3_192) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { com.lumen.downloader.util.Prefs(context) }
    // Solo si hay de dónde aprender: subtítulos en inglés o una canción (letra)
    val canLearn = info.platform == Platform.YOUTUBE && com.lumen.downloader.learn.Transcripts.canLearn(info)
    var learn by remember { mutableStateOf(prefs.learnOnDownload) }

    Column {
        // Encabezado
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(info.thumbnail, Modifier.size(120.dp, 68.dp)) { DurationTag(Fmt.duration(info.durationSec)) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(info.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlatformBadge(info.platform)
                    info.uploader?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(it, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (info.stream != null) {
            Spacer(Modifier.height(14.dp))
            GhostButton("Ver antes de descargar", Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow) { onPreview(info) }
        }
        if (info.images.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            val label = if (info.images.any { it.isVideo }) "Elegir del carrusel (${postCountLabel(info.images)})"
            else "Fotos del post (${info.images.size})"
            GhostButton(label, Modifier.fillMaxWidth(), icon = Icons.Rounded.PhotoLibrary) { photos = true }
        }

        Spacer(Modifier.height(20.dp))

        // Selector Video / Audio
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Lumen.Bg).padding(4.dp),
        ) {
            ModeTab("Video", Icons.Rounded.Movie, selected = !audioMode, enabled = canVideo, Modifier.weight(1f)) { audioMode = false }
            ModeTab("Audio MP3", Icons.Rounded.MusicNote, selected = audioMode, enabled = true, Modifier.weight(1f)) { audioMode = true }
        }

        Spacer(Modifier.height(14.dp))
        Text(if (audioMode) "Formato de audio" else "Calidad de video", color = Lumen.TextMid, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(8.dp))

        Column(
            Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (audioMode) {
                AudioFormat.entries.forEach { f ->
                    val size = f.kbps?.let { kb -> if (info.durationSec > 0) info.durationSec * kb * 1000 / 8 else null }
                        ?: info.bestAudioBytes
                    OptionRow(
                        title = f.label,
                        badge = if (f == AudioFormat.MP3_320) "Máxima" else null,
                        size = Fmt.bytes(size),
                        selected = audioSel == f,
                    ) { audioSel = f }
                }
            } else {
                info.videoOptions.forEach { o ->
                    OptionRow(title = o.label, badge = o.badge, size = Fmt.bytes(o.approxBytes), selected = videoSel == o) { videoSel = o }
                }
            }
        }

        if (canLearn) {
            Spacer(Modifier.height(12.dp))
            LearnToggle(learn) {
                learn = it
                prefs.learnOnDownload = it // se recuerda para la próxima
            }
        }

        Spacer(Modifier.height(18.dp))
        val label = if (audioMode) "Descargar ${audioSel.ext.uppercase()}"
        else "Descargar ${videoSel?.label ?: ""}".trim()
        GradientButton(label, Modifier.fillMaxWidth(), icon = Icons.Rounded.Download, height = 56.dp) {
            val withLesson = canLearn && learn
            if (audioMode) onDownload(info, DownloadChoice.Audio(audioSel), withLesson)
            else videoSel?.let { onDownload(info, DownloadChoice.Video(it), withLesson) }
        }
    }
}

/** Interruptor para guardar también lo necesario para Aprender inglés. */
@Composable
private fun LearnToggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (checked) Lumen.AccentSoft else androidx.compose.ui.graphics.SolidColor(Lumen.SurfaceHigh))
            .clickable { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.School, null, tint = if (checked) Lumen.Violet else Lumen.TextLow, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Preparar para aprender inglés", style = MaterialTheme.typography.titleSmall, color = Lumen.TextHigh)
            Text(
                if (checked) "Guarda la transcripción o letra traducida para usarla sin internet"
                else "Solo se descarga para ver o escuchar",
                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
            )
        }
        androidx.compose.material3.Switch(
            checked = checked, onCheckedChange = onChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Lumen.Violet, checkedThumbColor = Color.White),
        )
    }
}

@Composable
private fun ModeTab(text: String, icon: ImageVector, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(if (selected) Modifier.background(Lumen.Accent) else Modifier)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val c = when {
            selected -> Color.White
            enabled -> Lumen.TextMid
            else -> Lumen.TextLow.copy(alpha = 0.5f)
        }
        Icon(icon, null, tint = c, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = c, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun OptionRow(title: String, badge: String?, size: String, selected: Boolean, onClick: () -> Unit) {
    val border by animateColorAsState(if (selected) Lumen.Violet else Lumen.Stroke, label = "border")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Lumen.AccentSoft else androidx.compose.ui.graphics.SolidColor(Lumen.SurfaceHigh))
            .border(1.dp, border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .then(if (selected) Modifier.background(Lumen.Accent) else Modifier.border(2.dp, Lumen.TextLow, CircleShape)),
            contentAlignment = Alignment.Center,
        ) { if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = Lumen.TextHigh)
        badge?.let {
            Spacer(Modifier.width(8.dp))
            Text(
                it, Modifier.clip(RoundedCornerShape(6.dp)).background(Lumen.Violet.copy(alpha = 0.2f)).padding(horizontal = 6.dp, vertical = 2.dp),
                color = Lumen.Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.weight(1f))
        if (size.isNotBlank()) Text("≈ $size", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
    }
}
