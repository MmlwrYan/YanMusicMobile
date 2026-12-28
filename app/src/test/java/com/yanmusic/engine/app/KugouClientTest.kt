package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KugouClientTest {
    @Test
    fun md5MatchesKnownVector() {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", KugouClient.md5Hex("abc"))
    }

    @Test
    fun artistAndTitleParsingHandlesSearchAndChartShapes() {
        assertEquals(
            "周杰伦" to "晴天",
            KugouClient.splitArtistTitle("周杰伦 - 晴天", "周杰伦"),
        )
        assertEquals(
            "张太保" to "借漫天的雪",
            KugouClient.splitArtistTitle("张太保 - 借漫天的雪", ""),
        )
        assertEquals("未知" to "只有标题", KugouClient.splitArtistTitle("只有标题", "未知"))
    }

    @Test
    fun coverUrlsUpgradeToHttpsAndResolveSizeToken() {
        assertEquals(
            "https://imge.kugou.com/stdmusic/400/20230920/a.jpg",
            KugouClient.cleanCoverUrl("http://imge.kugou.com/stdmusic/{size}/20230920/a.jpg"),
        )
        assertEquals("", KugouClient.cleanCoverUrl(""))
    }

    @Test
    fun lrcParserSupportsCentisecondsMillisecondsAndMultipleTags() {
        val lines = KugouClient.parseLrc(
            """
            [ti:测试]
            [00:06.18]第一句
            [00:06.18][00:08.5]重复句
            [01:02.345]最后一句
            [01:03.00]
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                LyricLine(6_180L, "第一句"),
                LyricLine(6_180L, "重复句"),
                LyricLine(8_500L, "重复句"),
                LyricLine(62_345L, "最后一句"),
            ),
            lines,
        )
    }

    @Test
    fun activeLyricIndexUsesLatestLineAtOrBeforePosition() {
        val lines = listOf(
            LyricLine(1_000L, "一"),
            LyricLine(2_000L, "二"),
            LyricLine(5_000L, "三"),
        )
        assertEquals(-1, KugouClient.activeLyricIndex(lines, 500L))
        assertEquals(0, KugouClient.activeLyricIndex(lines, 1_000L))
        assertEquals(1, KugouClient.activeLyricIndex(lines, 4_999L))
        assertEquals(2, KugouClient.activeLyricIndex(lines, 99_000L))
        assertEquals(-1, KugouClient.activeLyricIndex(emptyList(), 1_000L))
    }

    @Test
    fun trackPersistenceDoesNotStorePlaybackUrls() {
        val track = Track(
            id = "kugou:abc",
            title = "晴天",
            artist = "周杰伦",
            album = "叶惠美",
            durationMs = 269_000L,
            hash = "abc",
            highHash = "def",
            losslessHash = "ghi",
            coverUrl = "https://imge.kugou.com/a.jpg",
            freeHint = true,
            albumId = "966846",
            albumAudioId = "20505418",
        )
        val encoded = LibraryStore.encodeTrack(track)
        val decoded = LibraryStore.decodeTrack(encoded)!!
        assertEquals(track, decoded)
        assertFalse(encoded.has("url"))
        assertFalse(encoded.has("streamUrl"))
        assertFalse(encoded.has("playbackUrl"))
        assertNull(encoded.optJSONObject("lease"))
    }

    @Test
    fun malformedStoredTrackIsRejected() {
        assertTrue(LibraryStore.decodeTrack(JSONObject().put("title", "没有 id")) == null)
        assertNull(LibraryStore.decodeTrack(JSONObject().put("id", "kugou:1")))
    }
}
