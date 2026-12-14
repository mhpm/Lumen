package com.lumen.downloader.ui

import com.lumen.downloader.engine.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Test

class MatchingChannelTest {
    private fun channel(id: String, name: String, handle: String) = SearchResult(
        id = id, url = "https://www.youtube.com/$handle", title = name, channel = handle,
        durationSec = 0, views = null, thumbnail = "https://yt3/$id", isChannel = true, subscribers = 1000,
    )

    private fun video(id: String, channelName: String, channelId: String?) = SearchResult(
        id = id, url = "https://www.youtube.com/watch?v=$id", title = "v", channel = channelName,
        durationSec = 60, views = 1, thumbnail = null,
        channelUrl = channelId?.let { "https://www.youtube.com/channel/$it" }, channelAvatar = "https://yt3/avatar-$channelId",
    )

    private val impostor = channel("UCfake", "Bible In a Nutshell", "@Bibleinnutshells")
    private val real = channel("UCreal", "Bible In a Nutshell", "@BibleInANutshell")
    private val similar = channel("UCproj", "BibleProject", "@bibleproject")
    private val unrelated = channel("UCcook", "Cocina Fácil", "@cocinafacil")
    private val another = channel("UCstory", "Bible Stories for Kids", "@biblestories")

    @Test fun firstVideoChannelFirst_thenSimilarOnes_max3() {
        val videos = listOf(video("a", "Bible In a Nutshell", "UCreal"))
        val out = matchingChannels("bible in a nutshell", listOf(impostor, unrelated, similar, real, another), videos)
        assertEquals(listOf("UCreal", "UCfake", "UCproj"), out.map { it.id })
    }

    @Test fun firstVideoChannel_alwaysIncluded_evenIfNameDiffers() {
        val videos = listOf(video("a", "Noticias Hoy", "UCnews"))
        val out = matchingChannels("bible in a nutshell", listOf(impostor, unrelated), videos)
        assertEquals(listOf("https://www.youtube.com/channel/UCnews", impostor.url), out.map { it.url })
        assertEquals("Noticias Hoy", out[0].title)
        assertEquals("https://yt3/avatar-UCnews", out[0].thumbnail)
        assertEquals(true, out[0].isChannel)
    }

    @Test fun withoutVideos_onlySimilarChannels() {
        assertEquals(listOf("UCfake", "UCproj"), matchingChannels("bible nutshell", listOf(impostor, unrelated, similar), emptyList()).map { it.id })
    }

    @Test fun nothingSimilar_andNoVideos_isEmpty() {
        assertEquals(emptyList<SearchResult>(), matchingChannels("gatos graciosos", listOf(impostor, unrelated), emptyList()))
    }
}
