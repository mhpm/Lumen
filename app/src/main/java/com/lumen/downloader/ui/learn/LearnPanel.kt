package com.lumen.downloader.ui.learn

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Style
import com.lumen.downloader.learn.Clips
import com.lumen.downloader.learn.Review
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material.icons.rounded.Close
import com.lumen.downloader.learn.Expression
import com.lumen.downloader.learn.ExpressionMatch
import com.lumen.downloader.learn.Expressions
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.lumen.downloader.learn.Line
import com.lumen.downloader.learn.Word
import com.lumen.downloader.library.SavedWord
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.theme.Lumen
import kotlinx.coroutines.delay

private val SPEEDS = listOf(1f, 0.75f, 0.5f)

internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** La palabra sin signos alrededor ("world," → "world"). */
/** Copia al portapapeles. Android 13+ ya avisa con su propia burbuja; antes, se avisa aquí. */
internal fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Lumen", text))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "Copiado", Toast.LENGTH_SHORT).show()
    }
}

internal fun clean(word: String) = word.trim { !it.isLetterOrDigit() && it != '\'' }

/** Índice de la frase que suena en [pos] (la última que ya empezó); -1 antes de la primera. */
internal fun indexAt(lines: List<Line>, pos: Long): Int {
    var lo = 0
    var hi = lines.lastIndex
    var found = -1
    while (lo <= hi) {
        val mid = (lo + hi) / 2
        if (lines[mid].startMs <= pos) {
            found = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return found
}

/**
 * Aprender inglés con el video: transcripción en inglés y español que sigue la reproducción,
 * resalta la palabra que se dice y deja repetir, ir más lento o practicar ocultando el español.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LearnPanel(
    vm: MainViewModel,
    learn: LearnViewModel,
    key: String,
    /** Título del video (para "Mis palabras") */
    title: String,
    /** Prepara la lección (de internet o la guardada) */
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    player: Player?,
    /** Si lo que suena en el reproductor es este video */
    mine: Boolean,
    /** Si este video está sonando ahora */
    isPlaying: Boolean,
    onStartPlayback: () -> Unit,
    modifier: Modifier = Modifier,
    /** De dónde recortar el pedazo de video de cada palabra guardada (para su tarjeta de repaso) */
    clipSource: Clips.Source? = null,
) {
    val state by learn.state.collectAsStateWithLifecycle()
    val words by learn.words.collectAsStateWithLifecycle()
    LaunchedEffect(key) { onOpen() }
    LaunchedEffect(Unit) { learn.messages.collect { vm.message(it) } }

    val learnState = state?.takeIf { it.first == key }?.second
    val lines = (learnState as? LearnState.Ready)?.lines.orEmpty()

    var current by remember { mutableIntStateOf(-1) }
    var currentWord by remember { mutableIntStateOf(-1) }
    var loopLine by remember { mutableStateOf<Int?>(null) }
    var autoPause by rememberSaveable { mutableStateOf(false) }
    var practice by rememberSaveable { mutableStateOf(false) }
    var revealed by remember(key) { mutableStateOf(emptySet<Int>()) }
    var speed by remember { mutableFloatStateOf(player?.playbackParameters?.speed ?: 1f) }
    var follow by remember { mutableStateOf(true) }
    var picked by remember { mutableStateOf<Pick?>(null) }
    // Varias palabras elegidas a mano (mantener pulsada una y tocar otra de la misma frase)
    var selection by remember(key) { mutableStateOf<WordSelection?>(null) }
    var showWords by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val context = LocalContext.current

    // Sigue la reproducción. Solo cambia el estado cuando cambia la frase o la palabra (no 12 veces por segundo)
    LaunchedEffect(player, mine, lines) {
        if (player == null || !mine || lines.isEmpty()) return@LaunchedEffect
        var pausedAfter = -1
        while (true) {
            val pos = player.currentPosition
            val idx = indexAt(lines, pos)
            if (idx != current) current = idx
            val w = lines.getOrNull(idx)?.words?.indexOfLast { it.startMs <= pos } ?: -1
            if (w != currentWord) currentWord = w
            val loop = loopLine?.let(lines::getOrNull)
            if (loop != null && player.isPlaying && (pos >= loop.endMs || pos < loop.startMs - 1_000)) {
                player.seekTo(loop.startMs)
            } else if (autoPause && loop == null && player.isPlaying && idx >= 0 && idx != pausedAfter) {
                if (pos >= lines[idx].endMs - 80) {
                    player.pause()
                    pausedAfter = idx
                }
            }
            delay(if (player.isPlaying) 80 else 250)
        }
    }
    // Si deslizas la lista para leer, deja de seguir la frase actual hasta que lo pidas
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) follow = false }
    }
    LaunchedEffect(current, follow) {
        // La frase que suena queda arriba de la lista, con todo el espacio libre debajo para leerla
        if (follow && current >= 0) listState.animateScrollToItem(current)
    }

    fun togglePlay() {
        when {
            !mine || player == null -> onStartPlayback()
            isPlaying -> player.pause()
            else -> player.play()
        }
    }

    fun playLine(line: Line) {
        if (!mine || player == null) {
            onStartPlayback()
            return
        }
        player.seekTo(line.startMs)
        player.play()
        if (loopLine != null) loopLine = line.index
        follow = true
    }

    Column(modifier.fillMaxWidth()) {
        // Herramientas
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ToolChip(Icons.Rounded.Repeat, "Repetir frase", active = loopLine != null) {
                loopLine = if (loopLine != null) null else current.takeIf { it >= 0 } ?: 0
            }
            ToolChip(Icons.Rounded.Speed, if (speed == 1f) "Velocidad 1×" else "Velocidad ${speed}×", active = speed != 1f) {
                speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
                player?.setPlaybackSpeed(speed)
            }
            ToolChip(Icons.Rounded.PauseCircle, "Pausa en cada frase", active = autoPause) { autoPause = !autoPause }
            ToolChip(Icons.Rounded.VisibilityOff, "Ocultar español", active = practice) {
                practice = !practice
                revealed = emptySet()
            }
            ToolChip(Icons.AutoMirrored.Rounded.MenuBook, "Mis palabras · ${words.size}", active = false) { showWords = true }
        }

        when (val s = learnState) {
            null, is LearnState.Loading -> Column(
                Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = Lumen.Violet)
                Spacer(Modifier.height(12.dp))
                Text((s as? LearnState.Loading)?.message ?: "Preparando…", color = Lumen.TextMid, style = MaterialTheme.typography.bodyMedium)
            }
            is LearnState.Failed -> Column(
                Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(s.message, color = Lumen.TextMid, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                GradientButton("Reintentar", height = 44.dp, onClick = onRetry)
            }
            is LearnState.Ready -> {
                // Phrasal verbs y expresiones de cada frase (se calculan una vez por transcripción)
                val matches = remember(key, s.lines.size) {
                    s.lines.associate { l -> l.index to Expressions.find(l.words.map { it.text }) }
                }
                val expressionCount = remember(matches) { matches.values.sumOf { it.size } }
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Translate, null, tint = Lumen.TextLow, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        s.translating ?: "${s.lines.size} frases · ${s.source}",
                        color = if (s.translating != null) Lumen.Violet else Lumen.TextLow,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(16.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(Lumen.Pink.copy(alpha = 0.7f)))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        (if (expressionCount > 0) "$expressionCount expresiones subrayadas · " else "") +
                            "mantén pulsada una palabra para elegir varias",
                        color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
                    )
                }
                s.notice?.let { notice ->
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp)
                            .clip(RoundedCornerShape(14.dp)).background(Lumen.Amber.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(Icons.Rounded.Info, null, tint = Lumen.Amber, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(notice, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(s.lines, key = { it.index }, contentType = { "line" }) { line ->
                            val isCurrent = line.index == current
                            LineCard(
                                line = line,
                                isCurrent = isCurrent,
                                currentWord = if (isCurrent) currentWord else -1,
                                looping = loopLine == line.index,
                                showSpanish = !practice || line.index in revealed,
                                matches = matches[line.index].orEmpty(),
                                selected = selection?.takeIf { it.line == line.index }?.range,
                                onTap = { playLine(line) },
                                onWordTap = { i ->
                                    val sel = selection
                                    if (sel != null && sel.line == line.index) {
                                        // Ampliar la selección hasta esta palabra
                                        selection = sel.copy(end = i)
                                    } else {
                                        selection = null
                                        val m = matches[line.index].orEmpty().firstOrNull { i in it.start..it.end }
                                        picked = if (m != null) Pick(line, m.text, m.expression)
                                        else Pick(line, clean(line.words[i].text))
                                    }
                                },
                                onWordLongPress = { i -> selection = WordSelection(line.index, i, i) },
                                onReveal = { revealed = revealed + line.index },
                                onCopy = { copyText(context, line.text) },
                            )
                        }
                    }
                    val sel = selection
                    val selLine = sel?.let { s.lines.getOrNull(it.line) }
                    if (sel != null && selLine != null) {
                        val text = sel.range.joinToString(" ") { clean(selLine.words[it].text) }
                        Column(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)
                                .clip(RoundedCornerShape(22.dp)).background(Lumen.SurfaceHigh)
                                .border(1.dp, Lumen.Pink.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                                .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 16.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (sel.range.count() == 1) "1 palabra elegida" else "${sel.range.count()} palabras elegidas",
                                    Modifier.weight(1f), color = Lumen.Pink, style = MaterialTheme.typography.labelMedium,
                                )
                                IconButton(onClick = { selection = null }) {
                                    Icon(Icons.Rounded.Close, "Cancelar selección", tint = Lumen.TextMid)
                                }
                            }
                            Text(
                                text, Modifier.padding(end = 10.dp), style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Toca otra palabra de la frase para ampliar la selección",
                                Modifier.padding(end = 10.dp), color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(Modifier.padding(end = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                GhostButton("Copiar", Modifier.weight(1f), icon = Icons.Rounded.ContentCopy) {
                                    copyText(context, text)
                                    selection = null
                                }
                                GradientButton("Traducir", Modifier.weight(1f), icon = Icons.Rounded.Translate, height = 48.dp) {
                                    picked = Pick(selLine, text)
                                    selection = null
                                }
                            }
                        }
                    } else if (!follow && current >= 0) {
                        Row(
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).clip(RoundedCornerShape(50))
                                .background(Lumen.Accent).clickable { follow = true }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.MyLocation, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Volver a la frase actual", color = Color.White, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                // Controles en su propia barra, debajo de la lista: nunca tapan el texto
                Row(
                    Modifier.fillMaxWidth().background(Lumen.Surface).navigationBarsPadding().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { s.lines.getOrNull((current - 1).coerceAtLeast(0))?.let(::playLine) }) {
                        Icon(Icons.Rounded.SkipPrevious, "Frase anterior", tint = Lumen.TextHigh)
                    }
                    IconButton(
                        onClick = ::togglePlay,
                        modifier = Modifier.size(50.dp).clip(CircleShape).background(Lumen.Accent),
                    ) {
                        Icon(
                            if (mine && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (mine && isPlaying) "Pausar" else "Reproducir", tint = Color.White, modifier = Modifier.size(30.dp),
                        )
                    }
                    IconButton(onClick = { s.lines.getOrNull(current + 1)?.let(::playLine) }) {
                        Icon(Icons.Rounded.SkipNext, "Frase siguiente", tint = Lumen.TextHigh)
                    }
                }
            }
        }
    }

    picked?.let { pick ->
        val savedAs = pick.expression?.phrase ?: pick.text
        PickSheet(
            learn = learn,
            pick = pick,
            alreadySaved = words.any { it.word.equals(savedAs, true) && it.sentence == pick.line.text },
            onListen = { playLine(pick.line) },
            onSave = { translation ->
                learn.saveWord(
                    SavedWord(
                        word = savedAs, translation = translation, sentence = pick.line.text,
                        sentenceTranslation = pick.line.translation, videoUrl = key, videoTitle = title, timeMs = pick.line.startMs,
                    ),
                    clip = clipSource, startMs = pick.line.startMs, endMs = pick.line.endMs,
                )
            },
            onDismiss = { picked = null },
        )
    }
    if (reviewing) {
        // El video se pausa: en el repaso suena el pedacito de cada tarjeta
        LaunchedEffect(Unit) { if (mine) player?.pause() }
        ReviewDialog(learn = learn, words = words, onClose = { reviewing = false })
    }
    if (showWords) {
        WordsSheet(
            words = words,
            currentKey = key,
            onReview = {
                showWords = false
                reviewing = true
            },
            onOpen = { w ->
                showWords = false
                if (mine && player != null) {
                    player.seekTo(w.timeMs)
                    player.play()
                    follow = true
                }
            },
            onDelete = { learn.deleteWord(it.id) },
            onDismiss = { showWords = false },
        )
    }
}

