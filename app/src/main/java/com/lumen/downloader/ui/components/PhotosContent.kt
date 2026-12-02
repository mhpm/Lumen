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
import androidx.compose.material.icons.rounded.PlayArrow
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
import com.lumen.downloader.util.Fmt

/** "3 fotos", "1 video", "2 fotos y 1 video"… */
internal fun postCountLabel(items: List<ImageItem>): String {
    val videos = items.count { it.isVideo }
    val photos = items.size - videos
    val parts = listOfNotNull(
        photos.takeIf { it > 0 }?.let { if (it == 1) "1 foto" else "$it fotos" },
        videos.takeIf { it > 0 }?.let { if (it == 1) "1 video" else "$it videos" },
    )
    return parts.joinToString(" y ").ifEmpty { "Nada" }
}

/** Elegir qué fotos y videos de un post (o carrusel) se descargan. Todos empiezan marcados. */
@Composable
internal fun PhotosContent(
    info: MediaInfo,
    onSave: (MediaInfo, List<ImageItem>) -> Unit,
    onBack: (() -> Unit)?,
) {
    var picked by remember(info) { mutableStateOf(info.images.map { it.index }.toSet()) }
    val all = picked.size == info.images.size
    val selection = info.images.filter { it.index in picked }
    val hasVideos = info.images.any { it.isVideo }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", tint = Lumen.TextHigh) }
            }
            Column(Modifier.weight(1f)) {
                Text(postCountLabel(info.images).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
                Text(info.title, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            TextButton(onClick = { picked = if (all) emptySet() else info.images.map { it.index }.toSet() }) {
                Text(if (all) "Ninguno" else "Todo", color = Lumen.Violet)
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.heightIn(max = 440.dp),
        ) {
            items(info.images, key = { it.index }, contentType = { if (it.isVideo) "video" else "photo" }) { image ->
                val on = image.index in picked
                Box(
                    Modifier
                        .aspectRatio(if (image.width > 0 && image.height > 0) (image.width.toFloat() / image.height).coerceIn(0.6f, 1.4f) else 0.8f)
                        .clip(RoundedCornerShape(10.dp))
                        .then(if (on) Modifier.border(2.dp, Lumen.Violet, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable(role = Role.Checkbox) { picked = if (on) picked - image.index else picked + image.index }
                        .semantics {
                            selected = on
                            contentDescription = "${if (image.isVideo) "Video" else "Foto"} ${image.index + 1}"
                        },
                ) {
                    Thumb(image.url, Modifier.fillMaxSize(), corner = 10.dp)
                    if (!on) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                    if (image.isVideo) {
                        Icon(
                            Icons.Rounded.PlayArrow, null, tint = Color.White,
                            modifier = Modifier.align(Alignment.Center).size(34.dp).clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)).padding(5.dp),
                        )
                    }
                    Box(
                        Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).clip(CircleShape)
                            .then(if (on) Modifier.background(Lumen.Accent) else Modifier.border(2.dp, Color.White, CircleShape)),
                        contentAlignment = Alignment.Center,
                    ) { if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                    val corner = if (image.isVideo) Fmt.duration(image.durationSec).ifBlank { "Video" } else "${image.index + 1}"
                    Text(
                        corner, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        GradientButton(
            if (selection.isEmpty()) "Elige al menos uno" else "Descargar ${postCountLabel(selection)}",
            Modifier.fillMaxWidth(), icon = Icons.Rounded.Download, height = 56.dp, enabled = selection.isNotEmpty(),
        ) { onSave(info, selection) }
        Spacer(Modifier.height(6.dp))
        Text(
            if (hasVideos) "Fotos en Pictures/Lumen; videos en Movies/Lumen (en la mejor calidad)."
            else "Se guardan en tu galería, en Pictures/Lumen.",
            color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}
