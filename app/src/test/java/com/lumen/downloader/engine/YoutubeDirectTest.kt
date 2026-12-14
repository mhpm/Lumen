package com.lumen.downloader.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class YoutubeDirectTest {

    private val now = 1_800_000_000L
    private val day = 86_400L

    // ---------------------------------------------------------------- Búsqueda

    @Test fun parseCountEs_formats() {
        assertEquals(237_425L, YoutubeDirect.parseCountEs("237.425 visualizaciones"))
        assertEquals(3_500L, YoutubeDirect.parseCountEs("3,5 K visualizaciones"))
        assertEquals(1_200_000L, YoutubeDirect.parseCountEs("1,2 M de visualizaciones"))
        assertEquals(0L, YoutubeDirect.parseCountEs("Sin visualizaciones"))
        assertNull(YoutubeDirect.parseCountEs(""))
        assertEquals(16_000_000_000L, YoutubeDirect.parseCountEs("16 mil M de visualizaciones"))
    }

    @Test fun parseAgoEs_units() {
        assertEquals(now - 8 * 30 * day, YoutubeDirect.parseAgoEs("hace 8 meses", now))
        assertEquals(now - day, YoutubeDirect.parseAgoEs("hace 1 día", now))
        assertEquals(now - 3 * 7 * day, YoutubeDirect.parseAgoEs("hace 3 semanas", now))
        assertEquals(now - 2 * 3600, YoutubeDirect.parseAgoEs("Transmitido hace 2 horas", now))
        assertEquals(now - 2 * 365 * day, YoutubeDirect.parseAgoEs("hace 2 años", now))
        assertNull(YoutubeDirect.parseAgoEs("ayer raro", now))
    }

    @Test fun parseClock() {
        assertEquals(3770L, YoutubeDirect.parseClock("1:02:50"))
        assertEquals(754L, YoutubeDirect.parseClock("12:34"))
        assertEquals(0L, YoutubeDirect.parseClock(""))
    }

    @Test fun sapisidHash_knownValue() {
        val sha = MessageDigest.getInstance("SHA-1").digest("1700000000 abc https://www.youtube.com".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals("SAPISIDHASH 1700000000_$sha", YoutubeDirect.sapisidHash("abc", "https://www.youtube.com", 1_700_000_000))
    }

    private fun video(id: String, length: String?, views: String = "237.425 visualizaciones") = """
        {"videoRenderer":{"videoId":"$id","title":{"runs":[{"text":"¿QUÉ TE IMPIDE"},{"text":" AVANZAR?"}]},
         ${if (length != null) "\"lengthText\":{\"simpleText\":\"$length\"}," else ""}
         "viewCountText":{"simpleText":"$views"},"publishedTimeText":{"simpleText":"hace 8 meses"},
         "ownerText":{"runs":[{"text":"Buenas Nuevas T.V","navigationEndpoint":{"browseEndpoint":{"browseId":"UCabc"}}}]},
         "channelThumbnailSupportedRenderers":{"channelThumbnailWithLinkRenderer":{"thumbnail":{"thumbnails":[
            {"url":"https://yt3.ggpht.com/a=s68","width":68},{"url":"//yt3.ggpht.com/a=s88","width":88}]}}}}}
    """.trimIndent()

    private fun short(id: String, title: String, views: String) = """
        {"shortsLockupViewModel":{"onTap":{"innertubeCommand":{"reelWatchEndpoint":{"videoId":"$id"}}},
         "overlayMetadata":{"primaryText":{"content":"$title"},"secondRow":{"metadataParts":[{"text":{"content":"$views"}}]}}}}
    """.trimIndent()

    @Test fun parseSearch_videoRenderer() {
        val root = JSONObject("""{"contents":{"list":[${video("t6iFHAttOTQ", "1:02:50")},${video("LIVEliveLIV", null)}]}}""")
        val results = YoutubeDirect.parseSearch(root, shorts = false, nowSec = now)
        assertEquals(1, results.size)
        val r = results[0]
        assertEquals("t6iFHAttOTQ", r.id)
        assertEquals("https://www.youtube.com/watch?v=t6iFHAttOTQ", r.url)
        assertEquals("¿QUÉ TE IMPIDE AVANZAR?", r.title)
        assertEquals("Buenas Nuevas T.V", r.channel)
        assertEquals(3770L, r.durationSec)
        assertEquals(237_425L, r.views)
        assertEquals(now - 8 * 30 * day, r.publishedAt)
        assertEquals("https://www.youtube.com/channel/UCabc", r.channelUrl)
        assertEquals("https://yt3.ggpht.com/a=s88", r.channelAvatar)
        assertEquals("https://i.ytimg.com/vi/t6iFHAttOTQ/hqdefault.jpg", r.thumbnail)
        assertTrue(!r.isShort)
    }

    // ---------------------------------------------------------------- Reproductor

    private val originalEn = "ChEKBWFjb250EghvcmlnaW5hbAoKCgRsYW5nEgJlbg"
    private val dubbedAr = "Cg8KBWFjb250EgZkdWJiZWQKCgoEbGFuZxICYXI"

    private fun player(status: String = "OK", live: Boolean = false, formats: String = defaultFormats, captions: String = "[]") = JSONObject("""
        {"playabilityStatus":{"status":"$status"},
         "videoDetails":{"videoId":"AF8d72mA41M","title":"LEDs","lengthSeconds":"2024","author":"Veritasium",
           "channelId":"UCHnyfMqiRRG1u-2MsSQLbXA","viewCount":"123","shortDescription":"desc","isLiveContent":$live},
         "captions":{"playerCaptionsTracklistRenderer":{"captionTracks":$captions}},
         "streamingData":{"adaptiveFormats":$formats}}
    """.trimIndent())

    private val defaultFormats = """[
        {"itag":136,"url":"https://v/136","mimeType":"video/mp4; codecs=\"avc1.4D401F\"","bitrate":2308490,"averageBitrate":486843,
         "width":1280,"height":720,"fps":24,"contentLength":"123180411"},
        {"itag":251,"url":"https://a/en","mimeType":"audio/webm; codecs=\"opus\"","bitrate":140000,"averageBitrate":130000,
         "contentLength":"30000000","audioTrack":{"id":"en.4","audioIsDefault":true},"xtags":"$originalEn"},
        {"itag":251,"url":"https://a/ar","mimeType":"audio/webm; codecs=\"opus\"","bitrate":140000,"averageBitrate":125000,
         "contentLength":"29000000","audioTrack":{"id":"ar.3","audioIsDefault":false},"xtags":"$dubbedAr"},
        {"itag":140,"url":"https://a/drc","mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":130000,"isDrc":true,"contentLength":"1"},
        {"itag":401,"signatureCipher":"s=abc","mimeType":"video/mp4; codecs=\"av01.0.12M.08\"","height":2160}
    ]"""

    @Test fun toYtDlp_formats() {
        val json = YoutubeDirect.toYtDlpJson(player())!!
        assertEquals("AF8d72mA41M", json.getString("id"))
        assertEquals("LEDs", json.getString("title"))
        assertEquals(2024.0, json.getDouble("duration"), 0.0)
        assertEquals("Veritasium", json.getString("uploader"))
        assertEquals("UCHnyfMqiRRG1u-2MsSQLbXA", json.getString("channel_id"))
        assertEquals("https://www.youtube.com/watch?v=AF8d72mA41M", json.getString("webpage_url"))
        assertEquals("en", json.getString("language"))
        val formats = json.getJSONArray("formats")
        assertEquals(3, formats.length()) // sin DRC ni cifrados
        val video = formats.getJSONObject(0)
        assertEquals("136", video.getString("format_id"))
        assertEquals("avc1.4D401F", video.getString("vcodec"))
        assertEquals("none", video.getString("acodec"))
        assertEquals("mp4", video.getString("ext"))
        assertEquals(720, video.getInt("height"))
        assertEquals(123180411L, video.getLong("filesize"))
        assertEquals("https", video.getString("protocol"))
        val en = formats.getJSONObject(1)
        assertEquals("251-en.4", en.getString("format_id"))
        assertEquals("opus", en.getString("acodec"))
        assertEquals("none", en.getString("vcodec"))
        assertEquals("webm", en.getString("ext"))
        assertEquals("en", en.getString("language"))
        assertEquals(10, en.getInt("language_preference"))
        assertEquals("original", en.getString("format_note"))
        assertEquals(130.0, en.getDouble("abr"), 0.01)
        val ar = formats.getJSONObject(2)
        assertEquals(-1, ar.getInt("language_preference"))
        assertEquals("dubbed", ar.getString("format_note"))

        // Lo lee el mismo código que lee yt-dlp
        val info = Engine.parseInfo("https://www.youtube.com/watch?v=AF8d72mA41M", json)
        assertEquals(listOf(720), info.videoOptions.map { it.height })
        assertEquals("https://v/136", info.stream!!.videoUrl)
        assertEquals("https://a/en", info.stream!!.audioUrl)
        assertEquals(YoutubeDirect.VISION_UA, info.stream!!.headers["User-Agent"])
        assertNull(info.audioLanguage)
    }

    @Test fun toYtDlp_loginRequired_isNull() {
        assertNull(YoutubeDirect.toYtDlpJson(player(status = "LOGIN_REQUIRED")))
        assertNull(YoutubeDirect.toYtDlpJson(JSONObject("""{"playabilityStatus":{"status":"OK"}}""")))
    }

    @Test fun toYtDlp_missingVideoOrAudio_isNull() {
        val audioOnly = """[{"itag":251,"url":"https://a/en","mimeType":"audio/webm; codecs=\"opus\"","contentLength":"1"}]"""
        assertNull(YoutubeDirect.toYtDlpJson(player(formats = audioOnly)))
        val videoOnly = """[{"itag":136,"url":"https://v/136","mimeType":"video/mp4; codecs=\"avc1\"","height":720,"contentLength":"1"}]"""
        assertNull(YoutubeDirect.toYtDlpJson(player(formats = videoOnly)))
    }

    @Test fun refreshVisitor_onlyForBotCheck() {
        fun status(s: String, reason: String) = JSONObject("""{"playabilityStatus":{"status":"$s","reason":"$reason"}}""")
        assertTrue(YoutubeDirect.isBotCheck(status("LOGIN_REQUIRED", "Inicia sesión para confirmar que no eres un bot")))
        assertTrue(YoutubeDirect.isBotCheck(status("LOGIN_REQUIRED", "Sign in to confirm you’re not a bot")))
        assertTrue(!YoutubeDirect.isBotCheck(status("LOGIN_REQUIRED", "Inicia sesión para confirmar tu edad")))
        assertTrue(!YoutubeDirect.isBotCheck(status("OK", "")))
    }

    @Test fun toYtDlp_liveOnlyHls_isNull() {
        val live = """[{"itag":136,"url":"https://v/live","mimeType":"video/mp4; codecs=\"avc1\"","height":720}]"""
        assertNull(YoutubeDirect.toYtDlpJson(player(live = true, formats = live)))
    }

    @Test fun toYtDlp_captions() {
        val caps = """[{"baseUrl":"https://t/en?x=1","languageCode":"en","kind":"asr"},{"baseUrl":"https://t/es?x=1","languageCode":"es"}]"""
        val json = YoutubeDirect.toYtDlpJson(player(captions = caps))!!
        assertEquals("https://t/en?x=1&fmt=vtt", json.getJSONObject("automatic_captions").getJSONArray("en-orig").getJSONObject(0).getString("url"))
        assertEquals("vtt", json.getJSONObject("subtitles").getJSONArray("es").getJSONObject(0).getString("ext"))
        val info = Engine.parseInfo("https://www.youtube.com/watch?v=AF8d72mA41M", json)
        assertEquals(setOf("es", "en"), info.subtitles.map { it.lang }.toSet())
    }

    @Test fun toYtDlp_autoGeneratedMusic_hasTrack() {
        val p = player()
        p.getJSONObject("videoDetails").put(
            "shortDescription",
            "Provided to YouTube by Universal Music Group\n\nNever Gonna Give You Up · Rick Astley · Otro\n\nWhenever You Need Somebody\n\n℗ 1987",
        )
        val json = YoutubeDirect.toYtDlpJson(p)!!
        assertEquals("Never Gonna Give You Up", json.getString("track"))
        assertEquals("Rick Astley", json.getString("artist"))
        val info = Engine.parseInfo("https://www.youtube.com/watch?v=dQw4w9WgXcQ", json)
        assertTrue(info.isMusic)
        assertEquals("Rick Astley", info.artist)
        // Un video normal no es música
        assertTrue(!Engine.parseInfo("https://www.youtube.com/watch?v=AF8d72mA41M", YoutubeDirect.toYtDlpJson(player())!!).isMusic)
    }

    @Test fun videoId_fromLinks() {
        assertEquals("dQw4w9WgXcQ", YoutubeDirect.videoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=10"))
        assertEquals("dQw4w9WgXcQ", YoutubeDirect.videoId("https://m.youtube.com/watch?feature=x&v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YoutubeDirect.videoId("https://youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals("5zq-ciiyQc4", YoutubeDirect.videoId("https://www.youtube.com/shorts/5zq-ciiyQc4"))
        assertEquals("dQw4w9WgXcQ", YoutubeDirect.videoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVM"))
        assertNull(YoutubeDirect.videoId("https://www.youtube.com/playlist?list=PL123"))
        assertNull(YoutubeDirect.videoId("https://www.tiktok.com/@a/video/123"))
        assertNull(YoutubeDirect.videoId("https://www.youtube.com/@veritasium"))
    }

    @Test fun parseSearch_shorts() {
        val root = JSONObject(
            """{"a":[${short("5zq-ciiyQc4", "No permitas", "106 K visualizaciones · hace 2 meses")},
                ${short("OS8SlVzbTxs", "Suelta", "3,5 K visualizaciones")},
                ${video("shortVid050", "0:50")},${video("longVid0600", "10:00")}]}"""
        )
        val results = YoutubeDirect.parseSearch(root, shorts = true, nowSec = now)
        assertEquals(listOf("5zq-ciiyQc4", "OS8SlVzbTxs", "shortVid050"), results.map { it.id })
        assertTrue(results.all { it.isShort })
        assertEquals(106_000L, results[0].views)
        assertEquals("https://www.youtube.com/shorts/5zq-ciiyQc4", results[0].url)
        assertEquals("No permitas", results[0].title)
    }
}
