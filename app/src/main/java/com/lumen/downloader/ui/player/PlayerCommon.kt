package com.lumen.downloader.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt
import kotlinx.coroutines.delay

data class Progress(val positionMs: Long = 0, val durationMs: Long = 0) {
    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** Consulta la posición solo mientras la pantalla está visible. */
@Composable
fun rememberProgress(player: Player?, mediaId: String?): Progress = rememberProgressState(player, mediaId).value

/**
 * Igual, pero como State: leerlo dentro de drawBehind evita recomponer cada 250 ms
 * (solo se vuelve a dibujar la barra).
 */
@Composable
fun rememberProgressState(player: Player?, mediaId: String?): State<Progress> {
    val owner = LocalLifecycleOwner.current
    return produceState(Progress(), player, mediaId, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = Progress(
                    positionMs = player?.currentPosition?.coerceAtLeast(0) ?: 0,
                    // Si aún no se conoce, Media3 devuelve un número negativo
                    durationMs = player?.duration?.coerceAtLeast(0) ?: 0,
                )
                delay(250)
            }
        }
    }
}

/** Línea fina de avance que se dibuja sin recomponer. */
@Composable
fun ProgressLine(progress: State<Progress>, modifier: Modifier, track: Color) {
    Box(
        modifier.background(track).drawBehind {
            drawRect(Lumen.Accent, size = Size(size.width * progress.value.fraction, size.height))
        }
    )
}

private fun clock(ms: Long): String = Fmt.duration(ms / 1000).ifEmpty { "0:00" }

/** Barra de avance con tiempos. Solo salta al soltar el dedo. */
@Composable
fun SeekBar(
    progress: Progress,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    timeColor: Color = Lumen.TextMid,
    onScrubbingChange: (Boolean) -> Unit = {},
) {
    var scrub by remember { mutableStateOf<Float?>(null) }
    val fraction = scrub ?: progress.fraction
    Column(modifier) {
        Slider(
            value = fraction,
            onValueChange = {
                if (scrub == null) onScrubbingChange(true)
                scrub = it
            },
            onValueChangeFinished = {
                scrub?.let { onSeek((it * progress.durationMs).toLong()) }
                scrub = null
                onScrubbingChange(false)
            },
            enabled = progress.durationMs > 0,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Lumen.Violet,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f),
            ),
            modifier = Modifier.semantics { contentDescription = "Posición de reproducción" },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val shown = if (scrub != null) (fraction * progress.durationMs).toLong() else progress.positionMs
            Text(clock(shown), color = timeColor, style = MaterialTheme.typography.labelMedium)
            Text(clock(progress.durationMs), color = timeColor, style = MaterialTheme.typography.labelMedium)
        }
    }
}
