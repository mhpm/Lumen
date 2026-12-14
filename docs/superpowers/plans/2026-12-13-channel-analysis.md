# Análisis de canal Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Un botón "Analizar" en la pantalla del canal que abre un análisis tipo vidIQ (resumen, monetización probable, ritmo, destacados y "para aprender"), sin IA.

**Architecture:** Los cálculos son funciones puras en `insights/ChannelInsights.kt`, con pruebas JVM. Los datos salen de yt-dlp (lista de videos y Shorts con fecha aproximada) y de `engine/ChannelWeb.kt`, que lee el `ytInitialData` de `/about` y el `ytInitialPlayerResponse` de `/watch`. `MainViewModel` guarda el análisis en memoria por canal y `ChannelInsightsScreen` lo muestra por secciones.

**Tech Stack:** Kotlin, Jetpack Compose (Material 3), youtubedl-android (yt-dlp), org.json, HttpURLConnection, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-13-channel-analysis-design.md`

## Global Constraints

- Todo el texto de la interfaz va en español, con el tono de la app ("Probablemente monetizado", "aproximado").
- Monetización y ganancias nunca se muestran como hechos: siempre con la palabra "probable" o "aproximado" y la razón.
- Se analizan como máximo 60 videos largos y 60 Shorts.
- Las ganancias se calculan así: vistas de videos largos publicados en los últimos 90 días ÷ 3, multiplicadas por $0.50–$4.00 por cada 1,000 vistas.
- Un video es destacado si tiene ≥ 2× la mediana de vistas de su tipo.
- No hay dependencias nuevas. Las peticiones HTTP siguen el patrón de `engine/YoutubeWeb.kt`, con la cookie `SOCS=CAI` para saltar la página de consentimiento.
- No se usa el día de la semana: las fechas son aproximadas.

## Review Focus

- Canal solo con Shorts (sin videos largos): la monetización queda en "No se pudo saber", salvo que tenga botón "Unirse". No hay ganancias ni destacados de videos largos y la pantalla no falla. Prueba en Task 1.
- Canal recién creado con 0–3 videos: no hay división por cero y las medianas son null. Las secciones vacías no se muestran. Prueba en Task 1.
- Videos sin vistas (`views == null`, por ejemplo directos programados) o sin fecha: se excluyen de los cálculos que necesitan ese dato. Prueba en Task 1.
- Falla `/about` o `/watch` (sin conexión, cambio de formato): el resto del análisis se muestra igual y esa sección dice "No disponible". Prueba en Task 2 (el parser devuelve null con HTML sin `ytInitialData`).
- Números con formato inglés: "4,831,604,528 views", "21.5M subscribers", "559 videos". Se pide `/about?hl=en&gl=US` para que el formato sea estable. Prueba en Task 2.

---

### Task 1: Cálculos del análisis (puros)

**Files:**
- Create: `app/src/main/java/com/lumen/downloader/insights/ChannelInsights.kt`
- Test: `app/src/test/java/com/lumen/downloader/insights/ChannelInsightsTest.kt`

**Interfaces:**
- Consumes: `SearchResult` (`views`, `durationSec`, `publishedAt` en segundos, `title`, `isShort`).
- Produces:
  ```kotlin
  enum class Monetization { YES, LIKELY_NOT, NO_SIGNALS, UNKNOWN }
  data class MonetizationVerdict(val status: Monetization, val reasons: List<String>)
  data class Outlier(val video: SearchResult, val multiplier: Double)
  data class DurationBucket(val label: String, val medianViews: Long, val count: Int)
  data class TitleTraits(val avgLength: Int, val withNumbersPct: Int, val withQuestionPct: Int, val withCapsPct: Int)
  data class Pace(val perWeek: Double?, val typicalDurationSec: Long?, val longMedian: Long?, val shortsMedian: Long?)
  object ChannelInsights {
      fun median(values: List<Long>): Long?
      fun pace(videos: List<SearchResult>, shorts: List<SearchResult>, nowSec: Long): Pace
      fun outliers(items: List<SearchResult>, min: Double = 2.0): List<Outlier>          // ordenados por multiplicador desc, máx. 8
      fun durationBuckets(videos: List<SearchResult>): List<DurationBucket>              // rangos "<4 min","4–8 min","8–15 min","15–30 min","30+ min"; solo los que tienen ≥2 videos
      fun topWords(winners: List<SearchResult>, all: List<SearchResult>, limit: Int = 10): List<String>
      fun titleTraits(items: List<SearchResult>): TitleTraits?
      fun monthlyEarnings(videos: List<SearchResult>, nowSec: Long): LongRange?          // dólares; null si no hay vistas en 90 días
      fun monetization(subscribers: Long?, hasJoinButton: Boolean, adsChecked: Int, adsFound: Int): MonetizationVerdict
  }
  ```

Reglas de `monetization`: `hasJoinButton` o `adsFound > 0` → YES. Si no, `subscribers < 1000` → LIKELY_NOT. Si no, `adsChecked > 0` → NO_SIGNALS. Si no → UNKNOWN. Las razones son frases cortas: "Tiene anuncios (2 de 3 videos)", "Tiene membresías (botón Unirse)", "Menos de 1,000 suscriptores".
`topWords`: minúsculas, sin acentos, palabras de ≥3 letras, sin una lista fija de palabras vacías en español e inglés. Puntúa por (frecuencia en ganadores + 1)/(frecuencia en todos + 2) y solo cuenta palabras que aparecen en ≥2 ganadores.
`pace.perWeek`: videos largos y Shorts con `publishedAt` en los últimos 90 días ÷ (90/7). Es null si ninguno tiene fecha.

- [ ] **Step 1: Escribir las pruebas que fallan**

Cada prueba construye `SearchResult` con un helper `v(views: Long?, dur: Long = 600, daysAgo: Long? = 10, title: String = "x", short: Boolean = false)`.
- `median_evenAndOdd`: `median(listOf(1,3,2)) == 2L`, `median(listOf(1,2,3,4)) == 2L` (entera), `median(emptyList()) == null`.
- `outliers_needTwiceMedian`: vistas [100,100,100,350] → un solo destacado, el de 350, con multiplicador 3.5.
- `outliers_ignoreNullViews_andFewVideos`: con 2 videos → vacío (se necesitan ≥ 4 con vistas).
- `monetization_rules`: (500, false, 3, 0) → LIKELY_NOT. (5000, true, 0, 0) → YES. (5000, false, 3, 2) → YES con la razón "Tiene anuncios (2 de 3 videos)". (5000, false, 3, 0) → NO_SIGNALS. (5000, false, 0, 0) → UNKNOWN.
- `earnings_last90Days`: 3 videos de hace 10 días con 300,000 vistas cada uno, más uno de hace 200 días → `(900000/3/1000*0.5).toLong()..(900000/3/1000*4.0).toLong()` = `150L..1200L`.
- `earnings_noRecent_isNull`.
- `pace_perWeek`: 13 videos en los últimos 90 días → `perWeek` ≈ 1.01 (tolerancia 0.01).
- `buckets_onlyWithTwo`: duraciones 120,130 (vistas 10,20) y 700 (vistas 5) → un solo rango, "<4 min", con mediana 15.
- `topWords_fromWinners`: ganadores "Secreto del oro", "El secreto final" y resto "Video normal", "Otro video" → la primera palabra es "secreto".
- `titleTraits`: ["¿Por qué 5 cosas?", "HOLA mundo"] → `withQuestionPct == 50`, `withNumbersPct == 50`, `withCapsPct == 50`.
- `emptyInputs_noCrash`: todas las funciones con listas vacías → null o vacío.

- [ ] **Step 2: Correr y ver que fallan**

Run: `./gradlew :app:testDebugUnitTest --tests "com.lumen.downloader.insights.*"`
Expected: FAIL (no compila: `ChannelInsights` no existe).

- [ ] **Step 3: Implementar `ChannelInsights` según la interfaz de arriba**

- [ ] **Step 4: Correr las pruebas y ver que pasan**

Mismo comando. Expected: PASS.

---

### Task 2: Lectura de `/about` y `/watch`

**Files:**
- Create: `app/src/main/java/com/lumen/downloader/engine/ChannelWeb.kt`
- Test: `app/src/test/java/com/lumen/downloader/engine/ChannelWebTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class ChannelAbout(
      val subscribers: Long?, val totalViews: Long?, val videoCount: Long?,
      val joined: String?,            // "jul 2010" (mes en español + año)
      val joinedYear: Int?, val country: String?, val description: String,
      val links: List<Pair<String, String>>,   // título → dominio/enlace visible ("ve42.co/YTBio")
      val hasJoinButton: Boolean, val verified: Boolean,
  )
  data class VideoSignals(val hasAds: Boolean, val keywords: List<String>)
  object ChannelWeb {
      fun parseAbout(html: String): ChannelAbout?          // null sin ytInitialData/aboutChannelViewModel
      fun parseWatch(html: String): VideoSignals?          // null sin ytInitialPlayerResponse
      fun parseCount(text: String): Long?                  // "4,831,604,528 views"→4831604528, "21.5M subscribers"→21500000, "1.2K"→1200, "559 videos"→559
      suspend fun about(channelUrl: String): ChannelAbout? // GET <canal>/about?hl=en&gl=US
      suspend fun videoSignals(videoId: String): VideoSignals?  // GET /watch?v=<id>&hl=en&gl=US
  }
  ```

Datos de `aboutChannelViewModel` (verificados): `subscriberCountText`, `viewCountText`, `videoCountText` (cadenas), `joinedDateText.content` ("Joined Jul 21, 2010"), `country`, `description`, `links[].channelExternalLinkViewModel.{title.content, link.content}`. El botón "Unirse" aparece como `"iconName":"SPONSORSHIP_STAR"` en el HTML. Para verificado, busca `CHECK_CIRCLE_FILLED` dentro de `pageHeaderViewModel.title`. Los anuncios se detectan con la clave `adPlacements` en `ytInitialPlayerResponse`; `yt_ad` no sirve. Las etiquetas salen de `videoDetails.keywords`. Para buscar las claves dentro del árbol, reutiliza el patrón `renderers()` de `YoutubeWeb`. El JSON se extrae desde `var ytInitialData = ` / `var ytInitialPlayerResponse = ` contando llaves y respetando las cadenas; no uses regex no codiciosa, porque se corta con `};` dentro de las cadenas.

- [ ] **Step 1: Escribir las pruebas que fallan**, con HTML mínimo armado en la prueba (`<script>var ytInitialData = {...};</script>`):
  - `parseCount_formats`: los cuatro casos de la interfaz, y `"No views"` → null.
  - `parseAbout_fields`: un `aboutChannelViewModel` con los valores de veritasium de arriba → `totalViews == 4831604528`, `subscribers == 21500000`, `joined == "jul 2010"`, `joinedYear == 2010`, `country == "United States"` y un enlace `"Elements of Truth - The Game" to "ve42.co/YTBio"`.
  - `parseAbout_joinButton`: el HTML contiene `"iconName":"SPONSORSHIP_STAR"` → `hasJoinButton`.
  - `parseAbout_garbage_isNull`: `"<html></html>"` → null.
  - `parseWatch_ads`: `ytInitialPlayerResponse` con `"adPlacements":[{}]` y `videoDetails.keywords ["a","b"]` → `hasAds` y las etiquetas `[a, b]`. Sin `adPlacements` → `hasAds == false`.
  - `extractJson_braceInString`: un valor de cadena que contiene `"};"` no corta el JSON.
- [ ] **Step 2: Correr** `./gradlew :app:testDebugUnitTest --tests "com.lumen.downloader.engine.ChannelWebTest"` → FAIL.
- [ ] **Step 3: Implementar `ChannelWeb`** con timeouts de 8 s (conexión) y 15 s (lectura), user-agent de Chrome de escritorio, `Accept-Language: en` y la cookie `SOCS=CAI`. Las funciones `suspend` corren en `Dispatchers.IO`, devuelven null si algo falla y dejan pasar `CancellationException`.
- [ ] **Step 4: Correr** → PASS.

---

### Task 3: Datos del canal y estado en el ViewModel

**Files:**
- Modify: `app/src/main/java/com/lumen/downloader/engine/Engine.kt`: en `flatRoot`, un parámetro `approximateDate: Boolean = false` que añade `--extractor-args youtubetab:approximate_date`, y en `channelPage`, un parámetro `withDates: Boolean = false` que lo pasa. Ojo: este archivo tiene cambios sin confirmar del usuario; solo hay que hacer ediciones puntuales.
- Create: `app/src/main/java/com/lumen/downloader/insights/ChannelAnalysis.kt`
- Modify: `app/src/main/java/com/lumen/downloader/ui/MainViewModel.kt`

**Interfaces:**
- Consumes: Task 1 y Task 2.
- Produces:
  ```kotlin
  data class ChannelAnalysis(
      val about: ChannelAbout?, val aboutFailed: Boolean,
      val videos: List<SearchResult>, val shorts: List<SearchResult>,
      val pace: Pace, val longOutliers: List<Outlier>, val shortOutliers: List<Outlier>,
      val buckets: List<DurationBucket>, val words: List<String>, val traits: TitleTraits?,
      val tags: List<String>, val monetization: MonetizationVerdict, val earnings: LongRange?,
      val viewsPerSub: Double?,
  )
  sealed interface InsightsState { data class Loading(val step: String) : InsightsState; data class Ready(val data: ChannelAnalysis) : InsightsState; data class Failed(val message: String) : InsightsState }
  // MainViewModel
  val insights: StateFlow<InsightsState?>
  fun openInsights()   // analiza el canal abierto (_channel.value.source.url); si ya está en caché, lo muestra
  fun closeInsights()
  ```

Orden en `openInsights`: en paralelo, `ChannelWeb.about` y `Engine.channelPage(url, VIDEOS, 1, 60, withDates = true)` / `(SHORTS, 1, 60)`. Después, `videoSignals` de hasta 3 videos largos: los 3 destacados principales, o si no hay, los 3 más vistos con más de 2 días. Con eso se cuentan los anuncios y se juntan las etiquetas (únicas, máx. 15). `Failed` solo si fallan tanto la lista de videos como la de Shorts; si falla `about`, `aboutFailed = true`. El texto de `Loading.step` es "Leyendo el canal…" y luego "Revisando anuncios…". La caché es un `Map<String, ChannelAnalysis>` en memoria, y `closeChannel()` también cierra el análisis.

- [ ] **Step 1: Implementar** los cambios de Engine, `ChannelAnalysis.kt` (con una función pura `build(about, videos, shorts, signals, nowSec): ChannelAnalysis` que usa Task 1) y el ViewModel.
- [ ] **Step 2: Prueba de `build`** en `ChannelInsightsTest`: con `about = null` y listas vacías no falla, `monetization.status == UNKNOWN` y `viewsPerSub == null`.
- [ ] **Step 3: Correr** `./gradlew :app:testDebugUnitTest` → PASS, y `./gradlew :app:compileDebugKotlin` → BUILD SUCCESSFUL.

---

### Task 4: Pantalla "Análisis del canal"

**Files:**
- Create: `app/src/main/java/com/lumen/downloader/ui/preview/ChannelInsightsScreen.kt`
- Modify: `app/src/main/java/com/lumen/downloader/ui/preview/YoutubeChannelScreen.kt` (botón en la barra superior), `app/src/main/java/com/lumen/downloader/ui/LumenRoot.kt` (mostrar la pantalla encima del canal cuando `vm.insights` no es null)

**Interfaces:**
- Consumes: `vm.insights`, `vm.openInsights()`, `vm.closeInsights()`, `vm.openPreview(r)`.

Botón: un `IconButton` con `Icons.Rounded.Insights` y la descripción "Analizar canal", al final de la fila superior de `YoutubeChannelScreen`. Pantalla: un `LazyColumn` con fondo `Lumen.Bg`, `BackHandler` y la barra "Análisis del canal". Las secciones, en este orden (una sección vacía no se muestra):
1. **Resumen:** cuadros con Suscriptores, Vistas totales, Videos, Creado (`joined`), País y Vistas por suscriptor. Usa `Fmt.subscribers`/`Fmt.views` cuando sirvan.
2. **Monetización:** chip con el veredicto (YES → "Probablemente monetizado", LIKELY_NOT → "Probablemente no monetizado", NO_SIGNALS → "Sin señales de monetización", UNKNOWN → "No se pudo saber"), las razones como lista, la línea "Requisito de 1,000 suscriptores: ✓/✗" y "Ganancias aproximadas: $150 – $1,200 al mes". Debajo, en gris: "Estimación: YouTube no publica estos datos."
3. **Ritmo:** "X videos por semana", "Duración típica", "Shorts vs. videos largos: mediana de vistas".
4. **Lo que mejor le funciona:** `ChannelVideoRow` (reutilizado) con el multiplicador "3.2×" en `Lumen.Violet`. Separa videos largos y Shorts.
5. **Para aprender:** la duración que mejor rinde, las palabras en chips, los rasgos de los títulos y las etiquetas en chips.

Mientras carga: un `CircularProgressIndicator` con `Loading.step`. Si falla: el mensaje y `GhostButton("Reintentar")`.

- [ ] **Step 1: Implementar** la pantalla y el botón.
- [ ] **Step 2: Compilar** `./gradlew :app:assembleDebug` → BUILD SUCCESSFUL.
- [ ] **Step 3: Probar en el emulador o el dispositivo**: abrir un canal grande (por ejemplo @veritasium), tocar Analizar y comprobar que salen las cinco secciones y que el veredicto es "Probablemente monetizado". Después, un canal solo de Shorts: no falla y el veredicto es "No se pudo saber", o "Probablemente monetizado" si tiene botón Unirse.
