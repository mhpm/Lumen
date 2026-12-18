package com.lumen.downloader.ui.screens

import com.lumen.downloader.learn.WatchApp
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import android.content.ClipboardManager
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.account.YoutubeAccountCard
import com.lumen.downloader.ui.library.LibraryViewModel
import com.lumen.downloader.ui.components.EngineBanner
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.components.LumenCard
import com.lumen.downloader.ui.components.PlatformBadge
import com.lumen.downloader.ui.components.SectionTitle
import com.lumen.downloader.ui.components.Thumb
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Platform

@Composable
fun HomeScreen(
    vm: MainViewModel,
    library: LibraryViewModel,
    onOpenSearch: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenStatuses: () -> Unit,
    onOpenCompanion: () -> Unit,
) {
    val engine by vm.engine.collectAsStateWithLifecycle()
    val clip by vm.clipboard.collectAsStateWithLifecycle()
    val youtubeSignedIn by vm.youtubeSignedIn.collectAsStateWithLifecycle()
    val media by library.media.collectAsStateWithLifecycle()
    val recent = remember(media) { media.orEmpty().take(10) }

    Box(Modifier.fillMaxSize()) {
        // Halo de color detrás del encabezado
        Box(
            Modifier
                .size(360.dp)
                .offset(x = (-80).dp, y = (-140).dp)
                .background(Lumen.Glow, CircleShape)
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(18.dp))
            Text("Lumen", style = MaterialTheme.typography.headlineLarge.copy(brush = Lumen.Accent))
            Spacer(Modifier.height(16.dp))
            EngineBanner(engine, Modifier.fillMaxWidth().padding(bottom = 12.dp))

            LinkInput(onSubmit = vm::openLink)

            // Enlace copiado detectado
            clip?.let { url ->
                Spacer(Modifier.height(12.dp))
                LumenCard(Modifier.fillMaxWidth(), background = Lumen.AccentSoft, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ContentPaste, null, tint = Lumen.Violet, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Enlace copiado", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            PlatformBadge(Platform.fromUrl(url))
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Rounded.Close, "Descartar", tint = Lumen.TextMid,
                                modifier = Modifier.size(28.dp).clip(CircleShape).clickable { vm.dismissClipboard(url) }.padding(5.dp),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(url, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(10.dp))
                        GradientButton("Descargar este enlace", Modifier.fillMaxWidth(), icon = Icons.Rounded.Download, height = 44.dp) {
                            vm.openLink(url)
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            // Buscador de YouTube (atajo)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Lumen.Surface)
                    .clickable(onClick = onOpenSearch)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = Lumen.TextMid)
                Spacer(Modifier.width(10.dp))
                Text("Buscar en YouTube…", color = Lumen.TextLow, style = MaterialTheme.typography.bodyMedium)
            }

            if (recent.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                SectionTitle("Recientes") {
                    Text("Ver todo", color = Lumen.Violet, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpenLibrary).padding(6.dp))
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recent, key = { it.id }, contentType = { "recent" }) { item ->
                        Column(
                            Modifier.width(160.dp).clip(RoundedCornerShape(14.dp))
                                .clickable { vm.play(item, media.orEmpty().filter { it.isAudio == item.isAudio }) }
                        ) {
                            Thumb(item.thumbnail, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                                if (item.isAudio) Icon(
                                    Icons.Rounded.MusicNote, null, tint = Color.White,
                                    modifier = Modifier.align(Alignment.Center).size(34.dp).clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.5f)).padding(6.dp),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(item.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            // Cuenta de YouTube: historial, listas, suscripciones…
            YoutubeAccountCard(signedIn = youtubeSignedIn, onSignIn = vm::openYoutubeLogin, onOpen = vm::openAccountFeed)

            Spacer(Modifier.height(22.dp))
            // Estados de WhatsApp
            LumenCard(
                Modifier.fillMaxWidth(),
                background = Brush.linearGradient(listOf(Color(0xFF25D366).copy(alpha = 0.22f), Lumen.Surface)),
                onClick = onOpenStatuses,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF25D366)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Forum, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Estados de WhatsApp", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Guarda las fotos y videos de los estados que ya viste.",
                            color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Lumen.TextMid)
                }
            }

            Spacer(Modifier.height(12.dp))
            // Aprender inglés con tus películas de Netflix o Prime (subtítulo a la par, en pantalla dividida)
            LumenCard(
                Modifier.fillMaxWidth(),
                background = Brush.linearGradient(listOf(Color(0xFFE50914).copy(alpha = 0.20f), Color(0xFF1A98FF).copy(alpha = 0.16f), Lumen.Surface)),
                onClick = onOpenCompanion,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StreamingIcons()
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Inglés con tus películas", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Subtítulos en inglés y español a la par de tu película, en pantalla dividida.",
                            color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Lumen.TextMid)
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Los íconos de Netflix y Prime Video tal como están instalados en el teléfono, encimados. */
@Composable
private fun StreamingIcons() {
    val context = LocalContext.current
    val icons = remember {
        WatchApp.entries.mapNotNull { app ->
            runCatching { context.packageManager.getApplicationIcon(app.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    if (icons.isEmpty()) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFE50914)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Movie, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
        return
    }
    Box(Modifier.width(if (icons.size > 1) 60.dp else 46.dp).height(46.dp)) {
        icons.forEachIndexed { i, icon ->
            Image(
                icon, null,
                Modifier.padding(start = (i * 26).dp, top = (i * 12).dp).size(if (icons.size > 1) 34.dp else 46.dp)
                    .clip(RoundedCornerShape(10.dp)).border(1.5.dp, Lumen.Surface, RoundedCornerShape(10.dp)),
            )
        }
    }
}

@Composable
private fun LinkInput(onSubmit: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    LumenCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Lumen.Bg)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Link, null, tint = Lumen.TextLow, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (text.isEmpty()) Text("Pega aquí el enlace del video", color = Lumen.TextLow, style = MaterialTheme.typography.bodyMedium)
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Lumen.TextHigh, fontSize = 14.sp),
                        cursorBrush = SolidColor(Lumen.Violet),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { if (text.isNotBlank()) onSubmit(text) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (text.isNotEmpty()) {
                    Icon(Icons.Rounded.Close, "Borrar", tint = Lumen.TextMid,
                        modifier = Modifier.size(28.dp).clip(CircleShape).clickable { text = "" }.padding(4.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("Pegar", Modifier.weight(1f), icon = Icons.Rounded.ContentPaste) {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.primaryClip?.getItemAt(0)?.text
                        ?.let { text = it.toString() }
                }
                GradientButton("Descargar", Modifier.weight(1.4f), icon = Icons.Rounded.Download, height = 48.dp, enabled = text.isNotBlank()) {
                    onSubmit(text)
                }
            }
        }
    }
}
