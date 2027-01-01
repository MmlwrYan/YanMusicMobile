package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SearchProtocolTest {
    @Test
    fun parsePlaylistsMapsSpecialFieldsAndSkipsInvalid() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "total": 480,
                "lists": [
                  {
                    "specialid": 123456,
                    "gid": "collection_3_1_2_0",
                    "specialname": "深夜电台",
                    "img": "http://img.example/cover/{size}.jpg",
                    "song_count": 42,
                    "nickname": "编辑小酷",
                    "play_count": 12345,
                    "intro": "安静的歌"
                  },
                  { "specialid": 0, "specialname": "无效 ID" },
                  { "specialid": 777, "specialname": "" }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = SearchProtocol.parsePlaylists(root)
        assertEquals(480, page.total)
        assertEquals(1, page.items.size)
        val item = page.items.first()
        assertEquals("collection_3_1_2_0", item.specialId)
        assertEquals("深夜电台", item.name)
        assertEquals("https://img.example/cover/400.jpg", item.coverUrl)
        assertEquals(42, item.songCount)
        assertEquals("编辑小酷", item.creator)
        assertEquals(12345L, item.playCount)
        assertEquals("", item.listId)
    }

    @Test
    fun parseAlbumsJoinsSingersAndFormatsDate() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "lists": [
                  {
                    "albumid": "88",
                    "albumname": "测试专辑",
                    "singers": [{ "name": "歌手A" }, { "name": "歌手B" }],
                    "img": "http://img.example/album/{size}.jpg",
                    "publish_time": "2024-05-01 00:00:00",
                    "songcount": 10
                  },
                  { "albumid": "0", "albumname": "无效" }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = SearchProtocol.parseAlbums(root)
        assertEquals(1, page.total)
        val album = page.items.single()
        assertEquals("88", album.id)
        assertEquals("歌手A、歌手B", album.artist)
        assertEquals("2024-05-01", album.publishDate)
        assertEquals(10, album.songCount)
        assertEquals("https://img.example/album/400.jpg", album.coverUrl)
    }

    @Test
    fun parseArtistsMapsAuthorFields() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "total": 3,
                "lists": [
                  {
                    "AuthorId": 900,
                    "AuthorName": "周杰伦",
                    "Avatar": "http://img.example/avatar/{size}.jpg",
                    "AudioCount": 300,
                    "AlbumCount": 15
                  },
                  { "AuthorId": 901, "AuthorName": "" }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = SearchProtocol.parseArtists(root)
        assertEquals(3, page.total)
        val artist = page.items.single()
        assertEquals("900", artist.id)
        assertEquals("周杰伦", artist.name)
        assertEquals(300, artist.songCount)
        assertEquals(15, artist.albumCount)
        assertEquals("https://img.example/avatar/400.jpg", artist.coverUrl)
    }

    @Test
    fun parseLyricsBuildsPlayableTrackWithSnippet() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "lists": [
                  {
                    "FileHash": "ABCDEF",
                    "SingerName": "周杰伦",
                    "SongName": "晴天",
                    "TimeLength": 269,
                    "320Hash": "HQHASH",
                    "SQHash": "SQHASH",
                    "Image": "http://img.example/lyric/{size}.jpg",
                    "AlbumID": "1001",
                    "Scid": "555",
                    "Lyric": "故事的小黄花"
                  },
                  { "FileHash": "", "SongName": "缺 hash" }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = SearchProtocol.parseLyrics(root)
        val item = page.items.single()
        assertEquals("故事的小黄花", item.snippet)
        val track = item.track
        assertEquals("kugou:abcdef", track.id)
        assertEquals("晴天", track.title)
        assertEquals("周杰伦", track.artist)
        assertEquals(269_000L, track.durationMs)
        assertEquals("hqhash", track.highHash)
        assertEquals("sqhash", track.losslessHash)
        assertEquals("1001", track.albumId)
        assertEquals("555", track.albumAudioId)
        assertEquals("https://img.example/lyric/400.jpg", track.coverUrl)
    }

    @Test
    fun publicPlaylistSongsParsesDesktopSongsArray() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "count": 148,
                "songs": [
                  {
                    "hash": "3C32980D7B1A8B6E795C12E2A175D986",
                    "name": "苏星婕 - 风吹过八千里",
                    "timelen": 228780,
                    "album_id": "48833684",
                    "mixsongid": 338164326,
                    "privilege": 10,
                    "cover": "http://imge.kugou.com/stdmusic/{size}/2025.jpg",
                    "singerinfo": [{ "name": "苏星婕" }],
                    "albuminfo": { "name": "风吹过八千里" }
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = UserPlaylistProtocol.parseSongs(root)
        assertEquals(148, page.total)
        val track = page.tracks.single()
        assertEquals("3c32980d7b1a8b6e795c12e2a175d986", track.hash)
        assertEquals("风吹过八千里", track.title)
        assertEquals("苏星婕", track.artist)
        assertEquals("风吹过八千里", track.album)
        assertEquals(228_780L, track.durationMs)
        assertEquals("48833684", track.albumId)
        assertEquals("338164326", track.albumAudioId)
        assertEquals("https://imge.kugou.com/stdmusic/400/2025.jpg", track.coverUrl)
        assertEquals(false, track.freeHint)
    }

    @Test
    fun parseMvsMapsPicDurationAndDate() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "total": 12,
                "lists": [
                  {
                    "MvID": "321",
                    "MvHash": "MVHASH1",
                    "MvName": "晴天 MV",
                    "SingerName": "周杰伦",
                    "Duration": 269,
                    "PublishDate": "2003-07-31 00:00:00",
                    "Pic": "abc.jpg"
                  },
                  { "MvHash": "", "MvName": "缺 hash" }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = SearchProtocol.parseMvs(root)
        assertEquals(12, page.total)
        val mv = page.items.single()
        assertEquals("321", mv.id)
        assertEquals("mvhash1", mv.hash)
        assertEquals("晴天 MV", mv.name)
        assertEquals(269_000L, mv.durationMs)
        assertEquals("2003-07-31", mv.publishDate)
        assertEquals("https://imge.kugou.com/mvhdpic/400/abc.jpg", mv.coverUrl)
    }

    @Test
    fun parseMvUrlPrefersDownUrlAndFallsBackToBackup() {
        val withDown = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "MVHASH": { "downurl": "http://cdn.example/a.mkv", "backupdownurl": ["http://b.example/b.mkv"] }
              }
            }
            """.trimIndent(),
        )
        assertEquals("http://cdn.example/a.mkv", SearchProtocol.parseMvUrl(withDown, "mvhash"))

        val backupOnly = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "mvhash": { "downurl": "", "backupdownurl": ["http://b.example/b.mkv"] }
              }
            }
            """.trimIndent(),
        )
        assertEquals("http://b.example/b.mkv", SearchProtocol.parseMvUrl(backupOnly, "MVHASH"))

        val failed = JSONObject("""{"status":0,"errcode":40003,"error":"Empty key"}""")
        assertNull(SearchProtocol.parseMvUrl(failed, "mvhash"))
    }

    @Test
    fun parseTopIpKeepsOnlyTypeOneEntriesWithGlobalId() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "list": [
                  {
                    "type": 1,
                    "specialname": "编辑精选一",
                    "pic": "http://img.example/ip/{size}.jpg",
                    "nickname": "酷狗编辑",
                    "playcount": 9999,
                    "song_count": 30,
                    "list_create_gid": "GID-1",
                    "extra": { "global_collection_id": "GID-1" }
                  },
                  { "type": 1, "specialname": "缺 global id", "extra": {} },
                  { "type": 2, "specialname": "类型不对", "extra": { "global_collection_id": "GID-2" } },
                  {
                    "type": 1,
                    "specialname": "只有 global_special_id",
                    "gid": "GID-3",
                    "extra": { "global_special_id": "GID-3" }
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val items = HomeProtocol.parseTopIp(root)
        assertEquals(2, items.size)
        val first = items[0]
        assertEquals("GID-1", first.specialId)
        assertEquals("编辑精选一", first.name)
        assertEquals("https://img.example/ip/400.jpg", first.coverUrl)
        assertEquals("酷狗编辑", first.creator)
        assertEquals(30, first.songCount)
        assertEquals(9999L, first.playCount)
        assertEquals("GID-3", items[1].specialId)
    }

    @Test
    fun userPlaylistEntriesSplitOwnedAndFavoritedAndSkipAlbums() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "info": [
                  {
                    "listid": 1001,
                    "name": "我的自建",
                    "list_create_userid": 2152672181,
                    "list_create_gid": "GID-OWN",
                    "pic": "http://img.example/p1/{size}.jpg",
                    "song_count": 5,
                    "source": 1,
                    "is_def": 1,
                    "type": 0
                  },
                  {
                    "listid": 1002,
                    "name": "收藏的歌单",
                    "list_create_userid": 999,
                    "list_create_gid": "GID-FAV",
                    "nickname": "某酷友",
                    "song_count": 20,
                    "source": 1,
                    "type": 1
                  },
                  { "listid": 1003, "name": "收藏专辑", "source": 2, "list_create_userid": 999 }
                ]
              }
            }
            """.trimIndent(),
        )
        val entries = UserPlaylistProtocol.parseEntries(root, 2152672181L)
        assertEquals(2, entries.size)
        val owned = entries[0]
        assertTrue(owned.isOwner)
        assertTrue(owned.isDefault)
        assertEquals("1001", owned.listId)
        assertEquals("GID-OWN", owned.gid)
        assertEquals("https://img.example/p1/400.jpg", owned.coverUrl)
        val favorited = entries[1]
        assertEquals(false, favorited.isOwner)
        assertEquals("某酷友", favorited.creator)
        assertEquals(20, favorited.songCount)
        val playlist = owned.toPublicPlaylist()
        assertEquals("1001", playlist.listId)
        assertEquals("1001", playlist.specialId)
    }

    @Test
    fun userPlaylistSongsParsesNestedFieldsAndDuration() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "total": 2,
                "info": [
                  {
                    "hash": "HASH1",
                    "filename": "周杰伦 - 晴天",
                    "timelen": 269000,
                    "album_id": "1001",
                    "mixsongid": "555",
                    "cover": "http://img.example/c/{size}.jpg"
                  },
                  {
                    "audio_info": {
                      "hash_128": "HASH2",
                      "singername": "歌手乙",
                      "songname": "歌名乙.mp3",
                      "duration": 200,
                      "img": "http://img.example/c2/{size}.jpg"
                    },
                    "album_name": "专辑乙"
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = UserPlaylistProtocol.parseSongs(root)
        assertEquals(2, page.total)
        assertEquals(2, page.tracks.size)
        val first = page.tracks[0]
        assertEquals("hash1", first.hash)
        assertEquals("晴天", first.title)
        assertEquals("周杰伦", first.artist)
        assertEquals(269_000L, first.durationMs)
        assertEquals("1001", first.albumId)
        assertEquals("555", first.albumAudioId)
        val second = page.tracks[1]
        assertEquals("hash2", second.hash)
        assertEquals("歌名乙", second.title)
        assertEquals("歌手乙", second.artist)
        assertEquals(200_000L, second.durationMs)
        assertEquals("专辑乙", second.album)
    }
}
