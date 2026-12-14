package com.lumen.downloader.ui.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumen.downloader.insights.ChannelAnalysis
import com.lumen.downloader.insights.Monetization
import com.lumen.downloader.insights.Outlier
import com.lumen.downloader.ui.InsightsState
import com.lumen.downloader.ui.MainViewModel
import com.lumen.downloader.ui.components.GhostButton
import com.lumen.downloader.ui.screens.ShortTile
import com.lumen.downloader.ui.theme.Lumen
import com.lumen.downloader.util.Fmt
import java.util.Locale

/**
 * Análisis del canal abierto, al estilo de vidIQ: cómo le va, si gana dinero con YouTube y qué le
 * funciona. Todo sale de sus videos más recientes y de páginas públicas; lo que se deduce se dice.
 */
@Composable
fun ChannelInsightsScreen(vm: MainViewModel, state: InsightsState, channelName: String) {
    BackHandler(onBack = vm::closeInsights)
    Surface(Modifier.fillMaxSize(), color = Lumen.Bg) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm::closeInsights) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", tint = Lumen.TextHigh) }
                Column(Modifier.weight(1f)) {
                    Text("Análisis del canal", style = MaterialTheme.typography.titleMedium)
                    Text(channelName, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            when (state) {
                is InsightsState.Loading -> Centered {
                    CircularProgressIndicator(color = Lumen.Violet, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(14.dp))
                    Text(state.step, color = Lumen.TextMid, style = MaterialTheme.typography.bodyMedium)
                }
                is InsightsState.Failed -> Centered {
                    Text(state.message, color = Lumen.TextMid, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    GhostButton("Reintentar", icon = Icons.Rounded.Refresh, onClick = vm::openInsights)
                }
                is InsightsState.Ready -> Report(vm, state.data, channelName)
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

@Composable
private fun Report(vm: MainViewModel, a: ChannelAnalysis, channelName: String) {
    LazyColumn(
        Modifier.navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "summary") { SummaryCard(a) }
        item(key = "money") { MonetizationCard(a) }
        item(key = "pace") { PaceCard(a) }
        if (a.longOutliers.isNotEmpty()) item(key = "outliers_long") { LongOutliersCard(vm, a.longOutliers) }
        if (a.shortOutliers.isNotEmpty()) item(key = "outliers_short") { ShortOutliersCard(vm, a.shortOutliers, channelName) }
        item(key = "learn") { LearnCard(a) }
        item(key = "note") {
            Text(
                "Basado en sus ${a.videos.size} videos y ${a.shorts.size} Shorts más recientes.",
                color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
        }
    }
}

// ---------------------------------------------------------------- Piezas

@Composable
private fun Card(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Lumen.Surface).padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) Text(subtitle, color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Lumen.SurfaceHigh).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

/** Cuadros de dos en dos. */
@Composable
private fun StatGrid(stats: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        stats.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) -> Stat(label, value, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Line(text: String, color: Color = Lumen.TextHigh) {
    Text(text, color = color, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
}

@Composable
private fun Chips(items: List<String>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { t ->
            Text(
                t, style = MaterialTheme.typography.labelLarge, color = Lumen.TextHigh,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Lumen.SurfaceHigh).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun SubTitle(text: String) {
    Text(text, color = Lumen.TextMid, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
}

private fun num(n: Long) = String.format(Locale.US, "%,d", n)
private fun times(m: Double) = String.format(Locale.US, if (m >= 10) "%.0f×" else "%.1f×", m)

// ---------------------------------------------------------------- Secciones

@Composable
private fun SummaryCard(a: ChannelAnalysis) {
    val about = a.about
    Card("Resumen", subtitle = if (a.aboutFailed) "No se pudo leer \"Acerca de\": faltan algunos datos" else null) {
        val stats = buildList {
            about?.subscribers?.let { add("Suscriptores" to Fmt.count(it)) }
            about?.totalViews?.let { add("Vistas totales" to Fmt.count(it)) }
            about?.videoCount?.let { add("Videos" to num(it)) }
            about?.joined?.let { add("Creado" to it) }
            about?.country?.let { add("País" to it) }
            a.viewsPerSub?.let { add("Vistas por suscriptor" to String.format(Locale.US, "%,.0f", it)) }
        }
        if (stats.isNotEmpty()) StatGrid(stats)
        if (about != null && about.description.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(about.description, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        if (about != null && about.links.isNotEmpty()) {
            SubTitle("Enlaces")
            about.links.take(6).forEach { (title, link) ->
                Text("$title · $link", color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MonetizationCard(a: ChannelAnalysis) {
    val (label, color) = when (a.monetization.status) {
        Monetization.YES -> "Probablemente monetizado" to Lumen.Mint
        Monetization.LIKELY_NOT -> "Probablemente no monetizado" to Lumen.Danger
        Monetization.NO_SIGNALS -> "Sin señales de monetización" to Lumen.Amber
        Monetization.UNKNOWN -> "No se pudo saber" to Lumen.TextMid
    }
    Card("Monetización") {
        Text(
            label, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 7.dp),
        )
        Spacer(Modifier.height(8.dp))
        a.monetization.reasons.forEach { Line("• $it", Lumen.TextMid) }
        a.about?.subscribers?.let { subs ->
            Line("Requisito de 1,000 suscriptores: ${if (subs >= 1000) "✓ cumple" else "✗ no cumple"}")
        }
        if (a.monetization.status == Monetization.YES) a.earnings?.let { r ->
            Line("Ganancias aproximadas: $${num(r.first)} – $${num(r.last)} al mes")
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Estimación: YouTube no publica estos datos. Las ganancias usan las vistas de sus videos largos " +
                "de los últimos 90 días y un pago típico de $0.50 a $4 por cada mil vistas.",
            color = Lumen.TextLow, style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun PaceCard(a: ChannelAnalysis) {
    val p = a.pace
    Card("Ritmo") {
        p.perWeek?.let { w ->
            Line(
                when {
                    w == 0.0 -> "Sin videos largos nuevos en los últimos 90 días"
                    w >= 1 -> String.format(Locale.US, "Publica %.1f videos largos por semana", w)
                    else -> String.format(Locale.US, "Publica %.1f videos largos al mes", w * 30 / 7)
                }
            )
        }
        p.typicalDurationSec?.let { Line("Duración típica de sus videos: ${Fmt.duration(it)}") }
        p.longMedian?.let { Line("Videos largos: ${Fmt.views(it)} (lo típico)") }
        p.shortsMedian?.let { Line("Shorts: ${Fmt.views(it)} (lo típico)") }
        val long = p.longMedian
        val short = p.shortsMedian
        if (long != null && short != null && long > 0 && short > 0) {
            val ratio = maxOf(long, short).toDouble() / minOf(long, short)
            if (ratio >= 1.5) Line(
                if (short > long) "Los Shorts le dan ${times(ratio)} más vistas que los videos largos"
                else "Los videos largos le dan ${times(ratio)} más vistas que los Shorts",
                Lumen.Violet,
            )
        }
    }
}

@Composable
private fun LongOutliersCard(vm: MainViewModel, outliers: List<Outlier>) {
    Card("Lo que mejor le funciona", subtitle = "Videos con al menos el doble de vistas que lo típico del canal") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            outliers.forEach { o ->
                Column {
                    Text("${times(o.multiplier)} lo típico", color = Lumen.Violet, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    ChannelVideoRow(o.video, onPreview = { vm.openPreview(o.video) }, onDownload = { vm.downloadOptions(o.video) })
                }
            }
        }
    }
}

@Composable
private fun ShortOutliersCard(vm: MainViewModel, outliers: List<Outlier>, channelName: String) {
    val list = outliers.map { it.video }
    Card("Shorts que más destacaron") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(outliers.size) { i ->
                Column(Modifier.width(110.dp)) {
                    ShortTile(list[i]) { vm.openFeed(list, i, "Destacados · $channelName") }
                    Spacer(Modifier.height(4.dp))
                    Text("${times(outliers[i].multiplier)} lo típico", color = Lumen.Violet, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun LearnCard(a: ChannelAnalysis) {
    val hasAnything = a.buckets.size >= 2 || a.words.isNotEmpty() || a.traits != null || a.tags.isNotEmpty()
    if (!hasAnything) return
    Card("Para aprender") {
        if (a.buckets.size >= 2) {
            val best = a.buckets.maxBy { it.medianViews }
            Line("Sus videos de ${best.label} son los que más vistas logran", Lumen.Violet)
            Spacer(Modifier.height(6.dp))
            val max = best.medianViews.coerceAtLeast(1)
            a.buckets.forEach { b ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(b.label, color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(76.dp))
                    Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Lumen.SurfaceHigh)) {
                        Box(
                            Modifier.fillMaxWidth((b.medianViews.toFloat() / max).coerceIn(0.03f, 1f)).height(10.dp)
                                .clip(RoundedCornerShape(5.dp)).background(if (b == best) Lumen.Violet else Lumen.TextLow)
                        )
                    }
                    Text(
                        Fmt.count(b.medianViews), color = Lumen.TextMid, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(64.dp), textAlign = TextAlign.End,
                    )
                }
            }
        }
        if (a.words.isNotEmpty()) {
            SubTitle("Palabras que se repiten en sus títulos destacados")
            Chips(a.words)
        }
        a.traits?.let { t ->
            SubTitle(if (a.traitsFromWinners) "Cómo son los títulos de sus destacados" else "Cómo son sus títulos")
            Line("Unos ${t.avgLength} caracteres de largo")
            Line("${t.withNumbersPct}% llevan números · ${t.withQuestionPct}% son preguntas · ${t.withCapsPct}% usan MAYÚSCULAS")
        }
        if (a.tags.isNotEmpty()) {
            SubTitle("Etiquetas de sus mejores videos")
            Chips(a.tags)
        }
    }
}