@Composable
private fun ToolChip(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (active) Lumen.Violet else Lumen.Surface, label = "chip")
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (active) Color.White else Lumen.TextMid, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (active) Color.White else Lumen.TextHigh, style = MaterialTheme.typography.labelMedium)
    }
}

/** Lo que se tocó para traducir: una palabra, varias elegidas a mano o una expresión conocida. */
internal data class Pick(val line: Line, val text: String, val expression: Expression? = null)

/** Palabras elegidas a mano dentro de una frase (de [anchor] a [end], en cualquier orden). */
private data class WordSelection(val line: Int, val anchor: Int, val end: Int) {
    val range: IntRange get() = minOf(anchor, end)..maxOf(anchor, end)
}

/** Una frase: inglés palabra por palabra (tocables) y su español debajo. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun LineCard(
    line: Line,
    isCurrent: Boolean,
    currentWord: Int,
    looping: Boolean,
    showSpanish: Boolean,
    /** Expresiones de esta frase (se subrayan) */
    matches: List<ExpressionMatch>,
    /** Palabras elegidas a mano, si la selección está en esta frase */
    selected: IntRange?,
    onTap: () -> Unit,
    onWordTap: (Int) -> Unit,
    onWordLongPress: (Int) -> Unit,
    onReveal: () -> Unit,
    onCopy: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(
                if (isCurrent) Brush.linearGradient(listOf(Lumen.Violet.copy(alpha = 0.28f), Lumen.Pink.copy(alpha = 0.12f)))
                else Brush.linearGradient(listOf(Lumen.Surface, Lumen.Surface))
            )
            .then(if (isCurrent) Modifier.border(BorderStroke(1.dp, Lumen.Violet.copy(alpha = 0.7f)), shape) else Modifier)
            .clickable(onClickLabel = "Reproducir desde esta frase", onClick = onTap)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(clock(line.startMs), color = if (isCurrent) Lumen.Violet else Lumen.TextLow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            if (isCurrent) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(6.dp).clip(CircleShape).background(Lumen.Pink))
                Spacer(Modifier.width(4.dp))
                Text("Ahora", color = Lumen.Pink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            if (looping) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.Repeat, "Repitiendo", tint = Lumen.Violet, modifier = Modifier.size(14.dp))
            }
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.Rounded.ContentCopy, "Copiar la frase", tint = Lumen.TextLow,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onCopy).padding(6.dp).size(16.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            line.words.forEachIndexed { i, word ->
                val spoken = isCurrent && i == currentWord
                val match = matches.firstOrNull { i in it.start..it.end }
                val inSelection = selected != null && i in selected
                Text(
                    word.text,
                    Modifier
                        // Subrayado rosa semitransparente que une las palabras de una expresión
                        .then(
                            if (match != null) Modifier.drawBehind {
                                val y = size.height - 1.dp.toPx()
                                val bridge = if (i < match.end) 4.dp.toPx() else 0f
                                drawLine(
                                    Lumen.Pink.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width + bridge, y),
                                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
                                )
                            } else Modifier
                        )
                        .clip(RoundedCornerShape(6.dp))
                        .then(
                            when {
                                spoken -> Modifier.background(Lumen.Violet)
                                inSelection -> Modifier.background(Lumen.Pink.copy(alpha = 0.35f))
                                else -> Modifier
                            }
                        )
                        .combinedClickable(
                            onClickLabel = if (match != null) "Ver «${match.expression.phrase}»" else "Traducir ${word.text}",
                            onLongClickLabel = "Elegir varias palabras",
                            onLongClick = { onWordLongPress(i) },
                            onClick = { onWordTap(i) },
                        )
                        .padding(horizontal = 2.dp),
                    color = when {
                        spoken -> Color.White
                        isCurrent && i < currentWord -> Lumen.TextHigh
                        isCurrent -> Lumen.TextHigh.copy(alpha = 0.75f)
                        else -> Lumen.TextHigh.copy(alpha = 0.85f)
                    },
                    fontSize = if (isCurrent) 19.sp else 16.sp,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (showSpanish) {
            Text(
                line.translation ?: "Traduciendo…",
                color = if (isCurrent) Color(0xFFB9F6CA) else Lumen.TextMid,
                fontSize = if (isCurrent) 15.sp else 14.sp, fontStyle = FontStyle.Italic,
            )
        } else {
            Text(
                "Toca para ver la traducción",
                Modifier.clip(RoundedCornerShape(8.dp)).background(Lumen.SurfaceHigh).clickable(onClick = onReveal)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/**
 * Significado de lo tocado. Una expresión muestra su significado real (del diccionario) frente a
 * lo que dirían sus palabras por separado, para ver por qué juntas significan otra cosa.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PickSheet(
    learn: LearnViewModel,
    pick: Pick,
    alreadySaved: Boolean,
    onListen: () -> Unit,
    /** Texto del botón de escuchar; null lo oculta (cuando el audio no es de Lumen) */
    listenLabel: String? = "Escuchar la frase",
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val line = pick.line
    val expression = pick.expression
    var translation by remember(pick) { mutableStateOf(expression?.meaning) }
    var failed by remember(pick) { mutableStateOf(false) }
    // Palabra por palabra (solo para expresiones): la traducción "literal" que confunde
    var literal by remember(pick) { mutableStateOf<List<Pair<String, String?>>>(emptyList()) }
    LaunchedEffect(pick) {
        if (expression == null) {
            val t = learn.translateWord(pick.text, line.text)
            if (t == null) failed = true else translation = t
        } else {
            val parts = pick.text.split(' ').map(::clean).filter { it.isNotBlank() }
            literal = parts.map { it to null }
            literal = parts.map { it to learn.translateLiteral(it) }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Lumen.Surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            if (expression != null) {
                Text(
                    expression.kindLabel.uppercase(),
                    Modifier.clip(RoundedCornerShape(50)).background(Lumen.Pink.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 3.dp),
                    color = Lumen.Pink, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
            }
            Row(verticalAlignment = Alignment.Top) {
                Text(pick.text, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                IconButton(onClick = { copyText(context, pick.text) }) {
                    Icon(Icons.Rounded.ContentCopy, "Copiar", tint = Lumen.TextMid)
                }
            }
            if (expression != null && !expression.phrase.equals(pick.text, ignoreCase = true)) {
                Text("Forma base: ${expression.phrase}", color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                translation ?: if (failed) "No se pudo traducir (revisa tu conexión)" else "Traduciendo…",
                color = Color(0xFFB9F6CA), style = MaterialTheme.typography.titleLarge,
            )
            if (expression != null && literal.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("Palabra por palabra diría…", color = Lumen.TextLow, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    literal.forEach { (w, t) ->
                        Column(
                            Modifier.clip(RoundedCornerShape(10.dp)).background(Lumen.Bg).padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(w, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(t ?: "…", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "…pero juntas significan «${expression.meaning}». Apréndela como un bloque.",
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Lumen.Bg).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("En la frase", Modifier.weight(1f), color = Lumen.TextLow, style = MaterialTheme.typography.labelSmall)
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).clickable { copyText(context, line.text) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, tint = Lumen.TextMid, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copiar frase", color = Lumen.TextMid, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(line.text, style = MaterialTheme.typography.bodyLarge)
                line.translation?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = Lumen.TextMid, fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (listenLabel != null) GhostButton(listenLabel, Modifier.weight(1f), icon = Icons.Rounded.PlayArrow) {
                    onListen()
                    onDismiss()
                }
                GradientButton(
                    if (alreadySaved) "Guardada" else "Guardar", Modifier.weight(1f),
                    icon = if (alreadySaved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                    height = 48.dp, enabled = !alreadySaved && translation != null,
                ) { translation?.let(onSave) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WordsSheet(
    words: List<SavedWord>,
    currentKey: String,
    onReview: () -> Unit,
    onOpen: (SavedWord) -> Unit,
    onDelete: (SavedWord) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Lumen.Surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("Mis palabras", style = MaterialTheme.typography.titleLarge)
            Text(
                if (words.isEmpty()) "Toca cualquier palabra de la transcripción para traducirla y guardarla aquí."
                else "${words.size} guardadas · toca una de este video para escuchar su frase",
                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
            )
            if (words.isNotEmpty()) {
                val due = remember(words) { Review.due(words).size }
                Spacer(Modifier.height(12.dp))
                GradientButton(
                    if (due > 0) "Repasar ($due ${if (due == 1) "pendiente" else "pendientes"})" else "Repasar todas",
                    Modifier.fillMaxWidth(), icon = Icons.Rounded.Style, height = 48.dp, onClick = onReview,
                )
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                Modifier.fillMaxWidth().height(420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(words, key = { it.id }, contentType = { "word" }) { w ->
                    val here = w.videoUrl == currentKey
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Lumen.Bg)
                            .clickable(enabled = here) { onOpen(w) }.padding(start = 14.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(w.word, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(8.dp))
                                Text(w.translation, color = Color(0xFFB9F6CA), style = MaterialTheme.typography.titleSmall)
                            }
                            Text(w.sentence, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            Text(
                                if (here) "De este video · ${clock(w.timeMs)}" else w.videoTitle,
                                color = if (here) Lumen.Violet else Lumen.TextLow, fontSize = 11.sp, maxLines = 1,
                            )
                        }
                        IconButton(onClick = { onDelete(w) }) { Icon(Icons.Rounded.Delete, "Borrar ${w.word}", tint = Lumen.TextLow) }
                    }
                }
            }
        }
    }
}
