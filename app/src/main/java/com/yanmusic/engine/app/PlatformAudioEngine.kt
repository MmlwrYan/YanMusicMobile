package com.yanmusic.engine.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.audiofx.DynamicsProcessing
import android.net.Uri
import android.os.Build
import android.util.Log

/**
 * v0.1.0 起实际使用的流媒体引擎。
 *
 * 说明：原有 Rust/JNI/libmpv 链路在 WSA（Android 13，ARM 翻译层）真机验证中
 * 能创建引擎并打开音频，但 AAudio 会令进程崩溃、AudioTrack 立即结束、OpenSL ES
 * 报配置错误，只有 null 输出能解码。为保证“能正常播放”这个产品底线，v0.x 的
 * 在线播放先由 Android 系统 MediaPlayer 承担；libmpv 实现保留为实验路径，不参与
 * 发布版的播放关键路径。该决定记录在 docs/ROADMAP.md 的架构调整说明中。
 *
 * 倍速与均衡器同样落在系统 MediaPlayer 上：
 * - 倍速使用 `PlaybackParams.setSpeed/setPitch`（API 23+），每次 prepare 后重新下发；
 * - 均衡器使用 `DynamicsProcessing`（API 28+）的 10 段 pre-EQ，频点与增益范围对齐桌面端，
 *   并把桌面端 `computeEqHeadroomGainDb` 算出的前级衰减写入输入增益级，避免多段提升削顶。
 *   设备不支持该音效时静默降级（[equalizerSupported] 为 false），不影响播放。
 */
class PlatformAudioEngine(private val context: Context) {
    private var player: MediaPlayer? = null
    private var prepared = false
    private var pendingSeekMs = 0L
    private var pendingAutoPlay = true
    private var playbackRate = PlaybackRateSettings.DEFAULT
    private var equalizerGains: List<Float> = EqualizerSettings.FLAT
    private var dynamics: DynamicsProcessing? = null

    var onPrepared: (() -> Unit)? = null
    var onCompletion: (() -> Unit)? = null
    var onError: ((String, Int, Int) -> Unit)? = null
    var onBuffering: ((Boolean) -> Unit)? = null

    val isReady: Boolean get() = player != null

    /** 当前设备是否成功挂载系统均衡器；未挂载时均衡器设置仍会保存，但不会改变声音。 */
    val equalizerSupported: Boolean get() = dynamics != null

