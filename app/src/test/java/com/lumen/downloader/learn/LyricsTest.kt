package com.lumen.downloader.learn

import com.lumen.downloader.engine.MediaInfo
import com.lumen.downloader.util.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {

    private fun info(title: String, track: String? = null, artist: String? = null, uploader: String? = null) = MediaInfo(
        url = "https://www.youtube.com/watch?v=x", id = "x", title = title, uploader = uploader, thumbnail = null,
        durationSec = 234, platform = Platform.YOUTUBE, videoOptions = emptyList(), hasAudio = true, bestAudioBytes = null,
        track = track, artist = artist, isMusic = true,
    )

    @Test
    fun `lee la letra sincronizada`() {
        val lines = Lyrics.parseLrc(
            """
            [00:09.65] The club isn't the best place to find a lover
            [00:12.10] So the bar is where I go
            [00:14.81]
            [00:17.04] Drinking fast, and then we talk slow
            """.trimIndent()
        )
        assertEquals(3, lines.size)
        assertEquals(9_650L, lines[0].startMs)
        assertEquals(12_100L, lines[0].endMs)
        assertEquals("So the bar is where I go", lines[1].text)
        // La línea vacía (pausa) corta la frase anterior en su tiempo
        assertEquals(14_810L, lines[1].endMs)
        assertEquals(2, lines[2].index)
        assertEquals(10, lines[0].words.size)
        assertTrue(lines[0].words.zipWithNext().all { (a, b) -> a.startMs <= b.startMs })
    }

    @Test
    fun `nombre y artista`() {
        assertEquals("Shape of You" to "Ed Sheeran", Lyrics.songOf(info("Shape of You", track = "Shape of You", artist = "Ed Sheeran")))
        assertEquals("Shape of You" to "Ed Sheeran", Lyrics.songOf(info("Ed Sheeran - Shape of You [Official Video]")))
        assertEquals("Perfect" to "Ed Sheeran", Lyrics.songOf(info("Perfect (Official Lyric Video)", uploader = "Ed Sheeran - Topic")))
        assertEquals("Stay", Lyrics.cleanTitle("Stay ft. Justin Bieber (Official Audio)"))
    }

    @Test
    fun `distingue ingles de espanol`() {
        val en = Lyrics.parseLrc("[00:01.00] I love you baby and I want you to know\n[00:05.00] You are the one for me")
        val es = Lyrics.parseLrc("[00:01.00] Te quiero mi amor y no sé qué hacer\n[00:05.00] Eres la luz de mi vida para siempre")
        assertTrue(Lyrics.looksEnglish(en))
        assertFalse(Lyrics.looksEnglish(es))
    }
}
