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

    fun eta(sec: Long): String = if (sec <= 0) "" else "quedan ${duration(sec)}"
}
