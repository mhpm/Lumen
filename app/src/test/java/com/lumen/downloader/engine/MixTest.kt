package com.lumen.downloader.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MixTest {
    @Test
    fun `los mix se abren desde su primer video`() {
        assertEquals(
            "https://www.youtube.com/watch?v=fsAKWmEdGhk&list=RDfsAKWmEdGhk",
            Engine.mixWatchUrl("https://youtube.com/playlist?list=RDfsAKWmEdGhk&playnext=1&si=DYiWYLRq7BAmkxVP"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=abcdefghijk&list=RDMMxyz",
            Engine.mixWatchUrl("https://www.youtube.com/watch?v=abcdefghijk&list=RDMMxyz"),
        )
    }

    @Test
    fun `las playlists normales y los albumes no cambian`() {
        assertNull(Engine.mixWatchUrl("https://www.youtube.com/playlist?list=PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"))
        assertNull(Engine.mixWatchUrl("https://music.youtube.com/playlist?list=RDCLAK5uy_kmPRjHDECIcuVwnKsx2Ng7fyNgFKWNJFs"))
    }
}
