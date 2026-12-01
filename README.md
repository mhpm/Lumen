# Lumen: descargador personal (Fase 1)

Es una app Android en Kotlin + Jetpack Compose. Usa **yt-dlp + FFmpeg** como motor, a través de `youtubedl-android`.

## Qué hace (fase 1, paridad con SnapTube)
- **Pegar enlace** o usar el **enlace copiado**: la app lo detecta sola al abrirse.
- **Compartir → Lumen** desde las apps de YouTube, TikTok, Instagram y Facebook.
- **Buscador** con cuatro pestañas: *Videos* (YouTube), *Shorts* (YouTube, en cuadrícula vertical), *Playlists* (YouTube: ver la lista, elegir videos y descargarlos de una vez en MP3 o video) y *TikTok* (videos públicos de una cuenta: TikTok no permite buscar por palabras sin iniciar sesión). Cada video lleva el sello de su red social.
- **Fotos de Instagram**: al pasar el enlace de un post, eliges qué fotos del carrusel bajar; se guardan en **Pictures/Lumen**.
- **Enlaces de Spotify**: Spotify no permite descargar (DRM). Al pegar o compartir un enlace, Lumen lee el nombre y el artista y busca lo mismo en YouTube (canciones y artistas en *Videos*, álbumes y playlists en *Playlists*).
- **Enlace copiado automático**: al abrir Lumen con un enlace copiado, se analiza solo y aparecen las calidades. Se puede desactivar en Ajustes.
- **Estados de WhatsApp** (Inicio → Estados de WhatsApp): ves y guardas las fotos y videos de los estados que ya miraste en WhatsApp o WhatsApp Business. Concedes acceso una sola vez a la carpeta .Statuses; se guardan en Pictures/Lumen/Estados y Movies/Lumen/Estados.
- **Vista previa antes de descargar**: toca un resultado para verlo en línea, en pantalla completa si quieres; los Shorts y TikTok se ven en un feed vertical que se desliza. Pegar un enlace de YouTube, TikTok, Instagram o Facebook en el buscador también lo abre en vista previa.
- **Antes de descargar eliges**:
  - Video: 4K, 2K, 1080p, 720p… con el tamaño aproximado.
  - Audio: MP3 a 320/192/128 kbps, o M4A original (sin recodificar, más rápido).
- **Gestor de descargas**: progreso, velocidad, tiempo restante, pausar/reanudar, reintentar, cancelar, filtros Video/Audio, abrir, compartir y borrar.
- Las descargas siguen en segundo plano y muestran una notificación con el progreso.
- Los archivos se guardan en la galería: **Movies/Lumen** (videos) y **Music/Lumen** (audio).
- **Biblioteca**: Música, Videos, Favoritos y Listas. Búsqueda, orden, selección múltiple, crear y reordenar listas, y eliminar archivos (con confirmación). Es independiente del historial de descargas y detecta lo que haya en las carpetas de Lumen.
- **Reproductor integrado** (Media3/ExoPlayer):
  - Música: sigue en segundo plano y con la pantalla apagada, con controles en la notificación, la pantalla de bloqueo y los auriculares. Tiene cola, aleatorio, repetir y barra mini.
  - Video: pantalla completa, ventana flotante, girar, velocidad y doble toque para saltar 10 s.
- yt-dlp se actualiza solo una vez al día. También hay un botón manual en Ajustes.

## Cómo compilar
1. Abre la carpeta `Lumen` en **Android Studio** 2026.2 o más nuevo. Usa su JDK integrado (JBR 25) como *Gradle JDK*.
2. Espera a que termine el *Gradle Sync*. La primera vez descarga dependencias, unos 150 MB.
3. Conecta tu teléfono con la depuración USB activada y presiona **Run ▶**.
   - Para generar el APK: *Build → Build App Bundle(s)/APK(s) → Build APK(s)*.
   - Usa el APK `app-arm64-v8a-…apk`, que es el que sirve para casi cualquier teléfono actual.
4. La primera vez que abres la app tarda unos segundos en "Preparando el motor", porque descomprime Python y yt-dlp.

> Por la licencia y las políticas de Google Play, esta app es solo para uso personal (instalación directa del APK).

## Estructura
```
library/    Base de datos Room (biblioteca, favoritos, listas) · esquemas en app/schemas
engine/     Engine.kt (yt-dlp: analizar, buscar, actualizar) · Models.kt
download/   Downloads.kt (cola, pausa, historial) · DownloadService.kt · MediaSaver.kt
ui/         LumenRoot (navegación) · MainViewModel · theme/ · components/ · screens/ · player/ · library/
player/     PlaybackService (reproducción en segundo plano) · PlayerConnection
util/       Platform/Links · Prefs · formatos · abrir/compartir
```

## Si algo falla
- **"YouTube pidió verificación" o un sitio deja de funcionar**: ve a Ajustes → *Actualizar yt-dlp ahora*.
- **Instagram/Facebook piden iniciar sesión**: Lumen solo descarga contenido público. No pide ni guarda sesiones de tus cuentas; usa las apps oficiales y Compartir → Lumen.
- **Versiones**: AGP 9.3.3, Gradle 9.7.0 y Kotlin 2.4.21 (con KSP 2.3.14 y Room 3.0.3), definidas en `gradle/libs.versions.toml` (Gradle en `gradle-wrapper.properties`). Se actualizan juntas, revisando la [tabla de compatibilidad de Kotlin](https://kotlinlang.org/docs/gradle-configure-project.html). Si Android Studio sugiere subir AGP, comprueba esa tabla antes de aceptar.

## Ideas para la fase 2
Descarga de playlists y canales completos, carruseles de IG, subtítulos, recorte de audio, portada incrustada en el MP3, X, y carpetas y etiquetas en la biblioteca.
