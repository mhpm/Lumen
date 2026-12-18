package com.lumen.downloader.ui.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumen.downloader.learn.Gloss
import com.lumen.downloader.ui.theme.Lumen

/** El botón para pedirle a Claude que explique la frase. */
@Composable
fun ExplainButton(compact: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Lumen.Violet.copy(alpha = 0.18f)).clickable(onClick = onClick)
            .padding(horizontal = if (compact) 9.dp else 12.dp, vertical = if (compact) 5.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = Lumen.Violet, modifier = Modifier.size(if (compact) 14.dp else 16.dp))
        Spacer(Modifier.width(5.dp))
        Text("Explícame la frase", color = Lumen.TextHigh, fontSize = if (compact) 12.sp else 13.sp, maxLines = 1, softWrap = false)
    }
}

/** Las traducciones de la frase: la automática (DeepL o el teléfono) y la de personas (OpenSubtitles). */
@Composable
fun Translations(machine: String?, machineLabel: String, human: String?, highlight: Boolean, size: Int = 16) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            machine ?: "Traduciendo…",
            color = if (highlight) Color(0xFFB9F6CA) else Lumen.TextMid,
            fontSize = size.sp, fontStyle = FontStyle.Italic,
        )
        if (machine != null) Text(machineLabel, color = Lumen.TextLow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        if (human != null && !human.equals(machine, ignoreCase = true)) {
            Text(human, color = if (highlight) Color(0xFFFFE0A3) else Lumen.TextMid, fontSize = size.sp, fontStyle = FontStyle.Italic)
            Text("OpenSubtitles (hecho por personas)", color = Lumen.TextLow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Qué fuente hizo la traducción automática, en corto. */
fun machineLabel(source: String) = when {
    source.contains("DeepL", ignoreCase = true) -> "DeepL"
    source.contains("ML Kit", ignoreCase = true) || source.contains("teléfono") -> "Traductor del teléfono"
    else -> source
}

/**
 * La explicación de Claude: la traducción natural, cada palabra con su significado en esa frase
 * (y un botón para guardarla en Mis palabras) y notas para aprender a usarla.
 */
@Composable
fun ExplanationBody(
    state: ExplainState,
    isSaved: (Gloss) -> Boolean,
    onSave: (Gloss) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(state.line.text, color = Lumen.TextHigh, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        when {
            state.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Lumen.Violet, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Claude está explicando la frase…", color = Lumen.TextMid, fontSize = 14.sp)
            }
            state.error != null -> Text(state.error, color = Lumen.Amber, fontSize = 14.sp)
            else -> {
                val result = state.result ?: return@Column
                Text(result.natural, color = Color(0xFFB9F6CA), fontSize = 16.sp, fontStyle = FontStyle.Italic)
                Text("PALABRA POR PALABRA", color = Lumen.TextLow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                result.words.forEach { g -> GlossRow(g, isSaved(g)) { onSave(g) } }
                if (result.notes.isNotEmpty()) {
                    Text("PARA APRENDER", color = Lumen.TextLow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    result.notes.forEach { note ->
                        Row {
                            Text("•", color = Lumen.Violet, fontSize = 14.sp)
                            Spacer(Modifier.width(6.dp))
                            Text(note, color = Lumen.TextMid, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlossRow(g: Gloss, saved: Boolean, onSave: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)).padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.english, color = Lumen.TextHigh, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(g.meaning, color = Color(0xFFB9F6CA), fontSize = 15.sp, modifier = Modifier.weight(1f, fill = false))
            }
            val detail = listOfNotNull(g.kind.takeIf { it.isNotBlank() }, g.base.takeIf { it.isNotBlank() && !it.equals(g.english, true) })
            if (detail.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(detail.joinToString(" · "), color = Lumen.TextLow, fontSize = 12.sp)
            }
        }
        Icon(
            if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
            if (saved) "Ya está en Mis palabras" else "Guardar ${g.english} en Mis palabras",
            tint = if (saved) Lumen.Mint else Lumen.TextMid,
            modifier = Modifier.clip(CircleShape).clickable(enabled = !saved, onClick = onSave).padding(8.dp).size(20.dp),
        )
    }
}
