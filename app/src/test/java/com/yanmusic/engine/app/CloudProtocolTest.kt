package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudProtocolTest {
    @Test
    fun mapsCloudPageSongsCapacityAndFileIds() {
        val root = JSONObject(
            """
            {"status":1,"data":{
              "list_count": 5,
              "max_size": "1073741824",
              "availble_size": 500,
              "list": [
                {
                  "songname": "云盘歌曲.mp3",
                  "singername": "歌手甲",
                  "hash": "CLOUDHASH",
                  "kv_id": "9001",
                  "album_audio_id": 1234,
                  "duration": 210,
                  "albumname": "云盘专辑",
                  "cover": "http://img.example/cloud/{size}.jpg",
                  "audio_info": {"hash_320": "CLOUDHQ", "hash_flac": "CLOUDFLAC"}
                },
                {
                  "songname": "按毫秒时长",
                  "author_name": "歌手乙",
                  "audio_info": {"hash_128": "CLOUD2", "duration_128": 180000},
                  "timelen": 180000,
                  "album_name": "第二专辑",
                  "pic": "https://img.example/2.jpg"
                },
                {
                  "songname": "没有 hash 也没有文件 ID"
                },
                {
                  "songname": "只有文件 ID",
                  "kv_id": 777,
                  "singername": "歌手丙"
                }
              ]
            }}
            """.trimIndent(),
        )
        val page = CloudProtocol.parseList(root)
        assertEquals(5, page.total)
        assertEquals(1_073_741_824L, page.capacityBytes)
        assertEquals(500L, page.availableBytes)
        assertEquals(3, page.songs.size)

        val first = page.songs[0]
        assertEquals("cloud:cloudhash", first.track.id)
        assertEquals("云盘歌曲", first.track.title)
        assertEquals("歌手甲", first.track.artist)
        assertEquals("云盘专辑", first.track.album)
        assertEquals(210_000L, first.track.durationMs)
        assertEquals("cloudhash", first.track.hash)
        assertEquals("cloudhq", first.track.highHash)
        assertEquals("cloudflac", first.track.losslessHash)
        assertEquals("https://img.example/cloud/400.jpg", first.track.coverUrl)
        assertEquals("9001", first.fileId)
        assertEquals("1234", first.track.albumAudioId)

        val second = page.songs[1]
        assertEquals("cloud:cloud2", second.track.id)
        assertEquals("按毫秒时长", second.track.title)
        assertEquals("歌手乙", second.track.artist)
        assertEquals(180_000L, second.track.durationMs)
        assertEquals("第二专辑", second.track.album)

        val fileOnly = page.songs[2]
        assertEquals("cloud:file:777", fileOnly.track.id)
        assertEquals("777", fileOnly.fileId)
        assertTrue(fileOnly.track.hash.isBlank())
        assertTrue(CloudProtocol.parseList(JSONObject("{}")).songs.isEmpty())
    }

    @Test
    fun cloudCryptoPrimitivesRoundTripAndRsaUsesLiteKeyLength() {
        val tempKey = "abcdef"
        val body = JSONObject().apply {
            put("page", 1)
            put("pagesize", 30)
            put("getkmr", 1)
        }.toString()
        val encrypted = KugouProtocol.aesCbcEncrypt(body, tempKey)
        val decrypted = KugouProtocol.aesCbcDecrypt(Base64.getDecoder().decode(encrypted), tempKey)
        assertEquals(body, decrypted)

        val p = KugouProtocol.rsaEncrypt2(
            JSONObject().apply {
                put("aes", tempKey)
                put("uid", 123L)
                put("token", "test-token")
            }.toString(),
        )
        assertEquals(256, p.length)
        assertTrue(p.all { it in '0'..'9' || it in 'A'..'F' })
        assertFalse(p.isBlank())
    }

    @Test
    fun formatBytesFollowsDesktopUnitsAndDecimalRules() {
        assertEquals("0 B", CloudFormat.formatBytes(0))
        assertEquals("999 B", CloudFormat.formatBytes(999))
        assertEquals("1.00 KB", CloudFormat.formatBytes(1024))
        assertEquals("10.0 KB", CloudFormat.formatBytes(10 * 1024))
        assertEquals("100 KB", CloudFormat.formatBytes(100 * 1024))
        assertEquals("1.00 GB", CloudFormat.formatBytes(1_073_741_824L))
        assertEquals("1.00 TB", CloudFormat.formatBytes(1_099_511_627_776L))
    }

    @Test
    fun cloudUrlAcceptsDataStringOrArrayAndRejectsNonHttp() {
        assertEquals(
            "https://cdn.example/song.mp3",
            CloudProtocol.parseUrl(JSONObject("""{"status":1,"data":{"url":"https://cdn.example/song.mp3"}}""")),
        )
        val arrayRoot = JSONObject().put(
            "data",
            JSONObject().put(
                "url",
                org.json.JSONArray().put("https://cdn.example/a.flac").put("https://cdn.example/b.mp3"),
            ),
        )
        assertEquals("https://cdn.example/a.flac", CloudProtocol.parseUrl(arrayRoot))
        assertEquals(
            "https://cdn.example/root.mp3",
            CloudProtocol.parseUrl(JSONObject("""{"url":"https://cdn.example/root.mp3"}""")),
        )
        assertNull(CloudProtocol.parseUrl(JSONObject("""{"data":{"url":"ftp://cdn.example/a.mp3"}}""")))
        assertNull(CloudProtocol.parseUrl(JSONObject("{}")))
    }

    @Test
    fun cloudUrlSignatureIsLowercaseMd5AndHashCaseInsensitive() {
        val upper = KugouProtocol.signCloudKey("ABCDEF")
        val lower = KugouProtocol.signCloudKey("abcdef")
        assertEquals(lower, upper)
        assertEquals(32, lower.length)
        assertTrue(lower.all { it in '0'..'9' || it in 'a'..'f' })
    }
}
