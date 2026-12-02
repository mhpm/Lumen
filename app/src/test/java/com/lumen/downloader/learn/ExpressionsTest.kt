package com.lumen.downloader.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressionsTest {

    private fun find(sentence: String) = Expressions.find(sentence.split(' '))

    private fun phrases(sentence: String) = find(sentence).map { it.expression.phrase }

    @Test
    fun `detecta phrasal verb de tres palabras`() {
        val m = find("I need to get rid of these old shoes.").single()
        assertEquals("get rid of", m.expression.phrase)
        assertEquals(3, m.start)
        assertEquals(5, m.end)
        assertEquals("get rid of", m.text)
    }

    @Test
    fun `reconoce verbos conjugados`() {
        assertEquals(listOf("get rid of"), phrases("She finally got rid of it."))
        assertEquals(listOf("look forward to"), phrases("I'm looking forward to the trip"))
        assertEquals(listOf("pick up"), phrases("He picked up the phone"))
        assertEquals(listOf("get used to"), phrases("You'll get used to it"))
    }

    @Test
    fun `phrasal verb separado por un pronombre`() {
        val m = find("Please turn it off now").single()
        assertEquals("turn off", m.expression.phrase)
        assertEquals("turn it off", m.text)
    }

    @Test
    fun `gana la expresion mas larga`() {
        assertEquals(listOf("look up to"), phrases("I really look up to my dad"))
        assertEquals(listOf("come up with"), phrases("We came up with a plan"))
    }

    @Test
    fun `expresiones fijas y puntuacion`() {
        assertEquals(listOf("by the way", "a lot of"), phrases("By the way, I have a lot of tea."))
        assertEquals(listOf("of course"), phrases("Of course!"))
    }

    @Test
    fun `no inventa coincidencias`() {
        assertTrue(phrases("Tea is that drink made of boiling water").isEmpty())
        // "as" no es una forma de "a" ("a lot of")
        assertTrue(phrases("as lot of").isEmpty())
    }

    @Test
    fun `todas las entradas del diccionario son validas`() {
        assertTrue(Expressions.all.size > 150)
        Expressions.all.forEach {
            assertTrue("vacía: ${it.phrase}", it.phrase.isNotBlank() && it.meaning.isNotBlank())
            assertTrue("minúsculas: ${it.phrase}", it.phrase == it.phrase.lowercase())
        }
    }
}
