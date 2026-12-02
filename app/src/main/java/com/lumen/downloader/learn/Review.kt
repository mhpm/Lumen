package com.lumen.downloader.learn

import com.lumen.downloader.library.SavedWord

/**
 * Repetición espaciada (cajas de Leitner): cada vez que sabes una palabra pasa a la caja
 * siguiente y vuelve más tarde; si la fallas, regresa a la primera. Así repasas más lo que
 * te cuesta y casi nada lo que ya sabes.
 */
object Review {
    private const val DAY = 24 * 60 * 60 * 1000L

    /** Días hasta el siguiente repaso al llegar a cada caja (1, 3, 7, 16, 35, 90). */
    private val DAYS = longArrayOf(1, 3, 7, 16, 35, 90)

    /** Las que toca repasar ahora, las más atrasadas primero. */
    fun due(words: List<SavedWord>, now: Long = System.currentTimeMillis()): List<SavedWord> =
        words.filter { it.dueAt <= now }.sortedBy { it.dueAt }

    /** Nueva caja y fecha tras responder. Fallada: vuelve mañana desde la primera caja. */
    fun next(word: SavedWord, knew: Boolean, now: Long = System.currentTimeMillis()): Pair<Int, Long> {
        if (!knew) return 0 to now + DAY
        val box = (word.box + 1).coerceAtMost(DAYS.size)
        return box to now + DAYS[box - 1] * DAY
    }

    /** "mañana", "en 3 días"… para decir cuándo vuelve. */
    fun whenLabel(dueAt: Long, now: Long = System.currentTimeMillis()): String {
        val days = ((dueAt - now + DAY / 2) / DAY).coerceAtLeast(0)
        return when (days) {
            0L -> "hoy"
            1L -> "mañana"
            else -> "en $days días"
        }
    }
}
