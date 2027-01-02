package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MvProtocolTest {
    private fun versionsRoot(): JSONObject = JSONObject(
        """
        {
          "status": 1,
          "error_code": 0,
          "data": [[
            {
              "is_recommend": 1,
              "authors": [
                { "author_id": 4204976, "author_name": "Pham Dinh Thai Ngan" },
                { "author_id": 4204976, "author_name": "Pham Dinh Thai Ngan" },
                { "author_id": 1, "author_name": "  第二作者  " }
              ],
              "hot": 5,
              "hit": 69,
              "video_id": 19662086,
              "hdpic": "http://imge.kugou.com/mvhdpic/{size}/20261215/20261215211526476376.jpg",
              "h264": {
                "fhd_hash": "",
                "hd_hash": "FFD07D0F4E0AC3A08B547CC05092062D",
                "hd_width": 1280, "hd_height": 720, "hd_bitrate": 2140767, "hd_filesize": 60613683,
                "qhd_hash": "C5EE2967803039715F03C8B09D041893",
                "qhd_width": 960, "qhd_height": 540, "qhd_bitrate": 1136867, "qhd_filesize": 32189256,
                "sd_hash": "E0D2CEF4AF80BC01FD716E1243AD33C0",
                "sd_width": 768, "sd_height": 432, "sd_bitrate": 636255, "sd_filesize": 18014932,
                "ld_hash": "93206893148FDAD4CCEF6FD5C192E6E3",
                "ld_width": 480, "ld_height": 270, "ld_bitrate": 536753, "ld_filesize": 15197625
              },
              "h265": { "hd_hash": "", "fhd_hash": "", "qhd_hash": "", "sd_hash": "", "ld_hash": "" },
              "mkv": {
                "qhd_hash": "A8A24CAA0054DA62259C4590A9984B65",
                "qhd_width": 960, "qhd_height": 540, "qhd_bitrate": 1125595, "qhd_filesize": 31879262,
                "sd_hash": "752C06E5A8594E7F059CFBD94BEE0134",
                "sd_width": 768, "sd_height": 432, "sd_bitrate": 625168, "sd_filesize": 17706095
              },
              "singer": "Pham Dinh Thai Ngan",
              "album_audio_id": 1002318476,
              "mv_name": "Lôve",
              "duration": 226511,
              "publish_time": "2026-12-12 00:00:00",
              "play_times": 69,
              "collection_total": 12,
              "download_total": 3,
              "tags": [ { "tag_id": 18, "tag_name": "官方版" }, { "tag_id": 18, "tag_name": "官方版" } ],
              "topic": "电影主题曲",
              "remark": "官方 MV",
              "desc": "MV 简介文本"
            }
          ]]
        }
        """.trimIndent(),
    )

    @Test
    fun parseMvVersionsMapsRecordAndPicksHighestCodecSource() {
        val versions = MvProtocol.parseMvVersions(versionsRoot())
        assertEquals(1, versions.size)
        val meta = versions.single()
        assertEquals("19662086", meta.id)
        // KMR 版本记录本身不带顶层 hash（与桌面 mapVideoMetaList 一致），片源 hash 决定播放地址
        assertEquals("", meta.hash)
        assertEquals("Lôve", meta.title)
        assertEquals("Pham Dinh Thai Ngan / 第二作者", meta.artistLine)
        assertEquals("https://imge.kugou.com/mvhdpic/400/20261215/20261215211526476376.jpg", meta.coverUrl)
        assertEquals(226_511L, meta.durationMs)
        assertEquals(69L, meta.playCount)
        assertEquals("2026-12-12", meta.publishDate)
        assertEquals(listOf("官方版"), meta.tags)
        assertEquals(listOf("电影主题曲", "官方 MV"), meta.editionTags)
        assertEquals("MV 简介文本", meta.description)
        assertEquals(12L, meta.collectionCount)
        assertEquals(3L, meta.downloadCount)
        assertTrue(meta.recommend)
        assertEquals("1002318476", meta.albumAudioId)
        assertEquals("Pham Dinh Thai Ngan", meta.artistName)

        // h265 没有可用 hash，回退 h264 的 hd（fhd 为空）：720P H.264 1280×720
        val source = meta.sources.single()
        assertEquals("FFD07D0F4E0AC3A08B547CC05092062D", source.hash)
        assertEquals("720P", source.label)
        assertEquals("H.264", source.codec)
        assertEquals(1280, source.width)
        assertEquals(720, source.height)
        assertEquals(2140767L, source.bitrate)
        assertEquals(60613683L, source.size)
        assertEquals(listOf("H.264", "1280×720", "2141 kbps", "57.8 MB"), source.badges)
    }

    @Test
    fun parseMvVersionsFallsBackToMkvWhenH264Missing() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": [[
                {
                  "hash": "FALLBACKHASH",
                  "mv_name": "无 H264 版本",
                  "mkv": {
                    "sd_hash": "752C06E5A8594E7F059CFBD94BEE0134",
                    "sd_width": 768, "sd_height": 432, "sd_bitrate": 625168, "sd_filesize": 17706095
                  }
                }
              ]]
            }
            """.trimIndent(),
        )
        val meta = MvProtocol.parseMvVersions(root).single()
        assertEquals("FALLBACKHASH", meta.hash)
        assertEquals("MKV", meta.sources.single().codec)
        assertEquals("432P", meta.sources.single().label)
        assertFalse(meta.recommend)
        assertEquals("", meta.publishDate)
    }

    @Test
    fun parseMvVersionsHandlesFlatDataAndEmptyPayload() {
        val flat = JSONObject(
            """
            { "status": 1, "data": [ { "mv_name": "扁平结构", "hash": "H1" } ] }
            """.trimIndent(),
        )
        assertEquals("扁平结构", MvProtocol.parseMvVersions(flat).single().title)
        assertTrue(MvProtocol.parseMvVersions(JSONObject("""{"status":0}""")).isEmpty())
        assertTrue(MvProtocol.parseMvVersions(JSONObject("""{"status":1,"data":[]}""")).isEmpty())
    }

    @Test
    fun parsePrivilegeSourcesMapsLevelAndInfo() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": [
                {
                  "hash": "752C06E5A8594E7F059CFBD94BEE0134",
                  "level": 2,
                  "info": { "filesize": 17706095, "bitrate": 625168 }
                },
                { "hash": "SECOND", "level": 5 }
              ]
            }
            """.trimIndent(),
        )
        val sources = MvProtocol.parsePrivilegeSources(root)
        // 桌面 slice(0, 1)：只取第一条
        assertEquals(1, sources.size)
        val source = sources.single()
        assertEquals("752C06E5A8594E7F059CFBD94BEE0134", source.hash)
        assertEquals("432P", source.label)
        assertEquals("MP4", source.codec)
        assertEquals(625168L, source.bitrate)
        assertEquals(17706095L, source.size)
        assertEquals(listOf("MP4", "625 kbps", "16.9 MB"), source.badges)

        assertTrue(MvProtocol.parsePrivilegeSources(JSONObject("""{"status":1,"data":[]}""")).isEmpty())
        assertTrue(MvProtocol.parsePrivilegeSources(JSONObject("""{"status":0}""")).isEmpty())
    }

    @Test
    fun levelLabelCoversAllDesktopLevels() {
        assertEquals("1080P", MvProtocol.levelLabel(5))
        assertEquals("720P", MvProtocol.levelLabel(4))
        assertEquals("540P", MvProtocol.levelLabel(3))
        assertEquals("432P", MvProtocol.levelLabel(2))
        assertEquals("270P", MvProtocol.levelLabel(1))
        assertEquals("等级 9", MvProtocol.levelLabel(9))
    }

    @Test
    fun mergeSourcesDedupesByHashAndSortsByPixelsThenBitrate() {
        val codecSource = MvSource(
            hash = "FFD07D0F4E0AC3A08B547CC05092062D",
            label = "720P",
            codec = "H.264",
            width = 1280,
            height = 720,
            bitrate = 2140767L,
            size = 60613683L,
        )
        val privilegeSource = MvSource(
            hash = "752C06E5A8594E7F059CFBD94BEE0134",
            label = "432P",
            codec = "MP4",
            bitrate = 625168L,
            size = 17706095L,
        )
        val merged = MvProtocol.mergeSources(listOf(codecSource), listOf(privilegeSource))
        assertEquals(listOf("720P", "432P"), merged.map { it.label })
        assertEquals("H.264", merged[0].codec)

        // 同 hash：后到的特权片源覆盖标签与码率，保留先前的分辨率
        val sameHash = MvSource(
            hash = codecSource.hash.lowercase(),
            label = "432P",
            codec = "MP4",
            bitrate = 625168L,
            size = 17706095L,
        )
        val deduped = MvProtocol.mergeSources(listOf(codecSource), listOf(sameHash))
        assertEquals(1, deduped.size)
        assertEquals("432P", deduped.single().label)
        assertEquals("MP4", deduped.single().codec)
        assertEquals(1280, deduped.single().width)
        assertEquals(625168L, deduped.single().bitrate)

        // 相同像素数按码率降序
        val low = MvSource(hash = "A", label = "540P", width = 960, height = 540, bitrate = 100L)
        val high = MvSource(hash = "B", label = "540P", width = 960, height = 540, bitrate = 900L)
        assertEquals(listOf("B", "A"), MvProtocol.mergeSources(listOf(low, high)).map { it.hash })
    }

    @Test
    fun normalizePublishDateAcceptsDateTimeAndTimestamps() {
        assertEquals("2026-12-12", MvProtocol.normalizePublishDate("2026-12-12 00:00:00"))
        assertEquals("2026-01-05", MvProtocol.normalizePublishDate("2026/1/5 10:20:30"))
        assertEquals("", MvProtocol.normalizePublishDate("  "))
        assertEquals("", MvProtocol.normalizePublishDate("未知"))
        val seconds = MvProtocol.normalizePublishDate("1765478400")
        assertEquals(Regex("""\d{4}-\d{2}-\d{2}""").matches(seconds), true)
    }

    @Test
    fun parseMvsKeepsMixSongIdAsAlbumAudioId() {
        val root = JSONObject(
            """
            {
              "status": 1,
              "data": {
                "total": 1,
                "lists": [
                  {
                    "MvID": 19662086,
                    "MvHash": "752C06E5A8594E7F059CFBD94BEE0134",
                    "MvName": "Lôve",
                    "SingerName": "Pham Dinh Thai Ngan",
                    "Duration": 226,
                    "PublishDate": "2026-12-12 00:00:00",
                    "Pic": "20261215211526476376.jpg",
                    "MixSongID": "1002318476"
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val mv = SearchProtocol.parseMvs(root).items.single()
        assertEquals("1002318476", mv.albumAudioId)
        assertEquals("752c06e5a8594e7f059cfbd94bee0134", mv.hash)
        assertEquals("", SearchMv(id = "1", hash = "h", name = "n", artist = "a").albumAudioId)
    }
}
