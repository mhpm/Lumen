package com.lumen.downloader.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    private val now = 1_800_000_000L

    @Test
    fun `hace cuanto se publico`() {
        assertEquals("", Fmt.ago(null, now))
        assertEquals("hace 5 minutos", Fmt.ago(now - 300, now))
        assertEquals("hace 1 hora", Fmt.ago(now - 3_700, now))
        assertEquals("hace 1 semana", Fmt.ago(now - 8 * 86_400, now))
        assertEquals("hace 6 días", Fmt.ago(now - 6 * 86_400, now))
        assertEquals("hace 2 semanas", Fmt.ago(now - 15 * 86_400, now))
        assertEquals("hace 9 meses", Fmt.ago(now - 280L * 86_400, now))
        assertEquals("hace 1 año", Fmt.ago(now - 400L * 86_400, now))
    }

    @Test
    fun `me gusta`() {
        assertEquals("950", Fmt.count(950))
        assertEquals("1 mil", Fmt.count(1_000))
        assertEquals("39.5 mil", Fmt.count(39_508))
        assertEquals("2 M", Fmt.count(2_000_000))
    }
}
