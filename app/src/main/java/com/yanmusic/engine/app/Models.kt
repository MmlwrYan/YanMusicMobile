package com.yanmusic.engine.app

/**
 * 音质档位，与桌面端 `QualityPopover` 的 128/320/flac/high/super 一一对应。
 *
 * [label] 用于界面与诊断；[apiQuality] 是传给酷狗取链接口的 quality 参数；
 * [badge] 是按钮与列表上的短标签（SD/HQ/SQ/HR/DSD）。
 */
enum class AudioQuality(
    val label: String,
    val apiQuality: String,
    val badge: String,
    val tagColorArgb: Long,
) {
    STANDARD("标准", "128", "SD", 0xFF64748B),
    HIGH("高品质", "320", "HQ", 0xFF8B5CF6),
    LOSSLESS("无损", "flac", "SQ", 0xFF2563EB),
    HIRES("Hi-Res", "high", "HR", 0xFFF59E0B),
    SUPER("臻品音质", "super", "DSD", 0xFFE11D48);

    fun next(): AudioQuality = entries[(ordinal + 1) % entries.size]
}

/** 酷狗魔法音效；取值与桌面端 EffectPopover / stores/player/resolver.ts 一致。 */
enum class AudioEffect(val apiValue: String, val label: String) {
    NONE("none", "原声"),
    PIANO("piano", "钢琴"),
    VOCAL("vocal", "人声"),
    ACCOMPANIMENT("accompaniment", "伴奏"),
    SUBWOOFER("subwoofer", "骨笛"),
    ANCIENT("ancient", "尤克里里"),
    SURNAY("surnay", "唢呐"),
    DJ("dj", "DJ"),
    VIPER_TAPE("viper_tape", "蝰蛇母带"),
    VIPER_ATMOS("viper_atmos", "蝰蛇全景声"),
    VIPER_CLEAR("viper_clear", "蝰蛇超清");

    /** 人声/伴奏由 acappella 接口返回双轨 mkv，桌面端用 mpv 按轨抽取。 */
    val isVocalExtract: Boolean get() = this == VOCAL || this == ACCOMPANIMENT

    /**
     * 传给 `/v5/url` 的 quality 参数。
     * 桌面服务端把 piano/acappella/subwoofer/ancient/dj/surnay 映射为 `magic_*`，
     * 蝰蛇系列原样传递；这里直接给出最终值。
     */
    val requestQuality: String
        get() = when (this) {
            NONE -> ""
            VOCAL, ACCOMPANIMENT -> "acappella"
            PIANO, SUBWOOFER, ANCIENT, SURNAY, DJ -> "magic_$apiValue"
            VIPER_TAPE, VIPER_ATMOS, VIPER_CLEAR -> apiValue
        }

    companion object {
        fun fromKey(raw: String?): AudioEffect =
            entries.firstOrNull { it.name == raw || it.apiValue == raw } ?: NONE
    }
}

/** `/v2/get_res_privilege/lite` 返回的 relate_goods 单项（只保留取链需要的字段）。 */
data class RelateGood(
    val hash: String? = null,
    val quality: String? = null,
    val level: Int? = null,
)

/**
 * 曲目身份与展示信息。
 *
 * 队列、收藏和历史只保存本类型，不保存随时会过期的播放地址。
 */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val hash: String = "",
    val highHash: String = "",
    val losslessHash: String = "",
    val coverUrl: String = "",
    val localUri: String = "",
    val freeHint: Boolean = false,
    val albumId: String = "",
    val albumAudioId: String = "",
    /** 歌单条目里的 `fileid`（歌单内序号），仅 `/v4/get_list_all_file` 返回时非空，用于从歌单删除歌曲。 */
    val playlistFileId: String = "",
    /** 运行时 SAF/文件可用性；不落盘，重启后重新探测。 */
    val localAvailable: Boolean = true,
) {
    val isLocal: Boolean get() = localUri.isNotBlank()
}

enum class PlayMode(val label: String) {
    LIST_LOOP("列表循环"),
    SINGLE_LOOP("单曲循环"),
    SHUFFLE("随机播放");

