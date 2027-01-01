package com.yanmusic.engine.app

import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class EqPreset(val name: String, val gains: List<Float>)

/**
 * 播放倍速：0.1x–5.0x，步长 0.1。
 * 语义与桌面端 `SpeedPopover.vue` / `usePlayerControls.ts` 一致：整数倍速显示一位小数（1.0x），
 * 其余去掉末尾 0（0.75x）；点击当前值重置为 1.0x。
 */
object PlaybackRateSettings {
    const val MIN = 0.1f
    const val MAX = 5.0f
    const val STEP = 0.1f
    const val DEFAULT = 1.0f
    val PRESETS: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)

    fun normalize(rate: Float): Float {
        if (!rate.isFinite()) return DEFAULT
        val clamped = rate.coerceIn(MIN, MAX)
        // 保留两位小数以容纳 0.75x / 1.25x 这类快捷档，滑杆步进仍为 0.1。
        return (clamped * 100f).roundToInt() / 100f
    }

    fun display(rate: Float): String {
        val normalized = normalize(rate)
        val text = if (abs(normalized - normalized.toInt()) < 0.001f) {
            String.format(Locale.US, "%.1f", normalized)
        } else {
            String.format(Locale.US, "%.2f", normalized).trimEnd('0')
        }
        return "${text}x"
    }

    fun toSlider(rate: Float): Float = (normalize(rate) * 10f).roundToInt().toFloat()

    fun fromSlider(value: Float): Float = normalize(value.roundToInt() / 10f)

    fun isDefault(rate: Float): Boolean = abs(normalize(rate) - DEFAULT) < 0.001f
}

/**
 * 10 段均衡器：频点、增益范围、预设与 headroom 前级补偿全部对齐桌面端。
 *
 * 频点表与桌面端 `src/main/mpv/eqHeadroom.ts` 的 `EQ_BAND_FREQUENCIES` 相同；
 * 多段同时提升时按级联频响峰值反相做前级衰减，避免滤波链内部削顶。
 */
object EqualizerSettings {
    val BAND_FREQUENCIES = listOf(60, 170, 310, 600, 1000, 3000, 6000, 12000, 14000, 16000)
    val BAND_LABELS = listOf("60", "170", "310", "600", "1k", "3k", "6k", "12k", "14k", "16k")
    const val BAND_COUNT = 10
    const val MIN_GAIN = -12f
    const val MAX_GAIN = 12f
    const val STEP = 0.1f
    const val WIDTH_Q = 1f
    const val REFERENCE_SAMPLE_RATE = 48000
    val FLAT: List<Float> = List(BAND_COUNT) { 0f }

