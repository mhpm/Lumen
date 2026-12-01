package com.lumen.downloader.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lumen.downloader.engine.EngineStatus
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Platform

/** Tarjeta base: superficie oscura con borde sutil. */
@Composable
fun LumenCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    background: Brush? = null,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .clip(shape)
            .then(if (background != null) Modifier.background(background) else Modifier.background(Lumen.Surface))
            .border(1.dp, Lumen.Stroke, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding)
    ) { content() }
}

@Composable
fun GradientButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 52.dp,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .height(height)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) Lumen.Accent else Brush.linearGradient(listOf(Lumen.SurfaceHigh, Lumen.SurfaceHigh)))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = if (enabled) Color.White else Lumen.TextLow, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Lumen.SurfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Lumen.TextHigh, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = Lumen.TextHigh, style = MaterialTheme.typography.labelLarge)
    }
}

/** Botón circular de icono. */
@Composable
fun RoundIcon(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    gradient: Boolean = false,
    tint: Color = Lumen.TextHigh,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (gradient) Lumen.Accent else Brush.linearGradient(listOf(Lumen.SurfaceHigh, Lumen.SurfaceHigh)))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = if (gradient) Color.White else tint, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun PlatformBadge(platform: Platform, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(platform.color.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(platform.color))
        Spacer(Modifier.width(5.dp))
        Text(platform.label, color = platform.color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, color: Color = Lumen.TextMid, bg: Color = Lumen.SurfaceHigh) {
    Text(
        text,
        modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    )
}

/** Miniatura con esquinas redondeadas y un overlay opcional (duración, icono…). */
@Composable
fun Thumb(
    url: String?,
    modifier: Modifier = Modifier,
    corner: Dp = 14.dp,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(Lumen.SurfaceHigh)
    ) {
        if (url != null) {
            AsyncImage(
                model = url, contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        }
        overlay()
    }
}

@Composable
fun BoxScope.DurationTag(text: String) {
    if (text.isBlank()) return
    Text(
        text,
        Modifier
            .align(Alignment.BottomEnd)
            .padding(6.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
    )
}

/** Bloque que "respira" mientras carga. */
@Composable
fun Skeleton(modifier: Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    val t = rememberInfiniteTransition(label = "skeleton")
    val a by t.animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "a")
    // graphicsLayer: la transparencia cambia al dibujar, sin recomponer en cada fotograma
    Box(modifier.graphicsLayer { alpha = a }.clip(shape).background(Lumen.SurfaceHigh))
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.padding(top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = Lumen.TextHigh, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** Avisa si el motor yt-dlp todavía se está preparando o falló. */
@Composable
fun EngineBanner(status: EngineStatus, modifier: Modifier = Modifier) {
    val (icon, text, color) = when (status) {
        is EngineStatus.Ready -> return
        EngineStatus.Starting -> Triple(Icons.Rounded.Bolt, "Preparando el motor de descarga (solo la primera vez tarda)…", Lumen.Violet)
        is EngineStatus.Updating -> Triple(Icons.Rounded.Sync, "Actualizando yt-dlp…", Lumen.Amber)
        is EngineStatus.Failed -> Triple(Icons.Rounded.ErrorOutline, "El motor no inició: ${status.message}", Lumen.Danger)
    }
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (status is EngineStatus.Failed) Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        else CircularProgressIndicator(color = color, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = color, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(84.dp).clip(CircleShape).background(Lumen.AccentSoft),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = Lumen.Violet, modifier = Modifier.size(38.dp)) }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = Lumen.TextHigh)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Lumen.TextMid, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
