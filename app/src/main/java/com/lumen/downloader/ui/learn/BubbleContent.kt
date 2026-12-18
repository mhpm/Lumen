package com.lumen.downloader.ui.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.BookmarkAdded
import com.lumen.downloader.learn.Expressions
import com.lumen.downloader.library.SavedWord
import com.lumen.downloader.ui.theme.Lumen
import kotlinx.coroutines.delay

/**
 * Lo que se ve en la burbuja: abierta, la frase en inglés (con la palabra que se dice
 * resaltada), su traducción y los controles; encogida, un circulito. Se arrastra desde
 * cualquier parte sin botón.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Bubble(
    companion: CompanionViewModel,
    learn: LearnViewModel,
    screenWidth: Int,
    onDrag: (Float, Float) -> Unit,
    onOpenLumen: () -> Unit,
    onClose: () -> Unit,
) {
    val open by companion.open.collectAsStateWithLifecycle()
    val playing by companion.playing.collectAsStateWithLifecycle()
    val listen by companion.listen.collectAsStateWithLifecycle()
    var small by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Pick?>(null) }
    val words by learn.words.collectAsStateWithLifecycle()
    val explain by companion.explain.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        companion.messages.collect {
            message = it
        }
    }
    LaunchedEffect(message) {
        if (message != null) {
            delay(4_000)
            message = null
        }
    }
    val lines = open?.lines.orEmpty()
    var position by remember { mutableLongStateOf(companion.clock.positionMs) }
    var current by remember { mutableIntStateOf(-1) }
    LaunchedEffect(lines) {
        while (true) {
            position = companion.clock.positionMs
            current = indexAt(lines, position)
            delay(100)
        }
    }
    val drag = Modifier.pointerInput(Unit) {
        detectDragGestures { change, amount ->
            change.consume()
            onDrag(amount.x, amount.y)
        }
    }

    if (small) {
        Box(
            drag.padding(8.dp).size(54.dp).clip(CircleShape)
                .background(Lumen.Violet).border(2.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                .clickable { small = false },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Subtitles, "Abrir la burbuja", tint = Color.White, modifier = Modifier.size(26.dp)) }
        return
    }

    val width = with(LocalDensity.current) { (screenWidth * 0.94f).toDp() }
    val line = lines.getOrNull(current)
    val next = lines.getOrNull(current + 1)
    val speaking = line != null && position <= line.endMs + 400
    val shape = RoundedCornerShape(18.dp)
    Column(
        drag.padding(horizontal = (with(LocalDensity.current) { (screenWidth * 0.03f).toDp() }), vertical = 6.dp)
            .width(width).clip(shape)
            .background(Lumen.Bg.copy(alpha = 0.96f))
            .border(1.dp, Lumen.Violet.copy(alpha = 0.5f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.DragIndicator, null, tint = Lumen.TextLow, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                message ?: open?.movie?.title.orEmpty(),
                color = if (message != null) Lumen.Mint else Lumen.TextLow, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            SmallButton(Icons.Rounded.Remove, "Encoger") { small = true }
            SmallButton(Icons.Rounded.OpenInNew, "Abrir Lumen", onOpenLumen)
            SmallButton(Icons.Rounded.Close, "Quitar la burbuja", onClose)
        }

        if (line == null) {
            Text(
                if (position == 0L) "Dale play o sincroniza con el micrófono." else "…",
                color = Lumen.TextMid, fontSize = 15.sp, modifier = Modifier.padding(vertical = 6.dp),
            )
        } else {
            val currentWord = if (speaking) line.words.indexOfLast { it.startMs <= position } else -1
            FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(top = 2.dp)) {
                line.words.forEachIndexed { i, word ->
                    val spoken = i == currentWord
                    val chosen = picked?.line == line && picked?.text?.split(' ')?.contains(clean(word.text)) == true
                    Text(
                        word.text,
                        Modifier.clip(RoundedCornerShape(5.dp))
                            .then(
                                when {
                                    chosen -> Modifier.background(Lumen.Pink.copy(alpha = 0.45f))
                                    spoken -> Modifier.background(Lumen.Violet)
                                    else -> Modifier
                                }
                            )
                            // Tocar una palabra la traduce; la película se pausa para leer con calma
                            .clickable {
                                val m = Expressions.find(line.words.map { it.text }).firstOrNull { i in it.start..it.end }
                                picked = if (m != null) Pick(line, m.text, m.expression) else Pick(line, clean(word.text))
                                if (playing) companion.togglePlay()
                            }
                            .padding(horizontal = 2.dp),
                        color = when {
                            spoken -> Color.White
                            speaking -> Lumen.TextHigh
                            else -> Lumen.TextHigh.copy(alpha = 0.55f)
                        },
                        fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Translations(line.translation, machineLabel(open?.source.orEmpty()), line.human, highlight = speaking, size = 15)
        }

        val explaining = explain
        if (explaining != null) {
            // La explicación de Claude, dentro de la burbuja (con scroll si es larga)
            Column(Modifier.padding(top = 8.dp).heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                ExplanationBody(
                    state = explaining,
                    isSaved = { g -> words.any { it.word.equals(g.english, true) && it.sentence == explaining.line.text } },
                    onSave = { g ->
                        val movie = open?.movie ?: return@ExplanationBody
                        learn.saveWord(
                            SavedWord(
                                word = g.english, translation = g.meaning, sentence = explaining.line.text,
                                sentenceTranslation = explaining.line.translation, videoUrl = "movie:${movie.id}",
                                videoTitle = movie.title, timeMs = explaining.line.startMs,
                            ),
                        )
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            Pill("Seguir viendo") {
                companion.closeExplain()
                if (!playing) companion.togglePlay()
            }
            return@Column
        }

        val pick = picked
        if (pick != null) {
            val savedAs = pick.expression?.phrase ?: pick.text
            WordPanel(
                learn = learn,
                pick = pick,
                alreadySaved = words.any { it.word.equals(savedAs, true) && it.sentence == pick.line.text },
                onSave = { translation ->
                    val movie = open?.movie ?: return@WordPanel
                    learn.saveWord(
                        SavedWord(
                            word = savedAs, translation = translation, sentence = pick.line.text,
                            sentenceTranslation = pick.line.translation, videoUrl = "movie:${movie.id}",
                            videoTitle = movie.title, timeMs = pick.line.startMs,
                        ),
                    )
                },
                onClose = { picked = null },
            )
            return@Column
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("−0.5") { companion.nudge(-500) }
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Lumen.Violet).clickable(onClick = companion::togglePlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pausar" else "Seguir", tint = Color.White)
            }
            Pill("+0.5") { companion.nudge(500) }
            Spacer(Modifier.weight(1f))
            val listening = listen is ListenState.Listening
            Box(
                Modifier.size(34.dp).clip(CircleShape)
                    .background(if (listening) Lumen.Pink.copy(alpha = 0.3f) else Lumen.Mint.copy(alpha = 0.18f))
                    .clickable { if (listening) companion.cancelListen() else companion.listenAndSync() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Mic, "Sincronizar escuchando", tint = if (listening) Lumen.Pink else Lumen.Mint, modifier = Modifier.size(18.dp))
            }
            if (line != null) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(Lumen.Violet.copy(alpha = 0.2f)).clickable { companion.explain(line) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.AutoAwesome, "Explícame la frase", tint = Lumen.Violet, modifier = Modifier.size(18.dp))
                }
            }
            if (next != null) Pill("Se dijo ya") { companion.syncTo(next) }
        }
    }
}

/** La palabra tocada: su traducción (o el significado de la expresión) y el botón de guardar. */
@Composable
private fun WordPanel(learn: LearnViewModel, pick: Pick, alreadySaved: Boolean, onSave: (String) -> Unit, onClose: () -> Unit) {
    var translation by remember(pick) { mutableStateOf(pick.expression?.meaning) }
    var failed by remember(pick) { mutableStateOf(false) }
    LaunchedEffect(pick) {
        if (pick.expression == null) {
            val t = learn.translateWord(pick.text, pick.line.text)
            if (t == null) failed = true else translation = t
        }
    }
    Column(
        Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Lumen.Surface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (pick.expression != null) {
            Text(pick.expression.kindLabel.uppercase(), color = Lumen.Pink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(pick.text, color = Lumen.TextHigh, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    translation ?: if (failed) "No se pudo traducir (revisa tu conexión)" else "Traduciendo…",
                    color = Color(0xFFB9F6CA), fontSize = 16.sp,
                )
            }
            SmallButton(Icons.Rounded.Close, "Cerrar", onClose)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val canSave = !alreadySaved && translation != null
            Row(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (canSave) Lumen.Violet else Lumen.SurfaceHigh)
                    .clickable(enabled = canSave) { translation?.let(onSave) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (alreadySaved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, null,
                    tint = Color.White, modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(if (alreadySaved) "Guardada" else "Guardar", color = Color.White, fontSize = 13.sp)
            }
            Spacer(Modifier.weight(1f))
            Pill("Seguir viendo") { onClose() }
        }
    }
}

@Composable
private fun SmallButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Lumen.TextMid, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Pill(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(50)).background(Lumen.Surface).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        color = Lumen.TextHigh, fontSize = 13.sp,
        // Nunca en dos renglones
        maxLines = 1, softWrap = false,
    )
}
