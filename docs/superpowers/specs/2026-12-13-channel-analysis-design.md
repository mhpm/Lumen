# Análisis de canal (tipo vidIQ, sin IA)

## Para qué
Al ver un canal de YouTube en Lumen, entender cómo le va (tamaño, ritmo, si está monetizado)
y qué le funciona (temas, títulos, duraciones), para aprender de él. Primera versión sin IA:
todo se calcula con números y reglas, gratis y sin clave.

## Objetivos / no objetivos
- Sí: un botón "Analizar" en el canal que abre una pantalla con resumen, monetización,
  ritmo, videos destacados y "para aprender".
- No: IA, historial de crecimiento (YouTube no da datos pasados), horas de reproducción
  (no son públicas), comparar canales.
- Anti-objetivo: presentar estimaciones como hechos. Monetización y ganancias siempre se
  muestran como "probable"/"aproximado" con la razón.

## Enfoques considerados
1. **Elegido: yt-dlp para la lista de videos + páginas públicas de YouTube para el resto.**
   yt-dlp ya carga las pestañas del canal (vistas, duración, fecha aproximada). La página
   `/about` da vistas totales exactas, número de videos, fecha de creación, país, descripción
   y enlaces. La página de cada video (`/watch`) dice si lleva anuncios y trae sus etiquetas.
2. API oficial de YouTube Data: necesita clave y cuota; no da monetización. Descartado.
3. Solo yt-dlp: no da fecha de creación, vistas totales ni anuncios. Insuficiente.

## Señales de monetización (probadas el 2026-12-13)
- `adPlacements` en la página de un video → lleva anuncios → monetizado.
  (`yt_ad=1` NO sirve: aparece incluso en "Me at the zoo", que no tiene anuncios.)
- Botón "Unirse" (`SPONSORSHIP_STAR` en el encabezado del canal) → membresías → monetizado.
- Menos de 1,000 suscriptores → "Probablemente no" (no cumple el requisito).
- Ninguna señal → "Sin señales de monetización"; sin videos largos que revisar → "No se pudo saber".
- El endpoint `youtubei/v1/player` no sirve (devuelve UNPLAYABLE sin anuncios).

## Lo que se calcula
Se analizan los últimos 60 videos largos y 60 Shorts.
- Resumen: suscriptores, vistas totales, videos, creado en, país, vistas por suscriptor.
- Monetización: veredicto + señales + requisito de 1,000 suscriptores + ganancias
  aproximadas al mes (vistas de videos largos de los últimos 90 días ÷ 3 × $0.50–$4 por mil).
- Ritmo: videos por semana (últimos 90 días), duración típica, Shorts vs. largos (mediana de vistas).
- Destacados: videos con ≥2× la mediana de vistas, con el multiplicador ("3.2×").
- Para aprender: duración que mejor rinde (mediana por rango), palabras que más se repiten en
  los títulos destacados frente al resto, rasgos de los títulos (largo, números, preguntas,
  MAYÚSCULAS) y etiquetas de los mejores videos.

## Cómo se construye (decisiones del constructor)
- `engine/ChannelWeb.kt`: descarga y lee `/about` y `/watch` (HttpURLConnection, como YoutubeWeb).
- `insights/ChannelInsights.kt`: cálculos puros, con pruebas unitarias.
- `Engine.channelPage` con fechas aproximadas (`youtubetab:approximate_date`).
- `MainViewModel`: estado del análisis, en memoria por canal.
- `ui/preview/ChannelInsightsScreen.kt`: pantalla completa; cada sección aparece al llegar
  y falla por separado.
- No se puede usar el día de la semana: las fechas de YouTube son aproximadas ("hace 3 semanas").
