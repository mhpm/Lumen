package com.lumen.downloader.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AutoSyncTest {

    /** Una película de mentira: muchas frases comunes y algunas con palabras raras. */
    private val lines: List<Line> = buildString {
        val filler = listOf(
            "I don't know what you are talking about.",
            "Come on, let's go.",
            "Where are you going?",
            "I think we should talk.",
            "You know what I mean.",
        )
        var t = 0L
        for (i in 0 until 400) {
            val text = when (i) {
                250 -> "Pa, the wagon wheel is broken again."
                251 -> "We'll fix it before the harvest, Laura."
                252 -> "Mary is reading by the fireplace."
                else -> filler[i % filler.size]
            }
            fun ts(ms: Long) = "%02d:%02d:%02d,%03d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
            append("${i + 1}\n${ts(t)} --> ${ts(t + 2_500)}\n$text\n\n")
            t += 4_000
        }
    }.let(Srt::parse)

    private fun heardFrom(lineIndexes: IntRange, recordStartMs: Long, noise: List<String> = emptyList()): List<HeardWord> {
        val heard = lineIndexes.flatMap { i -> lines[i].words.map { HeardWord(it.text.lowercase().trim(',', '.', '?'), it.startMs - recordStartMs + 120) } }
        return heard + noise.mapIndexed { i, w -> HeardWord(w, 500L * i) }
    }

    @Test
    fun findsWhereTheMovieIs() {
        val recordStart = lines[250].startMs - 1_000
        val match = AutoSync.find(heardFrom(250..252, recordStart), lines)
        assertNotNull(match)
        // El reloj debe quedar a menos de medio segundo de la verdad
        assertTrue("offset ${match!!.offsetMs} vs $recordStart", abs(match.offsetMs - recordStart) < 500)
        assertTrue(match.line in 250..252)
    }

    @Test
    fun toleratesMisheardWords() {
        val recordStart = lines[250].startMs - 300
        val heard = heardFrom(250..252, recordStart).mapIndexed { i, w -> if (i % 3 == 0) w.copy(text = "uh") else w }
        val match = AutoSync.find(heard, lines)
        assertNotNull(match)
        assertTrue(abs(match!!.offsetMs - recordStart) < 600)
    }

    @Test
    fun onlyCommonWordsIsNotEnough() {
        // Las frases de relleno se repiten toda la película: no se sabe dónde va
        val heard = heardFrom(10..11, lines[10].startMs)
        assertNull(AutoSync.find(heard, lines))
    }

    @Test
    fun nothingHeard() {
        assertNull(AutoSync.find(emptyList(), lines))
        assertNull(AutoSync.find(listOf(HeardWord("banana", 0), HeardWord("rocket", 500)), lines))
    }

    @Test
    fun normalizesContractions() {
        assertEquals("well", AutoSync.normalize("We'll"))
        assertEquals("dont", AutoSync.normalize("don’t"))
    }
}
