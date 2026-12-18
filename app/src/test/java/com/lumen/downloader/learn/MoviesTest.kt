package com.lumen.downloader.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MoviesTest {

    @Test
    fun titleFromReleaseNames() {
        assertEquals("The Office S02E01", Movies.titleFrom("The.Office.S02E01.720p.WEB.srt"))
        assertEquals("Inception", Movies.titleFrom("Inception.2010.1080p.BluRay.x264.srt"))
        assertEquals("my movie", Movies.titleFrom("my_movie.vtt"))
    }

    @Test
    fun clockRunsPausesAndSeeks() {
        var t = 1_000L
        val clock = CompanionClock({ t })
        assertEquals(0L, clock.positionMs)
        t += 500
        assertEquals(0L, clock.positionMs) // en pausa no avanza
        clock.play()
        t += 2_000
        assertEquals(2_000L, clock.positionMs)
        clock.pause()
        assertFalse(clock.playing)
        t += 5_000
        assertEquals(2_000L, clock.positionMs)
        clock.nudge(-500)
        assertEquals(1_500L, clock.positionMs)
        clock.play()
        t += 1_000
        clock.seekTo(60_000)
        t += 250
        assertEquals(60_250L, clock.positionMs)
        clock.nudge(-100_000)
        t += 0
        assertEquals(0L, clock.positionMs)
    }
}
