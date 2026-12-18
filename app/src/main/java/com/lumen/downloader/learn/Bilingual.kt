package com.lumen.downloader.learn

/**
 * Empareja el subtítulo en inglés con uno en español de la misma película. Cada versión parte
 * las frases distinto y puede ir corrida unos segundos, así que primero se busca el desfase que
 * más frases hace coincidir y luego a cada frase en inglés le toca el español que suena a la vez.
 */
object Bilingual {
    /** Se prueban desfases de hasta ±20 s, cada cuarto de segundo */
    private const val MAX_SHIFT_MS = 20_000L
    private const val STEP_MS = 250L

    /** Si menos de esta parte de las frases cae dentro de un español, no es la misma versión */
    private const val MIN_MATCH = 0.35

    /**
     * Para cada frase de [english], el español que le corresponde (o null). Lista vacía si el
     * español no parece de la misma película o versión.
     */
    fun align(english: List<Line>, spanish: List<Line>): List<String?> {
        if (english.isEmpty() || spanish.isEmpty()) return emptyList()
        val es = spanish.sortedBy { it.startMs }
        val starts = LongArray(es.size) { es[it].startMs }

        // El español que está sonando en el momento [ms], o -1
        fun at(ms: Long): Int {
            var lo = 0
            var hi = starts.size - 1
            var found = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (starts[mid] <= ms) { found = mid; lo = mid + 1 } else hi = mid - 1
            }
            return if (found >= 0 && ms <= es[found].endMs) found else -1
        }

        val mids = english.map { (it.startMs + it.endMs) / 2 }
        var bestShift = 0L
        var bestScore = -1
        var shift = -MAX_SHIFT_MS
        while (shift <= MAX_SHIFT_MS) {
            val score = mids.count { at(it + shift) >= 0 }
            // Con empate gana el desfase más chico
            if (score > bestScore || (score == bestScore && kotlin.math.abs(shift) < kotlin.math.abs(bestShift))) {
                bestScore = score
                bestShift = shift
            }
            shift += STEP_MS
        }
        if (bestScore < english.size * MIN_MATCH) return emptyList()

        return english.map { line ->
            val from = line.startMs + bestShift
            val to = line.endMs + bestShift
            // Los españoles que se cruzan con la frase y pasan más de la mitad de su tiempo dentro
            val parts = es.filter { s ->
                val overlap = minOf(to, s.endMs) - maxOf(from, s.startMs)
                overlap > 0 && overlap * 2 >= (s.endMs - s.startMs).coerceAtLeast(1)
            }.ifEmpty {
                // Si ninguno cae mayormente dentro, el que más se cruce
                listOfNotNull(es.maxByOrNull { s -> minOf(to, s.endMs) - maxOf(from, s.startMs) }
                    ?.takeIf { s -> minOf(to, s.endMs) - maxOf(from, s.startMs) > 0 })
            }
            parts.joinToString(" ") { it.text }.takeIf { it.isNotBlank() }
        }
    }
}
