# YouTube rápido Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Buscar, ver calidades y empezar la vista previa de YouTube en menos de 2 s, pidiendo a YouTube directamente y usando yt-dlp solo de respaldo.

**Architecture:** `engine/YoutubeDirect.kt` habla con innertube (búsqueda WEB y reproductor VISIONOS). Tiene parsers puros y probados, y convierte la respuesta del reproductor al JSON de yt-dlp para que `Engine.parseInfo` siga igual. `Engine` prueba primero el camino directo y cae a yt-dlp ante cualquier fallo.

**Tech Stack:** Kotlin, org.json, HttpURLConnection, Media3 ExoPlayer, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-13-fast-youtube-design.md`

## Global Constraints
- Todo fallo del camino rápido (red, HTTP, `playabilityStatus` distinto de OK, sin formatos, en vivo, JSON raro) termina en el camino actual de yt-dlp, nunca en un error nuevo para el usuario.
- La API se llama con: `https://www.youtube.com/youtubei/v1/{search|player}?prettyPrint=false`.
  - Búsqueda: cliente `WEB` `2.20251120.01.00`, `hl=es`.
  - Reproductor: cliente `VISIONOS` `1.02`, deviceMake `Apple`, deviceModel `RealityDevice17,1`, osName `visionOS`, osVersion `26.5.23O471`, UA `Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15`, cabeceras `X-YouTube-Client-Name: 101` y `X-YouTube-Client-Version: 1.02`, y `contentCheckOk`/`racyCheckOk` en true.
- `visitorData`: se guarda el último que llegue en `responseContext.visitorData` de cualquier respuesta (en memoria y en `Prefs`). Se manda en `context.client.visitorData` y en la cabecera `X-Goog-Visitor-Id`.
- No hay dependencias nuevas. Los textos para el usuario no cambian.
- Lo analizado por el camino rápido no se guarda con `saveInfo`.

## Review Focus
- **Video que pide "no eres un bot" sin `visitorData` guardado:** se consigue un `visitorData` (con la búsqueda directa de "a") y se reintenta una vez. Si sigue sin funcionar, yt-dlp. Prueba en Task 2: la respuesta LOGIN_REQUIRED da null.
- **Video en vivo o estreno sin formatos directos** (solo HLS): yt-dlp. Prueba en Task 2.
- **Video con pistas dobladas o señuelo:** `language`, `language_preference` y `format_note` correctos, para que `decoyAudio` y `pickStream` elijan como hoy. Prueba en Task 2.
- **Números en español:** "237.425 visualizaciones" da 237425, "3,5 K visualizaciones" da 3500, "1,2 M de visualizaciones" da 1200000, "Sin visualizaciones" da 0. Prueba en Task 1.
- **Sesión de YouTube vencida:** la búsqueda con sesión falla, se repite sin sesión y luego, si hace falta, con yt-dlp. Se cubre con la estructura de respaldo de Task 3; no tiene prueba unitaria.

---

### Task 1: Búsqueda directa (parsers)

**Files:**
- Create: `app/src/main/java/com/lumen/downloader/engine/YoutubeDirect.kt`
- Test: `app/src/test/java/com/lumen/downloader/engine/YoutubeDirectTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  object YoutubeDirect {
      fun parseSearch(root: JSONObject, shorts: Boolean, nowSec: Long): List<SearchResult>
      fun parseCountEs(text: String): Long?          // ver Review Focus
      fun parseAgoEs(text: String, nowSec: Long): Long?   // "hace 8 meses" → nowSec - 8*30*86400; también segundo/minuto/hora/día/semana/año; "Transmitido hace 2 días" también; desconocido → null
      fun parseClock(text: String): Long             // "1:02:50" → 3770, "12:34" → 754, "" → 0
      fun sapisidHash(sapisid: String, origin: String, nowSec: Long): String  // "SAPISIDHASH ${nowSec}_${sha1("$nowSec $sapisid $origin")}"
      suspend fun search(query: String, shorts: Boolean): List<SearchResult>?  // null = falló (usar yt-dlp)
  }
  ```

