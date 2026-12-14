package com.lumen.downloader.util

/** Tus últimas búsquedas: la más nueva primero, sin repetir, y guardadas en el teléfono. */
object RecentQueries {
    const val MAX = 15

    fun add(list: List<String>, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return list
        return (listOf(q) + list.filterNot { it.equals(q, ignoreCase = true) }).take(MAX)
    }

    // Una búsqueda por línea (el buscador no deja escribir saltos de línea)
    fun encode(list: List<String>): String = list.joinToString("\n") { it.replace('\n', ' ') }

    fun decode(raw: String?): List<String> = raw.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }
}
