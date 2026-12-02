package com.lumen.downloader.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class FragmentsTest {

    private fun box(type: String, body: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray(Charsets.ISO_8859_1)).put(body).array()

    /** sidx v0: escala 1000, empieza en 0, primer fragmento justo después; fragmentos de 5 s. */
    private fun sidx(sizes: List<Int>): ByteArray {
        val b = ByteBuffer.allocate(24 + 12 * sizes.size)
        b.putInt(0) // version 0 + flags
        b.putInt(1) // reference_ID
        b.putInt(1000) // timescale
        b.putInt(0) // earliest_presentation_time
        b.putInt(0) // first_offset
        b.putShort(0) // reserved
        b.putShort(sizes.size.toShort())
        sizes.forEach { b.putInt(it); b.putInt(5000); b.putInt(0x90000000.toInt()) }
        return box("sidx", b.array())
    }

    @Test
    fun `lee el indice y ubica cada fragmento`() {
        val ftyp = box("ftyp", ByteArray(16))
        val moov = box("moov", ByteArray(100))
        val index = sidx(listOf(1000, 2000, 3000))
        val file = ByteArrayOutputStream().apply { write(ftyp); write(moov); write(index); write(ByteArray(6000)) }.toByteArray()

        val (initEnd, segments) = Fragments.parse(file)!!
        assertEquals(ftyp.size + moov.size, initEnd)
        assertEquals(3, segments.size)
        val first = initEnd + index.size.toLong()
        assertEquals(first, segments[0].from)
        assertEquals(first + 999, segments[0].to)
        assertEquals(first + 1000, segments[1].from)
        assertEquals(5_000L, segments[1].startMs)
        assertEquals(15_000L, segments[2].endMs)
    }

    @Test
    fun `sin indice no inventa nada`() {
        val file = ByteArrayOutputStream().apply {
            write(box("ftyp", ByteArray(16))); write(box("moov", ByteArray(50))); write(box("mdat", ByteArray(500)))
        }.toByteArray()
        assertNull(Fragments.parse(file))
    }
}
