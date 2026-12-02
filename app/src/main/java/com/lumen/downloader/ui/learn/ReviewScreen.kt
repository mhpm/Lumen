package com.lumen.downloader.ui.learn

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.lumen.downloader.learn.Clips
import com.lumen.downloader.learn.Review
import com.lumen.downloader.library.SavedWord
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.preview.VideoSurface
import com.lumen.downloader.ui.theme.Lumen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Tarjetas de repaso a pantalla completa. */
@Composable
internal fun ReviewDialog(learn: LearnViewModel, words: List<SavedWord>, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        ReviewScreen(learn, words, onClose)
    }
}

/**
 * Una tarjeta por palabra: suena el pedacito del video donde la viste, piensas qué significa,
 * volteas y dices si la sabías. Las que fallas vuelven al final de este mismo repaso.
 */
@Composable
private fun ReviewScreen(learn: LearnViewModel, words: List<SavedWord>, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    // La lista se fija al empezar: si cambia mientras repasas, no se mueven las tarjetas
    var queue by remember { mutableStateOf(Review.due(words).ifEmpty { words.shuffled() }.take(SESSION)) }
    val total = remember { queue.size }
    var index by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    var knew by remember { mutableIntStateOf(0) }
    var repeated by remember { mutableStateOf(emptySet<Long>()) }
    val word = queue.getOrNull(index)

    val player = remember { ExoPlayer.Builder(context).build() }
    var aspect by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) aspect = videoSize.width.toFloat() / videoSize.height
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    var clip by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(word?.id) {
        player.stop()
        clip = word?.let { w -> withContext(Dispatchers.IO) { Clips.file(context, w.id) } }
        clip?.let {
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(it)))
            player.prepare()
            player.play()
        }
    }

    fun answer(w: SavedWord, ok: Boolean) {
        learn.grade(w, ok)
        if (ok && w.id !in repeated) knew++
        else if (w.id !in repeated) {
            // Fallada: la vuelves a ver al final de este repaso
            queue = queue + w
            repeated = repeated + w.id
        }
        revealed = false
        index++
    }

    Column(Modifier.fillMaxSize().background(Lumen.Bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Cerrar repaso", tint = Lumen.TextHigh) }
            Text("Repaso", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (word != null) {
                Text("${minOf(index + 1, queue.size)} de ${queue.size}", color = Lumen.TextMid, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(12.dp))
            }
        }
        LinearProgressIndicator(
            progress = { if (queue.isEmpty()) 1f else index.toFloat() / queue.size },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
            color = Lumen.Violet, trackColor = Lumen.Surface,
        )

        if (word == null) {
            Done(knew = knew, total = total, onClose = onClose)
            return@Column
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            ClipBox(word, clip, player, aspect) {
                player.seekTo(0)
                player.play()
            }
            Spacer(Modifier.height(20.dp))
            Text("¿Qué significa?", color = Lumen.TextLow, style = MaterialTheme.typography.labelLarge)
            Text(word.word, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(highlight(word.sentence, word.word), style = MaterialTheme.typography.bodyLarge)
            if (revealed) {
                Spacer(Modifier.height(18.dp))
                Text(word.translation, color = Color(0xFFB9F6CA), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                word.sentenceTranslation?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = Lumen.TextMid, fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            if (!revealed) {
                GradientButton("Mostrar respuesta", Modifier.fillMaxWidth(), height = 54.dp) { revealed = true }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        GhostButton("No la sabía", Modifier.fillMaxWidth()) { answer(word, false) }
                        Text("vuelve mañana", color = Lumen.TextLow, style = MaterialTheme.typography.labelSmall)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        GradientButton("La sabía", Modifier.fillMaxWidth(), height = 48.dp) { answer(word, true) }
                        Text(
                            "vuelve ${Review.whenLabel(Review.next(word, true).second)}",
                            color = Lumen.TextLow, style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

/** Cuántas tarjetas por repaso: pocas y seguido funciona mejor que muchas de golpe. */
private const val SESSION = 20

@Composable
private fun ClipBox(word: SavedWord, clip: File?, player: Player, aspect: Float?, onReplay: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(Lumen.Surface)) {
        when {
            clip == null -> Column(
                Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.VideocamOff, null, tint = Lumen.TextLow, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(8.dp))
                Text(
                    "Esta palabra no tiene su pedazo de video (se guardó antes, o aún se está preparando).",
                    color = Lumen.TextMid, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
                )
                Text(word.videoTitle, color = Lumen.TextLow, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            clip.extension == "m4a" -> Row(
                Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Headphones, null, tint = Lumen.Violet, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Text(word.videoTitle, Modifier.weight(1f), color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
            else -> VideoSurface(player, aspect, Modifier.fillMaxWidth().aspectRatio(16f / 9f).heightIn(max = 320.dp))
        }
        if (clip != null) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.6f)).clickable(onClick = onReplay)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Replay, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Escuchar otra vez", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun Done(knew: Int, total: Int, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(Lumen.Violet.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) { Text("🎉", style = MaterialTheme.typography.headlineMedium) }
        Spacer(Modifier.height(16.dp))
        Text(if (total == 0) "No hay palabras para repasar" else "¡Repaso terminado!", style = MaterialTheme.typography.headlineSmall)
        if (total > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Sabías $knew de $total a la primera. Las que fallaste vuelven mañana.",
                color = Lumen.TextMid, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.height(24.dp))
        GradientButton("Cerrar", Modifier.fillMaxWidth(), height = 50.dp, onClick = onClose)
    }
}

/** La palabra resaltada dentro de su frase (si aparece tal cual). */
private fun highlight(sentence: String, word: String): AnnotatedString = buildAnnotatedString {
    val at = sentence.indexOf(word, ignoreCase = true)
    if (at < 0) {
        append(sentence)
        return@buildAnnotatedString
    }
    append(sentence.substring(0, at))
    withStyle(SpanStyle(color = Lumen.Pink, fontWeight = FontWeight.Bold, background = Lumen.Pink.copy(alpha = 0.15f))) {
        append(sentence.substring(at, at + word.length))
    }
    append(sentence.substring(at + word.length))
}
