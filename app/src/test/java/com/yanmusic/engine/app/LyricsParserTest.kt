package com.yanmusic.engine.app

import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsParserTest {
    @Test
    fun krcDecoderStripsHeaderXorsAndInflates() {
        val krc = "[ti:合成测试]\n[0,1000]<0,500,0>第<500,500,0>一<1000,0,0>句"
        assertEquals(krc, LyricParser.decodeKrc(encodeKrc(krc)))
        assertNull(LyricParser.decodeKrc("这不是 base64"))
        assertNull(LyricParser.decodeKrc(Base64.getEncoder().encodeToString("wrong-header".toByteArray())))
    }

    @Test
    fun krcParsesTimedLinesAndAlignsTranslationsByLineIndex() {
        val translation = """{"content":[{"lyricContent":[["第一行翻译"],["第二行翻译"]],"type":1,"language":0}],"version":1}"""
        val language = Base64.getEncoder().encodeToString(translation.toByteArray(Charsets.UTF_8))
        val krc = """
            [ti:合成测试]
            [ar:测试歌手]
            [language:$language]
            [0,1000]<0,500,0>第<500,500,0>一<1000,0,0>句
            [1500,1000]<0,1000,0>第<1000,0,0>二<1500,0,0>句
        """.trimIndent()
        val lines = LyricParser.parseKrc(krc)
        assertEquals(
            listOf(
                LyricLine(
                    0L, "第一句", "第一行翻译",
                    characters = chars(
                        Triple(0L, 500L, "第"),
                        Triple(500L, 500L, "一"),
                        Triple(1_000L, 0L, "句"),
                    ),
                ),
                LyricLine(
                    1_500L, "第二句", "第二行翻译",
                    characters = chars(
                        Triple(1_500L, 1_000L, "第"),
                        Triple(2_500L, 0L, "二"),
                        Triple(3_000L, 0L, "句"),
                    ),
                ),
            ),
            lines,
        )
    }

    @Test
    fun krcParsesTranslationAndRomanizationSectionsByType() {
        val languageData = """{"content":[{"lyricContent":[["romaji one"],["romaji two"]],"type":0,"language":0},{"lyricContent":[["第一行翻译"],["第二行翻译"]],"type":1,"language":0}],"version":1}"""
        val language = Base64.getEncoder().encodeToString(languageData.toByteArray(Charsets.UTF_8))
        val lines = LyricParser.parseKrc(
            """
            [language:$language]
            [0,1000]<0,500,0>第<500,500,0>一<1000,0,0>句
            [1500,1000]<0,1000,0>第<1000,0,0>二<1500,0,0>句
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                LyricLine(
                    0L, "第一句", "第一行翻译", "romaji one",
                    characters = chars(
                        Triple(0L, 500L, "第"),
                        Triple(500L, 500L, "一"),
                        Triple(1_000L, 0L, "句"),
                    ),
                ),
                LyricLine(
                    1_500L, "第二句", "第二行翻译", "romaji two",
                    characters = chars(
                        Triple(1_500L, 1_000L, "第"),
                        Triple(2_500L, 0L, "二"),
                        Triple(3_000L, 0L, "句"),
                    ),
                ),
            ),
            lines,
        )
    }

    @Test
    fun misalignedRomanizationIsHiddenIndependentlyOfTranslation() {
        val mismatched = """{"content":[{"lyricContent":[["只有一行音译"]],"type":0},{"lyricContent":[["第一行翻译"],["第二行翻译"]],"type":1}],"version":1}"""
        val language = Base64.getEncoder().encodeToString(mismatched.toByteArray(Charsets.UTF_8))
        val mismatchedLines = LyricParser.parseKrc(
            """
            [language:$language]
            [0,1000]<0,1000,0>第一句
            [1000,1000]<0,1000,0>第二句
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                LyricLine(
                    0L, "第一句", "第一行翻译", "",
                    characters = chars(Triple(0L, 1_000L, "第一句")),
                ),
                LyricLine(
                    1_000L, "第二句", "第二行翻译", "",
                    characters = chars(Triple(1_000L, 1_000L, "第二句")),
                ),
            ),
            mismatchedLines,
        )

        val romanOnly = """{"content":[{"lyricContent":[["romaji one"],["romaji two"]],"type":0}],"version":1}"""
        val romanLanguage = Base64.getEncoder().encodeToString(romanOnly.toByteArray(Charsets.UTF_8))
        val romanLines = LyricParser.parseKrc(
            """
            [language:$romanLanguage]
            [0,1000]<0,1000,0>第一句
            [1000,1000]<0,1000,0>第二句
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                LyricLine(
                    0L, "第一句", "", "romaji one",
                    characters = chars(Triple(0L, 1_000L, "第一句")),
                ),
                LyricLine(
                    1_000L, "第二句", "", "romaji two",
                    characters = chars(Triple(1_000L, 1_000L, "第二句")),
                ),
            ),
            romanLines,
        )
    }

    @Test
    fun krcParsesPerCharacterTimingsAndRejectsMismatchedCharacters() {
        val lines = LyricParser.parseKrc("[100,1000]<0,300,0>A&amp;<300,400,0>B<700,300,0>C")
        val line = lines.single()
        assertEquals("A&BC", line.text)
        assertEquals(listOf("A&", "B", "C"), line.characters.map { it.text })
        assertEquals(listOf(100L, 400L, 800L), line.characters.map { it.startMs })
        assertEquals(listOf(300L, 400L, 300L), line.characters.map { it.durationMs })

        val plain = LyricParser.parseKrc("[0,1000]普通歌词")
        assertEquals("普通歌词", plain.single().text)
        assertTrue(plain.single().characters.isEmpty())

        val mismatched = LyricParser.parseKrc("[0,1000]前缀<100,500,0>后")
        assertEquals("前缀后", mismatched.single().text)
        assertTrue(mismatched.single().characters.isEmpty())
    }

    @Test
    fun missingOrMisalignedTranslationIsHiddenRatherThanAttachedToWrongLine() {
        val noTranslation = LyricParser.parseKrc("[0,1000]<0,500,0>有词")
        assertEquals(
            listOf(
                LyricLine(
                    0L, "有词", "",
                    characters = chars(Triple(0L, 500L, "有词")),
                ),
            ),
            noTranslation,
        )

        val mismatched = """{"content":[{"lyricContent":[["只有一行"]],"type":1,"language":0}],"version":1}"""
        val language = Base64.getEncoder().encodeToString(mismatched.toByteArray(Charsets.UTF_8))
        val lines = LyricParser.parseKrc(
            """
            [language:$language]
            [0,1000]<0,1000,0>第一句
            [1000,1000]<0,1000,0>第二句
            """.trimIndent(),
        )
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.translation.isEmpty() })
    }

    @Test
    fun krcSkipsEmptyTimedPlaceholderAndCapsExtremelyLongLines() {
        val longText = "长".repeat(2_500)
        val lines = LyricParser.parseKrc(
            "[0,10]<0,10,0>\n[100,100]<0,100,0>$longText",
        )
        assertEquals(1, lines.size)
        assertEquals(2_000, lines.single().text.length)
    }

    @Test
    fun lrcOffsetKeepsExistingBehaviorAndActiveLineRecalculatesAtSeekBoundaries() {
        val lines = LyricParser.parseLrc(
            """
            [offset:500]
            [00:01.00]第一句
            [00:05.00]第二句
            [00:10.000]第三句
            """.trimIndent(),
        )
        assertEquals(listOf(1_500L, 5_500L, 10_500L), lines.map { it.timeMs })
        assertEquals(-1, LyricParser.activeLyricIndex(lines, 1_499L))
        assertEquals(0, LyricParser.activeLyricIndex(lines, 1_500L))
        assertEquals(0, LyricParser.activeLyricIndex(lines, 5_499L))
        assertEquals(1, LyricParser.activeLyricIndex(lines, 5_500L))
        assertEquals(1, LyricParser.activeLyricIndex(lines, 10_499L))
        assertEquals(2, LyricParser.activeLyricIndex(lines, 10_500L))
        assertEquals(2, LyricParser.activeLyricIndex(lines, 99_000L))
    }

    @Test
    fun pureMusicHintsAndPlaceholderLyricsAreDistinguishedFromRealLyrics() {
        assertTrue(LyricParser.isInstrumentalLines(listOf(LyricLine(0L, "纯音乐，请欣赏"))))
        assertTrue(LyricParser.isInstrumentalLines(listOf(LyricLine(0L, "Instrumental"))))
        assertFalse(
            LyricParser.isInstrumentalLines(
                listOf(LyricLine(0L, "纯音乐，请欣赏"), LyricLine(1_000L, "真正的第一句")),
            ),
        )
        assertTrue(
            LyricParser.looksLikeInstrumentalTrack(
                Track(id = "k:1", title = "夜的钢琴曲5", artist = "石进", hash = "h"),
            ),
        )
        assertTrue(
            LyricParser.looksLikeInstrumentalTrack(
                Track(id = "k:2", title = "晴天 (伴奏)", artist = "周杰伦", hash = "h"),
            ),
        )
        assertFalse(
            LyricParser.looksLikeInstrumentalTrack(
                Track(id = "k:3", title = "晴天", artist = "周杰伦", hash = "h"),
            ),
        )
    }

    @Test
    fun matcherPrefersIdentityThenDurationAndRejectsWrongSongsOrCovers() {
        val track = Track(
            id = "kugou:test",
            title = "晴天",
            artist = "周杰伦",
            durationMs = 269_000L,
            hash = "test",
        )
        val candidates = listOf(
            LyricCandidate("hjt", "key-hjt", "周杰伦 - 晴天", "hjt", 269_944L, score = 90, krcType = 2),
            LyricCandidate("cover", "key-cover", "晴天", "小安逸", 269_784L, score = 80),
            LyricCandidate("right", "key-right", "晴天", "周杰伦", 269_792L, score = 60, krcType = 1),
            LyricCandidate("wrong", "key-wrong", "June", "arkady sevidov", 320_317L, score = 100),
        )
        assertEquals(listOf("right"), LyricMatcher.select(track, candidates).map { it.id })

        // 只有同名翻唱/错歌时宁可为空，不能取第二名。
        assertTrue(LyricMatcher.select(track, candidates.filter { it.id != "right" }).isEmpty())
    }

    @Test
    fun matcherNormalizesVersionSuffixesAndSupportsMultipleArtists() {
        val track = Track(
            id = "kugou:lemon",
            title = "Lemon (TV Size)",
            artist = "米津玄師",
            durationMs = 255_000L,
            hash = "lemon",
        )
        val candidate = LyricCandidate(
            id = "lemon",
            accessKey = "key",
            song = "Lemon",
            singer = "米津玄師",
            durationMs = 255_582L,
            krcType = 2,
        )
        assertEquals(listOf("lemon"), LyricMatcher.select(track, listOf(candidate)).map { it.id })

        val duet = track.copy(
            title = "合唱曲",
            artist = "周杰伦、费玉清",
            durationMs = 240_000L,
        )
        val duetCandidate = LyricCandidate(
            id = "duet",
            accessKey = "key",
            song = "合唱曲",
            singer = "费玉清 / 周杰伦",
            durationMs = 240_400L,
        )
        assertEquals(listOf("duet"), LyricMatcher.select(duet, listOf(duetCandidate)).map { it.id })
    }

    @Test
    fun matcherAcceptsTraditionalSimplifiedArtistVariant() {
        val track = Track(
            id = "kugou:lemon-live",
            title = "Lemon (Live)",
            artist = "米津玄師",
            durationMs = 166_000L,
            hash = "lemon-live",
        )
        val candidate = LyricCandidate(
            id = "lemon-live",
            accessKey = "key",
            song = "Lemon (Live｜live)",
            singer = "米津玄师",
            durationMs = 166_896L,
            krcType = 1,
        )
        assertEquals(listOf("lemon-live"), LyricMatcher.select(track, listOf(candidate)).map { it.id })
    }

    @Test
    fun matcherPrefersHigherUpstreamScoreWithinTolerance() {
        // 真实 Shape of You 候选：上游 score 60 的带翻译 KRC 比 score 50 的无翻译版本更完整，
        // 两者时长都在容差内，不能只按 duration 的几十毫秒差把完整版本排掉。
        val track = Track(
            id = "kugou:shape",
            title = "Shape of You",
            artist = "Ed Sheeran",
            durationMs = 263_000L,
            hash = "shape",
        )
        val moreComplete = LyricCandidate(
            id = "top",
            accessKey = "key-top",
            song = "Shape of you",
            singer = "Ed Sheeran",
            durationMs = 263_385L,
            score = 60,
            krcType = 1,
        )
        val closer = LyricCandidate(
            id = "closer",
            accessKey = "key-closer",
            song = "Shape Of You",
            singer = "Ed Sheeran",
            durationMs = 263_031L,
            score = 50,
            krcType = 1,
        )
        assertEquals(
            listOf("top", "closer"),
            LyricMatcher.select(track, listOf(closer, moreComplete)).map { it.id },
        )
    }

    @Test
    fun matcherUsesStrictDurationGateWhenArtistIsUnknown() {
        val track = Track(
            id = "kugou:unknown",
            title = "合成的歌",
            artist = "未知歌手",
            durationMs = 200_000L,
            hash = "unknown",
        )
        fun candidate(id: String, duration: Long) = LyricCandidate(
            id = id,
            accessKey = "key-$id",
            song = "合成的歌",
            singer = "某位歌手",
            durationMs = duration,
        )
        assertEquals(
            listOf("close"),
            LyricMatcher.select(track, listOf(candidate("close", 201_900L), candidate("far", 202_500L)))
                .map { it.id },
        )
        assertTrue(LyricMatcher.select(track, listOf(candidate("far", 202_500L))).isEmpty())
    }

    @Test
    fun matcherRejectsKnownArtistMismatchAndOutOfToleranceDuration() {
        val track = Track(
            id = "kugou:jay",
            title = "晴天",
            artist = "周杰伦",
            durationMs = 269_000L,
            hash = "jay",
        )
        val otherArtist = LyricCandidate(
            id = "other",
            accessKey = "key",
            song = "晴天",
            singer = "翻唱歌手",
            durationMs = 269_100L,
        )
        assertTrue(LyricMatcher.select(track, listOf(otherArtist)).isEmpty())

        val tooLong = LyricCandidate(
            id = "long",
            accessKey = "key",
            song = "晴天",
            singer = "周杰伦",
            durationMs = 284_000L,
        )
        assertTrue(LyricMatcher.select(track, listOf(tooLong)).isEmpty())

        val blankIds = LyricCandidate("", "", "晴天", "周杰伦", 269_000L)
        assertTrue(LyricMatcher.select(track, listOf(blankIds)).isEmpty())
    }

    @Test
    fun parserOutputCanRoundTripThroughLyricCacheWithTranslations() {
        val root = java.nio.file.Files.createTempDirectory("yan-lyrics-roundtrip").toFile()
        try {
            val cache = LyricCache(root, maxEntries = 4, ttlMs = 60_000L)
            val track = Track(id = "k", title = "t", artist = "a", hash = "HASH", durationMs = 1_234L)
            val key = assertNotNull(cache.keyFor(track))
            val lines = listOf(
                LyricLine(
                    0L, "第一句", "translation one", "romaji one",
                    characters = chars(Triple(0L, 250L, "第"), Triple(250L, 750L, "一句")),
                ),
                LyricLine(1_000L, "第二句", ""),
            )
            assertTrue(cache.put(key, LyricLoadState.LOADED, lines))
            val hit = cache.get(key)
            assertNotNull(hit)
            assertEquals(lines, hit.lines)
            assertEquals("HASH:1234".lowercase(), key)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun chars(vararg values: Triple<Long, Long, String>): List<LyricChar> =
        values.map { LyricChar(startMs = it.first, durationMs = it.second, text = it.third) }

    private fun encodeKrc(text: String): String {
        val key = byteArrayOf(
            64, 71, 97, 119, 94, 50, 116, 71,
            81, 54, 49, 45, 206.toByte(), 210.toByte(), 110, 105,
        )
        val deflater = Deflater()
        deflater.setInput(text.toByteArray(Charsets.UTF_8))
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val buffer = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buffer)
            compressed.write(buffer, 0, count)
        }
        deflater.end()
        val bytes = compressed.toByteArray()
        for (index in bytes.indices) {
            bytes[index] = (bytes[index].toInt() xor key[index % key.size].toInt()).toByte()
        }
        val payload = ByteArrayOutputStream()
        payload.write("krc1".toByteArray(Charsets.UTF_8))
        payload.write(bytes)
        return Base64.getEncoder().encodeToString(payload.toByteArray())
    }
}
