package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlbumSongsProtocolTest {
    @Test
    fun mapsAlbumSongsFromNestedPayloadLikeDesktop() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "info": [
                  {
                    "base": {
                      "audio_name": "专辑第一首",
                      "author_name": "歌手甲",
                      "album_audio_id": 9001,
                      "audio_id": 8001,
                      "album_id": 7001
                    },
                    "audio_info": {
                      "hash": "AAA111",
                      "hash_320": "HQ111",
                      "hash_flac": "FLAC111",
                      "duration": 215000,
                      "img": "http://img.example/a/{size}.jpg"
                    },
                    "album_info": {
                      "album_name": "专辑名",
                      "album_id": 7001,
                      "cover": "http://img.example/b.jpg"
                    }
                  },
                  {
                    "base": { "audio_name": "缺 hash 的条目" },
                    "audio_info": { "duration": 1000 }
                  },
                  {
                    "songname": "扁平字段歌曲",
                    "author_name": "歌手乙",
                    "hash": "BBB222",
                    "timelength": 180000,
                    "album_name": "扁平专辑",
                    "trans_param": { "union_cover": "http://img.example/c/{size}.jpg" }
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = AlbumSongsProtocol.parse(root, pageSize = 2)
        assertEquals(2, page.tracks.size)
        assertTrue(page.hasMore)

        val first = page.tracks[0]
        assertEquals("kugou:aaa111", first.id)
        assertEquals("专辑第一首", first.title)
        assertEquals("歌手甲", first.artist)
        assertEquals("专辑名", first.album)
        assertEquals(215_000L, first.durationMs)
        assertEquals("aaa111", first.hash)
        assertEquals("hq111", first.highHash)
        assertEquals("flac111", first.losslessHash)
        assertEquals("https://img.example/a/400.jpg", first.coverUrl)
        assertEquals("7001", first.albumId)
        assertEquals("9001", first.albumAudioId)

        val second = page.tracks[1]
        assertEquals("kugou:bbb222", second.id)
        assertEquals("扁平字段歌曲", second.title)
        assertEquals("歌手乙", second.artist)
        assertEquals("扁平专辑", second.album)
        assertEquals(180_000L, second.durationMs)
        assertEquals("https://img.example/c/400.jpg", second.coverUrl)
        assertFalse(AlbumSongsProtocol.parse(root, pageSize = 3).hasMore)
    }

    @Test
    fun extractsFromDataSongListAndReturnsEmptyForUnknownShape() {
        val root = JSONObject(
            """
            {"status":1,"data":{"song_list":[
              {"base":{"audio_name":"列表歌曲","author_name":"甲"},"audio_info":{"hash":"CCC333","duration":1000}}
            ]}}
            """.trimIndent(),
        )
        val page = AlbumSongsProtocol.parse(root)
        assertEquals(1, page.tracks.size)
        assertEquals("列表歌曲", page.tracks[0].title)
        assertEquals("kugou:ccc333", page.tracks[0].id)

        val empty = AlbumSongsProtocol.parse(JSONObject("""{"status":1,"data":{}}"""))
        assertTrue(empty.tracks.isEmpty())
        assertFalse(empty.hasMore)
    }
}
