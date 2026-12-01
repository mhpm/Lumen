package com.lumen.downloader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lumen.downloader.util.Platform

val Platform.icon: ImageVector
    get() = when (this) {
        Platform.YOUTUBE -> Icons.Rounded.PlayArrow
        Platform.TIKTOK -> Icons.Rounded.MusicNote
        Platform.SPOTIFY -> Icons.Rounded.GraphicEq
        Platform.INSTAGRAM -> Icons.Rounded.CameraAlt
        Platform.FACEBOOK -> Icons.Rounded.Groups
        Platform.OTHER -> Icons.Rounded.Public
    }

/** Sello de color con el ícono de la red social, para saber de dónde viene cada video. */
@Composable
fun PlatformMark(platform: Platform, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(platform.color),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            platform.icon,
            contentDescription = platform.label,
            // El cian de TikTok es claro: el ícono va oscuro para que se lea
            tint = if (platform == Platform.TIKTOK) Color.Black else Color.White,
            modifier = Modifier.size(size * 0.62f),
        )
    }
}