    val PRESETS: List<EqPreset> = listOf(
        EqPreset("默认", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
        EqPreset("流行", listOf(3f, 2f, 0f, -2f, -4f, -4f, -2f, 0f, 2f, 3f)),
        EqPreset("摇滚", listOf(5f, 4f, 3f, 0f, -1f, -1f, 0f, 3f, 4f, 5f)),
        EqPreset("古典", listOf(4f, 3f, 2f, 1f, 0f, 0f, 1f, 2f, 3f, 4f)),
        EqPreset("爵士", listOf(3f, 2f, 1f, 2f, -1f, -1f, 0f, 1f, 2f, 3f)),
        EqPreset("电子", listOf(6f, 5f, 0f, -2f, -4f, 0f, 2f, 4f, 5f, 6f)),
        EqPreset("重金属", listOf(4f, 6f, 4f, 0f, -2f, 0f, 2f, 5f, 7f, 4f)),
        EqPreset("民谣", listOf(2f, 1f, 0f, 1f, 2f, 2f, 1f, 0f, 1f, 2f)),
    )

    fun normalizeGains(gains: List<Float>): List<Float> {
        if (gains.isEmpty()) return FLAT
        return List(BAND_COUNT) { index ->
            val raw = gains.getOrElse(index) { 0f }
            val safe = if (raw.isFinite()) raw else 0f
            val clamped = safe.coerceIn(MIN_GAIN, MAX_GAIN)
            ((clamped * 10f).roundToInt() / 10f).coerceIn(MIN_GAIN, MAX_GAIN)
        }
    }

    fun isFlat(gains: List<Float>): Boolean = normalizeGains(gains).all { abs(it) < 0.05f }

    fun isPresetActive(gains: List<Float>, preset: EqPreset): Boolean {
        val normalized = normalizeGains(gains)
        return normalized.indices.all { abs(normalized[it] - preset.gains[it]) < 0.05f }
    }

    fun encode(gains: List<Float>): String =
        normalizeGains(gains).joinToString(",") { String.format(Locale.US, "%.1f", it) }

    fun decode(raw: String?): List<Float> {
        if (raw.isNullOrBlank()) return FLAT
        val parsed = raw.split(',').mapNotNull { it.trim().toFloatOrNull() }
        return if (parsed.isEmpty()) FLAT else normalizeGains(parsed)
    }

    fun formatGain(gain: Float): String {
        val safe = if (gain.isFinite()) gain else 0f
        return if (abs(safe) < 0.05f) "0.0" else String.format(Locale.US, "%+.1f", safe)
    }

    private data class Biquad(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a0: Double,
        val a1: Double,
        val a2: Double,
    )

    private fun peakingBiquad(
        frequency: Double,
        gainDb: Double,
        q: Double,
        sampleRate: Double,
    ): Biquad {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * Math.PI * frequency / sampleRate
        val cosW0 = Math.cos(w0)
        val alpha = Math.sin(w0) / (2.0 * q)
        return Biquad(
            b0 = 1.0 + alpha * a,
            b1 = -2.0 * cosW0,
            b2 = 1.0 - alpha * a,
            a0 = 1.0 + alpha / a,
            a1 = -2.0 * cosW0,
            a2 = 1.0 - alpha / a,
        )
    }

    private fun biquadMagnitude(c: Biquad, frequency: Double, sampleRate: Double): Double {
        val w = 2.0 * Math.PI * frequency / sampleRate
        val cos1 = Math.cos(w)
        val sin1 = Math.sin(w)
        val cos2 = Math.cos(2.0 * w)
        val sin2 = Math.sin(2.0 * w)
        val numReal = c.b0 + c.b1 * cos1 + c.b2 * cos2
        val numImag = -(c.b1 * sin1 + c.b2 * sin2)
        val denReal = c.a0 + c.a1 * cos1 + c.a2 * cos2
        val denImag = -(c.a1 * sin1 + c.a2 * sin2)
        val num = Math.hypot(numReal, numImag)
        val den = Math.hypot(denReal, denImag)
        return if (den == 0.0) 1.0 else num / den
    }

    fun cascadeResponseDb(
        gains: List<Float>,
        frequency: Double,
        sampleRate: Double = REFERENCE_SAMPLE_RATE.toDouble(),
        q: Double = WIDTH_Q.toDouble(),
    ): Double {
        val nyquist = sampleRate / 2.0
        if (frequency <= 0.0 || frequency >= nyquist) return 0.0
        val normalized = normalizeGains(gains)
        var linear = 1.0
        val count = min(normalized.size, BAND_FREQUENCIES.size)
        for (index in 0 until count) {
            val gain = normalized[index].toDouble()
            if (gain == 0.0) continue
            val bandFrequency = BAND_FREQUENCIES[index].toDouble()
            if (bandFrequency >= nyquist) continue
            linear *= biquadMagnitude(
                peakingBiquad(bandFrequency, gain, q, sampleRate),
                frequency,
                sampleRate,
            )
        }
        return 20.0 * log10(max(linear, 1e-12))
    }

    /** 前级补偿增益（dB，≤ 0）；返回 0 表示无需补偿。与桌面端 `computeEqHeadroomGainDb` 同算法。 */
    fun computeHeadroomGainDb(
        gains: List<Float>,
        sampleRate: Int = REFERENCE_SAMPLE_RATE,
        q: Float = WIDTH_Q,
    ): Double {
        val normalized = normalizeGains(gains)
        if (isFlat(normalized)) return 0.0
        val sr = sampleRate.toDouble()
        val nyquist = sr / 2.0
        val minFrequency = min(10.0, nyquist / 1000.0)
        var peakDb = 0.0
        fun consider(frequency: Double) {
            if (frequency <= 0.0 || frequency >= nyquist) return
            val responseDb = cascadeResponseDb(normalized, frequency, sr, q.toDouble())
            if (responseDb > peakDb) peakDb = responseDb
        }
        val logMin = ln(minFrequency)
        val logSpan = ln(nyquist) - logMin
        for (index in 0..GRID_POINTS) {
            consider(exp(logMin + logSpan * index / GRID_POINTS))
        }
        for (frequency in BAND_FREQUENCIES) consider(frequency.toDouble())
        if (!peakDb.isFinite() || peakDb <= 0.0) return 0.0
        return -peakDb
    }

    /**
     * 生成与桌面端一致的 mpv `af` 滤镜链（前级 volume + 各段 equalizer）。
     * 移动端实际播放走 MediaPlayer + DynamicsProcessing，这里保留给实验性 mpv 路径与单测对照。
     */
    fun buildFilterChain(gains: List<Float>, sampleRate: Int = REFERENCE_SAMPLE_RATE): String {
        val normalized = normalizeGains(gains)
        if (isFlat(normalized)) return ""
        val parts = mutableListOf<String>()
        val headroom = computeHeadroomGainDb(normalized, sampleRate)
        if (headroom < 0.0) parts += String.format(Locale.US, "volume=%.2fdB", headroom)
        normalized.forEachIndexed { index, gain ->
            if (abs(gain) >= 0.05f) {
                parts += "equalizer=f=${BAND_FREQUENCIES[index]}:g=${
                    String.format(Locale.US, "%.1f", gain)
                }:w=${WIDTH_Q.toInt()}"
            }
        }
        return parts.joinToString(",")
    }

