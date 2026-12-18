package com.lumen.downloader.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtTest {

    @Test
    fun parsesSrtBlocks() {
        val srt = "﻿1\r\n00:00:01,500 --> 00:00:03,000\r\n<i>Hello there,</i>\r\nmy friend.\r\n\r\n" +
            "2\r\n00:01:02,000 --> 00:01:04,250\r\n- Where are you going?\r\n\r\n"
        val lines = Srt.parse(srt)
        assertEquals(2, lines.size)
        assertEquals(1_500L, lines[0].startMs)
        assertEquals(3_000L, lines[0].endMs)
        assertEquals("Hello there, my friend.", lines[0].text)
        assertEquals(listOf("Hello", "there,", "my", "friend."), lines[0].words.map { it.text })
        assertEquals(62_000L, lines[1].startMs)
        assertEquals("Where are you going?", lines[1].text)
        assertEquals(1, lines[1].index)
    }

    @Test
    fun parsesWebVttWithoutHours() {
        val vtt = "WEBVTT\n\nNOTE something\n\n00:05.000 --> 00:07.500 align:start\nIt's fine.\n"
        val lines = Srt.parse(vtt)
        assertEquals(1, lines.size)
        assertEquals(5_000L, lines[0].startMs)
        assertEquals(7_500L, lines[0].endMs)
    }

    @Test
    fun dropsSoundDescriptionsAndEmptyBlocks() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\n[DOOR SLAMS]\n\n" +
            "2\n00:00:03,000 --> 00:00:04,000\nJOHN: {\\an8}♪ We did it ♪\n"
        val lines = Srt.parse(srt)
        assertEquals(1, lines.size)
        assertEquals("We did it", lines[0].text)
    }

    @Test
    fun wordsAreSpreadInsideTheLine() {
        val line = Srt.parse("1\n00:00:10,000 --> 00:00:12,000\nOne two three\n").single()
        assertEquals(10_000L, line.words.first().startMs)
        assertTrue(line.words.zipWithNext().all { (a, b) -> a.startMs < b.startMs })
        assertTrue(line.words.last().startMs < 12_000L)
    }

    @Test
    fun decodesWindows1252() {
        val bytes = byteArrayOf('c'.code.toByte(), 'a'.code.toByte(), 'f'.code.toByte(), 0xE9.toByte())
        assertEquals("café", Srt.decode(bytes))
    }
}