`parseSearch` con `shorts = false` lee los `videoRenderer` y saca: `id`, la URL `https://www.youtube.com/watch?v=<id>`, el título (`title.runs`), `channel` (`ownerText.runs[0].text`), `durationSec` (`lengthText.simpleText`), `views` (`viewCountText.simpleText`), la miniatura `https://i.ytimg.com/vi/<id>/hqdefault.jpg`, `publishedAt` (`publishedTimeText`), `channelUrl` (`https://www.youtube.com/channel/<browseId>`) y `channelAvatar` (la miniatura más grande de `channelThumbnailSupportedRenderers`). Un `videoRenderer` sin `lengthText` (en vivo) se omite.
Con `shorts = true` lee los `shortsLockupViewModel`: id de `reelWatchEndpoint.videoId`, URL `https://www.youtube.com/shorts/<id>`, título de `overlayMetadata.primaryText.content` y vistas de `secondRow.metadataParts[0]` (el texto antes de " · "), con `isShort = true`. Después agrega los `videoRenderer` de 1 a 180 s. Sin repetidos por id.
`search` hace POST con `query` (más " #shorts" si `shorts`), guarda el `visitorData` y, con la sesión iniciada, manda `Cookie` y `Authorization: SAPISIDHASH` (origin `https://www.youtube.com`, `X-Origin` igual). Si eso falla, repite sin sesión. Devuelve null ante cualquier error o con 0 resultados.

- [ ] **Step 1: Pruebas que fallan**, con fragmentos JSON tomados de una respuesta real:
  - `parseCountEs_formats`: los cuatro casos del Review Focus.
  - `parseAgoEs_units`: "hace 8 meses", "hace 1 día", "hace 3 semanas" y "Transmitido hace 2 horas" con `nowSec = 1_800_000_000`; "ayer raro" da null.
  - `parseClock`.
  - `sapisidHash_knownValue`: `sapisidHash("abc", "https://www.youtube.com", 1700000000)` da `"SAPISIDHASH 1700000000_" + sha1("1700000000 abc https://www.youtube.com")`, calculado en la prueba con `MessageDigest`.
  - `parseSearch_videoRenderer`: un renderer con los campos de arriba (id `t6iFHAttOTQ`, "1:02:50", "237.425 visualizaciones", "hace 8 meses", browseId `UCabc`) da un `SearchResult` con esos valores. Un renderer sin `lengthText` se omite.
  - `parseSearch_shorts`: dos lockups ("106 K visualizaciones · hace 2 meses") y un `videoRenderer` de 50 s dan 3 resultados con `isShort == true`; uno de 600 s queda fuera.
- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest --tests "com.lumen.downloader.engine.YoutubeDirectTest"` → FAIL (no compila).
- [ ] **Step 3:** implementar.
- [ ] **Step 4:** mismo comando → PASS. Además, una prueba temporal contra `s_es.json` y `s_shorts.json` reales del scratchpad: ≥ 15 videos y ≥ 20 Shorts con vistas. Se borra al terminar.

### Task 2: Reproductor directo → JSON de yt-dlp

**Files:**
- Modify: `engine/YoutubeDirect.kt`, `YoutubeDirectTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  fun YoutubeDirect.toYtDlpJson(player: JSONObject): JSONObject?   // null si no es OK, sin streamingData o sin formatos directos
  suspend fun YoutubeDirect.player(videoId: String): JSONObject?    // toYtDlpJson del POST, con el reintento de visitorData; null = usar yt-dlp
  ```

Correspondencia de campos:
- **Raíz:**
  - `id`, `title`, `duration` ← `lengthSeconds`, `uploader` y `channel` ← `author`, `channel_id`.
  - `webpage_url` = `https://www.youtube.com/watch?v=<id>`, `thumbnail` = `https://i.ytimg.com/vi/<id>/hqdefault.jpg`.
  - `view_count`, `description` ← `shortDescription`.
  - `language` = el idioma de la pista con `audioIsDefault`.
  - `http_headers` = `{"User-Agent": UA de VISIONOS}`.