    fun create(): Boolean {
        release()
        return try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(audioAttributes())
            mp.setOnPreparedListener { ready ->
                prepared = true
                if (pendingSeekMs > 0L) {
                    runCatching { ready.seekTo(pendingSeekMs.toInt()) }
                }
                pendingSeekMs = 0L
                if (dynamics == null) attachDynamics(ready)
                if (pendingAutoPlay) {
                    runCatching { ready.start() }
                    applyPlaybackParams(ready, playbackRate)
                }
                onPrepared?.invoke()
            }
            mp.setOnCompletionListener { onCompletion?.invoke() }
            mp.setOnErrorListener { _, what, extra ->
                prepared = false
                Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                onError?.invoke("平台播放器错误", what, extra)
                true
            }
            mp.setOnInfoListener { _, what, _ ->
                when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> onBuffering?.invoke(true)
                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> onBuffering?.invoke(false)
                }
                true
            }
            player = mp
            attachDynamics(mp)
            true
        } catch (error: Throwable) {
            Log.e(TAG, "create failed: ${error.message}")
            release()
            false
        }
    }

    fun load(uri: String, startAtMs: Long, autoPlay: Boolean = true): Boolean {
        val mp = player ?: return false
        return try {
            prepared = false
            pendingSeekMs = startAtMs.coerceAtLeast(0L)
            pendingAutoPlay = autoPlay
            mp.reset()
            mp.setAudioAttributes(audioAttributes())
            if (uri.startsWith("content://")) {
                mp.setDataSource(context, Uri.parse(uri))
            } else {
                mp.setDataSource(uri)
            }
            mp.prepareAsync()
            true
        } catch (error: Throwable) {
            prepared = false
            Log.w(TAG, "load failed: ${error.javaClass.simpleName}")
            onError?.invoke("无法打开音频", 0, 0)
            false
        }
    }

    fun pause() {
        if (!prepared) return
        runCatching { if (player?.isPlaying == true) player?.pause() }
    }

    fun play() {
        if (!prepared) return
        val mp = player ?: return
        runCatching {
            if (mp.isPlaying != true) mp.start()
            if (!PlaybackRateSettings.isDefault(playbackRate)) {
                applyPlaybackParams(mp, playbackRate)
            }
        }
    }

    fun seekTo(ms: Long) {
        val target = ms.coerceAtLeast(0L)
        if (!prepared) {
            pendingSeekMs = target
            return
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                player?.seekTo(target, MediaPlayer.SEEK_CLOSEST)
            } else {
                player?.seekTo(target.toInt())
            }
        }
    }

    /**
     * 设置播放倍速（0.1x–5.0x）。引擎未准备好时只记录，prepare 后自动生效；
     * 设备拒绝该倍速时返回 false 且不改变已生效的倍速。
     */
    fun setSpeed(speed: Float): Boolean {
        val normalized = PlaybackRateSettings.normalize(speed)
        val mp = player
        if (mp == null || !prepared) {
            playbackRate = normalized
            return true
        }
        val ok = applyPlaybackParams(mp, normalized)
        if (ok) playbackRate = normalized
        return ok
    }

    /** 设置 10 段均衡器增益（dB，-12..12），前级 headroom 自动计算并下发。 */
    fun setEqualizer(gains: List<Float>): Boolean {
        val normalized = EqualizerSettings.normalizeGains(gains)
        equalizerGains = normalized
        val effect = dynamics ?: return false
        return try {
            effect.setInputGainAllChannelsTo(
                EqualizerSettings.computeHeadroomGainDb(normalized).toFloat(),
            )
            for (index in 0 until EqualizerSettings.BAND_COUNT) {
                effect.setPreEqBandAllChannelsTo(
                    index,
                    DynamicsProcessing.EqBand(
                        true,
                        EqualizerSettings.BAND_FREQUENCIES[index].toFloat(),
                        normalized[index],
                    ),
                )
            }
            effect.enabled = !EqualizerSettings.isFlat(normalized)
            true
        } catch (error: Throwable) {
            Log.w(TAG, "setEqualizer failed: ${error.javaClass.simpleName} ${error.message}")
            false
        }
    }

    /**
     * 供音频焦点抢占时压低音量（CAN_DUCK），不会改动播放状态。
     * 引擎未准备好时忽略，下一次 prepare 会使用 MediaPlayer 的默认满音量。
     */
    fun setVolume(level: Float) {
        if (!prepared) return
        val safeLevel = level.coerceIn(0f, 1f)
        runCatching { player?.setVolume(safeLevel, safeLevel) }
    }

    fun stop() {
        if (prepared) runCatching { player?.stop() }
        prepared = false
        pendingSeekMs = 0L
    }

    fun release() {
        releaseDynamics()
        val mp = player
        player = null
        prepared = false
        pendingSeekMs = 0L
        pendingAutoPlay = true
        runCatching { mp?.release() }
    }

    fun positionMs(): Long {
        if (!prepared) return 0L
        return runCatching { player?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
    }

    fun durationMs(): Long {
        if (!prepared) return 0L
        return runCatching { player?.duration?.toLong() ?: 0L }.getOrDefault(0L)
    }

    private fun applyPlaybackParams(mp: MediaPlayer, rate: Float): Boolean {
        if (Build.VERSION.SDK_INT < 23) return PlaybackRateSettings.isDefault(rate)
        return try {
            val params = mp.playbackParams ?: PlaybackParams()
            mp.playbackParams = params.setSpeed(rate).setPitch(1f)
            true
        } catch (error: Throwable) {
            Log.w(TAG, "setSpeed rate=$rate rejected: ${error.javaClass.simpleName} ${error.message}")
            false
        }
    }

    private fun attachDynamics(mp: MediaPlayer) {
        if (Build.VERSION.SDK_INT < 28) return
        val sessionId = runCatching { mp.audioSessionId }.getOrDefault(0)
        if (sessionId <= 0) return
        try {
            val config = buildDynamicsConfig(equalizerGains)
            val effect = DynamicsProcessing(0, sessionId, config)
            effect.enabled = !EqualizerSettings.isFlat(equalizerGains)
            dynamics = effect
            Log.i(TAG, "DynamicsProcessing attached session=$sessionId bands=${EqualizerSettings.BAND_COUNT}")
        } catch (error: Throwable) {
            dynamics = null
            Log.w(TAG, "DynamicsProcessing unavailable: ${error.javaClass.simpleName} ${error.message}")
        }
    }

    private fun buildDynamicsConfig(gains: List<Float>): DynamicsProcessing.Config {
        val normalized = EqualizerSettings.normalizeGains(gains)
        val headroom = EqualizerSettings.computeHeadroomGainDb(normalized).toFloat()
        val eq = DynamicsProcessing.Eq(true, true, EqualizerSettings.BAND_COUNT)
        for (index in 0 until EqualizerSettings.BAND_COUNT) {
            eq.setBand(
                index,
                DynamicsProcessing.EqBand(
                    true,
                    EqualizerSettings.BAND_FREQUENCIES[index].toFloat(),
                    normalized[index],
                ),
            )
        }
        return DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            2,
            true,
            EqualizerSettings.BAND_COUNT,
            false,
            0,
            false,
            0,
            false,
        )
            .setInputGainAllChannelsTo(headroom)
            .setPreEqAllChannelsTo(eq)
            .build()
    }

    private fun releaseDynamics() {
        val effect = dynamics
        dynamics = null
        if (effect != null) {
            runCatching { effect.enabled = false }
            runCatching { effect.release() }
        }
    }

    private fun audioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private companion object {
        const val TAG = "YanPlatformEngine"
    }
}
