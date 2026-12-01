package com.lumen.downloader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumen.downloader.engine.ImageItem
import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.ui.theme.Lumen

/** Elegir qué fotos de un post se descargan. Todas empiezan marcadas. */
@Composable
internal fun PhotosContent(
    info: MediaInfo,
    onSave: (MediaInfo, List<ImageItem>) -> Unit,
    onBack: (() -> Unit)?,
) {
    var picked by remember(info) { mutableStateOf(info.images.map { it.index }.toSet()) }
    val all = picked.size == info.images.size

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", tint = Lumen.TextHigh) }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (info.images.size == 1) "1 foto" else "${info.images.size} fotos",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(info.title, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            TextButton(onClick = { picked = if (all) emptySet() else info.images.map { it.index }.toSet() }) {
                Text(if (all) "Ninguna" else "Todas", color = Lumen.Violet)
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.heightIn(max = 440.dp),
        ) {
            items(info.images, key = { it.index }, contentType = { "photo" }) { image ->
                val on = image.index in picked
                Box(
                    Modifier
                        .aspectRatio(if (image.width > 0 && image.height > 0) (image.width.toFloat() / image.height).coerceIn(0.6f, 1.4f) else 0.8f)
                        .clip(RoundedCornerShape(10.dp))
                        .then(if (on) Modifier.border(2.dp, Lumen.Violet, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable(role = Role.Checkbox) { picked = if (on) picked - image.index else picked + image.index }
                        .semantics {
                            selected = on
                            contentDescription = "Foto ${image.index + 1}"
                        },
                ) {
                    Thumb(image.url, Modifier.fillMaxSize(), corner = 10.dp)
                    if (!on) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                    Box(
                        Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).clip(CircleShape)
                            .then(if (on) Modifier.background(Lumen.Accent) else Modifier.border(2.dp, Color.White, CircleShape)),
                        contentAlignment = Alignment.Center,
                    ) { if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                    Text(
                        "${image.index + 1}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        GradientButton(
            when (picked.size) {
                0 -> "Elige al menos una foto"
                1 -> "Descargar 1 foto"
                else -> "Descargar ${picked.size} fotos"
            },
            Modifier.fillMaxWidth(), icon = Icons.Rounded.Download, height = 56.dp, enabled = picked.isNotEmpty(),
        ) { onSave(info, info.images.filter { it.index in picked }) }
        Spacer(Modifier.height(6.dp))
        Text(
            "Se guardan en tu galería, en Pictures/Lumen.",
            color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}
