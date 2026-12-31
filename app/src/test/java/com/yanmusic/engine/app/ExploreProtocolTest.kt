package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExploreProtocolTest {
    @Test
    fun tracksMapNestedAndFlatFieldsAndSkipMissingHash() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "info": [
                  {
                    "songname": "嵌套新歌",
                    "author_name": "歌手甲",
                    "time_length": "0",
                    "audio_info": {
                      "hash": "HASH1",
                      "hash_320": "HQ1",
                      "hash_flac": "FLAC1",
                      "duration": 245000
                    },
                    "album_info": {
                      "album_name": "专辑一",
                      "sizable_cover": "http://img.example/cover/{size}.jpg",
                      "id": 100
                    },
                    "album_audio_id": 200,
                    "album_id": 100
                  },
                  {
                    "audio_info": { "duration": 1000 },
                    "songname": "缺 hash"
                  },
                  {
                    "songname": "秒数时长歌曲",
                    "singername": "歌手乙",
                    "hash": "HASH2",
                    "time_length": 180,
                    "album_name": "专辑二"
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val tracks = ExploreProtocol.parseTracks(root)
        assertEquals(2, tracks.size)
        val first = tracks[0]
        assertEquals("kugou:hash1", first.id)
        assertEquals("嵌套新歌", first.title)
        assertEquals("歌手甲", first.artist)
        assertEquals("专辑一", first.album)
        assertEquals(245_000L, first.durationMs)
        assertEquals("hash1", first.hash)
        assertEquals("hq1", first.highHash)
        assertEquals("flac1", first.losslessHash)
        assertEquals("https://img.example/cover/400.jpg", first.coverUrl)
        assertEquals("100", first.albumId)
        assertEquals("200", first.albumAudioId)

        val second = tracks[1]
        assertEquals("秒数时长歌曲", second.title)
        assertEquals("歌手乙", second.artist)
        assertEquals("专辑二", second.album)
        assertEquals(180_000L, second.durationMs)
        assertTrue(second.highHash.isBlank())
    }

    @Test
    fun ranksAlbumsArtistsAndTagsMapRealShapes() {
        val ranks = ExploreProtocol.parseRanks(
            JSONObject(
                """
                {"status":1,"data":{"info":[
                  {"rankid":8888,"rankname":"酷狗TOP500","imgurl":"http://img.example/rank.jpg","updatefrequency":"每天更新"},
                  {"rankid":"","rankname":"缺 ID"}
                ]}}
                """.trimIndent(),
            ),
        )
        assertEquals(1, ranks.size)
        assertEquals("8888", ranks[0].id)
        assertEquals("酷狗TOP500", ranks[0].name)
        assertEquals("https://img.example/rank.jpg", ranks[0].coverUrl)
        assertEquals("每天更新", ranks[0].updateFrequency)

        val albumsRoot = JSONObject(
            """
            {"status":1,"data":{
              "chn":[{"albumid":11,"album_name":"华语专辑","singername":"歌手甲","img":"http://img.example/a/{size}.jpg","publishtime":"2026-12-01"}],
              "eur":{"list":[{"AlbumId":22,"AlbumName":"欧美专辑","SingerName":"Artist B","Image":"https://img.example/b.jpg"}]}
            }}
            """.trimIndent(),
        )
        val chinese = ExploreProtocol.parseAlbums(albumsRoot, "chn")
        assertEquals(1, chinese.size)
        assertEquals("11", chinese[0].id)
        assertEquals("华语专辑", chinese[0].name)
        assertEquals("歌手甲", chinese[0].artist)
        assertEquals("https://img.example/a/400.jpg", chinese[0].coverUrl)
        assertEquals("2026-12-01", chinese[0].publishTime)
        val all = ExploreProtocol.parseAlbums(albumsRoot, "all")
        assertEquals(listOf("11", "22"), all.map { it.id })
        assertEquals("欧美专辑", all[1].name)

        val artistsPage = ExploreProtocol.parseArtists(
            JSONObject(
                """
                {"status":1,"data":{"info":[
                  {"title":"热门","singer":[
                    {"singerid":1,"singername":"歌手甲","imgurl":"http://img.example/s.png","song_count":12},
                    {"singerid":0,"singername":"缺 ID"}
                  ]},
                  {"title":"A","singer":[
                    {"AuthorId":2,"AuthorName":"Artist A","Avatar":"https://img.example/a.png","AudioCount":9}
                  ]}
                ]}}
                """.trimIndent(),
            ),
        )
        assertEquals(listOf("热门", "A"), artistsPage.groups.map { it.title })
        assertEquals(2, artistsPage.all.size)
        assertEquals("歌手甲", artistsPage.all[0].name)
        assertEquals(12, artistsPage.all[0].songCount)
        assertEquals("Artist A", artistsPage.all[1].name)

        val tags = ExploreProtocol.parsePlaylistTags(
            JSONObject(
                """
                {"status":1,"data":{"info":[
                  {"tag_name":"风格","son":[{"tag_id":1,"tag_name":"流行"},{"tag_id":2,"tag_name":"摇滚"}]},
                  {"tag_name":"空分组","son":[]}
                ]}}
                """.trimIndent(),
            ),
        )
        assertEquals(2, tags.size)
        assertEquals("风格", tags[0].group)
        assertEquals("流行", tags[0].name)
        assertEquals("2", tags[1].id)
    }

    @Test
    fun missingFieldsAreSkippedWithoutInventingData() {
        assertTrue(ExploreProtocol.parseTracks(JSONObject("{}")).isEmpty())
        assertTrue(ExploreProtocol.parseRanks(JSONObject("{}")).isEmpty())
        assertTrue(ExploreProtocol.parseAlbums(JSONObject("{}"), "all").isEmpty())
        assertEquals(0, ExploreProtocol.parseArtists(JSONObject("{}")).all.size)
        assertTrue(ExploreProtocol.parsePlaylistTags(JSONObject("{}")).isEmpty())
        assertNull(ExploreProtocol.parseTrack(JSONObject("""{"songname":"无 hash"}""")))
    }

    @Test
    fun categoryPlaylistsPreferGlobalCollectionIdAndSkipMissingNames() {
        val root = JSONObject(
            """
            {"status":1,"data":{"special_list":[
              {
                "specialid": 111,
                "global_collection_id": "222",
                "specialname": "分类歌单",
                "imgurl": "http://img.example/list/{size}.jpg",
                "nickname": "创建者",
                "songcount": 25,
                "playcount": 123456
              },
              {
                "specialid": 333,
                "specialname": "用 specialid 回退",
                "pic": "https://img.example/p.jpg"
              },
              {
                "specialid": 444,
                "specialname": "重复名称"
              }
            ]}}
            """.trimIndent(),
        )
        val playlists = ExploreProtocol.parsePlaylists(root)
        assertEquals(3, playlists.size)
        assertEquals("222", playlists[0].specialId)
        assertEquals("分类歌单", playlists[0].name)
        assertEquals("https://img.example/list/400.jpg", playlists[0].coverUrl)
        assertEquals("创建者", playlists[0].creator)
        assertEquals(25, playlists[0].songCount)
        assertEquals(123_456L, playlists[0].playCount)
        assertEquals("333", playlists[1].specialId)

        assertTrue(ExploreProtocol.parsePlaylists(JSONObject("{}")).isEmpty())
        val missingName = JSONObject().put("specialid", 555)
        assertTrue(ExploreProtocol.parsePlaylists(JSONObject().put("data", JSONObject().put("special_list", org.json.JSONArray().put(missingName)))).isEmpty())
    }
}