    private const val GRID_POINTS = 4096
}

/**
 * 音质/音效取链的纯逻辑：与桌面端 `utils/song.ts` 的匹配规则保持一致，
 * 方便单测覆盖而不依赖网络。
 */
object AudioResolution {
    fun parseRelateGoods(root: org.json.JSONObject?): List<RelateGood> {
        if (root == null) return emptyList()
        val data = root.optJSONArray("data")
        val first = data?.optJSONObject(0)
        val goods = first?.optJSONArray("relate_goods")
            ?: first?.optJSONArray("relateGoods")
            ?: root.optJSONArray("relate_goods")
            ?: root.optJSONArray("relateGoods")
            ?: return emptyList()
        return buildList {
            for (index in 0 until goods.length()) {
                val item = goods.optJSONObject(index) ?: continue
                val hash = item.optString("hash").trim().takeIf { it.isNotBlank() }
                val quality = item.optString("quality").trim().lowercase().takeIf { it.isNotBlank() }
                val level = if (item.has("level")) item.optInt("level", -1).takeIf { it >= 0 } else null
                add(RelateGood(hash = hash, quality = quality, level = level))
            }
        }
    }

    fun matchesQuality(good: RelateGood, quality: AudioQuality): Boolean {
        if (quality == AudioQuality.STANDARD) return true
        val raw = good.quality?.trim()?.lowercase().orEmpty()
        val level = good.level
        return when (quality) {
            AudioQuality.HIGH -> raw == "320" || raw == "hq" || level == 4
            AudioQuality.LOSSLESS -> raw == "flac" || raw == "sq" || level == 5
            AudioQuality.HIRES -> raw == "high" || raw == "hires" || raw == "hi-res" || raw == "res" || level == 6
            AudioQuality.SUPER -> raw == "super" || raw == "dsd" || level == 7
            AudioQuality.STANDARD -> true
        }
    }

    fun hasQuality(goods: List<RelateGood>, quality: AudioQuality): Boolean =
        quality == AudioQuality.STANDARD || goods.any { matchesQuality(it, quality) }

    fun availableQualities(goods: List<RelateGood>): List<AudioQuality> {
        if (goods.isEmpty()) return emptyList()
        return AudioQuality.entries.filter { hasQuality(goods, it) }
    }

    fun fallbackQualities(track: Track): List<AudioQuality> = buildList {
        add(AudioQuality.STANDARD)
        if (track.highHash.isNotBlank()) add(AudioQuality.HIGH)
        if (track.losslessHash.isNotBlank()) add(AudioQuality.LOSSLESS)
    }

    fun candidatesFor(preferred: AudioQuality, compatibility: Boolean = true): List<AudioQuality> {
        val order = AudioQuality.entries
        val index = order.indexOf(preferred).coerceAtLeast(0)
        if (!compatibility) return listOf(preferred)
        return order.subList(0, index + 1).reversed()
    }
}
