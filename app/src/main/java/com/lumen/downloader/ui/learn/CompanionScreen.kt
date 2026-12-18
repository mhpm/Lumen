package com.lumen.downloader.ui.learn

import android.Manifest
import android.app.Activity
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.HorizontalDivider
import android.content.ComponentName
import android.provider.Settings
import androidx.compose.material.icons.rounded.Link
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lumen.downloader.learn.MediaListenerService
import com.lumen.downloader.learn.PlayerLink
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import com.lumen.downloader.learn.AudioCaptureService
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.core.content.ContextCompat
import com.lumen.downloader.learn.SpeechSync
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.lumen.downloader.learn.SubtitleResult
import com.lumen.downloader.learn.Expressions
import com.lumen.downloader.learn.Line
import com.lumen.downloader.learn.Movie
import com.lumen.downloader.learn.WatchApp
import com.lumen.downloader.library.SavedWord
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.theme.Lumen
import kotlinx.coroutines.delay

/** Abre [pkg] en la otra mitad de la pantalla (si Lumen ya está en pantalla dividida) o encima. */
private fun launchBeside(context: Context, pkg: String): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
    intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * Ver una película de Netflix (u otra app) con Lumen al lado, en pantalla dividida: el subtítulo
 * en inglés que importaste, traducido, avanza a la par y puedes tocar cualquier palabra.
 */
@Composable
fun CompanionScreen(
    learn: LearnViewModel,
    companion: CompanionViewModel,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val open by companion.open.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { companion.messages.collect(onMessage) }
    LaunchedEffect(Unit) { learn.messages.collect(onMessage) }
    BackHandler { if (open != null) companion.close() else onBack() }

    val current = open
    if (current == null) {
        MovieList(companion, onBack)
    } else {
        Watching(learn, companion, current, onMessage)
    }
}

// ---------------------------------------------------------------- Lista de subtítulos

@Composable
private fun MovieList(companion: CompanionViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val movies by companion.movies.collectAsStateWithLifecycle()
    val importing by companion.importing.collectAsStateWithLifecycle()
    val connected by companion.connected.collectAsStateWithLifecycle()
    val search by companion.search.collectAsStateWithLifecycle()
    var connecting by remember { mutableStateOf(false) }
    // Los .srt no tienen un tipo fijo (cada app los marca distinto): se deja elegir cualquier archivo
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(companion::import)
    }

    // El Scaffold de LumenRoot ya deja el espacio de la barra de estado
    Column(Modifier.fillMaxSize().background(Lumen.Bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", tint = Lumen.TextHigh) }
            Text("Ver con Netflix o Prime", style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                SearchCard(
                    companion = companion,
                    connected = connected,
                    importing = importing,
                    onConnect = { connecting = true },
                    onImport = { picker.launch(arrayOf("*/*")) },
                )
            }
            if (connected) {
                if (search.loading) item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Lumen.Violet)
                    }
                }
                search.error?.let { error -> item { Text(error, color = Lumen.Amber, style = MaterialTheme.typography.bodyMedium) } }
                if (search.empty) item {
                    Text(
                        "No hay subtítulos en inglés para «${search.query}». Prueba con el título original en inglés, o agrega la temporada y el episodio (S01E02).",
                        color = Lumen.TextMid, style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (search.results.isNotEmpty()) item {
                    Text("Elige uno (los más descargados suelen ir mejor)", Modifier.padding(top = 4.dp), color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall)
                }
                items(search.results, key = { "r${it.fileId}" }) { result ->
                    ResultRow(result, downloading = search.downloading == result.fileId, enabled = search.downloading == null) {
                        companion.downloadSubtitle(result)
                    }
                }
            }
            if (movies.isNotEmpty()) item {
                Text("Tus subtítulos", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            }
            items(movies, key = { it.id }) { movie ->
                MovieRow(movie, onOpen = { companion.openMovie(movie) }, onDelete = { companion.delete(movie) })
            }
        }
    }
    if (connecting) ConnectSheet(companion, onDismiss = { connecting = false })
}

