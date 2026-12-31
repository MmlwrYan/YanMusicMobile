package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtistProtocolTest {
    @Test
    fun detailMapsProfileIntroCountsAndFollowFlag() {
        val root = JSONObject(
            """
            {"status":1,"data":{
              "AuthorId": 123,
              "AuthorName": "歌手甲",
              "sizable_avatar": "http://img.example/avatar/{size}.jpg",
              "long_intro": [{"content":"第一段"},{"content":"第二段"}],
              "AudioCount": 12,
              "AlbumCount": 3,
              "VideoCount": 4,
              "FansNum": 1000,
              "is_followed": 1
            }}
            """.trimIndent(),
        )
        val profile = ArtistProtocol.parseDetail(root)!!
        assertEquals("123", profile.id)
        assertEquals("歌手甲", profile.name)
        assertEquals("https://img.example/avatar/400.jpg", profile.coverUrl)
        assertEquals("第一段\n\n第二段", profile.intro)
        assertEquals(12, profile.songCount)
        assertEquals(3, profile.albumCount)
        assertEquals(4, profile.mvCount)
        assertEquals(1000, profile.fansCount)
        assertTrue(profile.isFollowed)

        val fallback = ArtistProtocol.parseDetail(
            JSONObject(
                """
                {"data":{"info":[{"author_id":"456","author_name":"歌手乙","intro":"简介","follow":false}]}}
                """.trimIndent(),
            ),
        )!!
        assertEquals("456", fallback.id)
        assertEquals("简介", fallback.intro)
        assertFalse(fallback.isFollowed)
        assertNull(ArtistProtocol.parseDetail(JSONObject("{}")))
        assertNull(ArtistProtocol.parseDetail(JSONObject("""{"data":{"author_id":0,"author_name":"无 ID"}}""")))
    }

    @Test
    fun songsMapFlatArtistRowsAndSkipMissingHash() {
        val root = JSONObject(
            """
            {"status":1,"data":{"info":[
              {
                "hash": "ART1",
                "hash_320": "ARTHQ",
                "hash_flac": "ARTFLAC",
                "audio_name": "歌手歌曲",
                "author_name": "歌手甲",
                "album_name": "专辑A",
                "album_id": 77,
                "mixsongid": 888,
                "timelength": 215000,
                "trans_param": {"union_cover": "http://img.example/song/{size}.jpg"}
              },
              {
                "audio_name": "缺 hash",
                "author_name": "歌手甲"
              },
              {
                "hash": "ART2",
                "audio_name": "第二首",
                "author_name": "歌手甲",
                "audio_info": {"hash": "AUDIOHASH", "duration": 100000}
              }
            ]}}
            """.trimIndent(),
        )
        val page = ArtistProtocol.parseSongs(root, pageSize = 2)
        assertEquals(2, page.tracks.size)
        assertTrue(page.hasMore)
        val first = page.tracks[0]
        assertEquals("kugou:art1", first.id)
        assertEquals("歌手歌曲", first.title)
        assertEquals("歌手甲", first.artist)
        assertEquals("专辑A", first.album)
        assertEquals(215_000L, first.durationMs)
        assertEquals("art1", first.hash)
        assertEquals("arthq", first.highHash)
        assertEquals("artflac", first.losslessHash)
        assertEquals("https://img.example/song/400.jpg", first.coverUrl)
        assertEquals("77", first.albumId)
        assertEquals("888", first.albumAudioId)

        val second = page.tracks[1]
        assertEquals("kugou:art2", second.id)
        assertEquals("第二首", second.title)
        assertEquals(100_000L, second.durationMs)
        assertFalse(ArtistProtocol.parseSongs(root, pageSize = 30).hasMore)
        assertTrue(ArtistProtocol.parseSongs(JSONObject("{}")).tracks.isEmpty())
    }
}
