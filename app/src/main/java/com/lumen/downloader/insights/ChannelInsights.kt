package com.lumen.downloader.insights

import com.lumen.downloader.engine.SearchResult
import java.text.Normalizer

/** Qué tan seguro es que el canal gana dinero con YouTube (YouTube no lo publica: se deduce). */
enum class Monetization { YES, LIKELY_NOT, NO_SIGNALS, UNKNOWN }

data class MonetizationVerdict(val status: Monetization, val reasons: List<String>)

/** Un video que superó por mucho las vistas típicas del canal. */
data class Outlier(val video: SearchResult, val multiplier: Double)

data class DurationBucket(val label: String, val medianViews: Long, val count: Int)

/** Rasgos de los títulos, en porcentaje de títulos que los tienen. */
data class TitleTraits(val avgLength: Int, val withNumbersPct: Int, val withQuestionPct: Int, val withCapsPct: Int)

data class Pace(val perWeek: Double?, val typicalDurationSec: Long?, val longMedian: Long?, val shortsMedian: Long?)

/**
 * Cálculos del análisis de un canal. Todo sale de los videos que se leyeron (los más recientes),
 * no de la historia completa del canal.
 */
object ChannelInsights {

    private const val DAY = 86_400L
    private const val RECENT_DAYS = 90
    /** Vistas de videos largos que se pagan, en dólares por cada mil (rango típico, muy variable) */
    private const val RPM_LOW = 0.5
    private const val RPM_HIGH = 4.0