/** Buscador de subtítulos (o, sin cuenta, cómo conectarla) e importar un archivo. */
@Composable
private fun SearchCard(
    companion: CompanionViewModel,
    connected: Boolean,
    importing: Boolean,
    onConnect: () -> Unit,
    onImport: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Lumen.Surface).padding(16.dp)) {
        if (connected) {
            Text("¿Qué vas a ver?", style = MaterialTheme.typography.titleMedium)
            Text(
                "Escribe el título en inglés. Para series, agrega temporada y episodio: Little House on the Prairie S01E02.",
                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Película o serie") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focus.clearFocus()
                    companion.searchSubtitles(query)
                }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            GradientButton("Buscar subtítulos", Modifier.fillMaxWidth(), icon = Icons.Rounded.Search, height = 48.dp, enabled = query.isNotBlank()) {
                focus.clearFocus()
                companion.searchSubtitles(query)
            }
        } else {
            Text(
                "Lumen no puede leer los subtítulos de Netflix, pero puede seguir la película a la par con el subtítulo en inglés de la misma película, y traducirlo.",
                color = Lumen.TextMid, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Step(1, "Conecta tu cuenta gratis de OpenSubtitles (una sola vez).")
            Step(2, "Escribe qué vas a ver: Lumen busca y descarga el subtítulo solo.")
            Step(3, "Pon Netflix (o Prime Video) y Lumen en pantalla dividida y dale play a los dos a la vez.")
            Spacer(Modifier.height(14.dp))
            GradientButton("Conectar OpenSubtitles", Modifier.fillMaxWidth(), icon = Icons.Rounded.Link, height = 48.dp, onClick = onConnect)
        }
        Spacer(Modifier.height(8.dp))
        GhostButton(if (importing) "Leyendo…" else "Importar un archivo .srt", Modifier.fillMaxWidth(), icon = Icons.Rounded.FileOpen) {
            if (!importing) onImport()
        }
        if (connected) {
            Text(
                "Cambiar cuenta de OpenSubtitles",
                Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp).clip(RoundedCornerShape(50))
                    .clickable(onClick = onConnect).padding(horizontal = 10.dp, vertical = 6.dp),
                color = Lumen.TextLow, style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun ResultRow(result: SubtitleResult, downloading: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Lumen.Surface)
            .clickable(enabled = enabled, onClickLabel = "Descargar este subtítulo", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            val episode = if (result.season != null && result.episode != null) " · T${result.season} E${result.episode}" else ""
            Text(
                result.title + (result.year?.let { " ($it)" } ?: "") + episode,
                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(result.release, color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "%,d descargas".format(result.downloads) + if (result.hearingImpaired) " · con sonidos [CC]" else "",
                color = Lumen.TextMid, style = MaterialTheme.typography.labelSmall,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (downloading) CircularProgressIndicator(Modifier.size(24.dp), color = Lumen.Violet, strokeWidth = 2.dp)
        else Icon(Icons.Rounded.Download, "Descargar", tint = if (enabled) Lumen.Violet else Lumen.TextLow)
    }
}

/**
 * Conectar OpenSubtitles: la clave de API y la cuenta del usuario (gratis). Se guardan solo en
 * este teléfono y solo se envían a OpenSubtitles.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectSheet(companion: CompanionViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val (savedKey, savedUser) = remember { companion.openSubtitlesAccount().let { it.first to it.second } }
    var key by remember { mutableStateOf(savedKey) }
    var user by remember { mutableStateOf(savedUser) }
    var password by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Lumen.Surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
        ) {
            Text("Conectar OpenSubtitles", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "Es gratis y se hace una sola vez. Con la cuenta gratuita puedes descargar unos cuantos subtítulos al día.",
                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            Step(1, "Crea tu cuenta en opensubtitles.com.")
            Step(2, "En tu cuenta, entra a «API consumers», crea uno (nombre: Lumen) y copia su API key.")
            Step(3, "Pega aquí la clave, tu usuario y tu contraseña.")
            Spacer(Modifier.height(8.dp))
            GhostButton("Abrir OpenSubtitles", Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.OpenInNew) {
                openUrl(context, "https://www.opensubtitles.com/en/consumers")
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = key, onValueChange = { key = it.trim() }, singleLine = true, label = { Text("API key") },
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = user, onValueChange = { user = it }, singleLine = true, label = { Text("Usuario") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = password, onValueChange = { password = it }, singleLine = true, label = { Text("Contraseña") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
            )
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Lumen.Amber, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(12.dp))
            GradientButton(
                if (checking) "Comprobando…" else "Conectar", Modifier.fillMaxWidth(), height = 48.dp,
                enabled = !checking && key.isNotBlank() && user.isNotBlank() && password.isNotBlank(),
            ) {
                checking = true
                error = null
                companion.connectOpenSubtitles(key, user, password) { e ->
                    checking = false
                    if (e == null) onDismiss() else error = e
                }
            }
            if (savedKey.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                GhostButton("Desconectar", Modifier.fillMaxWidth(), icon = Icons.Rounded.Delete) {
                    companion.disconnectOpenSubtitles()
                    onDismiss()
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Se guardan solo en este teléfono y solo se envían a OpenSubtitles.",
                color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(Lumen.Violet), contentAlignment = Alignment.Center) {
            Text("$n", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun MovieRow(movie: Movie, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Lumen.Surface).clickable(onClick = onOpen)
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Movie, null, tint = Lumen.Violet)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(movie.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${movie.lineCount} frases" + if (movie.positionMs > 0) " · vas en ${clock(movie.positionMs)}" else "",
                color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
            )
        }
        IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Borrar ${movie.title}", tint = Lumen.TextLow) }
    }
}

// ---------------------------------------------------------------- Viendo la película

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun Watching(learn: LearnViewModel, companion: CompanionViewModel, open: OpenMovie, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val playing by companion.playing.collectAsStateWithLifecycle()
    val listen by companion.listen.collectAsStateWithLifecycle()
    val words by learn.words.collectAsStateWithLifecycle()
    val explain by companion.explain.collectAsStateWithLifecycle()
    val connectedSubs by companion.connected.collectAsStateWithLifecycle()
    val findingSpanish by companion.findingSpanish.collectAsStateWithLifecycle()
    var translateMenu by remember { mutableStateOf(false) }
    val watchApp = WatchApp.of(open.movie.app)
    val linked by companion.linked.collectAsStateWithLifecycle()
    // Al volver de Ajustes (donde se da el permiso) se vuelve a buscar la app de la película
    var hasLinkAccess by remember { mutableStateOf(PlayerLink.hasAccess(context)) }
    LifecycleResumeEffect(Unit) {
        hasLinkAccess = PlayerLink.hasAccess(context)
        companion.relink()
        onPauseOrDispose { }
    }
    fun askLinkAccess() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, MediaListenerService::class.java).flattenToString())
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
    }
    // Audio interno (lo que suena en el teléfono, sin micrófono): Android pregunta con su propia ventana
    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) companion.listenWithInternalAudio(result.resultCode, data)
        else companion.listenAndSync() // sin permiso: con el micrófono
    }
    fun listenWithBestSource() {
        val canCapture = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !companion.internalBlocked(watchApp) &&
            AudioCaptureService.projection.value == null
        if (canCapture) {
            captureLauncher.launch(context.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
        } else {
            companion.listenAndSync()
        }
    }
    // El permiso de grabar audio hace falta tanto para el micrófono como para el audio interno
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listenWithBestSource()
        else onMessage("Sin permiso de grabar audio Lumen no puede escuchar la película")
    }
    fun startListening() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            listenWithBestSource()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val lines = open.lines
    val key = "movie:${open.movie.id}"
    var choosingApp by remember { mutableStateOf(false) }

    var position by remember { mutableLongStateOf(companion.clock.positionMs) }
    var current by remember { mutableIntStateOf(-1) }
    var picked by remember { mutableStateOf<Pick?>(null) }
    var showWords by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }

    // El reloj corre en el ViewModel; aquí solo se lee para mostrar la frase que toca
    LaunchedEffect(lines) {
        while (true) {
            val pos = companion.clock.positionMs
            position = pos
            val idx = indexAt(lines, pos)
            if (idx != current) current = idx
            delay(100)
        }
    }
    // Mientras la película corre, la pantalla no se apaga
    val view = LocalView.current
    DisposableEffect(playing) {
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }

    // Leer la configuración hace que esto se recalcule al entrar o salir de la pantalla dividida
    LocalConfiguration.current
    val split = activity?.isInMultiWindowMode == true
    val duration = lines.lastOrNull()?.endMs ?: 1L
    val line = lines.getOrNull(current)
    val next = lines.getOrNull(current + 1)
    val prev = lines.getOrNull(current - 1)
    // Entre una frase y otra la última se atenúa, como cuando desaparece en la tele
    val speaking = line != null && position <= line.endMs + 400

    // Modo burbuja: la frase flota encima de la película en pantalla completa
    var bubblePending by remember { mutableStateOf(false) }
    fun startBubble() {
        BubbleService.start(context, companion, learn)
        val launch = context.packageManager.getLaunchIntentForPackage(watchApp.pkg)
        if (launch != null) context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        else onMessage("${watchApp.label} no está instalada; la burbuja queda encima de lo que abras")
    }
    fun bubble() {
        if (BubbleService.canShow(context)) return startBubble()
        bubblePending = true
        onMessage("Activa Lumen en \"Mostrar sobre otras apps\" y regresa")
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    LifecycleResumeEffect(Unit) {
        if (BubbleService.running.value) BubbleService.stop(context) // de vuelta en Lumen: aquí ya se ve todo
        if (bubblePending && BubbleService.canShow(context)) {
            bubblePending = false
            startBubble()
        }
        onPauseOrDispose { }
    }

    fun openApp(app: WatchApp = watchApp) {
        companion.setApp(app)
        if (!launchBeside(context, app.pkg)) onMessage("${app.label} no está instalada en este teléfono")
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Lumen.Bg)) {
        // En pantalla dividida a Lumen le toca media pantalla (o menos): se muestra lo esencial
        val compact = maxHeight < 480.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = companion::close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver a tus subtítulos", tint = Lumen.TextHigh) }
                Column(Modifier.weight(1f)) {
                    Text(open.movie.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        open.translating ?: if (linked) "Enlazado con ${watchApp.label}: pausa junto" else open.source,
                        color = when {
                            open.translating != null -> Lumen.Violet
                            linked -> Lumen.Mint
                            else -> Lumen.TextLow
                        },
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                // Mejorar la traducción: DeepL y el español de OpenSubtitles
                Box {
                    IconButton(onClick = { translateMenu = true }) {
                        if (findingSpanish) CircularProgressIndicator(Modifier.size(18.dp), color = Lumen.Violet, strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Translate, "Mejorar la traducción", tint = Lumen.TextMid)
                    }
                    DropdownMenu(expanded = translateMenu, onDismissRequest = { translateMenu = false }) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (companion.canUseDeepl) "Traducir otra vez con DeepL"
                                    else "Traducir con DeepL (pega tu clave en Ajustes)"
                                )
                            },
                            enabled = open.translating == null,
                            onClick = {
                                translateMenu = false
                                companion.retranslateWithDeepl()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (!connectedSubs) "Español de OpenSubtitles (conecta tu cuenta)"
                                    else if (open.lines.any { it.human != null }) "Buscar otra vez el español de OpenSubtitles"
                                    else "Agregar el español de OpenSubtitles (1 descarga)"
                                )
                            },
                            enabled = connectedSubs && !findingSpanish,
                            onClick = {
                                translateMenu = false
                                companion.addSpanish()
                            },
                        )
                    }
                }
                IconButton(onClick = { if (listen is ListenState.Idle) startListening() else companion.cancelListen() }) {
                    Icon(Icons.Rounded.Mic, "Escuchar la película y sincronizar", tint = if (listen is ListenState.Idle) Lumen.Mint else Lumen.Pink)
                }
                IconButton(onClick = { showWords = true }) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, "Mis palabras (${words.size})", tint = Lumen.TextMid)
                }
                // Elegir la app (Netflix o Prime Video) y abrirla en la otra mitad
                Box {
                    IconButton(onClick = { choosingApp = true }) {
                        Icon(Icons.Rounded.VerticalSplit, "Abrir ${watchApp.label} al lado", tint = Lumen.Pink)
                    }
                    DropdownMenu(expanded = choosingApp, onDismissRequest = { choosingApp = false }) {
                        WatchApp.entries.forEach { app ->
                            DropdownMenuItem(
                                text = { Text("Ver con ${app.label}") },
                                leadingIcon = {
                                    if (app == watchApp) Icon(Icons.Rounded.Check, null, tint = Lumen.Mint)
                                },
                                onClick = {
                                    choosingApp = false
                                    openApp(app)
                                },
                            )
                        }
                        HorizontalDivider(color = Lumen.Stroke)
                        DropdownMenuItem(
                            text = { Text("Modo burbuja (encima de ${watchApp.label})") },
                            leadingIcon = { Icon(Icons.Rounded.PictureInPictureAlt, null, tint = Lumen.Violet) },
                            onClick = {
                                choosingApp = false
                                bubble()
                            },
                        )
                    }
                }
            }

            ListenBanner(listen, compact, watchApp.label, onListen = ::startListening, onCancel = companion::cancelListen)

            // Para pausar junto con Prime/Netflix, Android pide "acceso a notificaciones"
            if (!hasLinkAccess && listen is ListenState.Idle) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp))
                        .background(Lumen.Violet.copy(alpha = 0.12f)).clickable(onClick = ::askLinkAccess)
                        .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Link, null, tint = Lumen.Violet, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (compact) "Pausar junto con ${watchApp.label}: toca para activar"
                        else "Pausar junto con ${watchApp.label}: toca y activa Lumen en \"acceso a notificaciones\". Así, al pausar la película, Lumen se pausa también (y al revés).",
                        color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                        maxLines = if (compact) 1 else 3, overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!split && !compact && listen is ListenState.Idle) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(14.dp))
                        .background(Lumen.Pink.copy(alpha = 0.12f)).clickable(onClick = { choosingApp = true })
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.VerticalSplit, null, tint = Lumen.Pink, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Pon Lumen en pantalla dividida (desde apps recientes) y toca aquí para abrir ${watchApp.label} en la otra mitad.",
                        color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!compact && prev != null) {
                    Text(prev.text, color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (line == null) {
                    Text(
                        if (position == 0L) "Dale play aquí al mismo tiempo que en ${watchApp.label}." else "Aún no empieza el diálogo…",
                        color = Lumen.TextMid, style = MaterialTheme.typography.bodyLarge,
                    )
                } else {
                    CurrentLine(
                        line = line,
                        speaking = speaking,
                        // Como en los videos: se ilumina la palabra que se está diciendo
                        currentWord = if (speaking) line.words.indexOfLast { it.startMs <= position } else -1,
                        onWordTap = { i ->
                            val m = Expressions.find(line.words.map { it.text }).firstOrNull { i in it.start..it.end }
                            picked = if (m != null) Pick(line, m.text, m.expression) else Pick(line, clean(line.words[i].text))
                        },
                        onCopy = { copyText(context, line.text) },
                        source = open.source,
                        compact = compact,
                        onExplain = { companion.explain(line) },
                    )
                }
                if (open.translating != null && line?.translation == null && compact.not()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = Lumen.Violet, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Traduciendo la película…", color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall)
                    }
                }
                next?.let { n -> NextLine(n, compact, onSync = { companion.syncTo(n) }) }
            }

            Controls(
                position = position,
                duration = duration,
                playing = playing,
                showSlider = !compact || !split,
                onSeek = companion::seekTo,
                onNudge = companion::nudge,
                onPrev = { (line?.takeIf { position - it.startMs > 1_500 } ?: prev ?: line)?.let { companion.seekTo(it.startMs) } },
                onNext = { next?.let { companion.seekTo(it.startMs) } },
                onToggle = companion::togglePlay,
            )
        }
    }

    picked?.let { pick ->
        val savedAs = pick.expression?.phrase ?: pick.text
        PickSheet(
            learn = learn,
            pick = pick,
            alreadySaved = words.any { it.word.equals(savedAs, true) && it.sentence == pick.line.text },
            onListen = {},
            listenLabel = null,
            onSave = { translation ->
                learn.saveWord(
                    SavedWord(
                        word = savedAs, translation = translation, sentence = pick.line.text,
                        sentenceTranslation = pick.line.translation, videoUrl = key, videoTitle = open.movie.title,
                        timeMs = pick.line.startMs,
                    ),
                )
            },
            onDismiss = { picked = null },
        )
    }
    explain?.let { state ->
        ModalBottomSheet(onDismissRequest = companion::closeExplain, containerColor = Lumen.Surface) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
            ) {
                ExplanationBody(
                    state = state,
                    isSaved = { g -> words.any { it.word.equals(g.english, true) && it.sentence == state.line.text } },
                    onSave = { g ->
                        learn.saveWord(
                            SavedWord(
                                word = g.english, translation = g.meaning, sentence = state.line.text,
                                sentenceTranslation = state.line.translation, videoUrl = key, videoTitle = open.movie.title,
                                timeMs = state.line.startMs,
                            ),
                        )
                    },
                )
            }
        }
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
                companion.seekTo(w.timeMs)
            },
            onDelete = { learn.deleteWord(it.id) },
            onDismiss = { showWords = false },
        )
    }
    if (reviewing) ReviewDialog(learn = learn, words = words, onClose = { reviewing = false })
    if (listen is ListenState.NeedsModel) {
        AlertDialog(
            onDismissRequest = companion::cancelListen,
            containerColor = Lumen.Surface,
            title = { Text("Sincronizar escuchando") },
            text = {
                Text(
                    "Lumen escucha unos segundos de la película por el micrófono, reconoce lo que dicen y lo busca en el subtítulo. " +
                        "Primero necesita descargar el reconocedor de voz en inglés (unos ${SpeechSync.MODEL_MB} MB, una sola vez). " +
                        "Después funciona sin internet y lo que escucha no sale del teléfono.",
                    color = Lumen.TextMid,
                )
            },
            confirmButton = { TextButton(onClick = companion::downloadModelAndListen) { Text("Descargar", color = Lumen.Violet) } },
            dismissButton = { TextButton(onClick = companion::cancelListen) { Text("Ahora no", color = Lumen.TextMid) } },
        )
    }
}

/**
 * Estado de "Escuchar y sincronizar": descargando el reconocedor, escuchando (con el volumen
 * que entra, para ver que sí oye) o, en reposo, el botón para hacerlo.
 */
@Composable
private fun ListenBanner(listen: ListenState, compact: Boolean, appLabel: String, onListen: () -> Unit, onCancel: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(shape)
    when (listen) {
        is ListenState.Listening -> Row(
            modifier.background(Lumen.Mint.copy(alpha = 0.14f)).padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Mic, null, tint = Lumen.Mint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (listen.words == 0) "Escuchando la película…" else "Escuchando… ${listen.words} palabras reconocidas",
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(Modifier.height(4.dp))
                // Barra de volumen: si no se mueve, no está llegando el sonido de la película
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Lumen.SurfaceHigh)) {
                    Box(Modifier.fillMaxWidth((listen.level * 3f).coerceIn(0.02f, 1f)).height(4.dp).background(Lumen.Mint))
                }
            }
            IconButton(onClick = onCancel) { Icon(Icons.Rounded.Close, "Dejar de escuchar", tint = Lumen.TextMid) }
        }
        is ListenState.Downloading -> Column(modifier.background(Lumen.Violet.copy(alpha = 0.14f)).padding(12.dp)) {
            Text("Descargando el reconocedor de voz… ${(listen.progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { listen.progress }, modifier = Modifier.fillMaxWidth(), color = Lumen.Violet, trackColor = Lumen.SurfaceHigh)
        }
        else -> if (!compact) Row(
            modifier.background(Lumen.Mint.copy(alpha = 0.10f)).clickable(onClick = onListen).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Mic, null, tint = Lumen.Mint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "Sincronizar escuchando: con $appLabel sonando, toca aquí y Lumen encuentra solo en qué parte va.",
                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** La frase que se está diciendo: inglés con palabras tocables y su español debajo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CurrentLine(
    line: Line,
    speaking: Boolean,
    currentWord: Int,
    source: String,
    compact: Boolean,
    onWordTap: (Int) -> Unit,
    onCopy: () -> Unit,
    onExplain: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val matches = remember(line) { Expressions.find(line.words.map { it.text }) }
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (speaking) Lumen.Violet.copy(alpha = 0.22f) else Lumen.Surface)
            .border(1.dp, if (speaking) Lumen.Violet.copy(alpha = 0.7f) else Lumen.Stroke, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(clock(line.startMs), color = if (speaking) Lumen.Violet else Lumen.TextLow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.Rounded.ContentCopy, "Copiar la frase", tint = Lumen.TextLow,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onCopy).padding(6.dp).size(16.dp),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            line.words.forEachIndexed { i, word ->
                val inExpression = matches.any { i in it.start..it.end }
                val spoken = i == currentWord
                Text(
                    word.text,
                    Modifier.clip(RoundedCornerShape(6.dp))
                        .then(
                            when {
                                spoken -> Modifier.background(Lumen.Violet)
                                inExpression -> Modifier.background(Lumen.Pink.copy(alpha = 0.18f))
                                else -> Modifier
                            }
                        )
                        .clickable(onClickLabel = "Traducir ${word.text}") { onWordTap(i) }
                        .padding(horizontal = 2.dp),
                    color = when {
                        spoken -> Color.White
                        // Lo que ya se dijo queda un poco más tenue
                        speaking && currentWord > i -> Lumen.TextHigh.copy(alpha = 0.75f)
                        speaking -> Lumen.TextHigh
                        else -> Lumen.TextHigh.copy(alpha = 0.6f)
                    },
                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Translate, null, tint = Lumen.TextLow, modifier = Modifier.padding(top = 3.dp).size(14.dp))
            Spacer(Modifier.width(6.dp))
            Translations(line.translation, machineLabel(source), line.human, highlight = speaking)
        }
        Spacer(Modifier.height(8.dp))
        ExplainButton(compact = compact, onClick = onExplain)
    }
}

/** La frase que viene, con el botón para sincronizar: tócalo justo cuando la escuches en Netflix. */
@Composable
private fun NextLine(line: Line, compact: Boolean, onSync: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Lumen.Surface).padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Sigue", color = Lumen.TextLow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(line.text, style = MaterialTheme.typography.bodyMedium, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "Se dijo ya",
            Modifier.clip(RoundedCornerShape(50)).background(Lumen.Violet).clickable(onClickLabel = "Sincronizar con esta frase", onClick = onSync)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun Controls(
    position: Long,
    duration: Long,
    playing: Boolean,
    showSlider: Boolean,
    onSeek: (Long) -> Unit,
    onNudge: (Long) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggle: () -> Unit,
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxWidth().background(Lumen.Surface).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp)) {
        if (showSlider) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(clock(dragging?.toLong() ?: position), color = Lumen.TextMid, fontSize = 12.sp, modifier = Modifier.width(48.dp))
                Slider(
                    value = (dragging ?: position.toFloat()).coerceIn(0f, duration.toFloat()),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { onSeek(it.toLong()) }
                        dragging = null
                    },
                    valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = Lumen.Violet, activeTrackColor = Lumen.Violet, inactiveTrackColor = Lumen.SurfaceHigh),
                )
                Text(clock(duration), color = Lumen.TextLow, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NudgeButton("−0.5 s", "Atrasar los subtítulos medio segundo") { onNudge(-500) }
            IconButton(onClick = onPrev) { Icon(Icons.Rounded.SkipPrevious, "Frase anterior", tint = Lumen.TextHigh) }
            IconButton(onClick = onToggle, modifier = Modifier.size(50.dp).clip(CircleShape).background(Lumen.Accent)) {
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (playing) "Pausar el subtítulo" else "Iniciar el subtítulo", tint = Color.White, modifier = Modifier.size(30.dp),
                )
            }
            IconButton(onClick = onNext) { Icon(Icons.Rounded.SkipNext, "Frase siguiente", tint = Lumen.TextHigh) }
            NudgeButton("+0.5 s", "Adelantar los subtítulos medio segundo") { onNudge(500) }
        }
        if (!showSlider) {
            Text(clock(position), Modifier.align(Alignment.CenterHorizontally), color = Lumen.TextLow, fontSize = 11.sp)
        }
    }
}

@Composable
private fun NudgeButton(label: String, description: String, onClick: () -> Unit) {
    Text(
        label,
        Modifier.clip(RoundedCornerShape(50)).background(Lumen.SurfaceHigh)
            .clickable(onClickLabel = description, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        color = Lumen.TextHigh, style = MaterialTheme.typography.labelMedium,
    )
}
