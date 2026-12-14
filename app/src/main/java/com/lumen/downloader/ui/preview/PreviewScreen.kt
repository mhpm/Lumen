package com.lumen.downloader.ui.preview

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.semantics.Role
import com.lumen.downloader.ui.screens.ChannelAvatar
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.School
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lumen.downloader.learn.Transcripts
import com.lumen.downloader.ui.learn.LearnPanel
import com.lumen.downloader.ui.learn.LearnViewModel
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.text.font.FontWeight
import androidx.media3.ui.compose.state.rememberPresentationState
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.player.PreviewPlaybackState
import com.lumen.downloader.ui.InfoResult
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.components.Pill
import com.lumen.downloader.ui.components.PlatformBadge
import com.lumen.downloader.ui.components.PlatformMark
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.player.ImmersiveMode
import com.lumen.downloader.ui.player.KeepScreenOn
import com.lumen.downloader.ui.player.SeekBar
import com.lumen.downloader.ui.player.rememberPipController
import com.lumen.downloader.ui.player.rememberProgress
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt
import com.lumen.downloader.util.openInOfficialApp
import com.lumen.downloader.util.shareLink
import kotlinx.coroutines.delay

/** Superficie de video que conserva la proporción. [cover] tapa hasta el primer cuadro. */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoSurface(
    player: Player?,
    aspect: Float?,
    modifier: Modifier = Modifier,
    cover: @Composable () -> Unit = {},
) {
    val presentation = rememberPresentationState(player)
    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val ratio = aspect ?: (16f / 9f)
        val wideContainer = maxWidth / maxHeight > ratio
        PlayerSurface(player = player, modifier = Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = wideContainer))
        if (presentation.coverSurface) cover()
    }
}

