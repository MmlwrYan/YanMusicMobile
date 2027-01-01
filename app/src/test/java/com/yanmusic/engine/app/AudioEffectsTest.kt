package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test

class AudioEffectsTest {
    @Test
    fun playbackRateNormalizesAndClamps() {
        assertEquals(1.0f, PlaybackRateSettings.normalize(1.0f))
        assertEquals(0.75f, PlaybackRateSettings.normalize(0.75f))
        assertEquals(1.25f, PlaybackRateSettings.normalize(1.25f))
        assertEquals(5.0f, PlaybackRateSettings.normalize(9.0f))
        assertEquals(0.1f, PlaybackRateSettings.normalize(0.01f))
        assertEquals(1.0f, PlaybackRateSettings.normalize(Float.NaN))
        assertEquals(1.0f, PlaybackRateSettings.normalize(Float.POSITIVE_INFINITY))
        assertTrue(PlaybackRateSettings.isDefault(1.0f))
        assertTrue(PlaybackRateSettings.isDefault(1.0f + 1e-5f))
        assertFalse(PlaybackRateSettings.isDefault(1.5f))
        assertFalse(PlaybackRateSettings.isDefault(0.75f))
    }

    @Test
    fun playbackRateDisplayMatchesDesktopFormatting() {
        assertEquals("1.0x", PlaybackRateSettings.display(1.0f))
        assertEquals("2.0x", PlaybackRateSettings.display(2.0f))
        assertEquals("0.5x", PlaybackRateSettings.display(0.5f))
        assertEquals("0.75x", PlaybackRateSettings.display(0.75f))
        assertEquals("1.25x", PlaybackRateSettings.display(1.25f))
        assertEquals("0.7x", PlaybackRateSettings.display(0.7f))
        assertEquals("5.0x", PlaybackRateSettings.display(5.0f))
        assertEquals(listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f), PlaybackRateSettings.PRESETS)
        assertEquals(10f, PlaybackRateSettings.toSlider(1.0f))
        assertEquals(8f, PlaybackRateSettings.toSlider(0.75f))
        assertEquals(1.3f, PlaybackRateSettings.fromSlider(13f))
        assertEquals(0.8f, PlaybackRateSettings.fromSlider(7.5f))
    }

    @Test
    fun equalizerPresetsAndNormalizationMatchDesktop() {
        assertEquals(10, EqualizerSettings.BAND_COUNT)
        assertEquals(
            listOf(60, 170, 310, 600, 1000, 3000, 6000, 12000, 14000, 16000),
            EqualizerSettings.BAND_FREQUENCIES,
        )
        assertEquals(8, EqualizerSettings.PRESETS.size)
        assertEquals(listOf("默认", "流行", "摇滚", "古典", "爵士", "电子", "重金属", "民谣"), EqualizerSettings.PRESETS.map { it.name })
        assertTrue(EqualizerSettings.PRESETS.all { it.gains.size == EqualizerSettings.BAND_COUNT })
        assertTrue(EqualizerSettings.isFlat(EqualizerSettings.FLAT))
        assertFalse(EqualizerSettings.isFlat(EqualizerSettings.PRESETS[1].gains))

        val normalized = EqualizerSettings.normalizeGains(listOf(99f, -99f, Float.NaN, 1.26f))
        assertEquals(10, normalized.size)
        assertEquals(12f, normalized[0])
        assertEquals(-12f, normalized[1])
        assertEquals(0f, normalized[2])
        assertEquals(1.3f, normalized[3])
        assertTrue(normalized.drop(4).all { it == 0f })

        val pop = EqualizerSettings.PRESETS.first { it.name == "流行" }
        assertTrue(EqualizerSettings.isPresetActive(pop.gains, pop))
        assertFalse(EqualizerSettings.isPresetActive(pop.gains, EqualizerSettings.PRESETS.first { it.name == "摇滚" }))
    }

    @Test
    fun equalizerEncodingRoundTripsAndFallsBackToFlat() {
        val rock = EqualizerSettings.PRESETS.first { it.name == "摇滚" }.gains
        val encoded = EqualizerSettings.encode(rock)
        assertEquals("5.0,4.0,3.0,0.0,-1.0,-1.0,0.0,3.0,4.0,5.0", encoded)
        assertEquals(rock, EqualizerSettings.decode(encoded))
        assertEquals(EqualizerSettings.FLAT, EqualizerSettings.decode(null))
        assertEquals(EqualizerSettings.FLAT, EqualizerSettings.decode(""))
        assertEquals(EqualizerSettings.FLAT, EqualizerSettings.decode("oops"))
        assertEquals(listOf(1f, 2f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), EqualizerSettings.decode("1.0,2.0"))
        assertEquals("+3.0", EqualizerSettings.formatGain(3f))
        assertEquals("-2.5", EqualizerSettings.formatGain(-2.5f))
        assertEquals("0.0", EqualizerSettings.formatGain(0f))
    }

    @Test
    fun equalizerHeadroomOnlyAppliesWhenBoosting() {
        assertEquals(0.0, EqualizerSettings.computeHeadroomGainDb(EqualizerSettings.FLAT))
        val cutOnly = listOf(-3f, -2f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        assertEquals(0.0, EqualizerSettings.computeHeadroomGainDb(cutOnly))

        val singleBoost = listOf(0f, 0f, 0f, 0f, 6f, 0f, 0f, 0f, 0f, 0f)
        val single = EqualizerSettings.computeHeadroomGainDb(singleBoost)
        assertTrue(single < 0.0, "提升应产生前级衰减")
        assertTrue(abs(single - -6.0) < 0.6, "单段 +6dB 的前级补偿应接近 -6dB，实际 $single")

        val allBoost = List(EqualizerSettings.BAND_COUNT) { 12f }
        val all = EqualizerSettings.computeHeadroomGainDb(allBoost)
        assertTrue(all <= -11.5, "全段 +12dB 的前级补偿不应高于 -11.5dB，实际 $all")
        assertTrue(all >= -40.0, "前级补偿不应无限衰减，实际 $all")

        val rock = EqualizerSettings.computeHeadroomGainDb(
            EqualizerSettings.PRESETS.first { it.name == "摇滚" }.gains,
        )
        assertTrue(rock < 0.0 && rock > -12.0, "摇滚预设的前级补偿应落在合理范围，实际 $rock")
    }

    @Test
    fun equalizerFilterChainMatchesMpvSyntax() {
        assertEquals("", EqualizerSettings.buildFilterChain(EqualizerSettings.FLAT))
        val pop = EqualizerSettings.PRESETS.first { it.name == "流行" }.gains
        val chain = EqualizerSettings.buildFilterChain(pop)
        assertTrue(chain.startsWith("volume=-"), chain)
        assertTrue(chain.contains("dB"), chain)
        assertEquals(8, Regex("equalizer=").findAll(chain).count())
        assertTrue(chain.contains("equalizer=f=60:g=3.0:w=1"), chain)
        assertTrue(chain.contains("equalizer=f=1000:g=-4.0:w=1"), chain)
        assertTrue(chain.contains("equalizer=f=16000:g=3.0:w=1"), chain)
    }

    @Test
    fun audioEffectRequestQualityMatchesServerMapping() {
        assertEquals(11, AudioEffect.entries.size)
        assertEquals("", AudioEffect.NONE.requestQuality)
        assertEquals("acappella", AudioEffect.VOCAL.requestQuality)
        assertEquals("acappella", AudioEffect.ACCOMPANIMENT.requestQuality)
        assertEquals("magic_piano", AudioEffect.PIANO.requestQuality)
        assertEquals("magic_subwoofer", AudioEffect.SUBWOOFER.requestQuality)
        assertEquals("magic_ancient", AudioEffect.ANCIENT.requestQuality)
        assertEquals("magic_surnay", AudioEffect.SURNAY.requestQuality)
        assertEquals("magic_dj", AudioEffect.DJ.requestQuality)
        assertEquals("viper_tape", AudioEffect.VIPER_TAPE.requestQuality)
        assertEquals("viper_atmos", AudioEffect.VIPER_ATMOS.requestQuality)
        assertEquals("viper_clear", AudioEffect.VIPER_CLEAR.requestQuality)
        assertTrue(AudioEffect.VOCAL.isVocalExtract)
        assertTrue(AudioEffect.ACCOMPANIMENT.isVocalExtract)
        assertFalse(AudioEffect.PIANO.isVocalExtract)
        assertEquals(AudioEffect.VIPER_TAPE, AudioEffect.fromKey("viper_tape"))
        assertEquals(AudioEffect.PIANO, AudioEffect.fromKey("PIANO"))
        assertEquals(AudioEffect.NONE, AudioEffect.fromKey(null))
        assertEquals(AudioEffect.NONE, AudioEffect.fromKey("unknown"))
    }

    @Test
    fun relateGoodsParsingAndQualityMatching() {
        val root = JSONObject().put(
            "data",
            JSONArray().put(
                JSONObject().put(
                    "relate_goods",
                    JSONArray()
                        .put(JSONObject().put("hash", "HASH128").put("quality", "128"))
                        .put(JSONObject().put("hash", "HASH320").put("quality", "320"))
                        .put(JSONObject().put("hash", "HASHFLAC").put("quality", "flac"))
                        .put(JSONObject().put("hash", "HASHHIGH").put("quality", "high").put("level", 6))
                        .put(JSONObject().put("hash", "HASHSUPER").put("quality", "super")),
                ),
            ),
        )
        val goods = AudioResolution.parseRelateGoods(root)
        assertEquals(5, goods.size)
        assertEquals("HASHFLAC", goods[2].hash)
        assertEquals(6, goods[3].level)
        assertEquals(emptyList(), AudioResolution.parseRelateGoods(null))
        assertEquals(emptyList(), AudioResolution.parseRelateGoods(JSONObject()))

        // relate_goods 挂在顶层或使用驼峰命名时同样能解析
        val flat = JSONObject().put(
            "relateGoods",
            JSONArray().put(JSONObject().put("hash", "ABC").put("quality", "FLAC")),
        )
        assertEquals(listOf(RelateGood("ABC", "flac", null)), AudioResolution.parseRelateGoods(flat))

        assertEquals(
            listOf(AudioQuality.STANDARD, AudioQuality.HIGH, AudioQuality.LOSSLESS, AudioQuality.HIRES, AudioQuality.SUPER),
            AudioResolution.availableQualities(goods),
        )
        assertTrue(AudioResolution.matchesQuality(RelateGood("x", "hq"), AudioQuality.HIGH))
        assertTrue(AudioResolution.matchesQuality(RelateGood("x", null, 5), AudioQuality.LOSSLESS))
        assertTrue(AudioResolution.matchesQuality(RelateGood("x", "hi-res"), AudioQuality.HIRES))
        assertTrue(AudioResolution.matchesQuality(RelateGood("x", "dsd"), AudioQuality.SUPER))
        assertFalse(AudioResolution.matchesQuality(RelateGood("x", "128"), AudioQuality.HIGH))
        assertTrue(AudioResolution.matchesQuality(RelateGood("x", "128"), AudioQuality.STANDARD))
        assertTrue(AudioResolution.hasQuality(goods, AudioQuality.STANDARD))

        assertEquals(
            listOf(AudioQuality.SUPER, AudioQuality.HIRES, AudioQuality.LOSSLESS, AudioQuality.HIGH, AudioQuality.STANDARD),
            AudioResolution.candidatesFor(AudioQuality.SUPER),
        )
        assertEquals(listOf(AudioQuality.LOSSLESS, AudioQuality.HIGH, AudioQuality.STANDARD), AudioResolution.candidatesFor(AudioQuality.LOSSLESS))
        assertEquals(listOf(AudioQuality.SUPER), AudioResolution.candidatesFor(AudioQuality.SUPER, compatibility = false))
    }

    @Test
    fun fallbackQualitiesFollowTrackMetadata() {
        val full = Track(id = "kugou:1", title = "歌", artist = "手", hash = "h", highHash = "h320", losslessHash = "hflac")
        assertEquals(
            listOf(AudioQuality.STANDARD, AudioQuality.HIGH, AudioQuality.LOSSLESS),
            AudioResolution.fallbackQualities(full),
        )
        assertEquals(listOf(AudioQuality.STANDARD), AudioResolution.fallbackQualities(full.copy(highHash = "", losslessHash = "")))
    }

    @Test
    fun qualityCandidatesPreferRelateGoodsHashes() {
        val track = Track(
            id = "kugou:a",
            title = "歌",
            artist = "歌手",
            hash = "H128",
            highHash = "H320",
            losslessHash = "HFLAC",
        )
        val goods = listOf(
            RelateGood(hash = "G128", quality = "128"),
            RelateGood(hash = "G320", quality = "320"),
            RelateGood(hash = "GFLAC", quality = "flac"),
        )
        val client = KugouClient()
        val lossless = client.qualityCandidates(track, AudioQuality.LOSSLESS, goods)
        assertEquals(
            listOf(
                QualityCandidate("flac", "gflac"),
                QualityCandidate("320", "g320"),
                QualityCandidate("128", "g128"),
                QualityCandidate("flac", "hflac"),
                QualityCandidate("320", "h320"),
                QualityCandidate("128", "h128"),
            ),
            lossless,
        )
        val high = client.qualityCandidates(track, AudioQuality.HIGH, goods)
        assertEquals(
            listOf(
                QualityCandidate("320", "g320"),
                QualityCandidate("128", "g128"),
                QualityCandidate("320", "h320"),
                QualityCandidate("128", "h128"),
            ),
            high,
        )
        val superQuality = client.qualityCandidates(track, AudioQuality.SUPER, goods)
        assertEquals(
            listOf(
                QualityCandidate("flac", "gflac"),
                QualityCandidate("320", "g320"),
                QualityCandidate("128", "g128"),
                QualityCandidate("flac", "hflac"),
                QualityCandidate("320", "h320"),
                QualityCandidate("128", "h128"),
            ),
            superQuality,
        )
    }
}
