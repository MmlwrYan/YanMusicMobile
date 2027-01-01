package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListenTogetherProtocolTest {
    private val session = KugouSession(token = "test-token", userId = 4242L)

    @Test
    fun queryBuildersMatchDesktopMusicRoomShape() {
        assertEquals("1009", ListenTogetherProtocol.bizFor(0))
        val list = ListenTogetherProtocol.musicRoomListQuery(page = 3, pageSize = 15)
        assertEquals("2", list["page"])
        assertEquals("15", list["pagesize"])
        assertEquals("0", list["loop_pick"])
        assertEquals("", list["tags"])
        assertEquals("1009", list["room_biz"])
        assertEquals(0, ListenTogetherProtocol.musicRoomListBody().getJSONArray("data").length())

        val detail = ListenTogetherProtocol.roomDetailQuery("room-1")
        assertEquals("room-1", detail["roomid"])
        assertEquals("1009", detail["biz"])

        val members = ListenTogetherProtocol.membersQuery("room-1", page = 2, pageSize = 50)
        assertEquals("room-1", members["roomid"])
        assertEquals("2", members["page"])
        assertEquals("50", members["pagesize"])
        assertEquals("3", members["apiver"])

        val playback = ListenTogetherProtocol.playbackUrlQuery()
        assertEquals("147780134", playback["page_id"])
        assertEquals("356753938", playback["ppage_id"])
        assertEquals("2", ListenTogetherProtocol.syncPlayerQuery("room-1")["frm"])
        assertEquals("room-1", ListenTogetherProtocol.roomQuery("room-1")["roomid"])
    }

    @Test
    fun createJoinAndPlaybackBodiesMatchDesktopFields() {
        val create = ListenTogetherProtocol.createBody(session, "  我的房间 ", privacy = 1)
        assertEquals(4242L, create.getLong("userid"))
        assertEquals("test-token", create.getString("token"))
        assertEquals("1009", create.getString("biz"))
        assertEquals("我的房间", create.getString("introduction"))
        assertFalse(create.has("sendall"))
        val pass = create.getJSONObject("pass_through_data")
        assertEquals(1, pass.getInt("room_privacy"))
        assertEquals(1, pass.getInt("cp_notice"))
        assertEquals("", pass.getString("global_collection_id"))
        val bg = JSONObject(pass.getString("room_bg_content"))
        assertEquals(ListenTogetherProtocol.DEFAULT_MUSIC_ROOM_BG, bg.getString("bg_img"))
        assertEquals("2", bg.getString("room_bg_type"))
        assertFalse(create.has("capacity"))

        val privateRoom = ListenTogetherProtocol.createBody(
            session,
            "秘密房",
            privacy = 2,
            capacity = 8,
            backgroundUrl = "https://example.test/bg.jpg",
        )
        assertEquals(8, privateRoom.getInt("capacity"))
        val privatePass = privateRoom.getJSONObject("pass_through_data")
        assertFalse(privatePass.has("global_collection_id"))
        assertEquals(
            "https://example.test/bg.jpg",
            JSONObject(privatePass.getString("room_bg_content")).getString("bg_img"),
        )
    }

    @Test
    fun joinInitializeSwitchAndPlayerOperationPayloads() {
        val join = ListenTogetherProtocol.joinBody(session, "room-1")
        assertEquals("1009", join.getString("biz"))
        assertEquals("room-1", join.getString("groupid"))
        assertEquals(1, join.getJSONObject("pass_through_data").getInt("cp_notice"))
        assertEquals(4242L, join.getLong("userid"))

        val op = ListenTogetherProtocol.groupOperationBody(session, "room-1")
        assertEquals("room-1", op.getString("groupid"))
        assertEquals("test-token", op.getString("token"))

        val init = ListenTogetherProtocol.initializeBody(
            audios = listOf(
                ListenTogetherAudioRef("HASH-1", "MIX-1"),
                ListenTogetherAudioRef("", "ignored"),
                ListenTogetherAudioRef(" HASH-2 ", "MIX-2"),
            ),
            progressInfo = JSONObject().put("pause", 1),
        )
        assertEquals(1, init.getInt("sendall"))
        val audios = init.getJSONArray("audios")
        assertEquals(2, audios.length())
        assertEquals("HASH-1", audios.getJSONObject(0).getString("hash"))
        assertEquals("MIX-1", audios.getJSONObject(0).getString("mixsongid"))
        assertEquals(0, audios.getJSONObject(0).getInt("fid"))
        assertEquals("HASH-2", audios.getJSONObject(1).getString("hash"))
        assertEquals(1, init.getJSONObject("progress_info").getInt("pause"))

        val audio = ListenTogetherAudioRef("HASH-1", "MIX-1")
        val switch = ListenTogetherProtocol.switchSongBody("room-1", audio, "v9", isAuto = true)
        assertEquals(1, switch.getInt("act_type"))
        assertEquals("v9", switch.getString("list_version"))
        assertEquals("1", switch.getString("is_auto"))
        assertEquals("HASH-1", switch.getJSONObject("audio").getString("hash"))
        assertEquals("MIX-1", switch.getJSONObject("audio").getString("mixsongid"))
        assertEquals("0", ListenTogetherProtocol.switchSongBody("room-1", audio).getString("is_auto"))

        val mode = ListenTogetherProtocol.playerOperationBody(1, playMode = 2)
        assertEquals(2, mode.getInt("play_mode"))
        val progress = ListenTogetherProtocol.playerOperationBody(2, progressSeconds = 12.9)
        assertEquals(12L, progress.getLong("progress"))
        assertEquals(0L, ListenTogetherProtocol.playerOperationBody(2, progressSeconds = -3.0).getLong("progress"))
        assertEquals("1", ListenTogetherProtocol.playerOperationBody(3, playing = true).getString("pause"))
        assertEquals("2", ListenTogetherProtocol.playerOperationBody(3, playing = false).getString("pause"))
    }

    @Test
    fun roomListParsesNestedFieldsAndFiltersClosedRooms() {
        val payload = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "total": 3,
                "is_end": 1,
                "notice_content": "维护说明",
                "list": [
                  {
                    "room_id": "100",
                    "room_name": "夜跑电台",
                    "room_type": 0,
                    "room_info": {
                      "room_notice": "欢迎来到夜跑电台",
                      "member_count": "3",
                      "switch": "{\"chat\":1}",
                      "global_collection_id": "ch-1",
                      "channel_name": "频道一"
                    },
                    "user_info": {"userid": "u1", "nick_name": "房主甲", "user_pic": "https://avatar.test/1"},
                    "song_info": {
                      "song_name": "夜曲",
                      "authors": [{"author_name": "周杰伦"}],
                      "hash": "H1",
                      "mixsongid": "M1"
                    },
                    "cover_urls": ["https://avatar.test/2", "https://avatar.test/3"],
                    "member_list": [{"userid": "u2", "nickname": "听众乙", "avatar": "https://avatar.test/3"}],
                    "audios": [{"hash": "H1", "mixsongid": "M1"}],
                    "is_hide": 0
                  },
                  {
                    "room_id": "101",
                    "room_name": "继续开放",
                    "room_type": 0,
                    "room_status": 2,
                    "user_info": {"userid": "u1", "nick_name": "房主甲"},
                    "song_info": {"hash": "H2"}
                  },
                  {
                    "room_id": "102",
                    "room_name": "已关闭",
                    "room_type": 0,
                    "room_status": 0
                  },
                  {
                    "room_id": "103",
                    "room_name": "隐藏房",
                    "room_type": 0,
                    "is_hide": 1
                  },
                  {"room_name": "缺少 ID", "room_type": 0}
                ]
              }
            }
            """.trimIndent(),
        )
        val page = ListenTogetherProtocol.parseRoomPage(payload, roomType = 0)
        assertEquals(3, page.total)
        assertTrue(page.ended)
        assertEquals("维护说明", page.notice)
        assertEquals(listOf("100", "101"), page.rooms.map { it.id })

        val room = page.rooms.first()
        assertEquals("夜跑电台", room.name)
        assertEquals("u1", room.ownerId)
        assertEquals("房主甲", room.ownerName)
        assertEquals("https://avatar.test/1", room.ownerAvatarUrl)
        assertEquals(0, room.roomType)
        assertEquals(3, room.memberCount)
        assertTrue(room.allowChat)
        assertEquals("ch-1", room.channelId)
        assertEquals("频道一", room.channelName)
        assertEquals("夜曲", room.currentSongName)
        assertEquals("周杰伦", room.currentArtistName)
        assertEquals("欢迎来到夜跑电台", room.notice)
        assertFalse(room.closed)
        assertTrue(room.tags.isEmpty())
        assertEquals(listOf("H1"), room.audios.map { it.hash })
        assertEquals("M1", room.audios.single().mixSongId)
        assertTrue(room.memberPreviews.any { it.userId == "u2" && it.nickname == "听众乙" })
        // cover_urls 中与结构化成员相同的头像按桌面的 sameAvatar 规则去重。
        assertEquals(1, room.memberPreviews.count { it.anonymous })
        assertTrue(room.memberPreviews.any { it.avatarUrl == "https://avatar.test/2" })
    }

    @Test
    fun roomDetailUsesExtraRoomInfoAndCurrentAudio() {
        val payload = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "room_id": "200",
                "room_name": "详情房",
                "room_type": 0,
                "extra_room_info": "{\"room_notice\":\"额外公告\",\"member_count\":7}",
                "room_info": {"allow_chat": 0},
                "user_info": {"userid": "owner-2", "nick_name": "房主乙", "user_pic": "https://avatar.test/owner"},
                "current_audio": {
                  "hash": "H2",
                  "songname": "详情歌",
                  "author_name": "歌手甲",
                  "mixsongid": "M2"
                },
                "audios": [{"hash": "H2", "mixsongid": "M2"}]
              }
            }
            """.trimIndent(),
        )
        val room = ListenTogetherProtocol.parseRoomDetail(payload, roomType = 0)
        assertNotNull(room)
        assertEquals("200", room.id)
        assertEquals("详情房", room.name)
        assertEquals("owner-2", room.ownerId)
        assertEquals("房主乙", room.ownerName)
        assertEquals("额外公告", room.notice)
        assertEquals(7, room.memberCount)
        assertFalse(room.allowChat)
        assertEquals("详情歌", room.currentSongName)
        assertEquals("歌手甲", room.currentArtistName)
        assertEquals(listOf("H2"), room.audios.map { it.hash })
        assertEquals("M2", room.audios.single().mixSongId)
        assertNull(ListenTogetherProtocol.parseRoomDetail(JSONObject("""{"data":{"room_name":"缺少 ID"}}"""), 0))
    }

    @Test
    fun membersParseUserInfoAndStudyFields() {
        val payload = JSONObject(
            """
            {
              "data": {
                "member_list": [
                  {
                    "userid": "u1",
                    "nickname": "甲",
                    "study_time": "123",
                    "member_type": 2,
                    "user_info": {
                      "userid": "u1",
                      "nick_name": "甲同学",
                      "user_pic": "https://avatar.test/u1"
                    }
                  },
                  {
                    "user_info": {"user_id": "u2", "name": "乙"},
                    "study_time": 77
                  },
                  {"nickname": "缺少 ID"}
                ]
              }
            }
            """.trimIndent(),
        )
        val members = ListenTogetherProtocol.parseMembers(payload, memberType = 1)
        assertEquals(2, members.size)
        val first = members[0]
        assertEquals("u1", first.userId)
        assertEquals("甲同学", first.nickname)
        assertEquals("https://avatar.test/u1", first.avatarUrl)
        assertEquals(123L, first.studyTime)
        assertEquals(1, first.memberType)
        assertEquals("u2", members[1].userId)
        assertEquals("乙", members[1].nickname)
        assertEquals(77L, members[1].studyTime)
    }

    @Test
    fun remotePlaybackParsesNestedSnapshotUnitsAndTimestamp() {
        val now = 1_700_000_000_000L
        val pausedRoot = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "player": {
                  "data": {
                    "progress_info": {
                      "hash": "HASH",
                      "mixsongid": "MIX",
                      "progress": 125.5,
                      "pause": 1,
                      "timestamp": 1700000000
                    }
                  }
                }
              }
            }
            """.trimIndent(),
        )
        val paused = ListenTogetherProtocol.parseRemotePlayback(pausedRoot, now)
        assertNotNull(paused)
        assertEquals("HASH", paused.hash)
        assertEquals("MIX", paused.mixSongId)
        assertEquals(125.5, paused.positionSeconds)
        assertTrue(paused.playing)
        assertEquals(now, paused.updatedAtMs)

        val millisecondRoot = JSONObject(
            """{"data":{"progress_info":{"hash":"H2","progress":65000,"pause":2,"timestamp":1}}}""",
        )
        val millis = ListenTogetherProtocol.parseRemotePlayback(millisecondRoot, now)
        assertNotNull(millis)
        assertEquals(65.0, millis.positionSeconds)
        assertFalse(millis.playing)
        assertEquals(now, millis.updatedAtMs)

        val statusRoot = JSONObject(
            """{"data":{"play_info":{"hash":"H3","progress":3,"play_status":"pause","timestamp":1700000000}}}""",
        )
        val pausedByStatus = ListenTogetherProtocol.parseRemotePlayback(statusRoot, now)
        assertNotNull(pausedByStatus)
        assertEquals(3.0, pausedByStatus.positionSeconds)
        assertFalse(pausedByStatus.playing)

        assertNull(
            ListenTogetherProtocol.parseRemotePlayback(
                JSONObject("""{"data":{"progress_info":{"progress":42,"timestamp":1700000000}}}"""),
                now,
            ),
        )
    }

    @Test
    fun roomIdLiveFlagPlaybackUrlAndErrorsAreExtractedSafely() {
        assertEquals(
            "777",
            ListenTogetherProtocol.extractRoomId(
                JSONObject("""{"data":{"join_time":1700000000,"nested":{"groupid":"777"}}}"""),
            ),
        )
        assertEquals(
            "",
            ListenTogetherProtocol.extractRoomId(JSONObject("""{"data":{"join_time":1700000000}}""")),
        )
        assertEquals("plain-room", ListenTogetherProtocol.extractRoomId("plain-room"))

        assertTrue(
            ListenTogetherProtocol.isRoomLive(
                JSONObject("""{"data":{"info":{"room_state":1}}}"""),
            ),
        )
        assertFalse(ListenTogetherProtocol.isRoomLive(JSONObject("""{"data":{"room_state":0}}""")))
        assertFalse(ListenTogetherProtocol.isRoomLive(JSONObject("{}")))

        assertEquals(
            "https://cdn.test/a.mp3",
            ListenTogetherProtocol.extractPlaybackUrl(
                JSONObject("""{"data":{"playback":{"play_url":"https://cdn.test/a.mp3"}}}"""),
            ),
        )
        assertEquals(
            "",
            ListenTogetherProtocol.extractPlaybackUrl(
                JSONObject("""{"data":{"url":"ftp://cdn.test/a.mp3"}}"""),
            ),
        )
        assertEquals(
            "v5",
            ListenTogetherProtocol.readNestedString(
                JSONObject("""{"data":{"list_version":"v5"}}"""),
                "list_version",
            ),
        )

        assertEquals("请先登录后再使用一起听", ListenTogetherProtocol.errorMessage(51002))
        assertEquals("账号当前已有未结束的众乐房会话", ListenTogetherProtocol.errorMessage(20006))
        assertEquals("房间不存在或已解散", ListenTogetherProtocol.errorMessage(20002, "群组不存在"))
        assertEquals("房间不存在或已解散", ListenTogetherProtocol.errorMessage(55006))
        assertEquals("一起听服务暂不可用（9999）", ListenTogetherProtocol.errorMessage(9999))
        assertEquals("", ListenTogetherProtocol.errorMessage(0))
    }

    @Test
    fun queueAudioRefsUseOnlineHashesAndOwnerCheckMatchesSession() {
        val tracks = listOf(
            Track(id = "online-1", title = "歌一", artist = "歌手", hash = "H1", albumAudioId = "M1"),
            Track(id = "local:1", title = "本地", artist = "", localUri = "content://local/1"),
            Track(id = "online-2", title = "无 hash", artist = "", hash = "   "),
            Track(id = "online-3", title = "歌三", artist = "歌手", hash = " H2 ", albumAudioId = ""),
        )
        val refs = ListenTogetherProtocol.audioRefsFromTracks(tracks)
        assertEquals(
            listOf(
                ListenTogetherAudioRef(hash = "H1", mixSongId = "M1"),
                ListenTogetherAudioRef(hash = "H2", mixSongId = ""),
            ),
            refs,
        )
        assertEquals(1, ListenTogetherProtocol.audioRefsFromTracks(tracks, limit = 1).size)

        val room = ListenTogetherRoom(id = "room", name = "房间", ownerId = "4242")
        assertTrue(ListenTogetherProtocol.isOwner(room, 4242L))
        assertFalse(ListenTogetherProtocol.isOwner(room, 1L))
        assertFalse(ListenTogetherProtocol.isOwner(room, null))
    }

    @Test
    fun roomPlaylistParsesSongsIntoEncodedRoomTracks() {
        val payload = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "songs": [
                  {
                    "hash": "STD1",
                    "original_hash": "G1",
                    "mixsongid": "M1",
                    "songname": "房间歌一",
                    "author_name": "歌手甲",
                    "album_name": "专辑甲",
                    "duration": 233,
                    "img": "https://cover.test/{size}/1.jpg"
                  },
                  {
                    "song_info": {
                      "audio_name": "房间歌二",
                      "hash": "STD2",
                      "genting_hash": "G2",
                      "album_audio_id": "M2",
                      "authors": [{"author_name": "歌手乙"}],
                      "timelength": 180000
                    }
                  },
                  {
                    "song_info": {
                      "hash": "STD3",
                      "genting_hash": "g1",
                      "songname": "重复 G1",
                      "audio_id": "M3"
                    }
                  },
                  {"song_info": {"songname": "缺少 hash"}}
                ]
              }
            }
            """.trimIndent(),
        )
        val songs = ListenTogetherProtocol.parseSongList(payload, "room-9")
        assertEquals(2, songs.size)

        val first = songs[0]
        assertEquals("room:room-9:M1:G1", first.track.id)
        assertEquals("std1", first.track.hash)
        assertEquals("G1", first.roomHash)
        assertEquals("M1", first.roomMixSongId)
        assertEquals("M1", first.track.albumAudioId)
        assertEquals("房间歌一", first.track.title)
        assertEquals("歌手甲", first.track.artist)
        assertEquals("专辑甲", first.track.album)
        assertEquals(233_000L, first.track.durationMs)
        assertEquals("https://cover.test/400/1.jpg", first.track.coverUrl)

        val second = songs[1]
        assertEquals("room:room-9:M2:G2", second.track.id)
        assertEquals("std2", second.track.hash)
        assertEquals("G2", second.roomHash)
        assertEquals("M2", second.track.albumAudioId)
        assertEquals("房间歌二", second.track.title)
        assertEquals("歌手乙", second.track.artist)
        assertEquals(180_000L, second.track.durationMs)

        val syncPayload = JSONObject(
            """
            {
              "data": {
                "progress_info": {"hash": "G1", "progress": 12},
                "song_info": [
                  {"hash": "STD1", "genting_hash": "G1", "mixsongid": "M1", "songname": "房间歌一"}
                ]
              }
            }
            """.trimIndent(),
        )
        val syncSongs = ListenTogetherProtocol.parseSongList(syncPayload, "room-9")
        assertEquals(1, syncSongs.size)
        assertEquals("G1", syncSongs.single().roomHash)
        assertEquals("std1", syncSongs.single().track.hash)
        assertNull(ListenTogetherProtocol.parseSong(JSONObject("""{"songname":"x"}"""), "room-9"))
    }

    @Test
    fun roomTrackIdRoundTripsAndPrivateSourcesAreRejected() {
        val id = ListenTogetherProtocol.roomTrackId("room-9", "M1", "G1")
        assertEquals("room:room-9:M1:G1", id)
        val source = ListenTogetherProtocol.roomSourceFromTrackId(id)
        assertNotNull(source)
        assertEquals("room-9", source.roomId)
        assertEquals("M1", source.mixSongId)
        assertEquals("G1", source.roomHash)

        assertNull(ListenTogetherProtocol.roomSourceFromTrackId("room:room-9:M1"))
        assertNull(ListenTogetherProtocol.roomSourceFromTrackId("cloud:room-9:M1:G1"))
        assertNull(ListenTogetherProtocol.roomSourceFromTrackId("room::M1:G1"))
        assertNull(ListenTogetherProtocol.roomSourceFromTrackId("room:room-9:M1:"))
        assertNull(ListenTogetherProtocol.roomSourceFromTrackId(null))

        assertTrue(ListenTogetherProtocol.isPrivateKugouAudioUrl("https://cdn.test/a.kgs?x=1"))
        assertTrue(ListenTogetherProtocol.isPrivateKugouAudioUrl("https://cdn.test/a.kgm"))
        assertTrue(ListenTogetherProtocol.isPrivateKugouAudioUrl("https://cdn.test/a.kgma"))
        assertTrue(ListenTogetherProtocol.isPrivateKugouAudioUrl("https://cdn.test/a.kgg"))
        assertTrue(ListenTogetherProtocol.isPrivateKugouAudioUrl("HTTPS://CDN.TEST/A.VPR"))
        assertFalse(ListenTogetherProtocol.isPrivateKugouAudioUrl("https://cdn.test/a.flac"))
        assertFalse(ListenTogetherProtocol.isPrivateKugouAudioUrl("https://cdn.test/song.mp3"))
    }

    @Test
    fun expectedRemotePositionAddsElapsedOnlyWhilePlaying() {
        val now = 1_700_000_100_000L
        val playing = ListenTogetherRemotePlayback(
            hash = "HASH",
            positionSeconds = 125.5,
            playing = true,
            updatedAtMs = now - 10_000L,
        )
        assertEquals(135_500L, ListenTogetherProtocol.expectedRemotePositionMs(playing, now))
        assertEquals(
            125_500L,
            ListenTogetherProtocol.expectedRemotePositionMs(playing.copy(playing = false), now),
        )
        assertEquals(
            125_500L,
            ListenTogetherProtocol.expectedRemotePositionMs(
                playing.copy(updatedAtMs = now + 5_000L),
                now,
            ),
        )
        assertEquals(
            0L,
            ListenTogetherProtocol.expectedRemotePositionMs(
                playing.copy(positionSeconds = -5.0, updatedAtMs = now),
                now,
            ),
        )
    }

    @Test
    fun adjacentSongIndexWrapsAndHandlesUnknownCurrent() {
        assertEquals(1, ListenTogetherProtocol.adjacentSongIndex(0, 3, forward = true))
        assertEquals(0, ListenTogetherProtocol.adjacentSongIndex(2, 3, forward = true))
        assertEquals(2, ListenTogetherProtocol.adjacentSongIndex(0, 3, forward = false))
        assertEquals(0, ListenTogetherProtocol.adjacentSongIndex(-1, 3, forward = true))
        assertEquals(2, ListenTogetherProtocol.adjacentSongIndex(-1, 3, forward = false))
        assertEquals(0, ListenTogetherProtocol.adjacentSongIndex(99, 3, forward = true))
        assertEquals(2, ListenTogetherProtocol.adjacentSongIndex(99, 3, forward = false))
        assertEquals(-1, ListenTogetherProtocol.adjacentSongIndex(0, 0, forward = true))
    }

    @Test
    fun localForwardMapsUserControlsOnlyForCurrentRoomSongs() {
        val idA = ListenTogetherProtocol.roomTrackId("room-9", "M1", "G1")
        val idB = ListenTogetherProtocol.roomTrackId("room-9", "M2", "G2")
        val songA = ListenTogetherSong(
            track = Track(id = idA, title = "A", artist = "x", durationMs = 1000L, hash = "H1"),
            roomHash = "G1",
            roomMixSongId = "M1",
        )
        val songB = ListenTogetherSong(
            track = Track(id = idB, title = "B", artist = "y", durationMs = 1000L, hash = "H2"),
            roomHash = "G2",
            roomMixSongId = "M2",
        )
        val songs = listOf(songA, songB)

        assertEquals(
            ListenTogetherLocalForward.PlayPause(true, 42_000L),
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.PLAY, idA, 42_000L),
                "room-9", songs, "v7",
            ),
        )
        assertEquals(
            ListenTogetherLocalForward.PlayPause(false, 42_000L),
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.PAUSE, idA, 42_000L),
                "room-9", songs, "v7",
            ),
        )
        assertEquals(
            ListenTogetherLocalForward.Seek(30_500L),
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.SEEK, idA, 30_500L),
                "room-9", songs, "v7",
            ),
        )
        assertEquals(
            ListenTogetherLocalForward.Seek(0L),
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.SEEK, idA, -5L),
                "room-9", songs, "v7",
            ),
        )
        assertEquals(
            ListenTogetherLocalForward.Switch(songB, "v7"),
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.SWITCH, idB, 0L),
                "room-9", songs, "v7",
            ),
        )

        // 非当前房间、非房间曲目、歌单未加载/不含该曲目：一律不回传。
        assertNull(
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.PAUSE, idA, 0L),
                "room-10", songs, "v7",
            ),
        )
        assertNull(
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.PAUSE, "kugou:ABC", 0L),
                "room-9", songs, "v7",
            ),
        )
        assertNull(
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.PAUSE, null, 0L),
                "room-9", songs, "v7",
            ),
        )
        assertNull(
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.PLAY, idA, 0L),
                "room-9", emptyList(), "v7",
            ),
        )
        assertNull(
            ListenTogetherProtocol.localForwardFor(
                LocalPlaybackAction(LocalPlaybackActionKind.PLAY, idA, 0L),
                "", songs, "v7",
            ),
        )
    }

    @Test
    fun chatBodiesTrimCapAndDefaultFields() {
        val session = KugouSession(token = "T", userId = 42L, nickname = "n")
        val body = ListenTogetherProtocol.chatSendBody(
            session, "room-9", "  hi " + "x".repeat(300) + "  ", "昵称", "https://avatar",
        )
        assertEquals(42L, body.getLong("userid"))
        assertEquals("T", body.getString("token"))
        assertEquals("1009", body.getString("biz"))
        assertEquals("room-9", body.getString("groupid"))
        val message = body.getJSONObject("message")
        assertEquals(801, message.getInt("msgtype"))
        assertEquals("昵称", message.getString("nickname"))
        assertEquals("https://avatar", message.getString("img"))
        assertEquals(ListenTogetherProtocol.MAX_CHAT_LENGTH, message.getString("alert").length)
        assertTrue(message.getString("alert").startsWith("hi "))

        val history = ListenTogetherProtocol.chatHistoryBody(session, "room-9", "", 500)
        assertEquals("0", history.getString("maxid"))
        assertEquals(100, history.getInt("pagesize"))
        assertEquals("room-9", history.getString("groupid"))
        assertEquals("1009", history.getString("biz"))
        assertEquals("88", ListenTogetherProtocol.chatHistoryBody(session, "room-9", "88", 20).getString("maxid"))
    }

    @Test
    fun messageListParsesChatAndSystemEventsInTimeOrder() {
        val payload = JSONObject(
            """
            {"data":{"list":[
              {"msgid":"m2","addtime":1700000100,"is_online":1,"message":{"msgtype":801,"userid":7,"nickname":"A","img":"https://i","alert":"hello"}},
              {"msgid":"m1","addtime":1700000000,"message":{"msgtype":3004,"songname":"SongX","nickname":"房主"}},
              {"msgid":"m3","addtime":1700000200,"message":{"msgtype":801,"userid":8,"nickname":"B","alert":"from alert","content":"ignored"}},
              {"msgid":"m4","addtime":1700000300,"message":{"msgtype":999,"flag_name":"F","nickname":"C"}},
              {"msgid":"m5","addtime":1700000400,"message":{"msgtype":801,"alert":""}},
              {"msgid":"m6","addtime":1700000500500,"message":{"msgtype":4001,"nickname":"D"}},
              {"addtime":1700000600,"msg":"{\"msgtype\":801,\"userid\":9,\"nickname\":\"E\",\"alert\":\"flat\"}"}
            ]}}
            """.trimIndent(),
        )
        val messages = ListenTogetherProtocol.parseMessageList(payload)
        assertEquals(6, messages.size)
        assertEquals(listOf("m1", "m2", "m3", "m4", "m6", "9:1700000600000:flat"), messages.map { it.id })
        assertEquals("已切换至《SongX》", messages[0].text)
        assertTrue(messages[0].system)

        val chat = messages[1]
        assertEquals("hello", chat.text)
        assertEquals("7", chat.userId)
        assertEquals("A", chat.nickname)
        assertEquals("https://i", chat.avatarUrl)
        assertEquals(801, chat.type)
        assertFalse(chat.system)
        assertTrue(chat.online)
        assertEquals(1_700_000_100_000L, chat.sentAtMs)

        assertEquals("from alert", messages[2].text)
        assertEquals("C：F", messages[3].text)
        assertTrue(messages[3].system)
        assertEquals("D已加入一起听", messages[4].text)
        assertEquals(1_700_000_500_500L, messages[4].sentAtMs)
        assertEquals("flat", messages[5].text)
        assertEquals("E", messages[5].nickname)

        // 空/无效载荷不崩溃。
        assertTrue(ListenTogetherProtocol.parseMessageList(null).isEmpty())
        assertTrue(ListenTogetherProtocol.parseMessageList(JSONObject()).isEmpty())
        assertTrue(ListenTogetherProtocol.parseMessageList("not json").isEmpty())
        assertEquals(
            "已开启聊天",
            ListenTogetherProtocol.parseMessageList(
                JSONObject("""{"list":[{"msgid":"s","addtime":1,"message":{"msgtype":821,"switch":"{\"chat\":1}"}}]}"""),
            ).single().text,
        )
    }

    @Test
    fun songOrderBodiesAndQueriesMatchRoomContract() {
        val order = ListenTogetherProtocol.orderSongBody("H1", "M1")
        assertEquals("H1", order.getString("hash"))
        assertEquals("M1", order.getString("mixsongid"))

        val remove = ListenTogetherProtocol.removeSongBody("H1", "M1", "77")
        assertEquals("H1", remove.getString("hash"))
        assertEquals("M1", remove.getString("mixsongid"))
        assertEquals("77", remove.getString("order_userid"))

        assertEquals(mapOf("roomid" to "room-9"), ListenTogetherProtocol.songOrdersQuery("room-9"))

        val audios = listOf(
            ListenTogetherAudioRef(hash = " H1 ", mixSongId = "M1"),
            ListenTogetherAudioRef(hash = "   ", mixSongId = "M2"),
            ListenTogetherAudioRef(hash = "H3", mixSongId = ""),
        )
        val add = ListenTogetherProtocol.musicAddBody(
            audios = audios,
            listVersion = "v5",
            requesterId = "77",
            progressInfo = JSONObject().put("hash", "G1").put("progress", 3),
        )
        assertEquals(4, add.getInt("action"))
        assertEquals("v5", add.getString("list_version"))
        assertEquals(1, add.getInt("sendall"))
        val array = add.getJSONArray("audios")
        assertEquals(2, array.length())
        assertEquals("H1", array.getJSONObject(0).getString("hash"))
        assertEquals("M1", array.getJSONObject(0).getString("mixsongid"))
        assertEquals(0, array.getJSONObject(0).getInt("fid"))
        assertEquals("H3", array.getJSONObject(1).getString("hash"))
        assertEquals("G1", add.getJSONObject("progress_info").getString("hash"))
        assertEquals(3, add.getJSONObject("progress_info").getInt("progress"))

        // 无申请人时默认 action=1，且不附带 progress_info。
        val addSelf = ListenTogetherProtocol.musicAddBody(audios, "v5")
        assertEquals(1, addSelf.getInt("action"))
        assertFalse(addSelf.has("progress_info"))

        assertEquals(
            mapOf("roomid" to "room-9", "order_userid" to "77", "source" to "1"),
            ListenTogetherProtocol.musicAddQuery("room-9", "77"),
        )
        assertEquals(
            mapOf("roomid" to "room-9"),
            ListenTogetherProtocol.musicAddQuery("room-9"),
        )
    }

    @Test
    fun songOrdersParseIntoPendingRequestsWithRequester() {
        val payload = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "list": [
                  {
                    "song_info": {
                      "hash": "STD1",
                      "genting_hash": "G1",
                      "mixsongid": "M1",
                      "songname": "待唱一",
                      "author_name": "歌手甲",
                      "duration": 200
                    },
                    "user_info": {
                      "userid": 77,
                      "nick_name": "房主A",
                      "user_pic": "https://avatar/77"
                    }
                  },
                  {
                    "song_info": {
                      "audio_name": "待唱二",
                      "hash": "STD2",
                      "genting_hash": "G2",
                      "album_audio_id": "M2"
                    },
                    "user_info": {"uid": "8", "name": "成员B"}
                  },
                  {
                    "song_info": {"hash": "STD3", "genting_hash": "G3"},
                    "user_info": {"userid": 9}
                  },
                  {
                    "user_info": {"userid": 10},
                    "song_info": {"songname": "缺少 hash"}
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val orders = ListenTogetherProtocol.parseSongOrders(payload, "room-9")
        assertEquals(3, orders.size)

        val first = orders[0]
        assertEquals("77:std1", first.id)
        assertEquals("77", first.requesterId)
        assertEquals("房主A", first.requesterName)
        assertEquals("https://avatar/77", first.requesterAvatarUrl)
        assertEquals("room:room-9:M1:G1", first.song.track.id)
        assertEquals("待唱一", first.song.track.title)
        assertEquals("歌手甲", first.song.track.artist)

        val second = orders[1]
        assertEquals("8:std2", second.id)
        assertEquals("8", second.requesterId)
        assertEquals("成员B", second.requesterName)
        assertEquals("room:room-9:M2:G2", second.song.track.id)

        val third = orders[2]
        assertEquals("9:std3", third.id)
        assertEquals("房间成员", third.requesterName)

        // 空/无效载荷不崩溃；直接传 list 数组也可解析。
        assertTrue(ListenTogetherProtocol.parseSongOrders(null, "room-9").isEmpty())
        assertTrue(ListenTogetherProtocol.parseSongOrders(JSONObject(), "room-9").isEmpty())
        assertTrue(ListenTogetherProtocol.parseSongOrders("not json", "room-9").isEmpty())
        assertEquals(
            1,
            ListenTogetherProtocol.parseSongOrders(
                JSONArray("""[{"song_info":{"hash":"STD1","genting_hash":"G1","mixsongid":"M1"},"user_info":{"userid":1}}]"""),
                "room-9",
            ).size,
        )
    }

    @Test
    fun updateChatBodyAndSwitchMessageFollowSwitchSemantics() {
        val session = KugouSession(token = "T", userId = 42L, nickname = "房主")
        val open = ListenTogetherProtocol.updateChatBody(session, "room-9", allowChat = true)
        assertEquals(42L, open.getLong("userid"))
        assertEquals("T", open.getString("token"))
        assertEquals("1009", open.getString("biz"))
        assertEquals("room-9", open.getString("groupid"))
        assertEquals(1, open.getJSONObject("switch").getInt("chat"))

        val close = ListenTogetherProtocol.updateChatBody(session, "room-9", allowChat = false)
        assertEquals(2, close.getJSONObject("switch").getInt("chat"))
        assertEquals("room-9", close.getString("groupid"))

        val message = ListenTogetherProtocol.chatSwitchMessage("room-9", 42L, "房主", false, 1_700_000_000_000L)
        assertEquals("chat-switch:room-9:2:1700000000000", message.id)
        assertEquals("42", message.userId)
        assertEquals("房主", message.nickname)
        assertEquals(821, message.type)
        assertEquals("已关闭聊天", message.text)
        assertEquals(1_700_000_000_000L, message.sentAtMs)
        assertTrue(message.system)
        assertEquals(
            "已开启聊天",
            ListenTogetherProtocol.chatSwitchMessage("room-9", 42L, "房主", true, 1L).text,
        )
    }

    @Test
    fun roomListQueryCarriesTagAndHistoryQueryUsesLastId() {
        assertEquals("", ListenTogetherProtocol.musicRoomListQuery(1, 20)["tags"])
        assertEquals("29:治愈", ListenTogetherProtocol.musicRoomListQuery(2, 20, "29:治愈")["tags"])
        assertEquals("1", ListenTogetherProtocol.musicRoomListQuery(2, 20, "29:治愈")["page"])
        assertEquals(mapOf("last_id" to "0"), ListenTogetherProtocol.musicRoomHistoryQuery())
        assertEquals(mapOf("last_id" to "120"), ListenTogetherProtocol.musicRoomHistoryQuery(120L))
        assertEquals(mapOf("last_id" to "0"), ListenTogetherProtocol.musicRoomHistoryQuery(-5L))
        assertEquals("/youth/v1/genting/history", ListenTogetherProtocol.MUSIC_HISTORY)
    }

    @Test
    fun roomParsesMusicStyleListAndDelimitedFallback() {
        val fromList = ListenTogetherProtocol.parseRoom(
            JSONObject(
                """
                {
                  "room_id": "r1",
                  "room_name": "风格列表房",
                  "room_type": 0,
                  "tag_list": [{"tag_id": 7, "tag_name": "摇滚"}],
                  "music_style_list": [{"music_style_id": 29, "music_style_name": "治愈"}]
                }
                """,
            ),
        )!!
        assertEquals(listOf("摇滚"), fromList.tags.map { it.name })
        assertEquals(listOf(ListenTogetherTag("29", "治愈")), fromList.musicStyles)

        val fromDelimited = ListenTogetherProtocol.parseRoom(
            JSONObject(
                """
                {
                  "room_id": "r2",
                  "room_name": "分隔风格房",
                  "room_type": 0,
                  "music_style": "5,10,99",
                  "tag_list": [{"tag_id": 99, "tag_name": "自定义"}]
                }
                """,
            ),
        )!!
        assertEquals(
            listOf("杂食", "轻音乐", "自定义"),
            fromDelimited.musicStyles.map { it.name },
        )
        assertEquals(
            listOf("5", "10", "99"),
            fromDelimited.musicStyles.map { it.id },
        )
        assertTrue(
            ListenTogetherProtocol.parseRoom(JSONObject("""{"room_id":"r3","room_type":0}"""))!!.musicStyles.isEmpty(),
        )
    }

    @Test
    fun roomTagsCountsAndFilteringFollowDesktopSemantics() {
        val rooms = listOf(
            ListenTogetherProtocol.parseRoom(
                JSONObject(
                    """
                    {
                      "room_id": "a", "room_name": "夜跑电台", "room_type": 0,
                      "user_info": {"userid": "u1", "nick_name": "房主甲"},
                      "song_info": {"song_name": "夜曲", "authors": [{"author_name": "周杰伦"}]},
                      "tag_list": [{"tag_id": 1, "tag_name": "运动"}],
                      "music_style_list": [{"music_style_id": 29, "music_style_name": "治愈"}]
                    }
                    """,
                ),
            )!!,
            ListenTogetherProtocol.parseRoom(
                JSONObject(
                    """
                    {
                      "room_id": "b", "room_name": "午后书房", "room_type": 0,
                      "user_info": {"userid": "u2", "nick_name": "房主乙"},
                      "song_info": {"song_name": "晴天", "authors": [{"author_name": "周杰伦"}]},
                      "tag_list": [{"tag_id": 1, "tag_name": "运动"}, {"tag_id": 2, "tag_name": "学习"}]
                    }
                    """,
                ),
            )!!,
        )
        val tags = ListenTogetherProtocol.roomTagCounts(rooms)
        assertEquals(3, tags.size)
        assertEquals(ListenTogetherProtocol.RoomTagCount("1:运动", "运动", 2), tags.first())
        assertEquals(listOf("学习", "治愈"), tags.drop(1).map { it.name })

        assertEquals(listOf("a", "b"), ListenTogetherProtocol.filterRooms(rooms, "").map { it.id })
        assertEquals(listOf("a"), ListenTogetherProtocol.filterRooms(rooms, "治愈").map { it.id })
        assertEquals(listOf("a"), ListenTogetherProtocol.filterRooms(rooms, "", "29:治愈").map { it.id })
        assertEquals(listOf("a", "b"), ListenTogetherProtocol.filterRooms(rooms, "", "1:运动").map { it.id })
        assertEquals(listOf("b"), ListenTogetherProtocol.filterRooms(rooms, "晴天").map { it.id })
        assertEquals(listOf("a"), ListenTogetherProtocol.filterRooms(rooms, "房主甲").map { it.id })
        assertEquals(listOf("b"), ListenTogetherProtocol.filterRooms(rooms, "学习").map { it.id })
        assertTrue(ListenTogetherProtocol.filterRooms(rooms, "不存在").isEmpty())
        assertTrue(ListenTogetherProtocol.filterRooms(rooms, "", "9:不存在").isEmpty())
    }

    @Test
    fun roomShareUrlAndTextMatchDesktopShareFormat() {
        val room = ListenTogetherRoom(id = "room-77", name = "周末 放松 (夜)", roomType = 0)
        val url = ListenTogetherProtocol.roomShareUrl(room)
        // 与桌面 buildShareUrl + buildShareWebUrl 一致：roomName 先经 URLSearchParams 编码，再随 target 二次编码。
        assertEquals(
            "https://mmlwryan.github.io/YanMusic/share/?target=" +
                "yanmusic%3A%2F%2Flisten-together%2Froom-77%3FroomType%3D0%26roomName%3D" +
                "%25E5%2591%25A8%25E6%259C%25AB%2B%25E6%2594%25BE%25E6%259D%25BE%2B" +
                "%2528%25E5%25A4%259C%2529",
            url,
        )
        assertEquals(
            "小明 给你分享了一起听「周末 放松 (夜)」，快去看看吧\n$url",
            ListenTogetherProtocol.roomShareText(room, "  小明 "),
        )
        assertEquals(
            "YanMusic 给你分享了一起听，快去看看吧\n${ListenTogetherProtocol.roomShareUrl(room.copy(name = ""))}",
            ListenTogetherProtocol.roomShareText(room.copy(name = ""), "  "),
        )
        assertEquals("", ListenTogetherProtocol.roomShareUrl(room.copy(id = "  ")))
        assertEquals("", ListenTogetherProtocol.roomShareText(room.copy(id = ""), "小明"))
    }
}
