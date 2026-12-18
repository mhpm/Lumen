package com.lumen.downloader.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.PasswordVisualTransformation
import android.content.Intent
import android.net.Uri
import com.lumen.downloader.learn.DeepL
import com.lumen.downloader.learn.Explainer
import androidx.compose.material.icons.rounded.AutoAwesome
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.Bolt
import com.lumen.downloader.ui.components.GhostButton
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.downloader.engine.EngineStatus
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.GradientButton
import com.lumen.downloader.ui.components.LumenCard
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Prefs

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val engine by vm.engine.collectAsStateWithLifecycle()
    val youtubeSignedIn by vm.youtubeSignedIn.collectAsStateWithLifecycle()
    var autoUpdate by remember { mutableStateOf(prefs.autoUpdateEngine) }
    var parallel by remember { mutableIntStateOf(prefs.maxParallel) }
    var autoClipboard by remember { mutableStateOf(prefs.autoAnalyzeClipboard) }
    var saveData by remember { mutableStateOf(prefs.saveMobileData) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(2.dp))
        Text("Ajustes", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp, top = 12.dp))

        // Motor
        LumenCard(Modifier.fillMaxWidth()) {
            Column {
                Header(Icons.Rounded.Bolt, "Motor de descarga (yt-dlp)")
                val (label, color) = when (val s = engine) {
                    EngineStatus.Starting -> "Iniciando…" to Lumen.Amber
                    is EngineStatus.Updating -> "Actualizando…" to Lumen.Amber
                    is EngineStatus.Ready -> "Listo · versión ${s.version ?: "?"}" to Lumen.Mint
                    is EngineStatus.Failed -> "Error: ${s.message}" to Lumen.Danger
                }
                Text(label, color = color, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Si YouTube, Instagram o Facebook dejan de funcionar, casi siempre se arregla actualizando.",
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                GradientButton(
                    "Actualizar yt-dlp ahora", Modifier.fillMaxWidth(), icon = Icons.Rounded.Sync, height = 46.dp,
                    enabled = engine is EngineStatus.Ready,
                ) { vm.updateEngine() }
                Spacer(Modifier.height(6.dp))
                ToggleRow("Actualizar automáticamente (1 vez al día)", autoUpdate) {
                    autoUpdate = it; prefs.autoUpdateEngine = it
                }
            }
        }

        LumenCard(Modifier.fillMaxWidth()) {
            Column {
                Header(Icons.Rounded.AccountCircle, "Cuenta de YouTube")
                Text(
                    if (youtubeSignedIn) "Conectada. Lumen solo la usa para mostrar tu historial, tus listas y tus suscripciones."
                    else "Sin conectar. Inicia sesión para ver tu historial, tus listas y tus suscripciones en Inicio.",
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Las búsquedas y descargas nunca usan tu cuenta. La sesión se guarda solo en este teléfono.",
                    color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                if (youtubeSignedIn) {
                    GhostButton("Cerrar sesión", Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.Logout, onClick = vm::signOutYoutube)
                } else {
                    GradientButton("Iniciar sesión", Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.Login, height = 46.dp, onClick = vm::openYoutubeLogin)
                }
            }
        }

        DeepLCard(prefs)
        ClaudeCard(prefs)

        LumenCard(Modifier.fillMaxWidth()) {
            Column {
                Header(Icons.Rounded.ContentPaste, "Enlaces copiados")
                Text(
                    "Si al abrir Lumen tienes copiado un enlace de YouTube, TikTok, Instagram, Facebook o Spotify, " +
                        "se analiza solo y aparecen las calidades disponibles.",
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                ToggleRow("Analizar automáticamente", autoClipboard) {
                    autoClipboard = it; prefs.autoAnalyzeClipboard = it
                }
            }
        }

        LumenCard(Modifier.fillMaxWidth()) {
            Column {
                Header(Icons.Rounded.DataSaverOn, "Ahorro de datos móviles")
                Text(
                    "Con datos móviles, la vista previa y la música que escuchas sin descargar se reproducen " +
                        "en calidad estándar (360p). Con Wi-Fi, en HD (720p). Las descargas no cambian.",
                    color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                ToggleRow("Calidad estándar con datos móviles", saveData) {
                    saveData = it; prefs.saveMobileData = it
                }
            }
        }

        // Descargas
        LumenCard(Modifier.fillMaxWidth()) {
            Column {
                Header(Icons.Rounded.Speed, "Descargas simultáneas")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..4).forEach { n ->
                        val sel = n == parallel
                        Box(
                            Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                                .then(if (sel) Modifier.background(Lumen.Accent) else Modifier.background(Lumen.SurfaceHigh))
                                .clickable { parallel = n; prefs.maxParallel = n },
                            contentAlignment = Alignment.Center,
                        ) { Text("$n", color = if (sel) Color.White else Lumen.TextMid, style = MaterialTheme.typography.labelLarge) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Se aplica al volver a abrir la app.", color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall)
            }
        }

        LumenCard(Modifier.fillMaxWidth()) {
            Column {
                Header(Icons.Rounded.Folder, "Dónde se guardan")
                Text("Videos: Movies/Lumen (aparecen en tu Galería)", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
                Text("Audio: Music/Lumen (aparecen en tu app de música)", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
            }
        }

        LumenCard(Modifier.fillMaxWidth()) {
            Column {
                Header(Icons.Rounded.Info, "Acerca de")
                Text("Lumen 0.23.1 · uso personal · motor yt-dlp + FFmpeg", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun Header(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(Lumen.AccentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Lumen.Violet, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun ToggleRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Lumen.Violet, checkedThumbColor = Color.White),
        )
    }
}

/**
 * "Explícame la frase": la clave de Claude del usuario. Solo se usa cuando toca ese botón;
 * se guarda solo en este teléfono y solo se envía a Anthropic.
 */
@Composable
private fun ClaudeCard(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(prefs.claudeKey) }
    var input by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    fun check(key: String) {
        checking = true
        scope.launch {
            status = try {
                Explainer.check(key)
                "Funciona · Claude Haiku 5.5"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: "No se pudo comprobar la clave"
            }
            checking = false
        }
    }
    LaunchedEffect(Unit) { if (saved.isNotBlank()) check(saved) }

    LumenCard(Modifier.fillMaxWidth()) {
        Column {
            Header(Icons.Rounded.AutoAwesome, "Claude (explicar frases)")
            Text(
                "Con el botón \"Explícame la frase\" Claude te explica palabra por palabra qué significa y cómo se usa. " +
                    "Solo gasta cuando lo tocas (una fracción de centavo por frase) y cada frase explicada se guarda para no pagarla dos veces.",
                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
            )
            status?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = if (it.startsWith("Funciona")) Lumen.Mint else Lumen.Amber, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            if (saved.isBlank()) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it.trim() }, singleLine = true,
                    placeholder = { Text("Pega tu clave de Claude") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Conseguir clave", Modifier.weight(1f), icon = Icons.AutoMirrored.Rounded.OpenInNew) {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://platform.claude.com/settings/keys")))
                        }
                    }
                    GradientButton("Guardar", Modifier.weight(1f), height = 48.dp, enabled = input.isNotBlank() && !checking) {
                        prefs.claudeKey = input
                        saved = input
                        input = ""
                        check(saved)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "En platform.claude.com carga un saldo pequeño y crea una clave en API Keys. Se guarda solo en este teléfono.",
                    color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
                )
            } else {
                GhostButton("Quitar clave", Modifier.fillMaxWidth(), icon = Icons.Rounded.Delete) {
                    prefs.claudeKey = ""
                    saved = ""
                    status = null
                }
            }
        }
    }
}

/**
 * Traducción más precisa para Aprender inglés: la clave gratuita de DeepL del usuario.
 * Se guarda solo en este teléfono y solo se envía a DeepL.
 */
@Composable
private fun DeepLCard(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(prefs.deeplKey) }
    var input by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var learnOnDownload by remember { mutableStateOf(prefs.learnOnDownload) }

    fun check(key: String) {
        checking = true
        scope.launch {
            status = try {
                val (used, limit) = DeepL.usage(key)
                "Funciona · usados ${"%,d".format(used)} de ${"%,d".format(limit)} caracteres"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: "No se pudo comprobar la clave"
            }
            checking = false
        }
    }
    LaunchedEffect(Unit) { if (saved.isNotBlank()) check(saved) }

    LumenCard(Modifier.fillMaxWidth()) {
        Column {
            Header(Icons.Rounded.Translate, "Aprender inglés")
            ToggleRow("Prepararlo al descargar (descargas rápidas y playlists)", learnOnDownload) {
                learnOnDownload = it; prefs.learnOnDownload = it
            }
            Text(
                "En la hoja de descarga puedes elegirlo para cada video o canción.",
                color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            Text("Traducción", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                if (saved.isBlank()) "Ahora traduce el traductor del teléfono. Con una clave gratis de DeepL las traducciones son mucho más precisas y naturales."
                else "Traduciendo con DeepL. Si falla o se acaba el mes, Lumen usa el traductor del teléfono.",
                color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
            )
            status?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = if (it.startsWith("Funciona")) Lumen.Mint else Lumen.Amber, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            if (saved.isBlank()) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it.trim() }, singleLine = true,
                    placeholder = { Text("Pega tu clave de DeepL") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Conseguir clave", Modifier.weight(1f), icon = Icons.AutoMirrored.Rounded.OpenInNew) {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.deepl.com/pro-api")))
                        }
                    }
                    GradientButton("Guardar", Modifier.weight(1f), height = 48.dp, enabled = input.isNotBlank() && !checking) {
                        prefs.deeplKey = input
                        saved = input
                        input = ""
                        check(saved)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Crea una cuenta gratis en DeepL (plan API Developer: 1 millón de caracteres en total, unas 15 películas) y copia la clave de tu cuenta.",
                    color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
                )
            } else {
                GhostButton("Quitar clave", Modifier.fillMaxWidth(), icon = Icons.Rounded.Delete) {
                    prefs.deeplKey = ""
                    saved = ""
                    status = null
                }
            }
        }
    }
}
