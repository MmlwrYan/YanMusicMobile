package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FavoritesProtocolTest {
    @Test
    fun followListSeparatesSingersAndUsersLikeDesktop() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "lists": [
                  {
                    "singerid": 11,
                    "userid": "",
                    "iden_type": 1,
                    "nickname": "歌手甲",
                    "pic": "http://img.example/singer/{size}.jpg",
                    "source_desc": "歌手"
                  },
                  {
                    "singerid": 0,
                    "userid": 22,
                    "iden_type": 0,
                    "nickname": "用户乙",
                    "pic": "https://img.example/user.jpg"
                  },
                  {
                    "userid": "",
                    "nickname": "缺 ID"
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val result = FavoritesProtocol.parseFollow(root)
        assertEquals(1, result.singers.size)
        val singer = result.singers[0]
        assertEquals("11", singer.id)
        assertEquals("歌手甲", singer.name)
        assertTrue(singer.isSinger)
        assertEquals("https://img.example/singer/400.jpg", singer.coverUrl)
        assertEquals("歌手", singer.description)

        assertEquals(1, result.users.size)
        val user = result.users[0]
        assertEquals("22", user.id)
        assertEquals("用户乙", user.name)
        assertFalse(user.isSinger)
    }

    @Test
    fun favoriteAlbumsOnlyKeepSourceTwoFromUserPlaylists() {
        val root = JSONObject(
            """
            {"status":1,"data":{"info":[
              {
                "list_create_listid": 9001,
                "listid": 8001,
                "source": 2,
                "name": "收藏专辑",
                "list_create_username": "歌手甲",
                "pic": "http://img.example/album/{size}.jpg"
              },
              {
                "listid": 8002,
                "source": 1,
                "name": "普通歌单",
                "nickname": "我"
              }
            ]}}
            """.trimIndent(),
        )
        val page = FavoritesProtocol.parseUserPlaylists(root)
        assertEquals(2, page.rawCount)
        assertEquals(1, page.albums.size)
        val album = page.albums[0]
        assertEquals("9001", album.id)
        assertEquals("收藏专辑", album.name)
        assertEquals("歌手甲", album.creator)
        assertEquals("https://img.example/album/400.jpg", album.coverUrl)
    }

    @Test
    fun collectedVideosMapNestedRelationAndPagingSignal() {
        val root = JSONObject(
            """
            {"status":1,"data":{"info":[
              {
                "video_id": 501,
                "video_name": "收藏 MV",
                "provider": "歌手乙",
                "mkv_sd_hash": "MVHASH",
                "hdpic": "http://img.example/mv/{size}.jpg",
                "timelength": 180000,
                "relate_song": {"relate_songs": [{"album_audio_id": 7001, "author_name": "备用歌手"}]}
              },
              {
                "video_id": 0,
                "video_name": "缺 ID"
              }
            ]}}
            """.trimIndent(),
        )
        val page = FavoritesProtocol.parseUserVideos(root, pageSize = 1)
        assertEquals(1, page.videos.size)
        assertTrue(page.hasMore)
        val video = page.videos[0]
        assertEquals("501", video.id)
        assertEquals("收藏 MV", video.title)
        assertEquals("歌手乙", video.artist)
        assertEquals("mvhash", video.hash.lowercase())
        assertEquals("https://img.example/mv/400.jpg", video.coverUrl)
        assertEquals("7001", video.albumAudioId)
        assertFalse(FavoritesProtocol.parseUserVideos(root, pageSize = 30).hasMore)

        val fallbackArtist = FavoritesProtocol.parseUserVideos(
            JSONObject(
                """
                {"status":1,"data":{"info":[{
                  "video_id": 502,"video_name": "无 provider","mv_hash": "H2",
                  "relate_song":{"relate_songs":[{"album_audio_id": 9,"author_name":"关系歌手"}]}
                }]}}
                """.trimIndent(),
            ),
        )
        assertEquals("关系歌手", fallbackArtist.videos[0].artist)
        assertEquals("h2", fallbackArtist.videos[0].hash)
    }
}
