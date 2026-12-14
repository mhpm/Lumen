package com.lumen.downloader.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelWebTest {

    private fun page(about: String, extra: String = "") = """
        <html><script>var ytInitialData = {"onResponseReceivedEndpoints":[{"x":{"aboutChannelViewModel":$about}}],
        "header":{"pageHeaderViewModel":{"title":{"dynamicTextViewModel":{"text":{"content":"Veritasium"}}}}}$extra};</script></html>
    """.trimIndent()

    private val veritasium = """
        {"description":"Truth","country":"United States","subscriberCountText":"21.5M subscribers",
         "viewCountText":"4,831,604,528 views","joinedDateText":{"content":"Joined Jul 21, 2010"},
         "videoCountText":"559 videos","channelId":"UCHnyfMqiRRG1u-2MsSQLbXA",
         "links":[{"channelExternalLinkViewModel":{"title":{"content":"Elements of Truth - The Game"},"link":{"content":"ve42.co/YTBio"}}}]}
    """.trimIndent()

    @Test fun parseCount_formats() {
        assertEquals(4_831_604_528L, ChannelWeb.parseCount("4,831,604,528 views"))
        assertEquals(21_500_000L, ChannelWeb.parseCount("21.5M subscribers"))
        assertEquals(1_200L, ChannelWeb.parseCount("1.2K"))
        assertEquals(559L, ChannelWeb.parseCount("559 videos"))
        assertNull(ChannelWeb.parseCount("No views"))
        assertEquals(6_760_000L, ChannelWeb.parseCount("6.76 M subscribers"))
    }

    @Test fun parseAbout_fields() {
        val a = ChannelWeb.parseAbout(page(veritasium))!!
        assertEquals(4_831_604_528L, a.totalViews)
        assertEquals(21_500_000L, a.subscribers)
        assertEquals(559L, a.videoCount)
        assertEquals("jul 2010", a.joined)
        assertEquals(2010, a.joinedYear)
        assertEquals("United States", a.country)
        assertEquals("Truth", a.description)
        assertEquals(listOf("Elements of Truth - The Game" to "ve42.co/YTBio"), a.links)
        assertFalse(a.hasJoinButton)
    }

    @Test fun parseAbout_joinButton() {
        val html = page(veritasium, extra = ""","b":{"buttonViewModel":{"iconName":"SPONSORSHIP_STAR","title":"Join"}}""")
        assertTrue(ChannelWeb.parseAbout(html)!!.hasJoinButton)
    }

    @Test fun parseAbout_garbage_isNull() {
        assertNull(ChannelWeb.parseAbout("<html></html>"))
        assertNull(ChannelWeb.parseAbout("<script>var ytInitialData = {\"a\":1};</script>"))
    }

    @Test fun parseWatch_ads() {
        val withAds = """<script>var ytInitialPlayerResponse = {"adPlacements":[{}],"videoDetails":{"keywords":["a","b"]}};var meta = 1;</script>"""
        val s = ChannelWeb.parseWatch(withAds)!!
        assertTrue(s.hasAds)
        assertEquals(listOf("a", "b"), s.keywords)
        val noAds = """<script>var ytInitialPlayerResponse = {"videoDetails":{"title":"x"}};</script>"""
        val n = ChannelWeb.parseWatch(noAds)!!
        assertFalse(n.hasAds)
        assertTrue(n.keywords.isEmpty())
        assertNull(ChannelWeb.parseWatch("<html></html>"))
    }

    @Test fun parseShortsViews_fromLockups() {
        fun lockup(id: String, views: String) = """{"shortsLockupViewModel":{"onTap":{"innertubeCommand":{"reelWatchEndpoint":{"videoId":"$id"}}},
            "overlayMetadata":{"primaryText":{"content":"t"},"secondRow":{"metadataParts":[{"text":{"content":"$views"}}]}}}}"""
        val html = """<script>var ytInitialData = {"items":[${lockup("2i-S2N7cENw", "460K views")},${lockup("Cg6ROOBmBOk", "1.2M views")}]};</script>"""
        assertEquals(mapOf("2i-S2N7cENw" to 460_000L, "Cg6ROOBmBOk" to 1_200_000L), ChannelWeb.parseShortsViews(html))
        assertTrue(ChannelWeb.parseShortsViews("<html></html>").isEmpty())
    }

    @Test fun initialData_inJsonScriptElement() {
        val about = """{"aboutChannelViewModel":{"subscriberCountText":"559 subscribers","viewCountText":"10 views","description":""}}"""
        val html = """<script id="yt-initial-data" type="application/json">{"x":[$about]}</script>""" +
            """<script>var ytDataEl = 1; window['ytInitialData'] = JSON.parse(ytDataEl.textContent);if (window.ytcsi) {try {a()} catch(e){}}</script>"""
        assertEquals(559L, ChannelWeb.parseAbout(html)!!.subscribers)
    }

    @Test fun initialData_assignmentNotFollowedByObject_isIgnored() {
        val html = """<script>window['ytInitialData'] = JSON.parse(x);if (a) {try {b()} catch(e){}}</script>"""
        assertNull(ChannelWeb.parseAbout(html))
    }

    @Test fun extractJson_braceInString() {
        val html = """<script>var ytInitialPlayerResponse = {"videoDetails":{"title":"a};b","keywords":["k"]}};</script>"""
        assertEquals(listOf("k"), ChannelWeb.parseWatch(html)!!.keywords)
    }
}
