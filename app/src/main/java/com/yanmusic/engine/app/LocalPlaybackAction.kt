package com.yanmusic.engine.app

/** 用户在本机主动发起的播放控制类别（区别于远端同步、自动续播、失败重试等内部动作）。 */
enum class LocalPlaybackActionKind { PLAY, PAUSE, SEEK, SWITCH }

/**
 * 一次本机用户播放控制。由 [PlaybackManager] 的 user* 入口发出；
 * 一起听等需要把本机操作回传房间的模块通过 [PlaybackManager.onLocalUserAction] 订阅。
 */
data class LocalPlaybackAction(
    val kind: LocalPlaybackActionKind,
    val trackId: String? = null,
    val positionMs: Long = 0L,
)