    fun median(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    fun pace(videos: List<SearchResult>, shorts: List<SearchResult>, nowSec: Long): Pace {
        // Solo videos largos: los Shorts no traen fecha
        val dated = videos.mapNotNull { it.publishedAt }
        val since = nowSec - RECENT_DAYS * DAY
        val perWeek = if (dated.isEmpty()) null else dated.count { it >= since } / (RECENT_DAYS / 7.0)
        return Pace(
            perWeek = perWeek,
            typicalDurationSec = median(videos.map { it.durationSec }.filter { it > 0 }),
            longMedian = median(videos.mapNotNull { it.views }),
            shortsMedian = median(shorts.mapNotNull { it.views }),
        )
    }

    fun outliers(items: List<SearchResult>, min: Double = 2.0): List<Outlier> {
        val withViews = items.filter { it.views != null }
        if (withViews.size < 4) return emptyList()
        val med = median(withViews.map { it.views!! }) ?: return emptyList()
        if (med <= 0) return emptyList()
        return withViews.map { Outlier(it, it.views!!.toDouble() / med) }
            .filter { it.multiplier >= min }
            .sortedByDescending { it.multiplier }
            .take(8)
    }

    private val BUCKETS = listOf(
        "<4 min" to 240L, "4–8 min" to 480L, "8–15 min" to 900L, "15–30 min" to 1800L, "30+ min" to Long.MAX_VALUE,
    )

    fun durationBuckets(videos: List<SearchResult>): List<DurationBucket> {
        val valid = videos.filter { it.durationSec > 0 && it.views != null }
        return BUCKETS.mapIndexedNotNull { i, (label, upper) ->
            val lower = if (i == 0) 0L else BUCKETS[i - 1].second
            val inBucket = valid.filter { it.durationSec >= lower && it.durationSec < upper }
            if (inBucket.size < 2) return@mapIndexedNotNull null
            DurationBucket(label, median(inBucket.map { it.views!! })!!, inBucket.size)
        }
    }

    private val STOPWORDS = setOf(
        // español
        "del", "las", "los", "una", "uno", "unos", "unas", "por", "para", "con", "sin", "que", "como", "mas",
        "pero", "sus", "este", "esta", "esto", "estos", "estas", "ese", "esa", "eso", "son", "fue", "ser", "hay",
        "muy", "tan", "todo", "toda", "todos", "todas", "cuando", "donde", "quien", "porque", "sobre", "entre",
        "hasta", "desde", "tu", "mis", "tus", "nos", "les", "ella", "ellos", "parte", "vez",
        // inglés
        "the", "and", "for", "you", "your", "with", "this", "that", "are", "was", "from", "but", "not", "all",
        "how", "what", "why", "who", "can", "out", "our", "into", "about", "will", "its", "his", "her",
        "they", "them", "have", "has", "had", "just", "than", "then", "when", "where", "which",
    )

    private fun words(title: String): Set<String> {
        val plain = Normalizer.normalize(title.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        return plain.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 && it.any(Char::isLetter) && it !in STOPWORDS }
            .toSet()
    }

    /** Palabras que se repiten en los títulos destacados más que en el resto. */
    fun topWords(winners: List<SearchResult>, all: List<SearchResult>, limit: Int = 10): List<String> {
        val inWinners = winners.flatMap { words(it.title) }.groupingBy { it }.eachCount()
        val inAll = all.flatMap { words(it.title) }.groupingBy { it }.eachCount()
        return inWinners.filter { it.value >= 2 }
            .map { (w, n) -> Triple(w, n, (n + 1.0) / ((inAll[w] ?: n) + 2.0)) }
            .sortedWith(compareByDescending<Triple<String, Int, Double>> { it.third }.thenByDescending { it.second })
            .take(limit)
            .map { it.first }
    }

    fun titleTraits(items: List<SearchResult>): TitleTraits? {
        if (items.isEmpty()) return null
        fun pct(test: (String) -> Boolean) = (items.count { test(it.title) } * 100.0 / items.size).toInt()
        val capsWord = Regex("\\b\\p{Lu}{3,}\\b")
        return TitleTraits(
            avgLength = items.map { it.title.length }.average().toInt(),
            withNumbersPct = pct { t -> t.any(Char::isDigit) },
            withQuestionPct = pct { t -> '?' in t || '¿' in t },
            withCapsPct = pct { t -> capsWord.containsMatchIn(t) },
        )
    }

    /** Ganancias aproximadas al mes en dólares, con las vistas de los videos largos de los últimos 90 días. */
    fun monthlyEarnings(videos: List<SearchResult>, nowSec: Long): LongRange? {
        val since = nowSec - RECENT_DAYS * DAY
        val views = videos.filter { (it.publishedAt ?: 0) >= since }.sumOf { it.views ?: 0 }
        if (views <= 0) return null
        val perMonth = views / (RECENT_DAYS / 30.0)
        return (perMonth / 1000 * RPM_LOW).toLong()..(perMonth / 1000 * RPM_HIGH).toLong()
    }

    /**
     * [adsAttempted]: páginas de video que se intentaron leer; [adsChecked]: las que se leyeron.
     * Los anuncios solos no bastan: YouTube los pone también en canales que no cobran (menos de
     * 1,000 suscriptores). Las membresías sí son solo del Programa de socios.
     */
    fun monetization(
        subscribers: Long?,
        hasJoinButton: Boolean,
        adsChecked: Int,
        adsFound: Int,
        adsAttempted: Int = adsChecked,
    ): MonetizationVerdict {
        val adsReason = "Tiene anuncios ($adsFound de $adsChecked videos)"
        return when {
            hasJoinButton -> MonetizationVerdict(
                Monetization.YES,
                listOfNotNull(adsReason.takeIf { adsFound > 0 }, "Tiene membresías (botón Unirse)"),
            )
            subscribers != null && subscribers < 1000 -> MonetizationVerdict(
                Monetization.LIKELY_NOT,
                listOfNotNull("Menos de 1,000 suscriptores", "YouTube pone anuncios aunque el canal no cobre".takeIf { adsFound > 0 }),
            )
            adsFound > 0 -> MonetizationVerdict(Monetization.YES, listOf(adsReason))
            adsChecked > 0 ->
                MonetizationVerdict(Monetization.NO_SIGNALS, listOf("No se vieron anuncios en $adsChecked videos revisados"))
            adsAttempted > 0 ->
                MonetizationVerdict(Monetization.UNKNOWN, listOf("No se pudo revisar si sus videos llevan anuncios"))
            else -> MonetizationVerdict(Monetization.UNKNOWN, listOf("No hay videos largos para revisar si llevan anuncios"))
        }
    }
}