- **Cada formato de `adaptiveFormats` + `formats`:** se ignoran los que no tienen `url` y los que tienen `isDrc`.
  - `format_id` = `itag`, o `itag-<audioTrack.id>` si hay pista de audio.
  - `url`, `protocol` = "https", `width`, `height`, `fps`, `filesize` ← `contentLength`.
  - `tbr` = (`averageBitrate` ?: `bitrate`) / 1000.
  - `ext`: mp4 (video), m4a (audio mp4) o webm.
  - `vcodec` / `acodec` a partir de `mimeType`. Un video de `adaptiveFormats` lleva `acodec` "none"; un audio lleva `vcodec` "none" y `acodec` "opus" (si los codecs dicen "opus") o "mp4a.40.x". Los muxed (`formats`) llevan los dos codecs.
  - En el audio: `abr` = `tbr`, `language` = `audioTrack.id` antes del ".", `language_preference` = 10 si `audioIsDefault` y -1 si no.
  - `format_note`: "original" si `xtags` (base64url decodificado) contiene "original"; "dubbed-auto" o "dubbed" si contiene eso.
- **`subtitles` / `automatic_captions`:** de `captions…captionTracks`. Con `kind == "asr"` va a `automatic_captions["<lang>-orig"]`; si no, a `subtitles[lang]`. Cada entrada es `[{"ext":"vtt","url": baseUrl + "&fmt=vtt"}]`.
- **Devuelve null** si `videoDetails.isLiveContent` es true y no hay `contentLength` en ningún formato.

- [ ] **Step 1: Pruebas que fallan:**
  - `toYtDlp_formats`: un player mínimo con 136 (avc1 720p), 251 opus con `audioTrack` es.4 por defecto y `xtags` con "original", y 251 opus en.3 "dubbed" → `formats` con esos campos. Además, `Engine.decoyAudio(formats)` y la elección de stream no fallan.
  - `toYtDlp_loginRequired_isNull`, `toYtDlp_liveOnlyHls_isNull`.
  - `toYtDlp_captions`: una pista asr "en" y una normal "es" → `automatic_captions["en-orig"]` y `subtitles["es"]` con `&fmt=vtt`.
- [ ] **Step 2:** correr → FAIL.
- [ ] **Step 3:** implementar. Hay que hacer `Engine.parseInfo` `internal` para la prueba de abajo.
- [ ] **Step 4:** correr → PASS. Una prueba temporal con `vp_AF8d72mA41M.json` y `vp_6C-xmYnZ_Rc.json` reales: `Engine.parseInfo(url, toYtDlpJson(it))` da opciones de 144 a 2160, un `stream` no null de ≤720p y subtítulos. Se borra al terminar.

### Task 3: Usarlo en Engine, ViewModel y reproductor

**Files:** Modify `engine/Engine.kt` (con ediciones puntuales: el archivo tiene cambios sin guardar del usuario), `ui/MainViewModel.kt`, `player/PlaybackService.kt`, `player/PreviewPlayer.kt`, `util/Prefs.kt` (visitorData).

- `Engine.searchYouTube`: `YoutubeDirect.search(query, false)` y, si da null, el código actual. Con el resultado directo ya no hace falta `channelAvatars`.
- `Engine.searchShorts`: `YoutubeDirect.search(query, true)` y, si da null, el código actual.
- `Engine.fetchInfo(url)`: si `Platform.fromUrl(url) == YOUTUBE` y hay un id de video de 11 caracteres (`watch?v=`, `youtu.be/`, `/shorts/`), primero `YoutubeDirect.player(id)?.let { parseInfo(url, it) }`; si da null, yt-dlp como hoy. Sin `saveInfo` en el camino directo.
- `Log.d("LumenSpeed", "search <mode> direct|ytdlp <ms>")` y `"info direct|ytdlp <ms>"`.
- `MainViewModel.prefetch`: 6 resultados con Wi-Fi y 2 con datos; `prefetchLimit = Semaphore(2)`.
- Los `ExoPlayer.Builder` de PlaybackService y PreviewPlayer: `.setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 50_000, 1_000, 2_000).build())`.

- [ ] **Step 1:** implementar.
- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest` → todo PASS; `./gradlew :app:assembleDebug` → BUILD SUCCESSFUL.
- [ ] **Step 3 (dispositivo, a cargo del usuario):** buscar, tocar un resultado y mirar `adb logcat -s LumenSpeed`. Meta: "info direct" en menos de 1000 ms y la reproducción empezando en menos de 2 s.
