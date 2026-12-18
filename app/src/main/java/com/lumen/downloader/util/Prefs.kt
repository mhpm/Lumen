package com.lumen.downloader.util

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("lumen_settings", Context.MODE_PRIVATE)

    var autoUpdateEngine: Boolean
        get() = sp.getBoolean("auto_update_engine", true)
        set(v) = sp.edit().putBoolean("auto_update_engine", v).apply()

    /** Identificador de visitante de YouTube para el camino rápido (ver YoutubeDirect). */
    var visitorData: String?
        get() = sp.getString("youtube_visitor_data", null)
        set(v) = sp.edit().putString("youtube_visitor_data", v).apply()

    /** Tus últimas búsquedas (ver RecentQueries). */
    var recentQueries: List<String>
        get() = RecentQueries.decode(sp.getString("recent_queries", null))
        set(v) = sp.edit().putString("recent_queries", RecentQueries.encode(v)).apply()

    var lastEngineUpdate: Long
        get() = sp.getLong("last_engine_update", 0L)
        set(v) = sp.edit().putLong("last_engine_update", v).apply()

    /** Al abrir Lumen con un enlace copiado, analizarlo sin tener que tocar nada. */
    /** Con datos móviles, la vista previa y la música sin descargar van en calidad estándar. */
    var saveMobileData: Boolean
        get() = sp.getBoolean("save_mobile_data", true)
        set(v) = sp.edit().putBoolean("save_mobile_data", v).apply()

    /** Preparar Aprender inglés al descargar (lo último elegido en la hoja de descarga). */
    var learnOnDownload: Boolean
        get() = sp.getBoolean("learn_on_download", true)
        set(v) = sp.edit().putBoolean("learn_on_download", v).apply()

    /** Clave de DeepL del usuario para traducir mejor en Aprender inglés (vacía = traductor del teléfono). */
    var deeplKey: String
        get() = sp.getString("deepl_key", "").orEmpty()
        set(v) = sp.edit().putString("deepl_key", v.trim()).apply()

    /** Clave de Claude del usuario para "Explícame la frase" (solo se usa al tocar ese botón). */
    var claudeKey: String
        get() = sp.getString("claude_key", "").orEmpty()
        set(v) = sp.edit().putString("claude_key", v.trim()).apply()

    /** OpenSubtitles.com (Inglés con Netflix): clave de API, cuenta y sesión del usuario. Solo en este teléfono. */
    var openSubtitlesKey: String
        get() = sp.getString("os_key", "").orEmpty()
        set(v) = sp.edit().putString("os_key", v.trim()).apply()

    var openSubtitlesUser: String
        get() = sp.getString("os_user", "").orEmpty()
        set(v) = sp.edit().putString("os_user", v.trim()).apply()

    var openSubtitlesPassword: String
        get() = sp.getString("os_password", "").orEmpty()
        set(v) = sp.edit().putString("os_password", v).apply()

    var openSubtitlesToken: String?
        get() = sp.getString("os_token", null)
        set(v) = sp.edit().putString("os_token", v).apply()

    /** Servidor de la cuenta de OpenSubtitles (las VIP usan otro). */
    var openSubtitlesHost: String
        get() = sp.getString("os_host", null)?.takeIf { it.isNotBlank() } ?: "api.opensubtitles.com"
        set(v) = sp.edit().putString("os_host", v).apply()

    /**
     * Apps que no dejan oír su audio desde otra app (se escucha con el micrófono sin preguntar).
     * Netflix ya se comprobó que lo bloquea; Prime Video lo permite.
     */
    var internalAudioBlockedApps: Set<String>
        get() = sp.getStringSet("internal_audio_blocked_apps", null) ?: setOf("com.netflix.mediaclient")
        set(v) = sp.edit().putStringSet("internal_audio_blocked_apps", v).apply()

    /** Idioma de subtítulos elegido la última vez en la vista previa ("es", "en"…); null = sin subtítulos. */
    var subtitleLanguage: String?
        get() = sp.getString("subtitle_language", null)
        set(v) = sp.edit().putString("subtitle_language", v).apply()

    var autoAnalyzeClipboard: Boolean
        get() = sp.getBoolean("auto_clipboard", true)
        set(v) = sp.edit().putBoolean("auto_clipboard", v).apply()

    /** Último enlace analizado solo: no se vuelve a abrir cada vez que se entra a la app. */
    var lastAutoClip: String?
        get() = sp.getString("last_auto_clip", null)
        set(v) = sp.edit().putString("last_auto_clip", v).apply()

    var maxParallel: Int
        get() = sp.getInt("max_parallel", 2)
        set(v) = sp.edit().putInt("max_parallel", v.coerceIn(1, 4)).apply()
}
