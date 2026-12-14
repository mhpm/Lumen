package com.lumen.downloader.insights

import com.lumen.downloader.engine.ChannelAbout
import com.lumen.downloader.engine.SearchResult
import com.lumen.downloader.engine.VideoSignals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelInsightsTest {

    private val now = 1_800_000_000L
    private var counter = 0

    private fun v(views: Long?, dur: Long = 600, daysAgo: Long? = 10, title: String = "x", short: Boolean = false): SearchResult {
        val id = "id" + (counter++)
        return SearchResult(
            id = id, url = "https://www.youtube.com/watch?v=$id", title = title, channel = null,
            durationSec = dur, views = views, thumbnail = null, isShort = short,
            publishedAt = daysAgo?.let { now - it * 86_400 },
        )
    }

    @Test fun median_evenAndOdd() {
        assertEquals(2L, ChannelInsights.median(listOf(1, 3, 2)))
        assertEquals(2L, ChannelInsights.median(listOf(1, 2, 3, 4)))
        assertNull(ChannelInsights.median(emptyList()))
    }

    @Test fun outliers_needTwiceMedian() {
        val top = v(350)
        val out = ChannelInsights.outliers(listOf(v(100), v(100), v(100), top))
        assertEquals(1, out.size)
        assertEquals(top, out[0].video)
        assertEquals(3.5, out[0].multiplier, 0.001)
    }

    @Test fun outliers_ignoreNullViews_andFewVideos() {
        assertTrue(ChannelInsights.outliers(listOf(v(10), v(1000))).isEmpty())
        assertTrue(ChannelInsights.outliers(listOf(v(null), v(null), v(10), v(1000))).isEmpty())
    }

    @Test fun monetization_rules() {
        assertEquals(Monetization.LIKELY_NOT, ChannelInsights.monetization(500, false, 3, 0).status)
        assertEquals(Monetization.YES, ChannelInsights.monetization(5000, true, 0, 0).status)
        val ads = ChannelInsights.monetization(5000, false, 3, 2)
        assertEquals(Monetization.YES, ads.status)
        assertTrue(ads.reasons.contains("Tiene anuncios (2 de 3 videos)"))
        assertEquals(Monetization.NO_SIGNALS, ChannelInsights.monetization(5000, false, 3, 0).status)
        assertEquals(Monetization.UNKNOWN, ChannelInsights.monetization(5000, false, 0, 0).status)
    }

    @Test fun monetization_adsUnder1000Subs_isLikelyNot() {
        val m = ChannelInsights.monetization(300, false, 3, 2)
        assertEquals(Monetization.LIKELY_NOT, m.status)
        assertTrue(m.reasons.contains("Menos de 1,000 suscriptores"))
        assertTrue(m.reasons.contains("YouTube pone anuncios aunque el canal no cobre"))
        assertEquals(Monetization.YES, ChannelInsights.monetization(300, true, 3, 2).status)
    }

    @Test fun monetization_watchPagesFailed_saysSo() {
        val m = ChannelInsights.monetization(5000, false, adsChecked = 0, adsFound = 0, adsAttempted = 3)
        assertEquals(Monetization.UNKNOWN, m.status)
        assertEquals(listOf("No se pudo revisar si sus videos llevan anuncios"), m.reasons)
    }

    @Test fun earnings_last90Days() {
        val videos = listOf(v(300_000), v(300_000), v(300_000), v(5_000_000, daysAgo = 200))
        assertEquals(150L..1200L, ChannelInsights.monthlyEarnings(videos, now))
    }

    @Test fun earnings_noRecent_isNull() {
        assertNull(ChannelInsights.monthlyEarnings(listOf(v(1000, daysAgo = 200), v(1000, daysAgo = null)), now))
    }

    @Test fun pace_perWeek() {
        val videos = (1..13).map { v(100, daysAgo = it * 6L) }
        val pace = ChannelInsights.pace(videos, emptyList(), now)
        assertEquals(1.011, pace.perWeek!!, 0.01)
        assertEquals(100L, pace.longMedian)
        assertNull(pace.shortsMedian)
    }

    @Test fun buckets_onlyWithTwo() {
        val b = ChannelInsights.durationBuckets(listOf(v(10, dur = 120), v(20, dur = 130), v(5, dur = 700)))
        assertEquals(1, b.size)
        assertEquals("<4 min", b[0].label)
        assertEquals(15L, b[0].medianViews)
    }

    @Test fun topWords_fromWinners() {
        val winners = listOf(v(1, title = "Secreto del oro"), v(1, title = "El secreto final"))
        val all = winners + listOf(v(1, title = "Video normal"), v(1, title = "Otro video"))
        assertEquals("secreto", ChannelInsights.topWords(winners, all).first())
    }

    @Test fun titleTraits() {
        val t = ChannelInsights.titleTraits(listOf(v(1, title = "¿Por qué 5 cosas?"), v(1, title = "HOLA mundo")))!!
        assertEquals(50, t.withQuestionPct)
        assertEquals(50, t.withNumbersPct)
        assertEquals(50, t.withCapsPct)
    }

    @Test fun build_emptyChannel() {
        val a = ChannelAnalysis.build(null, emptyList(), emptyList(), emptyList(), now)
        assertTrue(a.aboutFailed)
        assertEquals(Monetization.UNKNOWN, a.monetization.status)
        assertNull(a.viewsPerSub)
        assertNull(a.earnings)
        assertTrue(a.longOutliers.isEmpty() && a.shortOutliers.isEmpty() && a.tags.isEmpty())
    }

    @Test fun build_usesAboutAndSignals() {
        val about = ChannelAbout(
            subscribers = 1_000_000, totalViews = 50_000_000, videoCount = 10, joined = "jul 2010", joinedYear = 2010,
            country = null, description = "", links = emptyList(), hasJoinButton = false, verified = false,
        )
        val signals = listOf(
            VideoSignals(true, listOf("fe", "biblia")), VideoSignals(true, listOf("biblia")), VideoSignals(false, emptyList()),
        )
        val a = ChannelAnalysis.build(about, listOf(v(100), v(100), v(100), v(400)), listOf(v(50, short = true)), signals, now)
        assertEquals(50.0, a.viewsPerSub!!, 0.001)
        assertEquals(Monetization.YES, a.monetization.status)
        assertTrue(a.monetization.reasons.contains("Tiene anuncios (2 de 3 videos)"))
        assertEquals(listOf("fe", "biblia"), a.tags)
        assertEquals(1, a.longOutliers.size)
    }

    @Test fun emptyInputs_noCrash() {
        assertTrue(ChannelInsights.outliers(emptyList()).isEmpty())
        assertTrue(ChannelInsights.durationBuckets(emptyList()).isEmpty())
        assertTrue(ChannelInsights.topWords(emptyList(), emptyList()).isEmpty())
        assertNull(ChannelInsights.titleTraits(emptyList()))
        assertNull(ChannelInsights.monthlyEarnings(emptyList(), now))
        val p = ChannelInsights.pace(emptyList(), emptyList(), now)
        assertNull(p.perWeek); assertNull(p.typicalDurationSec); assertNull(p.longMedian)
    }
}
