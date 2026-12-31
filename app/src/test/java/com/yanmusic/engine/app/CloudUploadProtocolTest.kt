package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudUploadProtocolTest {
    private val device = KugouDevice(
        guid = "guid-test",
        mid = "mid-test",
        dev = "dev-test",
        mac = "00:00:00:00:00:00",
        webgl = "1",
        dfid = "dfid-test",
    )
    private val session = KugouSession(token = "test-token", userId = 4242L)
    private val hash = "0123456789abcdef0123456789abcdef"

    @Test
    fun extensionsAndPartCountsFollowDesktopRules() {
        assertEquals("flac", CloudUploadProtocol.normalizeExtension(".FLAC"))
        assertEquals("mp3", CloudUploadProtocol.normalizeExtension("mp3"))
        assertNull(CloudUploadProtocol.normalizeExtension("m4b"))
        assertNull(CloudUploadProtocol.normalizeExtension(null))

        assertEquals("flac", CloudUploadProtocol.extensionFor("Song.FLAC", null))
        assertEquals("mp3", CloudUploadProtocol.extensionFor("song", "audio/mpeg"))
        assertEquals("m4a", CloudUploadProtocol.extensionFor("song", "audio/mp4"))
        assertEquals("ogg", CloudUploadProtocol.extensionFor("song.", "audio/ogg"))
        assertNull(CloudUploadProtocol.extensionFor("song.m4b", "audio/mp4"))
        assertNull(CloudUploadProtocol.extensionFor("song", null))

        assertEquals(0, CloudUploadProtocol.partCount(0))
        assertEquals(1, CloudUploadProtocol.partCount(1))
        assertEquals(1, CloudUploadProtocol.partCount(1024L * 1024L))
        assertEquals(2, CloudUploadProtocol.partCount(1024L * 1024L + 1L))
        assertEquals(3, CloudUploadProtocol.partCount(2_500_000))
    }

    @Test
    fun progressFractionIsMonotonicAndDoneIsComplete() {
        val sequence = listOf(
            CloudUploadProgress(CloudUploadStage.AUTHORIZING),
            CloudUploadProgress(CloudUploadStage.INITIATING),
            CloudUploadProgress(CloudUploadStage.UPLOADING, 0, 10, 0, 10_000),
            CloudUploadProgress(CloudUploadStage.UPLOADING, 5, 10, 5_000, 10_000),
            CloudUploadProgress(CloudUploadStage.COMPLETING, 10, 10, 10_000, 10_000),
            CloudUploadProgress(CloudUploadStage.ADDING, 10, 10, 10_000, 10_000),
            CloudUploadProgress(CloudUploadStage.DONE, 10, 10, 10_000, 10_000),
        )
        var last = -1f
        for (item in sequence) {
            val fraction = item.fraction
            assertTrue(fraction >= last, "fraction decreased at ${item.stage}")
            assertTrue(fraction in 0f..1f)
            last = fraction
        }
        assertEquals(1f, sequence.last().fraction)
    }

    @Test
    fun uploadQueriesCarryDesktopFieldsAndValidSignature() {
        val auth = CloudUploadProtocol.authQuery(device, session, hash.uppercase(), 1_700_000_000L)
        assertEquals("musicclound", auth["bucket"])
        assertEquals(hash, auth["filename"])
        assertEquals("POST", auth["method"])
        assertEquals("1", auth["loginType"])
        assertEquals("1", auth["extranet"])
        assertEquals("3116", auth["appid"])
        assertEquals("11440", auth["clientver"])
        assertEquals("4242", auth["userid"])
        assertEquals("test-token", auth["token"])
        assertEquals("dfid-test", auth["dfid"])
        assertEquals("guid-test", auth["uuid"])
        assertEquals("1700000000", auth["clienttime"])
        assertEquals(
            KugouProtocol.md5Hex("3116musicclound8ae10344e9738dcb"),
            auth["buVerifyCode"],
        )
        assertSignature(auth)

        val init = CloudUploadProtocol.initQuery(device, session, hash, "flac", "auth-x", 1_700_000_000L)
        assertEquals("1", init["ssl"])
        assertEquals("flac", init["extendname"])
        assertEquals("auth-x", init["authorization"])
        assertSignature(init)

        val part = CloudUploadProtocol.partQuery(device, session, hash, 2, "up-1", "auth-x", 1_700_000_000L)
        assertEquals("2", part["partnumber"])
        assertEquals("up-1", part["upload_id"])
        assertEquals("1", part["body_empty"])
        assertEquals("auth-x", part["authorization"])
        assertSignature(part)

        val complete = CloudUploadProtocol.completeQuery(device, session, hash, 3, "up-1", "auth-x", 1_700_000_000L)
        assertEquals("3", complete["partnumber"])
        assertEquals(hash, complete["md5"])
        assertEquals("1", complete["if_id3"])
        assertEquals("up-1", complete["upload_id"])
        assertSignature(complete)
    }

    private fun assertSignature(params: Map<String, String>) {
        val signature = params["signature"] ?: error("missing signature")
        assertEquals(32, signature.length)
        assertTrue(signature.all { it in '0'..'9' || it in 'a'..'f' })
        val unsigned = params.filterKeys { it != "signature" }
        assertEquals(KugouProtocol.signatureAndroid(unsigned, ""), signature)
    }

    @Test
    fun authAndInitResponsesParseAndAvoidFakeSuccess() {
        assertEquals(
            "AUTH-X",
            CloudUploadProtocol.parseAuth(JSONObject("""{"data":{"authorization":"AUTH-X"}}""")),
        )
        assertNull(CloudUploadProtocol.parseAuth(JSONObject("{}")))
        assertNull(CloudUploadProtocol.parseAuth(JSONObject("""{"data":{"authorization":"  "}}""")))

        val uploadRoot = JSONObject(
            """{"data":{"upload_id":"up1","external_host":"up.example.com","x-bss-filename":"bss1"}}""",
        )
        val upload = CloudUploadProtocol.parseInit(uploadRoot, hash)
        assertEquals("up1", upload?.uploadId)
        assertEquals("up.example.com", upload?.externalHost)
        assertEquals("bss1", upload?.bssFileHash)
        assertEquals(false, upload?.instant)

        val instantRoot = JSONObject("""{"data":{"x-bss-filename":"bss2"}}""")
        val instant = CloudUploadProtocol.parseInit(instantRoot, hash)
        assertEquals(true, instant?.instant)
        assertEquals("", instant?.uploadId)
        assertEquals("bss2", instant?.bssFileHash)

        val noBssRoot = JSONObject("""{"data":{"upload_id":"up2","external_host":"up.example.com"}}""")
        val noBss = CloudUploadProtocol.parseInit(noBssRoot, hash)
        assertEquals(hash, noBss?.bssFileHash)
        assertEquals(false, noBss?.instant)

        assertNull(CloudUploadProtocol.parseInit(JSONObject("""{"data":{"upload_id":"up3"}}"""), hash))
        assertNull(CloudUploadProtocol.parseInit(JSONObject("""{"data":{}}"""), hash))
        assertNull(CloudUploadProtocol.parseInit(JSONObject("{}"), hash))

        assertEquals("http://up.example.com", CloudUploadProtocol.withProtocol("up.example.com"))
        assertEquals("http://up.example.com", CloudUploadProtocol.withProtocol("up.example.com/"))
        assertEquals("https://up.example.com", CloudUploadProtocol.withProtocol("https://up.example.com/"))
    }

    @Test
    fun addFilesBodyUsesNumbersAndRealBssHash() {
        val file = CloudUploadFile(
            title = "夜曲",
            author = "周杰伦",
            extension = "flac",
            md5 = hash,
            sizeBytes = 12_345_678L,
            durationMs = 233_000L,
        )
        val root = CloudUploadProtocol.addFilesBody(file, "bss-file-hash")
        assertEquals(0, root.getInt("list_ver"))
        val data = root.getJSONArray("data")
        assertEquals(1, data.length())
        val item = data.getJSONObject(0)
        assertEquals("夜曲", item.getString("name"))
        assertEquals("flac", item.getString("ext"))
        assertEquals("周杰伦", item.getString("author_name"))
        assertEquals("bss-file-hash", item.getString("hash"))
        assertEquals(hash, item.getString("hash_std"))
        assertEquals(0L, item.getLong("audio_id"))
        assertEquals(0L, item.getLong("album_audio_id"))
        assertEquals(4, item.getInt("bitrate"))
        assertEquals(12_345_678L, item.getLong("size"))
        assertEquals(233_000L, item.getLong("timelen"))
        assertTrue(item.get("size") is Number)
        assertTrue(item.get("timelen") is Number)
    }

    @Test
    fun md5AndChunkReadingHandleShortReadsAndEof() {
        val (md5, size) = CloudUploadProtocol.md5Stream(ByteArrayInputStream("hello".toByteArray()))
        assertEquals("5d41402abc4b2a76b9719d911017c592", md5)
        assertEquals(5L, size)

        val input = ByteArrayInputStream("abcde".toByteArray())
        assertEquals("abc", CloudUploadProtocol.readChunk(input, 3).toString(Charsets.UTF_8))
        assertEquals("de", CloudUploadProtocol.readChunk(input, 5).toString(Charsets.UTF_8))
        assertEquals(0, CloudUploadProtocol.readChunk(input, 5).size)
        assertEquals(0, CloudUploadProtocol.readChunk(input, 0).size)
    }
}
