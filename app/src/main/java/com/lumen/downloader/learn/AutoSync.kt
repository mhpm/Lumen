package com.lumen.downloader.learn

import kotlin.math.ln

/** Una palabra que se escuchó por el micrófono, [ms] desde que empezó la grabación. */
data class HeardWord(val text: String, val ms: Long)

/**
 * Dónde va la película: en el momento en que empezó la grabación, el subtítulo iba en
 * [offsetMs]. [matched] palabras escuchadas coinciden con el subtítulo en ese punto.
 */
data class SyncMatch(val offsetMs: Long, val matched: Int, val line: Int)

/**
 * Encuentra en qué parte del subtítulo está lo que se escuchó. Cada palabra escuchada que
 * aparece en el subtítulo "vota" por un desfase (tiempo en el subtítulo − tiempo en la
 * grabación). Las coincidencias de verdad votan todas por el mismo desfase; las casuales
 * ("you", "the"…) se reparten por toda la película. Las palabras raras pesan más.
 */
object AutoSync {
    private const val BIN_MS = 1_000L

    /** Mínimo de palabras distintas que deben coincidir para confiar en el resultado. */
    const val MIN_MATCHED = 3

    fun normalize(word: String): String =
        word.lowercase().replace("’", "'").filter { it.isLetterOrDigit() }

    private data class SubWord(val token: String, val ms: Long, val line: Int)

    fun find(heard: List<HeardWord>, lines: List<Line>): SyncMatch? {
        val words = lines.flatMap { l -> l.words.map { SubWord(normalize(it.text), it.startMs, l.index) } }
            .filter { it.token.isNotEmpty() }
        if (words.isEmpty()) return null
        val byToken = words.groupBy { it.token }
        // Cuanto más rara la palabra en la película, más pesa su voto
        val weight = byToken.mapValues { (_, list) -> ln(1.0 + words.size.toDouble() / list.size) }

        data class Vote(val offset: Long, val weight: Double, val heardIndex: Int, val line: Int)
        val votes = mutableListOf<Vote>()
        heard.forEachIndexed { i, h ->
            val token = normalize(h.text)
            val candidates = byToken[token] ?: return@forEachIndexed
            // Una palabra muy común (cientos de veces) solo mete ruido
            if (candidates.size > 60) return@forEachIndexed
            candidates.forEach { s -> votes += Vote(s.ms - h.ms, weight.getValue(token), i, s.line) }
        }
        if (votes.isEmpty()) return null

        // Se suman los votos por segundo de desfase (y el de al lado, porque los tiempos de
        // cada palabra en un .srt son aproximados)
        val bins = HashMap<Long, Double>()
        votes.forEach { v -> bins.merge(Math.floorDiv(v.offset, BIN_MS), v.weight, Double::plus) }
        fun score(bin: Long) = (bins[bin] ?: 0.0) + (bins[bin - 1] ?: 0.0) * 0.5 + (bins[bin + 1] ?: 0.0) * 0.5
        val best = bins.keys.maxBy(::score)

        val near = votes.filter { Math.floorDiv(it.offset, BIN_MS) in (best - 1)..(best + 1) }
        val matched = near.map { it.heardIndex }.distinct().size
        if (matched < MIN_MATCHED) return null

        // Que no haya otro lugar de la película casi igual de probable
        val bestScore = score(best)
        val rival = bins.keys.filter { kotlin.math.abs(it - best) > 3 }.maxOfOrNull(::score) ?: 0.0
        if (rival > bestScore * 0.75) return null

        val offsets = near.map { it.offset }.sorted()
        val median = offsets[offsets.size / 2]
        val line = near.groupingBy { it.line }.eachCount().maxBy { it.value }.key
        return SyncMatch(median, matched, line)
    }
}
