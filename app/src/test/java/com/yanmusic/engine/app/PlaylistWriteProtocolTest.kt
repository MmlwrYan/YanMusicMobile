package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaylistWriteProtocolTest {
    private fun sampleTrack(
        title: String = "晴天",
        artist: String = "周杰伦",
        albumId: String = "966846",
        albumAudioId: String = "32100650",
        playlistFileId: String = "",
    ) = Track(
        id = "kugou:b3a52a7a958bf0aed0ebfba2e9a818b7",
        title = title,
        artist = artist,
        hash = "b3a52a7a958bf0aed0ebfba2e9a818b7",
        albumId = albumId,
        albumAudioId = albumAudioId,
        playlistFileId = playlistFileId,
    )

    @Test
    fun parseEntriesMarksDefaultPlaylistsAndOwnership() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "info": [
                  { "listid": 1, "list_create_userid": 2152672181, "name": "默认收藏", "source": 1, "type": 0, "is_def": 1, "count": 2 },
                  { "listid": 2, "list_create_userid": 2152672181, "name": "我喜欢", "source": 1, "type": 0, "is_def": 2, "count": 58 },
                  { "listid": 10, "list_create_userid": 2152672181, "name": "写作业", "source": 1, "type": 0, "count": 16 },
                  { "listid": 21, "list_create_userid": 999, "name": "别人的歌单", "source": 1, "type": 1, "count": 8 },
                  { "listid": 30, "list_create_userid": 2152672181, "name": "收藏专辑", "source": 2, "count": 1 }
                ]
              }
            }
            """.trimIndent(),
        )
        val entries = UserPlaylistProtocol.parseEntries(root, 2152672181L)
        assertEquals(listOf("默认收藏", "我喜欢", "写作业", "别人的歌单"), entries.map { it.name })

        val default = entries[0]
        assertTrue(default.isOwner)
        assertTrue(default.isDefault)
        assertFalse(default.canRemove)

        val liked = entries[1]
        assertTrue(liked.isDefault)
        assertFalse(liked.canRemove)

        val owned = entries[2]
        assertTrue(owned.isOwner)
        assertTrue(owned.canRemove)
        val opened = owned.toPublicPlaylist()
        assertEquals("10", opened.listId)
        assertTrue(opened.ownedByMe)

        val favorited = entries[3]
        assertFalse(favorited.isOwner)
        assertTrue(favorited.canRemove)
        assertFalse(favorited.toPublicPlaylist().ownedByMe)
    }

    @Test
    fun parseSongsKeepsPlaylistFileIdSeparateFromMixSongId() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "count": 2,
                "info": [
                  {
                    "fileid": 1,
                    "mixsongid": 32100650,
                    "audio_id": 20505418,
                    "hash": "B3A52A7A958BF0AED0EBFBA2E9A818B7",
                    "name": "周杰伦 - 晴天.mp3",
                    "timelen": 269000,
                    "album_id": "966846"
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val page = UserPlaylistProtocol.parseSongs(root)
        val track = page.tracks.single()
        assertEquals("1", track.playlistFileId)
        assertEquals("32100650", track.albumAudioId)
        assertEquals("966846", track.albumId)
        assertEquals("晴天", track.title)
        assertEquals("周杰伦", track.artist)
        assertEquals(2, page.total)
    }

    @Test
    fun buildAddListBodyMatchesDesktopPayload() {
        val body = UserPlaylistProtocol.buildAddListBody(
            userId = 2152672181L,
            token = "token-value",
            name = "夜间歌单",
            isPrivate = true,
        )
        assertEquals(2152672181L, body.getLong("userid"))
        assertEquals("token-value", body.getString("token"))
        assertEquals(0, body.getInt("total_ver"))
        assertEquals("夜间歌单", body.getString("name"))
        assertEquals(0, body.getInt("type"))
        assertEquals(1, body.getInt("source"))
        assertEquals(1, body.getInt("is_pri"))
        assertEquals(2152672181L, body.getLong("list_create_userid"))
        assertEquals(0, body.getInt("list_create_listid"))
        assertEquals("", body.getString("list_create_gid"))
        assertEquals(0, body.getInt("from_shupinmv"))
        assertFalse(body.has("is_pri") && body.getInt("is_pri") == 0)
        assertEquals(0, UserPlaylistProtocol.buildAddListBody(1L, "t", "公开", false).getInt("is_pri"))
    }

    @Test
    fun parseCreatedListIdReadsInfoOrFallsBack() {
        val direct = JSONObject(
            """{"status":1,"data":{"info":{"listid":18,"list_create_listid":18}}}""",
        )
        assertEquals("18", UserPlaylistProtocol.parseCreatedListId(direct))
        val nested = JSONObject(
            """{"status":1,"data":{"info":{"list_create_listid":31}}}""",
        )
        assertEquals("31", UserPlaylistProtocol.parseCreatedListId(nested))
        assertNull(UserPlaylistProtocol.parseCreatedListId(JSONObject("""{"status":1,"data":{"info":{}}}""")))
        assertNull(UserPlaylistProtocol.parseCreatedListId(JSONObject("""{"status":1}""")))
    }

    @Test
    fun buildAddSongsBodyUsesDesktopTrackPayload() {
        val body = UserPlaylistProtocol.buildAddSongsBody(
            userId = 2152672181L,
            token = "token-value",
            listId = 10L,
            tracks = listOf(
                sampleTrack(),
                sampleTrack(title = "大爱炼天", artist = "未知歌手", albumId = "", albumAudioId = ""),
            ),
        )
        assertEquals(2152672181L, body.getLong("userid"))
        assertEquals("token-value", body.getString("token"))
        assertEquals(10L, body.getLong("listid"))
        assertEquals(0, body.getInt("list_ver"))
        assertEquals(0, body.getInt("type"))
        assertEquals(1, body.getInt("slow_upload"))
        assertEquals("false;null", body.getString("scene"))
        val data = body.getJSONArray("data")
        assertEquals(2, data.length())
        val first = data.getJSONObject(0)
        assertEquals(1, first.getInt("number"))
        assertEquals("周杰伦 - 晴天", first.getString("name"))
        assertEquals("b3a52a7a958bf0aed0ebfba2e9a818b7", first.getString("hash"))
        assertEquals(0, first.getInt("size"))
        assertEquals(0, first.getInt("sort"))
        assertEquals(0, first.getInt("timelen"))
        assertEquals(0, first.getInt("bitrate"))
        assertEquals(966846L, first.getLong("album_id"))
        assertEquals(32100650L, first.getLong("mixsongid"))
        val second = data.getJSONObject(1)
        assertEquals("大爱炼天", second.getString("name"))
        assertEquals(0L, second.getLong("album_id"))
        assertEquals(0L, second.getLong("mixsongid"))
    }

    @Test
    fun buildDeleteSongsBodyUsesPlaylistFileId() {
        val body = UserPlaylistProtocol.buildDeleteSongsBody(
            userId = 2152672181L,
            token = "token-value",
            listId = "10",
            fileIds = listOf(1L, 3L),
        )
        assertEquals("10", body.getString("listid"))
        assertEquals(2152672181L, body.getLong("userid"))
        assertEquals(0, body.getInt("type"))
        assertEquals("token-value", body.getString("token"))
        assertEquals(0, body.getInt("list_ver"))
        val data = body.getJSONArray("data")
        assertEquals(2, data.length())
        assertEquals(1L, data.getJSONObject(0).getLong("fileid"))
        assertEquals(3L, data.getJSONObject(1).getLong("fileid"))
    }

    @Test
    fun buildDeleteListPayloadMatchesEncryptedPlaintext() {
        val payload = UserPlaylistProtocol.buildDeleteListPayload(17L)
        assertEquals(17L, payload.getLong("listid"))
        assertEquals(0, payload.getInt("total_ver"))
        assertEquals(1, payload.getInt("type"))
        assertEquals(3, payload.length())
    }

    @Test
    fun parseHotCategoriesKeepsNestedKeywordsAndReason() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "list": [
                  {
                    "name": "热搜榜",
                    "keywords": [
                      { "keyword": "晴天", "reason": "周杰伦经典" },
                      { "keyword": "晴天", "reason": "重复条目" },
                      { "keyword": "", "reason": "空词" },
                      { "keyword": "大爱炼天", "reason": "" }
                    ]
                  },
                  { "name": "飙升榜", "keywords": [{ "keyword": "新歌", "reason": "飙升" }] },
                  { "name": "空分类", "keywords": [] },
                  { "name": "", "keywords": [{ "keyword": "无名" }] }
                ]
              }
            }
            """.trimIndent(),
        )
        val categories = SearchProtocol.parseHotCategories(root)
        assertEquals(listOf("热搜榜", "飙升榜"), categories.map { it.name })
        val hot = categories[0].keywords
        assertEquals(2, hot.size)
        assertEquals("晴天", hot[0].keyword)
        assertEquals("周杰伦经典", hot[0].reason)
        assertEquals("大爱炼天", hot[1].keyword)
        assertEquals("", hot[1].reason)
        assertEquals("飙升", categories[1].keywords.single().reason)
        assertTrue(SearchProtocol.parseHotCategories(JSONObject("""{"status":1}""")).isEmpty())
    }

    @Test
    fun parseFallbackHotReadsActivityKeywords() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "info": [
                  { "keyword": "独家首发", "sort": 1 },
                  { "keyword": "儿歌大全", "sort": 2 },
                  { "keyword": "独家首发", "sort": 3 },
                  { "keyword": "", "sort": 4 }
                ]
              }
            }
            """.trimIndent(),
        )
        val categories = SearchProtocol.parseFallbackHot(root)
        assertEquals(1, categories.size)
        assertEquals("热门搜索", categories.single().name)
        assertEquals(listOf("独家首发", "儿歌大全"), categories.single().keywords.map { it.keyword })
        assertTrue(SearchProtocol.parseFallbackHot(JSONObject("""{"status":1}""")).isEmpty())
    }

    @Test
    fun parseSuggestCategoriesFiltersMvAndEmptyRecords() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": [
                {
                  "LableName": "综合",
                  "RecordDatas": [
                    { "HintInfo": "周杰伦" },
                    { "HintInfo": "周杰伦 晴天" },
                    { "HintInfo": "周杰伦" },
                    { "HintInfo": "" }
                  ]
                },
                { "LableName": "MV", "RecordDatas": [{ "HintInfo": "周杰伦 MV" }] },
                { "LableName": "空分组", "RecordDatas": [] },
                { "LableName": "歌手", "RecordDatas": [{ "HintInfo": "周杰伦乐队" }] }
              ]
            }
            """.trimIndent(),
        )
        val categories = SearchProtocol.parseSuggestCategories(root)
        assertEquals(listOf("综合", "歌手"), categories.map { it.label })
        assertEquals(listOf("周杰伦", "周杰伦 晴天"), categories[0].suggestions)
        assertEquals(listOf("周杰伦乐队"), categories[1].suggestions)
        assertTrue(SearchProtocol.parseSuggestCategories(JSONObject("""{"status":1}""")).isEmpty())
    }

    @Test
    fun searchHistoryDedupesFrontsAndCapsAtTwenty() {
        var history = emptyList<String>()
        history = SearchHistory.add(history, "  晴天  ")
        history = SearchHistory.add(history, "周杰伦")
        history = SearchHistory.add(history, "晴天")
        assertEquals(listOf("晴天", "周杰伦"), history)
        history = SearchHistory.add(history, "   ")
        assertEquals(listOf("晴天", "周杰伦"), history)
        repeat(25) { index -> history = SearchHistory.add(history, "关键词$index") }
        assertEquals(SearchHistory.MAX_ITEMS, history.size)
        assertEquals("关键词24", history.first())
        assertFalse(history.contains("关键词0"))
        assertFalse(SearchHistory.remove(history, "关键词24").contains("关键词24"))
        assertEquals(history.size - 1, SearchHistory.remove(history, "关键词24").size)
    }

    @Test
    fun searchHistoryCodecRoundTripsAndIgnoresBrokenData() {
        val original = listOf("晴天", "周杰伦", "纯音乐")
        val encoded = SearchHistory.encode(original)
        assertEquals(original, SearchHistory.decode(encoded))
        assertTrue(SearchHistory.decode(null).isEmpty())
        assertTrue(SearchHistory.decode("").isEmpty())
        assertTrue(SearchHistory.decode("not-json").isEmpty())
        assertEquals(listOf("晴天"), SearchHistory.decode("""[" 晴天 ","晴天",""]"""))
    }
}