/** Ver un video de internet antes de decidir si se descarga. */
@Composable
fun PreviewScreen(vm: MainViewModel, item: SearchResult) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val infos by vm.infos.collectAsStateWithLifecycle()
    // Se reproduce en el servicio de Lumen: sigue con la pantalla bloqueada y al navegar por la app
    val connection = vm.playerConnection
    val player by connection.player.collectAsStateWithLifecycle()
    val session by connection.state.collectAsStateWithLifecycle()
    // El reproductor puede estar sonando otra cosa (música): solo cuenta si es este video
    val mine = session.mediaId != null && connection.isStreaming(item.url)
    val playback = PreviewPlaybackState(
        isPlaying = mine && session.isPlaying,
        showPlayButton = !mine || session.showPlayButton,
        isBuffering = mine && session.isBuffering,
        aspect = if (mine) session.aspectRatio else null,
        error = if (mine) session.error else null,
    )

    val result = infos[item.url]
    val info = (result as? InfoResult.Ready)?.info
    // HD con Wi-Fi; calidad estándar con datos móviles (si el ahorro está activado)
    val stream = remember(info) { info?.let(vm::streamFor) }
    val savingData = stream != null && info?.stream != null && stream !== info.stream
    val title = info?.title ?: item.title.ifBlank { "Cargando…" }
    val platform = info?.platform ?: item.platform
    val thumbnail = info?.thumbnail ?: item.thumbnail
    val aspect = playback.aspect ?: stream?.aspect

    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var learning by rememberSaveable { mutableStateOf(false) }
    val learnVm: LearnViewModel = viewModel()
    var controls by remember { mutableStateOf(true) }

    LaunchedEffect(item.url) { vm.resolve(item.url) }
    LaunchedEffect(item.url, stream) { if (info != null && stream != null) vm.playPreview(item.url, info, stream) }
    val playOrPause: () -> Unit = {
        if (mine) connection.togglePlay() else if (info != null && stream != null) vm.playPreview(item.url, info, stream)
    }
    val subtitleChoice by vm.previewSubtitle.collectAsStateWithLifecycle()
    val subtitles = subtitleChoice?.takeIf { it.key == item.url }
    var subtitleMenu by remember { mutableStateOf(false) }
    // Calidad real de lo que suena (o la elegida, mientras arranca)
    val quality = (if (mine) session.videoHeight else 0).takeIf { it > 0 } ?: stream?.height?.takeIf { it > 0 }
    LaunchedEffect(controls, playback.isPlaying) {
        if (controls && playback.isPlaying) {
            delay(3_000)
            controls = false
        }
    }
    // Pantalla completa: horizontal si el video es horizontal; los verticales llenan la pantalla tal cual
    LaunchedEffect(fullscreen, aspect) {
        activity?.requestedOrientation = when {
            !fullscreen -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            (aspect ?: 1.78f) > 1.05f -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }
    DisposableEffect(activity) {
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    BackHandler { if (fullscreen) fullscreen = false else vm.closePreview() }
    // Ventana flotante: con el botón, o sola al salir al inicio mientras suena (como el reproductor)
    val pip = rememberPipController(aspect, autoEnter = playback.isPlaying && stream != null)
    KeepScreenOn(playback.isPlaying)
    ImmersiveMode(enabled = fullscreen && !pip.isInPip)

    val videoArea: @Composable (Modifier) -> Unit = { modifier ->
        Box(
            modifier.background(Color.Black).pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controls = !controls },
                    onDoubleTap = { if (it.x < size.width / 2) connection.seekBack() else connection.seekForward() },
                )
            }
        ) {
            VideoSurface(player.takeIf { stream != null && mine }, aspect, Modifier.fillMaxSize()) {
                Thumb(thumbnail, Modifier.fillMaxSize(), corner = 0.dp)
            }
            // Subtítulos: encima del video, más arriba cuando se ven los controles
            val cues = if (mine) session.cues else null
            if (cues != null) {
                Text(
                    cues, color = Color.White, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .padding(start = 24.dp, end = 24.dp, bottom = if (controls) 64.dp else 20.dp)
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            val notice = when {
                result is InfoResult.Failed -> result.message
                info != null && stream == null -> "Este video no tiene vista previa, pero puedes descargarlo."
                playback.error != null -> playback.error
                else -> null
            }
            when {
                notice != null -> Notice(notice, Modifier.align(Alignment.Center)) {
                    if (result is InfoResult.Failed) TextButton(onClick = { vm.retryResolve(item.url) }) {
                        Icon(Icons.Rounded.Refresh, null, tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("Reintentar", color = Color.White)
                    }
                }
                info == null || playback.isBuffering -> CircularProgressIndicator(
                    color = Lumen.Violet, modifier = Modifier.align(Alignment.Center),
                )
            }
            AnimatedVisibility(
                visible = stream != null && notice == null && (controls || playback.showPlayButton),
                enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
                    // Arriba: calidad a la izquierda, subtítulos a la derecha
                    if (quality != null) {
                        QualityLabel(quality, savingData, Modifier.align(Alignment.TopStart).padding(12.dp))
                    }
                    if (info != null && stream != null && info.subtitles.isNotEmpty()) {
                        Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                            if (subtitles?.loading == true) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.padding(14.dp).size(20.dp))
                            } else {
                                OverlayButton(
                                    if (subtitles?.track != null) Icons.Rounded.ClosedCaption else Icons.Rounded.ClosedCaptionOff,
                                    "Subtítulos", 26,
                                ) { subtitleMenu = true }
                            }
                            SubtitleMenu(
                                expanded = subtitleMenu,
                                tracks = info.subtitles,
                                selected = subtitles?.track,
                                onDismiss = { subtitleMenu = false },
                                onSelect = { track ->
                                    subtitleMenu = false
                                    vm.selectSubtitle(item.url, info, stream, track)
                                },
                            )
                        }
                    }
                    Row(
                        Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OverlayButton(Icons.Rounded.Replay10, "Retroceder 10 segundos", 34, connection::seekBack)
                        OverlayButton(
                            if (playback.showPlayButton) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            if (playback.showPlayButton) "Reproducir" else "Pausar",
                            54, playOrPause,
                        )
                        OverlayButton(Icons.Rounded.Forward10, "Adelantar 10 segundos", 34, connection::seekForward)
                    }
                    Row(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SeekBar(
                            rememberProgress(player, item.url),
                            onSeek = connection::seekTo,
                            timeColor = Color.White,
                            modifier = Modifier.weight(1f),
                        )
                        if (pip.isSupported) {
                            OverlayButton(Icons.Rounded.PictureInPictureAlt, "Ventana flotante", 26, pip.enter)
                        }
                        OverlayButton(
                            if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            if (fullscreen) "Salir de pantalla completa" else "Pantalla completa",
                            28,
                        ) { fullscreen = !fullscreen }
                    }
                }
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
        // En la ventana flotante solo se ve el video (Android pone sus propios controles)
        if (pip.isInPip) {
            VideoSurface(player.takeIf { stream != null && mine }, aspect, Modifier.fillMaxSize()) {
                Thumb(thumbnail, Modifier.fillMaxSize(), corner = 0.dp)
            }
            return@Surface
        }
        if (fullscreen) {
            videoArea(Modifier.fillMaxSize().safeDrawingPadding())
            return@Surface
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Los videos verticales no ocupan más del 62 % de la pantalla, para ver los botones.
            // Al aprender, los cuadrados o verticales se encogen al alto de uno horizontal (con
            // bordes negros): así queda espacio para las frases, que es lo importante ahí.
            val natural = (maxWidth / (aspect ?: (16f / 9f))).coerceAtMost(maxHeight * 0.62f)
            val learningNow = learning && info != null && Transcripts.canLearn(info)
            val videoHeight by animateDpAsState(
                if (learningNow) natural.coerceAtMost(maxWidth * 9f / 16f) else natural,
                label = "videoHeight",
            )
            Column(Modifier.fillMaxSize().background(Lumen.Bg)) {
                Row(
                    Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = vm::closePreview) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Cerrar vista previa", tint = Color.White)
                    }
                    PlatformMark(platform, size = 22.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Vista previa", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (pip.isSupported && stream != null) {
                        IconButton(onClick = pip.enter) {
                            Icon(Icons.Rounded.PictureInPictureAlt, "Ventana flotante", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { openInOfficialApp(context, item.url) }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Abrir en ${platform.label}", tint = Color.White)
                    }
                }
                videoArea(Modifier.fillMaxWidth().height(videoHeight))

                // Videos con subtítulos en inglés: pestaña para aprender inglés con la transcripción
                val canLearn = info != null && Transcripts.canLearn(info)
                if (canLearn) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PreviewTab("Detalles", Icons.Rounded.Info, selected = !learning, Modifier.weight(1f)) { learning = false }
                        PreviewTab("Aprender inglés", Icons.Rounded.School, selected = learning, Modifier.weight(1f)) { learning = true }
                    }
                }
                if (canLearn && learning && info != null) {
                    LearnPanel(
                        vm = vm, learn = learnVm, key = item.url, title = info.title,
                        onOpen = { learnVm.open(item.url, info) },
                        onRetry = { learnVm.retry(item.url, info) },
                        player = player, mine = mine,
                        isPlaying = playback.isPlaying,
                        onStartPlayback = playOrPause,
                        modifier = Modifier.weight(1f),
                        clipSource = info.stream?.let { com.lumen.downloader.learn.Clips.Source.Stream(it) },
                    )
                    return@Column
                }

                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlatformBadge(platform)
                        if (quality != null) {
                            Spacer(Modifier.width(8.dp))
                            val label = qualityText(quality, savingData)
                            if (savingData) Pill(label, color = Lumen.Amber, bg = Lumen.Amber.copy(alpha = 0.15f)) else Pill(label)
                        }
                        if (subtitles?.track != null) {
                            Spacer(Modifier.width(8.dp))
                            Pill("CC · ${subtitles.track.label}")
                        }
                        if (item.isShort || (aspect ?: 1f) < 0.9f) {
                            Spacer(Modifier.width(8.dp))
                            Pill("Vertical")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        title, style = MaterialTheme.typography.titleMedium, color = Lumen.TextHigh,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    val meta = listOfNotNull(
                        Fmt.views(item.views).ifBlank { null },
                        Fmt.ago(info?.publishedAt ?: item.publishedAt).ifBlank { null },
                        info?.likes?.let { "${Fmt.count(it)} me gusta" },
                        Fmt.duration(info?.durationSec ?: item.durationSec).ifBlank { null },
                    )
                    if (meta.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(meta.joinToString(" · "), color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                    }

                    val uploader = info?.uploader ?: item.channel
                    if (uploader != null) {
                        val channelUrl = info?.channelUrl ?: item.channelUrl
                        Spacer(Modifier.height(14.dp))
                        ChannelLine(uploader, item.channelAvatar, onOpen = channelUrl?.let { url -> { vm.openVideoChannel(url, uploader, item.channelAvatar) } })
                    }

                    Spacer(Modifier.height(20.dp))
                    GradientButton(
                        if (info == null && result !is InfoResult.Failed) "Preparando calidades…" else "Descargar",
                        Modifier.fillMaxWidth(), icon = Icons.Rounded.Download, height = 54.dp,
                        enabled = info != null || result is InfoResult.Failed,
                    ) {
                        if (info != null) vm.showDownloadOptions(info) else vm.downloadOptions(item)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostButton("Compartir", Modifier.weight(1f), icon = Icons.Rounded.Share) {
                            shareLink(context, item.url)
                        }
                        GhostButton("Pantalla completa", Modifier.weight(1f), icon = Icons.Rounded.Fullscreen) {
                            fullscreen = true
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Esto es una vista previa en línea: usa datos, pero no ocupa espacio en tu teléfono hasta que lo descargues. " +
                            "Toca dos veces a un lado del video para saltar 10 segundos.",
                        color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/** "720p HD", "360p", "360p · Ahorro de datos"… */
private fun qualityText(height: Int, savingData: Boolean): String = buildString {
    append("${height}p")
    if (height >= 720) append(" HD")
    if (savingData) append(" · Ahorro de datos")
}

@Composable
private fun QualityLabel(height: Int, savingData: Boolean, modifier: Modifier) {
    Text(
        if (height >= 720) "${height}p HD" else "${height}p",
        color = Color.White, style = MaterialTheme.typography.labelMedium,
        modifier = modifier.background(
            if (savingData) Lumen.Amber.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp),
        ).padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

/** Elegir idioma de subtítulos o quitarlos. */
@Composable
private fun SubtitleMenu(
    expanded: Boolean,
    tracks: List<com.lumen.downloader.engine.SubtitleTrack>,
    selected: com.lumen.downloader.engine.SubtitleTrack?,
    onDismiss: () -> Unit,
    onSelect: (com.lumen.downloader.engine.SubtitleTrack?) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, modifier = Modifier.heightIn(max = 360.dp)) {
        DropdownMenuItem(
            text = { Text("Desactivados") },
            leadingIcon = { if (selected == null) Icon(Icons.Rounded.Check, null) },
            onClick = { onSelect(null) },
        )
        tracks.forEach { track ->
            DropdownMenuItem(
                text = { Text(track.label) },
                leadingIcon = { if (track == selected) Icon(Icons.Rounded.Check, null) },
                onClick = { onSelect(track) },
            )
        }
    }
}

@Composable
private fun PreviewTab(text: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(40.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) Lumen.Violet else Lumen.Surface)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) Color.White else Lumen.TextMid, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = if (selected) Color.White else Lumen.TextMid, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun OverlayButton(icon: ImageVector, description: String, size: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(maxOf(48, size + 14).dp)) {
        Icon(icon, description, tint = Color.White, modifier = Modifier.size(size.dp))
    }
}

@Composable
internal fun Notice(text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(
        modifier.padding(24.dp).background(Color.Black.copy(alpha = 0.75f), MaterialTheme.shapes.medium).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        action()
    }
}

/** Quién subió el video; si es un canal de YouTube, al tocarlo se abre con todo su contenido. */
@Composable
private fun ChannelLine(name: String, avatar: String?, onOpen: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .then(if (onOpen != null) Modifier.clickable(onClickLabel = "Ver el canal", role = Role.Button, onClick = onOpen) else Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelAvatar(avatar, name, 40.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Lumen.TextHigh,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (onOpen != null) {
            Text("Ver canal", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Lumen.TextMid)
        }
    }
}
