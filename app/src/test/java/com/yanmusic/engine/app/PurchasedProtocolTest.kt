package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PurchasedProtocolTest {
    @Test
    fun songsReadDataGoodsWithAudioInfoAndSkipIncompleteRows() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "error_code": 0,
              "data": {
                "total": 3,
                "goods": [
                  {
                    "album_audio_id": 111,
                    "songname": "已购歌曲",
                    "author_name": "歌手A",
                    "album_id": 22,
                    "album_cover": "http://img.example/cover/{size}.jpg",
                    "audio_info": {
                      "hash_high": "AAA111",
                      "hash_flac": "FLAC111",
                      "hash_320": "HQ111",
                      "duration": 245000,
                      "album_name": "专辑A",
                      "album_id": 222
                    }
                  },
                  {
                    "songname": "没有 hash 的非法条目",
                    "audio_info": { "duration": 1000 }
                  },
                  {
                    "album_audio_id": 333,
                    "songname": "标准音质歌曲",
                    "author_name": "",
                    "audio_info": {
                      "hash_128": "STD333",
                      "hash_320": "HQ333",
                      "duration": 180000
                    }
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = PurchasedProtocol.parseSongs(root)
        assertEquals(3, page.total)
        assertEquals(2, page.songs.size)

        val first = page.songs[0]
        assertEquals("kugou:aaa111", first.id)
        assertEquals("已购歌曲", first.title)
        assertEquals("歌手A", first.artist)
        assertEquals("专辑A", first.album)
        assertEquals(245_000L, first.durationMs)
        assertEquals("aaa111", first.hash)
        assertEquals("hq111", first.highHash)
        assertEquals("flac111", first.losslessHash)
        assertEquals("https://img.example/cover/400.jpg", first.coverUrl)
        assertEquals("111", first.albumAudioId)
        assertEquals("222", first.albumId)

        val second = page.songs[1]
        // 桌面优先取最高可用 hash（hash_320 先于 hash_128），再回退到 item.hash。
        assertEquals("kugou:hq333", second.id)
        assertEquals("未知歌手", second.artist)
        assertEquals("hq333", second.hash)
        assertEquals("hq333", second.highHash)
        assertEquals(180_000L, second.durationMs)
    }

    @Test
    fun albumsReadDataGoodsAndReplaceCoverSize() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "total": 2,
                "goods": [
                  {
                    "album_id": 9001,
                    "album_name": "重要专辑",
                    "singer_name": "歌手B",
                    "cover": "http://img.example/album/{size}.jpg"
                  },
                  {
                    "album_name": "缺专辑 ID"
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = PurchasedProtocol.parseAlbums(root)
        assertEquals(2, page.total)
        assertEquals(1, page.albums.size)
        val album = page.albums[0]
        assertEquals("9001", album.id)
        assertEquals("重要专辑", album.name)
        assertEquals("歌手B", album.artist)
        assertEquals("https://img.example/album/400.jpg", album.coverUrl)
    }

    @Test
    fun rootLevelListIsAcceptedAndMissingTotalStaysZero() {
        val songsRoot = JSONObject()
            .put(
                "goods",
                JSONArray().put(
                    JSONObject()
                        .put("songname", "根级歌曲")
                        .put("hash", "CANON")
                        .put("audio_info", JSONObject().put("duration", 5000)),
                ),
            )
        val songs = PurchasedProtocol.parseSongs(songsRoot)
        assertEquals(1, songs.songs.size)
        assertEquals(0, songs.total)
        assertEquals("canon", songs.songs[0].hash)
        assertTrue(songs.songs[0].hash.isNotBlank())

        val albums = PurchasedProtocol.parseAlbums(JSONObject())
        assertTrue(albums.albums.isEmpty())
        assertEquals(0, albums.total)
    }
}