    fun next(): PlayMode = entries[(ordinal + 1) % entries.size]
}

data class LyricChar(
    val startMs: Long,
    val durationMs: Long = 0L,
    val text: String,
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String = "",
    val romanized: String = "",
    val characters: List<LyricChar> = emptyList(),
)

/** 播放页歌词区的运行时状态；不写入 Room，重启后按需重新加载。 */
enum class LyricLoadState {
    IDLE,
    LOADING,
    LOADED,
    EMPTY,
    INSTRUMENTAL,
    FAILED,
}

data class PublicPlaylist(
    val specialId: String,
    val name: String,
    val coverUrl: String = "",
    val creator: String = "",
    val intro: String = "",
    val songCount: Int = 0,
    val playCount: Long = 0L,
    /** 非空表示这是账号下的歌单（自建/收藏），详情歌曲走 `/v4/get_list_all_file`（按 listid）。 */
    val listId: String = "",
    /** 账号歌单是否由当前账号创建；只有自建歌单允许在详情内移除歌曲。 */
    val ownedByMe: Boolean = false,
)

data class PlaylistSongsPage(
    val tracks: List<Track>,
    val total: Int,
)

/** 一次取链的结果。它只在本次播放/重试期间有效。 */
data class StreamLease(
    val url: String,
    val quality: AudioQuality,
    val bitRate: Int,
    val contentType: String,
    val isTrialHint: Boolean = false,
    /** 实际生效的音效；请求音效失败回退到普通取链时为 [AudioEffect.NONE]。 */
    val audioEffect: AudioEffect = AudioEffect.NONE,
    /** 根据权益接口得出的可选音质；为空时由曲目元数据推断。 */
    val availableQualities: List<AudioQuality> = emptyList(),
)

data class PlayerSnapshot(
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val mode: PlayMode = PlayMode.LIST_LOOP,
    /** 全局音质偏好（下一首生效的默认档位）。 */
    val quality: AudioQuality = AudioQuality.HIGH,
    val streamLabel: String = "",
    /** 播放倍速（0.1x–5.0x），与桌面端 playbackRate 同语义。 */
    val playbackRate: Float = PlaybackRateSettings.DEFAULT,
    /** 用户选择的音效；实际是否生效看 [resolvedEffect]。 */
    val audioEffect: AudioEffect = AudioEffect.NONE,
    /** 当前流实际生效的音效（取链回退时为 NONE）。 */
    val resolvedEffect: AudioEffect = AudioEffect.NONE,
    /** 10 段均衡器增益（dB，-12..12）。 */
    val equalizerGains: List<Float> = EqualizerSettings.FLAT,
    /** 当前流实际解析到的音质；取链前为 null。 */
    val resolvedQuality: AudioQuality? = null,
    /** 本次仅对当前曲生效的音质覆盖；解析成功后清空。 */
    val qualityOverride: AudioQuality? = null,
    /** 当前曲可用音质（来自权益接口或元数据推断）；空表示未知/不可选。 */
    val availableQualities: List<AudioQuality> = emptyList(),
    val lyrics: List<LyricLine> = emptyList(),
    val lyricIndex: Int = -1,
    val lyricState: LyricLoadState = LyricLoadState.IDLE,
    val networkAvailable: Boolean = true,
    val waitingForNetwork: Boolean = false,
    val errorKind: PlaybackErrorKind? = null,
    val errorHint: String? = null,
    val retryCount: Int = 0,
    val audioParamsLabel: String = "",
    val lastError: String? = null,
) {
    val current: Track? get() = queue.getOrNull(currentIndex)
}

data class LibrarySnapshot(
    val favorites: List<Track> = emptyList(),
    val recent: List<Track> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
)

/** 本机播放历史：最后一次播放时间与累计播放次数；未迁移的旧记录为 0 次时间/1 次播放。 */
data class HistoryEntry(
    val track: Track,
    val playedAtMs: Long = 0L,
    val playCount: Int = 1,
)
