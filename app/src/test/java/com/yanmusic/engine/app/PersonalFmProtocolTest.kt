package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PersonalFmProtocolTest {
    @Test
    fun parsesPersonalFmSongListFromUpstreamShapes() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "error_code": 0,
              "data": {
                "song_list": [
                  {
                    "songname": "FM 推荐",
                    "author_name": "歌手甲",
                    "hash": "FMHASH1",
                    "album_audio_id": 123,
                    "time_length": "0",
                    "audio_info": { "duration": 210000, "hash_320": "FMHQ" },
                    "album_info": { "album_name": "FM 专辑", "cover": "http://img.example/fm/{size}.jpg", "album_id": 77 }
                  },
                  {
                    "songname": "没有 hash",
                    "audio_info": { "duration": 1000 }
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val tracks = PersonalFmProtocol.parse(root)
        assertEquals(1, tracks.size)
        val track = tracks[0]
        assertEquals("kugou:fmhash1", track.id)
        assertEquals("FM 推荐", track.title)
        assertEquals("歌手甲", track.artist)
        assertEquals("FM 专辑", track.album)
        assertEquals(210_000L, track.durationMs)
        assertEquals("fmhq", track.highHash)
        assertEquals("https://img.example/fm/400.jpg", track.coverUrl)
        assertEquals("123", track.albumAudioId)

        val nested = PersonalFmProtocol.parse(
            JSONObject(
                """
                {"status":1,"data":{"info":[
                  {"songname":"嵌套推荐","singername":"歌手乙","hash":"FMHASH2","time_length":200}
                ]}}
                """.trimIndent(),
            ),
        )
        assertEquals(1, nested.size)
        assertEquals("嵌套推荐", nested[0].title)
        assertEquals(200_000L, nested[0].durationMs)
        assertTrue(PersonalFmProtocol.parse(JSONObject("{}")).isEmpty())
    }

    @Test
    fun appendedBatchNeverDuplicatesQueueTracks() {
        val a = Track(id = "kugou:a", title = "A", artist = "甲", hash = "a")
        val b = Track(id = "kugou:b", title = "B", artist = "乙", hash = "b")
        val c = Track(id = "kugou:c", title = "C", artist = "丙", hash = "c")
        val fresh = PersonalFmQueue.fresh(listOf(a, b, c, b), listOf(a))
        assertEquals(listOf("kugou:b", "kugou:c"), fresh.map { it.id })
        assertTrue(PersonalFmQueue.fresh(emptyList(), listOf(a)).isEmpty())
    }

    @Test
    fun modeAndPoolLabelsMatchDesktopPresentation() {
        assertEquals("红心 Radio", PersonalFmController.modeTitle("normal"))
        assertEquals("小众 Radio", PersonalFmController.modeTitle("small"))
        assertEquals("速览 Radio", PersonalFmController.modeTitle("peak"))
        assertEquals("红心", PersonalFmController.modeShortLabel("normal"))
        assertEquals("小众", PersonalFmController.modeShortLabel("small"))
        assertEquals("速览", PersonalFmController.modeShortLabel("peak"))
        assertEquals("根据口味", PersonalFmController.poolLabel(0))
        assertEquals("根据风格", PersonalFmController.poolLabel(1))
        assertEquals("探索", PersonalFmController.poolLabel(2))
    }
}
