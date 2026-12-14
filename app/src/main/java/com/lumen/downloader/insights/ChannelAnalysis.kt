package com.lumen.downloader.insights

import com.lumen.downloader.engine.ChannelAbout
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.engine.VideoSignals

/** Todo el análisis de un canal, listo para mostrar. */
data class ChannelAnalysis(
    val about: ChannelAbout?,
    /** No se pudo leer "Acerca de": el resumen sale incompleto */
    val aboutFailed: Boolean,
    val videos: List<SearchResult>,
    val shorts: List<SearchResult>,
    val pace: Pace,
    val longOutliers: List<Outlier>,
    val shortOutliers: List<Outlier>,
    val buckets: List<DurationBucket>,
    val words: List<String>,
    val traits: TitleTraits?,
    /** true si [traits] es de los videos destacados; false si es de todos */
    val traitsFromWinners: Boolean,
    val tags: List<String>,
    val monetization: MonetizationVerdict,
    val earnings: LongRange?,
    val viewsPerSub: Double?,
) {
    companion object {
        private const val MAX_TAGS = 15

        /** [signals]: lo que dijeron las páginas de los videos largos revisados (anuncios y etiquetas). */
        fun build(
            about: ChannelAbout?,
            videos: List<SearchResult>,
            shorts: List<SearchResult>,
            signals: List<VideoSignals>,
            nowSec: Long,
            /** Páginas de video que se intentaron leer (algunas pueden haber fallado) */
            adsAttempted: Int = signals.size,
        ): ChannelAnalysis {
            val longOutliers = ChannelInsights.outliers(videos)
            val shortOutliers = ChannelInsights.outliers(shorts)
            val winners = (longOutliers + shortOutliers).map { it.video }
            val traitsFromWinners = winners.size >= 3
            val subs = about?.subscribers
            val total = about?.totalViews
            return ChannelAnalysis(
                about = about,
                aboutFailed = about == null,
                videos = videos,
                shorts = shorts,
                pace = ChannelInsights.pace(videos, shorts, nowSec),
                longOutliers = longOutliers,
                shortOutliers = shortOutliers,
                buckets = ChannelInsights.durationBuckets(videos),
                words = ChannelInsights.topWords(winners, videos + shorts),
                traits = ChannelInsights.titleTraits(if (traitsFromWinners) winners else videos + shorts),
                traitsFromWinners = traitsFromWinners,
                tags = signals.flatMap { it.keywords }.distinctBy { it.lowercase() }.take(MAX_TAGS),
                monetization = ChannelInsights.monetization(
                    subscribers = subs,
                    hasJoinButton = about?.hasJoinButton == true,
                    adsChecked = signals.size,
                    adsFound = signals.count { it.hasAds },
                    adsAttempted = adsAttempted,
                ),
                earnings = ChannelInsights.monthlyEarnings(videos, nowSec),
                viewsPerSub = if (subs != null && subs > 0 && total != null && total > 0) total.toDouble() / subs else null,
            )
        }
    }
}
