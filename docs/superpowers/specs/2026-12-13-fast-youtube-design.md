# YouTube rápido (búsqueda, calidades y vista previa)

## Para qué
Que Lumen se sienta tan rápida como Snaptube: buscar, ver las calidades y que la vista previa
empiece a reproducirse en menos de 2 segundos desde que se toca.

## Por qué es lenta hoy
Todo pasa por yt-dlp, que arranca Python en cada petición. Medido en PC (en el teléfono es 2–3×
más lento): arrancar Python 0.8 s; buscar 4.0 s; analizar un video 3.9 s. La búsqueda además se
pide dos veces (yt-dlp + YouTube directo para las fotos de los canales).

## Enfoque elegido (1 de 3)
Pedir a YouTube directamente desde Kotlin (la API interna "innertube"), con yt-dlp de respaldo
cuando el camino rápido falla. Descartados: NewPipeExtractor (dependencia pesada, se actualiza solo
con la app) y afinar yt-dlp (no baja de 2 s en el teléfono).

## Comprobado el 2026-12-13
- Búsqueda directa (cliente WEB, `hl=es`): 20 videos (`videoRenderer`) + Shorts (`shortsLockupViewModel`),
  con título, vistas ("237.425 visualizaciones"), duración ("1:02:50"), fecha ("hace 8 meses"),
  canal (`ownerText` → browseId UC…) y foto del canal. Trae `visitorData`.
- Video directo (cliente VISIONOS 1.02, sin JavaScript ni token): 0.4–0.55 s, todas las calidades
  (144p–4K) con enlace directo y `contentLength`, pistas de audio por idioma (`audioTrack`), subtítulos.
  Sin `visitorData` YouTube a veces responde LOGIN_REQUIRED ("no eres un bot"); con él, OK.
- El enlace de video descarga (302 → 206); el primer MB llegó en 0.67 s.
- No trae: fecha de publicación, me gusta, categoría (música).

## Qué cambia
- **Búsqueda (Videos y Shorts):** directa. Shorts = misma búsqueda con " #shorts". Si falla → yt-dlp.
  Con la sesión de YouTube iniciada, la búsqueda directa usa la sesión (cookies + SAPISIDHASH) para
  mantener los resultados personalizados; si falla, sin sesión; si falla, yt-dlp.
- **Análisis de un video de YouTube (`fetchInfo`):** primero directo; la respuesta se convierte al
  mismo JSON que da yt-dlp para reutilizar `parseInfo` (calidades, vista previa, audio señuelo,
  subtítulos). Si no es OK, no hay formatos o es en vivo → yt-dlp como hoy.
- **Descargas:** siguen con yt-dlp. Lo analizado por el camino rápido no se guarda para
  `--load-info-json` (no es un JSON real de yt-dlp); la descarga analiza por su cuenta como hoy.
- **Preparar por adelantado:** con Wi-Fi los 6 primeros resultados (antes 3), 2 a la vez; con datos, 2.
- **Reproductor:** empieza con 1 s de búfer (antes 2.5 s por defecto).
- **Medición:** registro `LumenSpeed` con milisegundos de búsqueda y análisis (camino rápido o respaldo).

## No objetivos
Música, Playlists y Canales siguen con yt-dlp (van en segundo plano). TikTok/Instagram sin cambios.
No se cambia cómo se descarga.

## Anti-objetivo
Que algo deje de funcionar: todo fallo del camino rápido debe acabar en yt-dlp, nunca en error.

## Lo que se pierde en el camino rápido
Me gusta y "es música" (letras) en la vista previa; la fecha sale del resultado de búsqueda.
