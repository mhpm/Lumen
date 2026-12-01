package com.lumen.downloader.ui.preview

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.player.PreviewPlaybackState
import com.lumen.downloader.ui.InfoResult
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.PreviewRequest
import com.lumen.downloader.ui.components.PlatformMark
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.player.ImmersiveMode
import com.lumen.downloader.ui.player.KeepScreenOn
import com.lumen.downloader.ui.player.ProgressLine
import com.lumen.downloader.ui.player.rememberProgressState
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt
import com.lumen.downloader.util.openInOfficialApp
import com.lumen.downloader.util.shareLink

/** Feed vertical a pantalla completa: desliza hacia arriba para el siguiente, como en Shorts y TikTok. */
@Composable
fun ShortsFeedScreen(vm: MainViewModel, request: PreviewRequest) {
    val items = request.items
    val pager = rememberPagerState(initialPage = request.startIndex) { items.size }
    val infos by vm.infos.collectAsStateWithLifecycle()
    val preview = vm.previewPlayer
    val player by preview.player.collectAsStateWithLifecycle()
    val playback by preview.state.collectAsStateWithLifecycle()

    val settled = pager.settledPage
    val current = items.getOrNull(settled)
    val currentStream = (infos[current?.url] as? InfoResult.Ready)?.info?.let(vm::streamFor)

    // Se prepara el actual y el siguiente, para que al deslizar ya esté listo
    LaunchedEffect(settled) {
        current?.let { vm.resolve(it.url) }
        items.getOrNull(settled + 1)?.let { vm.resolve(it.url) }
    }
    LaunchedEffect(settled, currentStream) {
        if (current != null && currentStream != null) preview.play(current.url, currentStream, loop = true)
        else preview.stop()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { preview.pause() }
    BackHandler(onBack = vm::closePreview)
    KeepScreenOn(playback.isPlaying)
    ImmersiveMode(enabled = true)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pager,
            key = { items[it].url },
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            ShortPage(
                vm = vm,
                item = items[page],
                result = infos[items[page].url],
                isCurrent = page == settled,
                player = player,
                playback = playback,
            )
        }

        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = vm::closePreview) { Icon(Icons.Rounded.Close, "Cerrar", tint = Color.White) }
            Text(
                request.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Text(
                "${settled + 1} / ${items.size}", color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
}

@Composable
private fun ShortPage(
    vm: MainViewModel,
    item: SearchResult,
    result: InfoResult?,
    isCurrent: Boolean,
    player: Player?,
    playback: PreviewPlaybackState,
) {
    val context = LocalContext.current
    val preview = vm.previewPlayer
    val info = (result as? InfoResult.Ready)?.info
    val stream = info?.stream
    val thumbnail = item.thumbnail ?: info?.thumbnail

    Box(
        Modifier.fillMaxSize().pointerInput(isCurrent) {
            detectTapGestures(onTap = { if (isCurrent) preview.togglePlay() })
        }
    ) {
        Thumb(thumbnail, Modifier.fillMaxSize(), corner = 0.dp)
        if (isCurrent && stream != null) {
            VideoSurface(player, playback.aspect ?: stream.aspect, Modifier.fillMaxSize()) {
                Thumb(thumbnail, Modifier.fillMaxSize(), corner = 0.dp)
            }
        }

        // Degradado para que el texto se lea sobre cualquier video
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(280.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
        )

        if (isCurrent) {
            val notice = when {
                result is InfoResult.Failed -> result.message
                info != null && stream == null -> "Sin vista previa. Puedes descargarlo igualmente."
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
                info == null || playback.isBuffering ->
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
            AnimatedVisibility(
                visible = stream != null && notice == null && playback.showPlayButton && !playback.isBuffering,
                enter = fadeIn() + scaleIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center),
            ) {
                Icon(
                    Icons.Rounded.PlayArrow, "Reproducir", tint = Color.White,
                    modifier = Modifier.size(84.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)).padding(14.dp),
                )
            }
        }

        // Información abajo a la izquierda
        Column(
            Modifier.align(Alignment.BottomStart).safeDrawingPadding()
                .padding(start = 16.dp, end = 96.dp, bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlatformMark(item.platform, size = 26.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    info?.uploader ?: item.channel ?: item.platform.label,
                    color = Color.White, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                info?.title ?: item.title, color = Color.White, style = MaterialTheme.typography.bodyMedium,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(Fmt.views(item.views).ifBlank { null }, Fmt.duration(item.durationSec).ifBlank { null })
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(meta.joinToString(" · "), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
            }
        }

        // Barra de acciones a la derecha
        Column(
            Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(end = 10.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RailButton(Icons.Rounded.Download, "Descargar", highlight = true) {
                if (info != null) vm.showDownloadOptions(info) else vm.downloadOptions(item)
            }
            RailButton(
                if (playback.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                if (playback.muted) "Activar" else "Silenciar",
            ) { preview.setMuted(!playback.muted) }
            RailButton(Icons.Rounded.Share, "Compartir") { shareLink(context, item.url) }
            RailButton(Icons.AutoMirrored.Rounded.OpenInNew, "Abrir app") { openInOfficialApp(context, item.url) }
        }

        if (isCurrent && stream != null) {
            ProgressLine(
                rememberProgressState(player, item.url),
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                Color.White.copy(alpha = 0.2f),
            )
        }
    }
}

@Composable
private fun RailButton(icon: ImageVector, label: String, highlight: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.widthIn(min = 64.dp).clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(50.dp).clip(CircleShape)
                .then(if (highlight) Modifier.background(Lumen.Accent) else Modifier.background(Color.Black.copy(alpha = 0.4f))),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp)) }
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
