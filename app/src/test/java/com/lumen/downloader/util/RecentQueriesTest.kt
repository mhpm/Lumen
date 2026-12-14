package com.lumen.downloader.util

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentQueriesTest {
    @Test fun add_putsNewestFirst_withoutDuplicates() {
        assertEquals(listOf("gatos", "perros"), RecentQueries.add(listOf("perros", "Gatos"), " gatos "))
    }

    @Test fun add_keepsAtMostMax() {
        val many = (1..20).map { "q$it" }
        val out = RecentQueries.add(many, "nuevo")
        assertEquals(RecentQueries.MAX, out.size)
        assertEquals("nuevo", out.first())
    }

    @Test fun add_ignoresBlank() {
        assertEquals(listOf("a"), RecentQueries.add(listOf("a"), "  "))
    }

    @Test fun encode_decode_roundTrip() {
        val list = listOf("lofi beats", "@usuario", "canción ñ")
        assertEquals(list, RecentQueries.decode(RecentQueries.encode(list)))
        assertEquals(emptyList<String>(), RecentQueries.decode(null))
        assertEquals(emptyList<String>(), RecentQueries.decode(""))
    }
}
