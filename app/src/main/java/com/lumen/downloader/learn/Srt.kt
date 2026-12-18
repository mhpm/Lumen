package com.lumen.downloader.learn

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Lee archivos de subtítulos (.srt y .vtt) de películas y series y los convierte en frases con
 * su tiempo, como las de una transcripción de YouTube.
 */
object Srt {

    /** "00:01:02,345" o "01:02.345" (WebVTT puede omitir las horas). */
    private val TIME = Regex("""(?:(\d+):)?(\d{1,2}):(\d{1,2})[,.](\d{1,3})""")
    private val ARROW = Regex("""^\s*(\S+)\s*-->\s*(\S+)""")

    /** Etiquetas HTML (<i>, <font …>) y de estilo ASS ({\an8}). */
    private val TAGS = Regex("""<[^>]*>|\{\\[^}]*\}""")

    /** Texto con codificación: UTF-8 si lo es, si no Windows-1252 (lo típico de .srt viejos). */
    fun decode(bytes: ByteArray): String {
        val utf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = try {
            utf8.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }
        return text.removePrefix("﻿")
    }

    fun parseTime(raw: String): Long? {
        val m = TIME.matchEntire(raw.trim()) ?: return null
        val (h, min, s, frac) = m.destructured
        val ms = frac.padEnd(3, '0').toLong()
        return ((h.ifEmpty { "0" }.toLong() * 60 + min.toLong()) * 60 + s.toLong()) * 1000 + ms
    }

    /** Quita etiquetas, notas musicales y descripciones de sonido ("[door slams]"). */
    fun cleanText(raw: String): String = raw
        .replace(TAGS, "")
        .replace(Regex("""\[[^\]]*\]|\([A-Z][A-Z\s]*\)"""), "") // [Music], (LAUGHS)
        .replace(Regex("""^[A-Z][A-Z ]+:\s*""", RegexOption.MULTILINE), "") // "JOHN: …"
        .replace("♪", "").replace("&nbsp;", " ").replace("&amp;", "&")
        .lines().joinToString(" ") { it.trim() }
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('-', ' ')

    /**
     * Frases del archivo, en orden. Cada bloque del subtítulo es una frase; el tiempo de cada
     * palabra se reparte según su largo (los .srt no lo traen).
     */
    fun parse(text: String): List<Line> {
        val lines = mutableListOf<Line>()
        // Los bloques van separados por una línea vacía
        val blocks = text.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n\\s*\n"))
        for (block in blocks) {
            val rows = block.trim('\n').lines()
            val timeRow = rows.indexOfFirst { ARROW.containsMatchIn(it) }
            if (timeRow < 0) continue // cabecera WEBVTT, NOTE, STYLE…
            val (a, b) = ARROW.find(rows[timeRow])!!.destructured
            val start = parseTime(a) ?: continue
            val end = parseTime(b) ?: continue
            val content = cleanText(rows.drop(timeRow + 1).joinToString("\n"))
            if (content.isEmpty() || end <= start) continue
            lines += Line(lines.size, start, end, content, spreadWords(content, start, end))
        }
        return lines.sortedBy { it.startMs }.mapIndexed { i, l -> l.copy(index = i) }
    }

    private fun spreadWords(text: String, start: Long, end: Long): List<Word> {
        val tokens = text.split(' ')
        val totalChars = tokens.sumOf { it.length + 1 }.coerceAtLeast(1)
        var acc = 0
        return tokens.map { t ->
            val w = Word(t, start + (end - start) * acc / totalChars)
            acc += t.length + 1
            w
        }
    }
}
