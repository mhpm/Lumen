package com.lumen.downloader.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilingualTest {
    private fun line(i: Int, start: Long, end: Long, text: String) = Line(i, start, end, text, emptyList())

    @Test
    fun pairsLinesThatSoundAtTheSameTime() {
        val en = listOf(line(0, 1_000, 3_000, "Hello there."), line(1, 4_000, 6_000, "How are you?"), line(2, 7_000, 9_000, "Fine."))
        val es = listOf(line(0, 1_100, 3_000, "Hola."), line(1, 4_000, 6_100, "¿Cómo estás?"), line(2, 7_000, 9_000, "Bien."))
        assertEquals(listOf("Hola.", "¿Cómo estás?", "Bien."), Bilingual.align(en, es))
    }

    @Test
    fun findsTheShiftBetweenVersions() {
        val en = (0 until 20).map { line(it, it * 3_000L, it * 3_000L + 2_000, "en $it") }
        // El español va 5 s después (otra versión con intro más larga)
        val es = (0 until 20).map { line(it, it * 3_000L + 5_000, it * 3_000L + 7_000, "es $it") }
        val out = Bilingual.align(en, es)
        assertEquals("es 0", out[0])
        assertEquals("es 19", out[19])
    }

    @Test
    fun joinsSpanishSplitInTwo() {
        val en = listOf(line(0, 0, 4_000, "I told you I would come back tomorrow."))
        val es = listOf(line(0, 0, 2_000, "Te dije que"), line(1, 2_000, 4_000, "volvería mañana."))
        assertEquals(listOf("Te dije que volvería mañana."), Bilingual.align(en, es))
    }

    @Test
    fun rejectsADifferentMovie() {
        val en = (0 until 10).map { line(it, it * 10_000L, it * 10_000L + 1_000, "en") }
        val es = listOf(line(0, 500_000, 501_000, "otra"))
        assertTrue(Bilingual.align(en, es).isEmpty())
    }

    @Test
    fun prefersSameReleaseThenDownloads() {
        fun r(id: Long, release: String, dl: Int) = SubtitleResult(id, release, "T", null, null, null, dl, false)
        val ranked = OpenSubtitles.rankSpanish(listOf(r(1, "Other.WEB", 900), r(2, "Movie.2024.1080p.WEB-DL", 10), r(3, "x", 50)), "Movie 2024 1080p WEB DL")
        assertEquals(listOf(2L, 1L, 3L), ranked.map { it.fileId })
    }
}
