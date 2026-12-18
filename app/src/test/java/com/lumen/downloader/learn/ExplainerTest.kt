package com.lumen.downloader.learn

import org.junit.Assert.assertEquals
import org.junit.Test

class ExplainerTest {
    @Test
    fun readsClaudesJson() {
        val e = Explainer.parse(
            """
            {"natural":"Lo está comprando el Ejército de Salvación.",
             "words":[{"english":"The Salvation Army","meaning":"el Ejército de Salvación","kind":"expresión","base":""},
                      {"english":"is buying","meaning":"está comprando","kind":"verbo en presente continuo","base":"to buy"}],
             "notes":["'is buying' describe algo que pasa ahora."]}
            """.trimIndent()
        )
        assertEquals("Lo está comprando el Ejército de Salvación.", e.natural)
        assertEquals(2, e.words.size)
        assertEquals(Gloss("is buying", "está comprando", "verbo en presente continuo", "to buy"), e.words[1])
        assertEquals(1, e.notes.size)
    }
}
