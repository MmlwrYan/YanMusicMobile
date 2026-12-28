package com.yanmusic.engine.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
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
 */
class PlatformAudioEngine(private val context: Context) {
    private var player: MediaPlayer? = null
    private var prepared = false
    private var pendingSeekMs = 0L

    var onPrepared: (() -> Unit)? = null
    var onCompletion: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onBuffering: ((Boolean) -> Unit)? = null

    val isReady: Boolean get() = player != null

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
                runCatching { ready.start() }
                onPrepared?.invoke()
            }
            mp.setOnCompletionListener { onCompletion?.invoke() }
            mp.setOnErrorListener { _, what, extra ->
                prepared = false
                Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                onError?.invoke("平台播放器错误（$what/$extra）")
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
            true
        } catch (error: Throwable) {
            Log.e(TAG, "create failed: ${error.message}")
            release()
            false
        }
    }

    fun load(uri: String, startAtMs: Long): Boolean {
        val mp = player ?: return false
        return try {
            prepared = false
            pendingSeekMs = startAtMs.coerceAtLeast(0L)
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
            onError?.invoke("无法打开音频：${error.message ?: "未知错误"}")
            false
        }
    }

    fun pause() {
        if (!prepared) return
        runCatching { if (player?.isPlaying == true) player?.pause() }
    }

    fun play() {
        if (!prepared) return
        runCatching { if (player?.isPlaying != true) player?.start() }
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
        val mp = player
        player = null
        prepared = false
        pendingSeekMs = 0L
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

    private fun audioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private companion object {
        const val TAG = "YanPlatformEngine"
    }
}
