package com.lumen.downloader.util

import java.util.Locale

object Fmt {
    fun bytes(b: Long?): String {
        if (b == null || b <= 0) return ""
        val kb = b / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb)
        }
    }

    fun duration(sec: Long): String {
        if (sec <= 0) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun subscribers(n: Long?): String {
        if (n == null) return ""
        return when {
            n >= 1_000_000 -> String.format(Locale.US, "%.1f M suscriptores", n / 1e6)
            n >= 1_000 -> String.format(Locale.US, "%.0f mil suscriptores", n / 1e3)
            n == 1L -> "1 suscriptor"
            else -> "$n suscriptores"
        }
    }

    fun views(v: Long?): String {
        if (v == null) return ""
        return when {
            v >= 1_000_000_000 -> String.format(Locale.US, "%.1f mil M vistas", v / 1e9)
            v >= 1_000_000 -> String.format(Locale.US, "%.1f M vistas", v / 1e6)
            v >= 1_000 -> String.format(Locale.US, "%.0f mil vistas", v / 1e3)
            else -> "$v vistas"
        }
    }

    /** Cuánto hace que se publicó, como en YouTube: "hace 8 días". */
    fun ago(epochSec: Long?, now: Long = System.currentTimeMillis() / 1000): String {
        if (epochSec == null || epochSec <= 0) return ""
        val s = (now - epochSec).coerceAtLeast(0)
        fun unit(n: Long, one: String, many: String) = "hace $n ${if (n == 1L) one else many}"
        return when {
            s < 60 -> "hace un momento"
            s < 3_600 -> unit(s / 60, "minuto", "minutos")
            s < 86_400 -> unit(s / 3_600, "hora", "horas")
            s < 7 * 86_400 -> unit(s / 86_400, "día", "días")
            s < 30 * 86_400 -> unit(s / (7 * 86_400), "semana", "semanas")
            s < 365 * 86_400 -> unit(s / (30 * 86_400), "mes", "meses")
            else -> unit(s / (365 * 86_400), "año", "años")
        }
    }

    /** "1.2 mil", "3.4 M": para me gusta. */
    fun count(n: Long?): String {
        if (n == null) return ""
        return when {
            n >= 1_000_000 -> String.format(Locale.US, "%.1f M", n / 1e6).replace(".0 ", " ")
            n >= 1_000 -> String.format(Locale.US, "%.1f mil", n / 1e3).replace(".0 ", " ")
            else -> n.toString()
        }
    }

    fun eta(sec: Long): String = if (sec <= 0) "" else "quedan ${duration(sec)}"
}
