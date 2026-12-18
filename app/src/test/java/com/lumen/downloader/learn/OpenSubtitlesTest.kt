package com.lumen.downloader.learn

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenSubtitlesTest {

    @Test
    fun splitsEpisodeFromQuery() {
        assertEquals(SubtitleQuery("The Office", 2, 1), OpenSubtitles.parseQuery("The Office S02E01"))
        assertEquals(SubtitleQuery("Friends", 3, 12), OpenSubtitles.parseQuery("Friends 3x12"))
        assertEquals(SubtitleQuery("Inception", null, null), OpenSubtitles.parseQuery("  Inception "))
    }

    @Test
    fun parsesSearchResults() {
        val json = JSONObject(
            """
            {"total_count":2,"data":[
              {"id":"1","type":"subtitle","attributes":{"language":"en","download_count":5400,"hearing_impaired":true,
                "release":"Little.House.S01E01.WEB","files":[{"file_id":111,"file_name":"lh.srt"}],
                "feature_details":{"feature_type":"Episode","year":2026,"title":"Pilot","parent_title":"Little House on the Prairie",
                  "season_number":1,"episode_number":1}}},
              {"id":"2","type":"subtitle","attributes":{"language":"en","download_count":10,"release":"",
                "files":[{"file_id":222,"file_name":"movie.srt"}],
                "feature_details":{"feature_type":"Movie","year":null,"title":"Inception","season_number":null}}},
              {"id":"3","type":"subtitle","attributes":{"files":[]}}
            ]}
            """.trimIndent()
        )
        val results = OpenSubtitles.parseResults(json)
        assertEquals(2, results.size)
        assertEquals(SubtitleResult(111, "Little.House.S01E01.WEB", "Little House on the Prairie", 2026, 1, 1, 5400, true), results[0])
        assertEquals("movie.srt", results[1].release)
        assertEquals("Inception", results[1].title)
        assertNull(results[1].year)
        assertNull(results[1].season)
    }
}
